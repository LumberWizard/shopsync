import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import {
  chainEntry,
  deriveInvite,
  extendKeys,
  fromBase64Url,
  hkdf,
  importAesKey,
  newDeviceKeys,
  newHouseholdKey,
  openText,
  parseEnvelope,
  rawKey,
  sealBytes,
  toBase64Url,
  unwrapForMember,
  unwrapInvite,
  wrapForMember,
} from '../src/lib/crypto';
import { DocCipher } from '../src/lib/sealing';

// The same known answers the Android side checks (domain/crypto-vectors.json), through WebCrypto.

interface Vectors {
  seal: { key: string; keyVersion: number; nonce: string; aad: string; plaintext: string; sealed: string }[];
  keyChain: { householdId: string; olderKey: string; newerKey: string; sealed: string };
  invite: { code: string; id: string; wrapKey: string; householdKey: string; wrappedKey: string };
  hkdf: { ikm: string; info: string; okm: string };
  memberKey: {
    householdId: string;
    uid: string;
    memberPrivateKey: string;
    ephemeralPublicKey: string;
    householdKey: string;
    sealedKey: string;
  };
}

const vectors = JSON.parse(
  readFileSync(new URL('../../domain/crypto-vectors.json', import.meta.url), 'utf8'),
) as Vectors;
const bytes = (text: string): Uint8Array<ArrayBuffer> => new Uint8Array(fromBase64Url(text) ?? []);

describe('sealed values', () => {
  it('seal exactly as the Android app does', async () => {
    for (const vector of vectors.seal) {
      const key = await importAesKey(bytes(vector.key));
      const plain = new TextEncoder().encode(vector.plaintext);
      const sealed = await sealBytes(key, vector.keyVersion, plain, vector.aad, bytes(vector.nonce));
      expect(sealed).toBe(vector.sealed);
      const envelope = parseEnvelope(sealed);
      expect(envelope).not.toBeNull();
      if (envelope != null) expect(await openText(key, envelope, vector.aad)).toBe(vector.plaintext);
    }
  });

  it('open only in their own place', async () => {
    const cipher = new DocCipher('h', new Map([[1, await newHouseholdKey()]]));
    const sealed = await cipher.sealFields('items', 'i1', { name: 'חלב', purchaseCount: 0 });
    expect(String(sealed.name)).toMatch(/^e1\.1:/);
    expect(sealed.purchaseCount).toBe(0);
    expect(await cipher.openFields('items', 'i1', sealed)).toEqual({ name: 'חלב', purchaseCount: 0 });
    expect(await cipher.openFields('items', 'i2', sealed)).toBeNull();
    expect(await cipher.openFields('items', 'i1', { name: 'plain' })).toBeNull();
    expect(await new DocCipher('h', new Map()).openFields('items', 'i1', sealed)).toBeNull();
  });

  it('seal household names, members and the recovery code', async () => {
    const cipher = new DocCipher('h', new Map([[1, await newHouseholdKey()]]));
    const plain = { name: 'Home', members: { u1: 'Dana' }, recoveryCode: 'ABCD', keyVersion: 1 };
    const sealed = await cipher.sealHousehold(plain);
    expect(JSON.stringify(sealed)).not.toContain('Dana');
    expect(await cipher.openHousehold(sealed)).toEqual(plain);
    const update = await cipher.sealHousehold({ 'members.u2': 'Yoni' });
    const merged = { ...sealed, members: { ...(sealed.members as object), u2: update['members.u2'] } };
    expect((await cipher.openHousehold(merged)).members).toEqual({ u1: 'Dana', u2: 'Yoni' });
  });

  it('use base64url without padding', () => {
    expect(toBase64Url(new Uint8Array([0xfb, 0xff]))).toBe('-_8');
    expect(fromBase64Url('Zm9v=')).toBeNull();
    expect(fromBase64Url('Z')).toBeNull();
  });
});

describe('keys', () => {
  it('derive the same invite id and wrap key as the Android app', async () => {
    const secret = await deriveInvite(vectors.invite.code);
    expect(secret.id).toBe(vectors.invite.id);
    const key = await unwrapInvite(secret, vectors.invite.wrappedKey);
    expect(key?.version).toBe(1);
    if (key != null) expect(toBase64Url(await rawKey(key.key))).toBe(vectors.invite.householdKey);
  });

  it('chain older keys to newer ones', async () => {
    const vector = vectors.keyChain;
    const newer = await importAesKey(bytes(vector.newerKey));
    const keys = await extendKeys(vector.householdId, new Map([[2, newer]]), new Map([[1, vector.sealed]]));
    const older = keys.get(1);
    expect(older).toBeDefined();
    if (older != null) expect(toBase64Url(await rawKey(older))).toBe(vector.olderKey);
    const fresh = await newHouseholdKey();
    const entry = await chainEntry('h', { version: 1, key: older ?? fresh }, fresh);
    expect((await extendKeys('h', new Map([[2, fresh]]), new Map([[1, entry]]))).size).toBe(2);
    expect((await extendKeys('other', new Map([[2, fresh]]), new Map([[1, entry]]))).size).toBe(1);
  });

  it('compute HKDF as the Android app does', async () => {
    expect(toBase64Url(await hkdf(bytes(vectors.hkdf.ikm), vectors.hkdf.info))).toBe(vectors.hkdf.okm);
  });

  it('open a key the vectors delivered to a member device', async () => {
    const vector = vectors.memberKey;
    const privateKey = await crypto.subtle.importKey(
      'pkcs8',
      bytes(vector.memberPrivateKey),
      { name: 'ECDH', namedCurve: 'P-256' },
      false,
      ['deriveBits'],
    );
    const wrap = { keyVersion: 2, epk: vector.ephemeralPublicKey, key: vector.sealedKey };
    const key = await unwrapForMember(vector.householdId, vector.uid, { privateKey, publicKey: '' }, wrap);
    expect(key?.version).toBe(2);
    if (key != null) expect(toBase64Url(await rawKey(key.key))).toBe(vector.householdKey);
    expect(
      await unwrapForMember(vector.householdId, 'other', { privateKey, publicKey: '' }, wrap),
    ).toBeNull();
  });

  it('deliver a key to another device and nobody else', async () => {
    const device = await newDeviceKeys();
    const key = { version: 3, key: await newHouseholdKey() };
    const wrap = await wrapForMember('h', 'u', device.publicKey, key);
    expect(wrap?.keyVersion).toBe(3);
    if (wrap == null) return;
    const opened = await unwrapForMember('h', 'u', device, wrap);
    expect(opened == null ? null : toBase64Url(await rawKey(opened.key))).toBe(
      toBase64Url(await rawKey(key.key)),
    );
    expect(await unwrapForMember('h', 'u', await newDeviceKeys(), wrap)).toBeNull();
    expect(await wrapForMember('h', 'u', 'not-a-key', key)).toBeNull();
  });
});

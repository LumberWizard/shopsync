import { Sealing } from './domain';

// The shared sealed format with WebCrypto, mirroring the domain's JvmCrypto/MemberKeys/KeyChain (used by the Android
// app). Both check domain/crypto-vectors.json, so a value sealed on one opens on the other.

const { subtle } = globalThis.crypto;
const encoder = new TextEncoder();
const decoder = new TextDecoder();
const KEY_BYTES = 32;
const ENVELOPE = /^e1\.([1-9][0-9]{0,8}):([A-Za-z0-9_-]+)$/;
const TAG_BYTES = 16;

export function toBase64Url(bytes: Uint8Array): string {
  let binary = '';
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '');
}

export function fromBase64Url(text: string): Uint8Array | null {
  if (!/^[A-Za-z0-9_-]*$/.test(text) || text.length % 4 === 1) return null;
  const binary = atob(text.replaceAll('-', '+').replaceAll('_', '/'));
  return Uint8Array.from(binary, (c) => c.charCodeAt(0));
}

const bytes = (text: string): Uint8Array<ArrayBuffer> => encoder.encode(text);

/** A household key and its version. */
export interface VersionedKey {
  version: number;
  key: CryptoKey;
}

export function importAesKey(raw: Uint8Array<ArrayBuffer>, extractable = true): Promise<CryptoKey> {
  return subtle.importKey('raw', raw, 'AES-GCM', extractable, ['encrypt', 'decrypt']);
}

export async function newHouseholdKey(): Promise<CryptoKey> {
  return subtle.generateKey({ name: 'AES-GCM', length: 256 }, true, ['encrypt', 'decrypt']);
}

export async function rawKey(key: CryptoKey): Promise<Uint8Array<ArrayBuffer>> {
  return new Uint8Array(await subtle.exportKey('raw', key));
}

export async function sealBytes(
  key: CryptoKey,
  version: number,
  plaintext: Uint8Array<ArrayBuffer>,
  aad: string,
  nonce: Uint8Array<ArrayBuffer> = crypto.getRandomValues(new Uint8Array(Sealing.NONCE_BYTES)),
): Promise<string> {
  const sealed = await subtle.encrypt(
    { name: 'AES-GCM', iv: nonce, additionalData: bytes(aad) },
    key,
    plaintext,
  );
  const payload = new Uint8Array(nonce.length + sealed.byteLength);
  payload.set(nonce);
  payload.set(new Uint8Array(sealed), nonce.length);
  return `e1.${String(version)}:${toBase64Url(payload)}`;
}

interface Envelope {
  version: number;
  payload: Uint8Array<ArrayBuffer>;
}

export function parseEnvelope(value: unknown): Envelope | null {
  if (typeof value !== 'string') return null;
  const match = ENVELOPE.exec(value);
  const payload = match?.[2] == null ? null : fromBase64Url(match[2]);
  if (match?.[1] == null || payload == null || payload.length < Sealing.NONCE_BYTES + TAG_BYTES) return null;
  return { version: Number(match[1]), payload: new Uint8Array(payload) };
}

/** Null if it doesn't open: the wrong key, field or document, or tampering. */
export async function openBytes(
  key: CryptoKey,
  envelope: Envelope,
  aad: string,
): Promise<Uint8Array<ArrayBuffer> | null> {
  try {
    const plain = await subtle.decrypt(
      { name: 'AES-GCM', iv: envelope.payload.slice(0, Sealing.NONCE_BYTES), additionalData: bytes(aad) },
      key,
      envelope.payload.slice(Sealing.NONCE_BYTES),
    );
    return new Uint8Array(plain);
  } catch {
    return null;
  }
}

export const sealText = (key: VersionedKey, text: string, aad: string): Promise<string> =>
  sealBytes(key.key, key.version, bytes(text), aad);

export async function openText(key: CryptoKey, envelope: Envelope, aad: string): Promise<string | null> {
  const plain = await openBytes(key, envelope, aad);
  return plain == null ? null : decoder.decode(plain);
}

/** An invite or recovery code's lookup id (its document id) and the key that wraps the household key for it. */
export interface InviteSecret {
  id: string;
  wrapKey: CryptoKey;
}

/** [code] must already be normalized. Slow on purpose: 600,000 PBKDF2 iterations. */
export async function deriveInvite(code: string): Promise<InviteSecret> {
  const password = await subtle.importKey('raw', bytes(code), 'PBKDF2', false, ['deriveBits']);
  const derived = new Uint8Array(
    await subtle.deriveBits(
      {
        name: 'PBKDF2',
        hash: 'SHA-256',
        salt: bytes(Sealing.INVITE_SALT),
        iterations: Sealing.INVITE_ITERATIONS,
      },
      password,
      Sealing.INVITE_DERIVED_BYTES * 8,
    ),
  );
  const half = Sealing.INVITE_DERIVED_BYTES / 2;
  return {
    id: toBase64Url(derived.slice(half)),
    wrapKey: await importAesKey(derived.slice(0, half), false),
  };
}

export async function wrapInvite(secret: InviteSecret, key: VersionedKey): Promise<string> {
  return sealBytes(secret.wrapKey, key.version, await rawKey(key.key), Sealing.inviteAad(secret.id));
}

export async function unwrapInvite(secret: InviteSecret, wrapped: string): Promise<VersionedKey | null> {
  const envelope = parseEnvelope(wrapped);
  if (envelope == null) return null;
  return asKey(envelope.version, await openBytes(secret.wrapKey, envelope, Sealing.inviteAad(secret.id)));
}

async function asKey(version: number, raw: Uint8Array<ArrayBuffer> | null): Promise<VersionedKey | null> {
  return raw?.length === KEY_BYTES ? { version, key: await importAesKey(raw) } : null;
}

/** A household key from a join link's fragment. */
export async function linkKey(version: number, key: string): Promise<VersionedKey | null> {
  const raw = fromBase64Url(key);
  return asKey(version, raw == null ? null : new Uint8Array(raw));
}

export async function linkKeyText(key: VersionedKey): Promise<string> {
  return toBase64Url(await rawKey(key.key));
}

// ---- the key chain: each version's key sealed under the next one ----

export async function chainEntry(
  householdId: string,
  older: VersionedKey,
  newer: CryptoKey,
): Promise<string> {
  return sealBytes(newer, older.version + 1, await rawKey(older.key), chainAad(householdId, older.version));
}

const chainAad = (householdId: string, version: number): string =>
  Sealing.householdAad(householdId, `keyChain.${String(version)}`);

/** [held] plus every older key the household's chain opens from them. */
export async function extendKeys(
  householdId: string,
  held: Map<number, CryptoKey>,
  chain: Map<number, string>,
): Promise<Map<number, CryptoKey>> {
  const keys = new Map(held);
  for (const version of [...held.keys()].sort((a, b) => b - a)) {
    for (let v = version; v > 1 && !keys.has(v - 1); v--) {
      const newer = keys.get(v);
      const envelope = parseEnvelope(chain.get(v - 1));
      if (newer == null || envelope?.version !== v) break;
      const older = await asKey(v - 1, await openBytes(newer, envelope, chainAad(householdId, v - 1)));
      if (older == null) break;
      keys.set(v - 1, older.key);
    }
  }
  return keys;
}

// ---- delivering keys to member devices: ECDH P-256, HKDF-SHA256 ----

export interface DeviceKeys {
  privateKey: CryptoKey;
  /** base64url SPKI, as published in `memberKeys`. */
  publicKey: string;
}

export interface MemberKeyWrap {
  keyVersion: number;
  epk: string;
  key: string;
}

const ECDH = { name: 'ECDH', namedCurve: 'P-256' } as const;

/** The private key can't be exported, even by this page. */
export async function newDeviceKeys(): Promise<DeviceKeys> {
  const pair = await subtle.generateKey(ECDH, false, ['deriveBits']);
  return { privateKey: pair.privateKey, publicKey: await exportPublicKey(pair.publicKey) };
}

async function exportPublicKey(key: CryptoKey): Promise<string> {
  return toBase64Url(new Uint8Array(await subtle.exportKey('spki', key)));
}

async function importPublicKey(text: string): Promise<CryptoKey | null> {
  const raw = fromBase64Url(text);
  if (raw == null) return null;
  try {
    return await subtle.importKey('spki', new Uint8Array(raw), ECDH, true, []);
  } catch {
    return null;
  }
}

/** HKDF-SHA256 with an empty salt, 32 bytes. */
export async function hkdf(ikm: Uint8Array<ArrayBuffer>, info: string): Promise<Uint8Array<ArrayBuffer>> {
  const base = await subtle.importKey('raw', ikm, 'HKDF', false, ['deriveBits']);
  return new Uint8Array(
    await subtle.deriveBits(
      { name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(0), info: bytes(info) },
      base,
      KEY_BYTES * 8,
    ),
  );
}

async function memberWrapKey(
  householdId: string,
  uid: string,
  privateKey: CryptoKey,
  publicKey: CryptoKey,
): Promise<CryptoKey> {
  const secret = new Uint8Array(
    await subtle.deriveBits({ name: 'ECDH', public: publicKey }, privateKey, 256),
  );
  return importAesKey(await hkdf(secret, Sealing.memberKeyInfo(householdId, uid)), false);
}

/** Null if [memberPublicKey] isn't a usable key. */
export async function wrapForMember(
  householdId: string,
  uid: string,
  memberPublicKey: string,
  key: VersionedKey,
): Promise<MemberKeyWrap | null> {
  const recipient = await importPublicKey(memberPublicKey);
  if (recipient == null) return null;
  const ephemeral = await subtle.generateKey(ECDH, true, ['deriveBits']);
  const wrapKey = await memberWrapKey(householdId, uid, ephemeral.privateKey, recipient);
  return {
    keyVersion: key.version,
    epk: await exportPublicKey(ephemeral.publicKey),
    key: await sealBytes(wrapKey, key.version, await rawKey(key.key), Sealing.memberKeyAad(householdId, uid)),
  };
}

export async function unwrapForMember(
  householdId: string,
  uid: string,
  device: DeviceKeys,
  wrap: MemberKeyWrap,
): Promise<VersionedKey | null> {
  const ephemeral = await importPublicKey(wrap.epk);
  const envelope = parseEnvelope(wrap.key);
  if (ephemeral == null || envelope?.version !== wrap.keyVersion) return null;
  try {
    const wrapKey = await memberWrapKey(householdId, uid, device.privateKey, ephemeral);
    return await asKey(
      wrap.keyVersion,
      await openBytes(wrapKey, envelope, Sealing.memberKeyAad(householdId, uid)),
    );
  } catch {
    return null;
  }
}

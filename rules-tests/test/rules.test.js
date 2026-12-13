import { after, before, beforeEach, describe, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  Timestamp,
  arrayRemove,
  arrayUnion,
  collection,
  deleteDoc,
  deleteField,
  doc,
  getDoc,
  getDocs,
  increment,
  serverTimestamp,
  setDoc,
  updateDoc,
  writeBatch,
} from 'firebase/firestore';

const HID = 'home';
const OTHER_HID = 'elsewhere';
const HOUR = 60 * 60 * 1000;

// Stand-ins for what the apps store: the rules check only the form of sealed values, keys and invite ids.
const b64 = (bytes) => Buffer.from(bytes).toString('base64url');
const filler = (n, seed) => Uint8Array.from({ length: n }, (_, i) => (seed * 31 + i * 7) & 0xff);
/** A value sealed from `chars` characters of plaintext (ASCII), under key `version`. */
const sealedText = (chars, seed = 1, version = 1) => `e1.${version}:${b64(filler(28 + chars, seed))}`;
const sealedKey = (seed = 1, version = 1) => `e1.${version}:${b64(filler(60, seed))}`;
const publicKey = (seed = 1) => b64(filler(91, seed));
const inviteId = (seed) => b64(filler(32, seed));

const RECOVERY = inviteId(1);
const INVITE = inviteId(2);
const OTHER_INVITE = inviteId(3);
const NAME = sealedText(5, 9);

let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-shopsync',
    firestore: { rules: readFileSync(new URL('../../firestore.rules', import.meta.url), 'utf8') },
  });
});

after(async () => {
  await env.cleanup();
});

beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await setDoc(doc(db, 'households', HID), {
      name: sealedText(4),
      memberIds: ['alice'],
      members: { alice: sealedText(5) },
      createdBy: 'alice',
      recoveryCode: sealedText(16),
      recoveryId: RECOVERY,
      keyVersion: 1,
      memberKeys: { alice: publicKey(1) },
    });
    await setDoc(doc(db, 'users', 'alice'), { householdId: HID });
    await setDoc(doc(db, 'invites', RECOVERY), {
      householdId: HID,
      createdBy: 'alice',
      expiresAt: null,
      wrappedKey: sealedKey(),
    });
    await setDoc(doc(db, 'invites', INVITE), {
      householdId: HID,
      createdBy: 'alice',
      expiresAt: Timestamp.fromMillis(Date.now() + HOUR),
    });
    await setDoc(doc(db, 'households', OTHER_HID), {
      name: sealedText(9),
      memberIds: ['carol'],
      members: { carol: sealedText(5) },
      createdBy: 'carol',
      recoveryCode: sealedText(16),
      recoveryId: inviteId(4),
      keyVersion: 1,
      memberKeys: { carol: publicKey(3) },
    });
    await setDoc(doc(db, 'invites', OTHER_INVITE), {
      householdId: OTHER_HID,
      createdBy: 'carol',
      expiresAt: Timestamp.fromMillis(Date.now() + HOUR),
    });
  });
});

const as = (uid) => env.authenticatedContext(uid).firestore();
const anonymous = () => env.unauthenticatedContext().firestore();

function join(db, uid, code, { hid = HID, name = NAME, key = publicKey(2), extra = {} } = {}) {
  const batch = writeBatch(db);
  batch.set(doc(db, 'users', uid), { householdId: hid, joinedWith: code });
  batch.update(doc(db, 'households', hid), {
    memberIds: arrayUnion(uid),
    [`members.${uid}`]: name,
    ...(key == null ? {} : { [`memberKeys.${uid}`]: key }),
    ...extra,
  });
  return batch.commit();
}

const recoveryInvite = (uid, hid = HID) => ({
  householdId: hid,
  createdBy: uid,
  createdAt: serverTimestamp(),
  expiresAt: null,
  wrappedKey: sealedKey(7),
});

describe('creating a household', () => {
  function create(
    db,
    uid,
    {
      memberIds = [uid],
      recovery = inviteId(10),
      withInvite = true,
      name = sealedText(8),
      memberName = sealedText(3),
      extra = {},
      invite = {},
    } = {},
  ) {
    const batch = writeBatch(db);
    batch.set(doc(db, 'households', 'new'), {
      name,
      memberIds,
      members: Object.fromEntries(memberIds.map((id) => [id, memberName])),
      createdBy: uid,
      createdAt: serverTimestamp(),
      recoveryCode: sealedText(16),
      recoveryId: recovery,
      keyVersion: 1,
      memberKeys: { [uid]: publicKey(5) },
      ...extra,
    });
    if (withInvite) batch.set(doc(db, 'invites', recovery), { ...recoveryInvite(uid, 'new'), ...invite });
    batch.set(doc(db, 'users', uid), { householdId: 'new' });
    return batch.commit();
  }

  test('with yourself as the only member, a device key and a recovery invite', async () => {
    await assertSucceeds(create(as('bob'), 'bob'));
  });

  test('with names as long as the apps allow, sealed', async () => {
    await assertSucceeds(create(as('bob'), 'bob', { name: sealedText(180), memberName: sealedText(120) }));
  });

  test('not with plaintext names, or sealed ones too long to be real', async () => {
    await assertFails(create(as('bob'), 'bob', { name: 'Our home' }));
    await assertFails(create(as('bob'), 'bob', { memberName: 'Bob' }));
    await assertFails(create(as('bob'), 'bob', { name: sealedText(190) }));
    await assertFails(create(as('bob'), 'bob', { extra: { recoveryCode: 'AAAABBBBCCCCDDDD' } }));
  });

  test('not without a device key, or at another key version', async () => {
    await assertFails(create(as('bob'), 'bob', { extra: { memberKeys: {} } }));
    await assertFails(create(as('bob'), 'bob', { extra: { keyVersion: 2 } }));
  });

  test('not with someone else added', async () => {
    await assertFails(create(as('bob'), 'bob', { memberIds: ['bob', 'mallory'] }));
  });

  test('not without the recovery invite, or with one that holds no key', async () => {
    await assertFails(create(as('bob'), 'bob', { withInvite: false }));
    await assertFails(create(as('bob'), 'bob', { invite: { wrappedKey: null } }));
  });

  test('not signed out', async () => {
    await assertFails(create(anonymous(), 'bob'));
  });
});

describe('reading', () => {
  test('members read their household and its contents', async () => {
    await assertSucceeds(getDoc(doc(as('alice'), 'households', HID)));
    await assertSucceeds(setDoc(doc(as('alice'), 'households', HID, 'items', 'milk'), { name: sealedText(4) }));
    await assertSucceeds(getDocs(collection(as('alice'), 'households', HID, 'items')));
    await assertSucceeds(setDoc(doc(as('alice'), 'households', HID, 'trips', 't1'), { storeId: 's' }));
  });

  test('others read nothing of it', async () => {
    await assertFails(getDoc(doc(as('mallory'), 'households', HID)));
    await assertFails(getDoc(doc(anonymous(), 'households', HID)));
    await assertFails(setDoc(doc(as('mallory'), 'households', HID, 'items', 'x'), { name: sealedText(1) }));
    await assertFails(getDocs(collection(as('mallory'), 'households', HID, 'items')));
    await assertFails(getDocs(collection(as('alice'), 'households')));
  });
});

describe('joining', () => {
  test('with a valid invite', async () => {
    await assertSucceeds(join(as('bob'), 'bob', INVITE));
    await assertSucceeds(getDoc(doc(as('bob'), 'households', HID)));
  });

  test('with the recovery code', async () => {
    await assertSucceeds(join(as('bob'), 'bob', RECOVERY));
  });

  test('only with a sealed name and a device key', async () => {
    await assertFails(join(as('bob'), 'bob', INVITE, { name: 'Bob' }));
    await assertFails(join(as('bob'), 'bob', INVITE, { key: null }));
    await assertFails(join(as('bob'), 'bob', INVITE, { key: 'short' }));
  });

  test('not with an expired invite', async () => {
    await env.withSecurityRulesDisabled((context) =>
      updateDoc(doc(context.firestore(), 'invites', INVITE), { expiresAt: Timestamp.fromMillis(Date.now() - HOUR) }),
    );
    await assertFails(join(as('bob'), 'bob', INVITE));
  });

  test("not with another household's invite", async () => {
    await assertFails(join(as('bob'), 'bob', OTHER_INVITE));
  });

  test('not with a made-up code', async () => {
    await assertFails(join(as('bob'), 'bob', inviteId(99)));
  });

  test('not without recording the code', async () => {
    const db = as('bob');
    await assertFails(
      updateDoc(doc(db, 'households', HID), {
        memberIds: arrayUnion('bob'),
        'members.bob': NAME,
        'memberKeys.bob': publicKey(2),
      }),
    );
  });

  test('not adding anyone else or changing anything else', async () => {
    await assertFails(join(as('bob'), 'bob', INVITE, { extra: { memberIds: arrayUnion('bob', 'mallory') } }));
    await assertFails(join(as('bob'), 'bob', INVITE, { extra: { name: sealedText(9, 4) } }));
    await assertFails(join(as('bob'), 'bob', INVITE, { extra: { 'members.alice': sealedText(5, 4) } }));
    await assertFails(join(as('bob'), 'bob', INVITE, { extra: { 'memberKeys.alice': publicKey(9) } }));
  });
});

describe('invites', () => {
  test('anyone signed in can fetch one by code, nobody can list them', async () => {
    await assertSucceeds(getDoc(doc(as('bob'), 'invites', INVITE)));
    await assertFails(getDoc(doc(anonymous(), 'invites', INVITE)));
    await assertFails(getDocs(collection(as('alice'), 'invites')));
  });

  const invite = (uid, expiresAt, hid = HID) => ({ householdId: hid, createdBy: uid, createdAt: serverTimestamp(), expiresAt });

  const NEW = inviteId(20);

  test('members create one valid for up to a day', async () => {
    const in24h = Timestamp.fromMillis(Date.now() + 24 * HOUR);
    await assertSucceeds(setDoc(doc(as('alice'), 'invites', NEW), invite('alice', in24h)));
  });

  test('not longer, not without expiry, not by non-members, not by its code', async () => {
    const in48h = Timestamp.fromMillis(Date.now() + 48 * HOUR);
    const in1h = Timestamp.fromMillis(Date.now() + HOUR);
    await assertFails(setDoc(doc(as('alice'), 'invites', NEW), invite('alice', in48h)));
    await assertFails(setDoc(doc(as('alice'), 'invites', NEW), invite('alice', null)));
    await assertFails(setDoc(doc(as('mallory'), 'invites', NEW), invite('mallory', in1h)));
    await assertFails(setDoc(doc(as('alice'), 'invites', '7KQ2M9XD4T1B'), invite('alice', in1h)));
    await assertFails(updateDoc(doc(as('alice'), 'invites', INVITE), { expiresAt: in48h }));
  });

  test('its creator adds the wrapped key for a typed code, once', async () => {
    const in1h = Timestamp.fromMillis(Date.now() + HOUR);
    await assertSucceeds(setDoc(doc(as('alice'), 'invites', NEW), invite('alice', in1h)));
    await join(as('bob'), 'bob', INVITE);
    await assertFails(updateDoc(doc(as('bob'), 'invites', NEW), { wrappedKey: sealedKey(2) }));
    await assertFails(updateDoc(doc(as('alice'), 'invites', NEW), { wrappedKey: sealedText(20) }));
    await assertSucceeds(updateDoc(doc(as('alice'), 'invites', NEW), { wrappedKey: sealedKey(2) }));
    await assertFails(updateDoc(doc(as('alice'), 'invites', NEW), { wrappedKey: sealedKey(3) }));
  });

  test('members replace the recovery code in one batch', async () => {
    const db = as('alice');
    const batch = writeBatch(db);
    batch.delete(doc(db, 'invites', RECOVERY));
    batch.set(doc(db, 'invites', NEW), recoveryInvite('alice'));
    batch.update(doc(db, 'households', HID), { recoveryId: NEW, recoveryCode: sealedText(16, 5) });
    await assertSucceeds(batch.commit());
  });

  test('not to a plaintext code, or without its invite', async () => {
    const db = as('alice');
    const batch = writeBatch(db);
    batch.set(doc(db, 'invites', NEW), recoveryInvite('alice'));
    batch.update(doc(db, 'households', HID), { recoveryId: NEW, recoveryCode: 'MMMMNNNNPPPPQQQQ' });
    await assertFails(batch.commit());
    await assertFails(updateDoc(doc(db, 'households', HID), { recoveryId: NEW, recoveryCode: sealedText(16, 5) }));
  });
});

describe('membership changes', () => {
  beforeEach(async () => {
    await join(as('bob'), 'bob', INVITE);
  });

  const removal = (uid) => ({
    memberIds: arrayRemove(uid),
    [`members.${uid}`]: deleteField(),
    [`memberKeys.${uid}`]: deleteField(),
  });

  /** The rotation a remaining member writes: next key version, chain, new recovery code, keys for members. */
  function rotate(db, { extra = {}, remaining = ['alice'], chain = { 'keyChain.1': sealedKey(8, 2) } } = {}) {
    const batch = writeBatch(db);
    const fresh = inviteId(30);
    batch.update(doc(db, 'households', HID), {
      keyVersion: 2,
      ...chain,
      recoveryId: fresh,
      recoveryCode: sealedText(16, 6, 2),
      rotationNeeded: false,
      ...extra,
    });
    batch.delete(doc(db, 'invites', RECOVERY));
    batch.set(doc(db, 'invites', fresh), { ...recoveryInvite('alice'), wrappedKey: sealedKey(9, 2) });
    for (const uid of remaining) {
      batch.set(doc(db, 'households', HID, 'keys', uid), { keyVersion: 2, epk: publicKey(7), key: sealedKey(10, 2) });
    }
    return batch.commit();
  }

  test('removing someone rotates the key and replaces the recovery code, so it no longer lets them back', async () => {
    await assertSucceeds(rotate(as('alice'), { extra: removal('bob') }));
    await assertFails(join(as('bob'), 'bob', RECOVERY));
    await assertFails(getDoc(doc(as('bob'), 'households', HID, 'keys', 'alice')));
  });

  test('leaving clears your own household link and asks the others to rotate', async () => {
    const db = as('bob');
    const batch = writeBatch(db);
    batch.update(doc(db, 'households', HID), { ...removal('bob'), rotationNeeded: true });
    batch.update(doc(db, 'users', 'bob'), { householdId: deleteField(), joinedWith: deleteField() });
    await assertSucceeds(batch.commit());
    await assertSucceeds(rotate(as('alice')));
  });

  test('a rotation goes up one version, chains the old key and replaces the recovery code', async () => {
    await assertFails(rotate(as('alice'), { extra: { keyVersion: 3 } }));
    await assertFails(rotate(as('alice'), { chain: {} }));
    await assertFails(rotate(as('alice'), { chain: { 'keyChain.1': sealedText(5) } }));
    await assertFails(rotate(as('alice'), { chain: { 'keyChain.1': sealedKey(), 'keyChain.0': sealedKey() } }));
    await assertFails(
      updateDoc(doc(as('alice'), 'households', HID), { keyVersion: 2, 'keyChain.1': sealedKey(8, 2) }),
    );
  });

  test('keys go only to members, and only members read them', async () => {
    const key = (db, uid) => doc(db, 'households', HID, 'keys', uid);
    const wrap = { keyVersion: 1, epk: publicKey(7), key: sealedKey() };
    await assertSucceeds(setDoc(key(as('alice'), 'bob'), wrap));
    await assertSucceeds(getDoc(key(as('bob'), 'bob')));
    await assertFails(setDoc(key(as('alice'), 'mallory'), wrap));
    await assertFails(setDoc(key(as('alice'), 'bob'), { ...wrap, keyVersion: 2 }));
    await assertFails(setDoc(key(as('alice'), 'bob'), { ...wrap, key: 'plain' }));
    await assertFails(setDoc(key(as('mallory'), 'bob'), wrap));
    await assertFails(getDoc(key(as('mallory'), 'bob')));
  });

  test('members publish only their own device key', async () => {
    await assertSucceeds(updateDoc(doc(as('bob'), 'households', HID), { 'memberKeys.bob': publicKey(12) }));
    await assertFails(updateDoc(doc(as('bob'), 'households', HID), { 'memberKeys.alice': publicKey(12) }));
    await assertFails(updateDoc(doc(as('bob'), 'households', HID), { 'memberKeys.bob': 'short' }));
  });

  test('members never add anyone, rename others, and ids and names stay in step', async () => {
    const db = as('alice');
    await assertFails(
      updateDoc(doc(db, 'households', HID), { memberIds: arrayUnion('mallory'), 'members.mallory': NAME }),
    );
    await assertFails(updateDoc(doc(db, 'households', HID), { memberIds: ['alice'] }));
    await assertFails(updateDoc(doc(db, 'households', HID), { 'members.bob': sealedText(5, 3) }));
    await assertFails(updateDoc(doc(db, 'households', HID), { createdBy: 'bob' }));
  });

  test('a member renames the household, sealed', async () => {
    await assertSucceeds(updateDoc(doc(as('alice'), 'households', HID), { name: sealedText(10, 2) }));
    await assertFails(updateDoc(doc(as('alice'), 'households', HID), { name: 'Renamed' }));
  });
});

describe('households from before encryption', () => {
  beforeEach(async () => {
    await env.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, 'households', 'old'), {
        name: 'Cohen',
        memberIds: ['dana', 'yoni'],
        members: { dana: 'Dana', yoni: 'Yoni' },
        createdBy: 'dana',
        recoveryCode: '0123456789ABCDEF',
      });
      await setDoc(doc(db, 'users', 'dana'), { displayName: 'Dana', householdId: 'old' });
    });
  });

  /** What the apps write to leave: themselves out of the household, and the household (and old name) off their doc. */
  function leave(db, uid, { extra = {} } = {}) {
    const batch = writeBatch(db);
    batch.update(doc(db, 'households', 'old'), {
      memberIds: arrayRemove(uid),
      [`members.${uid}`]: deleteField(),
      [`memberKeys.${uid}`]: deleteField(),
      rotationNeeded: true,
      ...extra,
    });
    batch.update(doc(db, 'users', uid), { householdId: null, displayName: deleteField() });
    return batch.commit();
  }

  test('can still be left', async () => {
    await assertSucceeds(leave(as('dana'), 'dana'));
    await assertFails(getDoc(doc(as('dana'), 'households', 'old')));
  });

  test('leaving removes only yourself and changes nothing else', async () => {
    await assertFails(leave(as('dana'), 'dana', { extra: { name: 'Mine' } }));
    await assertFails(leave(as('dana'), 'dana', { extra: { memberIds: arrayRemove('dana', 'yoni') } }));
    await assertFails(leave(as('dana'), 'dana', { extra: { 'members.yoni': deleteField() } }));
    await assertFails(leave(as('dana'), 'dana', { extra: { rotationNeeded: false } }));
  });

  test('a leftover name on your user doc has to go with the write', async () => {
    await assertFails(updateDoc(doc(as('dana'), 'users', 'dana'), { householdId: null }));
  });
});

describe('users', () => {
  test('only your own doc', async () => {
    await assertSucceeds(setDoc(doc(as('bob'), 'users', 'bob'), {}));
    await assertFails(setDoc(doc(as('bob'), 'users', 'alice'), {}));
    await assertFails(getDoc(doc(as('bob'), 'users', 'alice')));
  });

  test('pointing at a household requires being in it', async () => {
    await assertFails(setDoc(doc(as('bob'), 'users', 'bob'), { householdId: HID }));
  });

  test('no names or unknown fields', async () => {
    await assertFails(setDoc(doc(as('bob'), 'users', 'bob'), { displayName: 'Bob' }));
    await assertFails(setDoc(doc(as('bob'), 'users', 'bob'), { admin: true }));
  });
});

describe('stores and items', () => {
  const store = (db, id, data) => setDoc(doc(db, 'households', HID, 'stores', id), data);
  const item = (db, id) => doc(db, 'households', HID, 'items', id);
  const milk = {
    name: sealedText(6),
    storeRules: [{ storeId: 'sup' }],
    need: { qty: 2, addedBy: 'alice', addedAt: 1 },
    purchaseCount: 0,
    createdAt: 1,
  };

  test('members add stores and categories with valid names', async () => {
    const db = as('alice');
    const shop = sealedText(4);
    await assertSucceeds(store(db, 'sup', { name: sealedText(16), kind: 'CATEGORY', includes: [], sortOrder: 0, archived: false, starter: 'supermarket' }));
    await assertSucceeds(store(db, 'shu', { name: sealedText(120), kind: 'STORE', includes: ['sup'], sortOrder: 1 }));
    await assertFails(store(db, 'x', { name: 'Shufersal', kind: 'CATEGORY' }));
    await assertFails(store(db, 'x', { name: sealedText(130), kind: 'CATEGORY' }));
    await assertFails(store(db, 'x', { name: shop, kind: 'SHOP' }));
    await assertFails(store(db, 'x', { name: shop, kind: 'STORE', owner: 'alice' }));
    await assertFails(store(as('mallory'), 'x', { name: shop, kind: 'STORE' }));
  });

  test('members add items with bounded text and known fields only', async () => {
    const db = as('alice');
    await assertSucceeds(setDoc(item(db, 'milk'), milk));
    await assertSucceeds(setDoc(item(db, 'long'), { ...milk, name: sealedText(240), note: sealedText(600), unit: sealedText(60) }));
    await assertFails(setDoc(item(db, 'x'), { ...milk, name: 'חלב' }));
    await assertFails(setDoc(item(db, 'x'), { ...milk, note: '3%' }));
    await assertFails(setDoc(item(db, 'x'), { ...milk, name: sealedText(250) }));
    await assertFails(setDoc(item(db, 'x'), { ...milk, note: sealedText(610) }));
    await assertFails(setDoc(item(db, 'x'), { ...milk, nameKey: 'חלב' }));
    await assertFails(setDoc(item(db, 'x'), { ...milk, price: 3 }));
    await assertFails(setDoc(item(db, 'x'), { ...milk, need: 'yes' }));
    await assertFails(setDoc(item(db, 'x'), { ...milk, purchaseCount: 50 }));
    await assertFails(setDoc(item(as('mallory'), 'x'), milk));
  });

  test('checking off counts one purchase, and undo takes it back', async () => {
    const db = as('alice');
    await assertSucceeds(setDoc(item(db, 'milk'), milk));
    const bought = { need: deleteField(), purchaseCount: increment(1), lastBoughtAt: 5, lastBoughtStore: 'sup' };
    await assertSucceeds(updateDoc(item(db, 'milk'), bought));
    await assertSucceeds(updateDoc(item(db, 'milk'), { need: milk.need, purchaseCount: increment(-1), lastBoughtAt: deleteField(), lastBoughtStore: deleteField() }));
    await assertFails(updateDoc(item(db, 'milk'), { purchaseCount: increment(5) }));
    await assertFails(updateDoc(item(db, 'milk'), { purchaseCount: 40 }));
  });

  test('members edit and delete; others cannot touch them', async () => {
    const db = as('alice');
    await assertSucceeds(setDoc(item(db, 'milk'), milk));
    await assertSucceeds(updateDoc(item(db, 'milk'), { name: sealedText(4, 2), unit: sealedText(1, 3), storeRules: [] }));
    await assertFails(updateDoc(item(db, 'milk'), { name: 'Milk' }));
    await assertFails(updateDoc(item(as('mallory'), 'milk'), { name: sealedText(4, 4) }));
    await assertFails(getDoc(item(as('mallory'), 'milk')));
    await assertSucceeds(deleteDoc(item(db, 'milk')));
  });
});

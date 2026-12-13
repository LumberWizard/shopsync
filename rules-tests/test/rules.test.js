import { after, before, beforeEach, describe, test } from 'node:test';
import { readFileSync } from 'node:fs';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  Timestamp,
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
const RECOVERY = 'AAAABBBBCCCCDDDD';
const INVITE = '7KQ2M9XD4T1B';
const OTHER_INVITE = 'ZZZZYYYYXXXX';
const HOUR = 60 * 60 * 1000;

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
      name: 'Home',
      memberIds: ['alice'],
      members: { alice: 'Alice' },
      createdBy: 'alice',
      recoveryCode: RECOVERY,
    });
    await setDoc(doc(db, 'users', 'alice'), { displayName: 'Alice', householdId: HID });
    await setDoc(doc(db, 'invites', RECOVERY), { householdId: HID, createdBy: 'alice', expiresAt: null });
    await setDoc(doc(db, 'invites', INVITE), {
      householdId: HID,
      createdBy: 'alice',
      expiresAt: Timestamp.fromMillis(Date.now() + HOUR),
    });
    await setDoc(doc(db, 'households', OTHER_HID), {
      name: 'Elsewhere',
      memberIds: ['carol'],
      members: { carol: 'Carol' },
      createdBy: 'carol',
      recoveryCode: 'QQQQRRRRSSSSTTTT',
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

function join(db, uid, code, { hid = HID, name = 'Bob', extra = {} } = {}) {
  const batch = writeBatch(db);
  batch.set(doc(db, 'users', uid), { displayName: name, householdId: hid, joinedWith: code });
  batch.update(doc(db, 'households', hid), { memberIds: arrayUnion(uid), [`members.${uid}`]: name, ...extra });
  return batch.commit();
}

describe('creating a household', () => {
  function create(
    db,
    uid,
    { memberIds = [uid], recovery = 'MMMMNNNNPPPPQQQQ', withInvite = true, name = 'New home', memberName } = {},
  ) {
    const batch = writeBatch(db);
    batch.set(doc(db, 'households', 'new'), {
      name,
      memberIds,
      members: Object.fromEntries(memberIds.map((id) => [id, memberName ?? id])),
      createdBy: uid,
      createdAt: serverTimestamp(),
      recoveryCode: recovery,
    });
    if (withInvite) {
      batch.set(doc(db, 'invites', recovery), {
        householdId: 'new',
        createdBy: uid,
        createdAt: serverTimestamp(),
        expiresAt: null,
      });
    }
    batch.set(doc(db, 'users', uid), { displayName: 'Bob', householdId: 'new' });
    return batch.commit();
  }

  test('with yourself as the only member and a recovery invite', async () => {
    await assertSucceeds(create(as('bob'), 'bob'));
  });

  test('with Hebrew names', async () => {
    await assertSucceeds(create(as('bob'), 'bob', { name: 'בית משפחת כהן', memberName: 'דנה' }));
  });

  test('not with someone else added', async () => {
    await assertFails(create(as('bob'), 'bob', { memberIds: ['bob', 'mallory'] }));
  });

  test('not without the recovery invite', async () => {
    await assertFails(create(as('bob'), 'bob', { withInvite: false }));
  });

  test('not signed out', async () => {
    await assertFails(create(anonymous(), 'bob'));
  });
});

describe('reading', () => {
  test('members read their household and its contents', async () => {
    await assertSucceeds(getDoc(doc(as('alice'), 'households', HID)));
    await assertSucceeds(setDoc(doc(as('alice'), 'households', HID, 'items', 'milk'), { name: 'Milk' }));
    await assertSucceeds(getDocs(collection(as('alice'), 'households', HID, 'items')));
    await assertSucceeds(setDoc(doc(as('alice'), 'households', HID, 'trips', 't1'), { storeId: 's' }));
  });

  test('others read nothing of it', async () => {
    await assertFails(getDoc(doc(as('mallory'), 'households', HID)));
    await assertFails(getDoc(doc(anonymous(), 'households', HID)));
    await assertFails(setDoc(doc(as('mallory'), 'households', HID, 'items', 'x'), { name: 'x' }));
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
    await assertFails(join(as('bob'), 'bob', 'GGGGHHHHJJJJ'));
  });

  test('not without recording the code', async () => {
    const db = as('bob');
    await assertFails(updateDoc(doc(db, 'households', HID), { memberIds: arrayUnion('bob'), 'members.bob': 'Bob' }));
  });

  test('not adding anyone else or changing anything else', async () => {
    await assertFails(join(as('bob'), 'bob', INVITE, { extra: { memberIds: arrayUnion('bob', 'mallory') } }));
    await assertFails(join(as('bob'), 'bob', INVITE, { extra: { name: 'Taken over' } }));
    await assertFails(join(as('bob'), 'bob', INVITE, { extra: { 'members.alice': 'Renamed' } }));
  });
});

describe('invites', () => {
  test('anyone signed in can fetch one by code, nobody can list them', async () => {
    await assertSucceeds(getDoc(doc(as('bob'), 'invites', INVITE)));
    await assertFails(getDoc(doc(anonymous(), 'invites', INVITE)));
    await assertFails(getDocs(collection(as('alice'), 'invites')));
  });

  const invite = (uid, expiresAt, hid = HID) => ({ householdId: hid, createdBy: uid, createdAt: serverTimestamp(), expiresAt });

  test('members create one valid for up to a day', async () => {
    const in24h = Timestamp.fromMillis(Date.now() + 24 * HOUR);
    await assertSucceeds(setDoc(doc(as('alice'), 'invites', 'NEWC0DE12345'), invite('alice', in24h)));
  });

  test('not longer, not without expiry, not by non-members, not malformed', async () => {
    const in48h = Timestamp.fromMillis(Date.now() + 48 * HOUR);
    const in1h = Timestamp.fromMillis(Date.now() + HOUR);
    await assertFails(setDoc(doc(as('alice'), 'invites', 'NEWC0DE12345'), invite('alice', in48h)));
    await assertFails(setDoc(doc(as('alice'), 'invites', 'NEWC0DE12345'), invite('alice', null)));
    await assertFails(setDoc(doc(as('mallory'), 'invites', 'NEWC0DE12345'), invite('mallory', in1h)));
    await assertFails(setDoc(doc(as('alice'), 'invites', 'lowercase123'), invite('alice', in1h)));
    await assertFails(updateDoc(doc(as('alice'), 'invites', INVITE), { expiresAt: in48h }));
  });

  test('members rotate the recovery code in one batch', async () => {
    const db = as('alice');
    const batch = writeBatch(db);
    batch.delete(doc(db, 'invites', RECOVERY));
    batch.set(doc(db, 'invites', 'MMMMNNNNPPPPQQQQ'), invite('alice', null));
    batch.update(doc(db, 'households', HID), { recoveryCode: 'MMMMNNNNPPPPQQQQ' });
    await assertSucceeds(batch.commit());
  });
});

describe('membership changes', () => {
  beforeEach(async () => {
    await join(as('bob'), 'bob', INVITE);
  });

  test('a member removes another, or leaves', async () => {
    await assertSucceeds(
      updateDoc(doc(as('alice'), 'households', HID), { memberIds: ['alice'], 'members.bob': deleteField() }),
    );
  });

  test('leaving clears your own household link', async () => {
    const db = as('bob');
    const batch = writeBatch(db);
    batch.update(doc(db, 'households', HID), { memberIds: ['alice'], 'members.bob': deleteField() });
    batch.update(doc(db, 'users', 'bob'), { householdId: deleteField(), joinedWith: deleteField() });
    await assertSucceeds(batch.commit());
  });

  test('removing someone replaces the recovery code they saw, so it no longer lets them back', async () => {
    const db = as('alice');
    const fresh = 'RRRRSSSSTTTTVVVV';
    const batch = writeBatch(db);
    batch.update(doc(db, 'households', HID), {
      memberIds: ['alice'],
      'members.bob': deleteField(),
      recoveryCode: fresh,
    });
    batch.delete(doc(db, 'invites', RECOVERY));
    batch.set(doc(db, 'invites', fresh), {
      householdId: HID,
      createdBy: 'alice',
      createdAt: serverTimestamp(),
      expiresAt: null,
    });
    await assertSucceeds(batch.commit());
    await assertFails(join(as('bob'), 'bob', RECOVERY));
  });

  test('members never add anyone, and ids and names stay in step', async () => {
    const db = as('alice');
    await assertFails(updateDoc(doc(db, 'households', HID), { memberIds: arrayUnion('mallory'), 'members.mallory': 'M' }));
    await assertFails(updateDoc(doc(db, 'households', HID), { memberIds: ['alice'] }));
    await assertFails(updateDoc(doc(db, 'households', HID), { createdBy: 'bob' }));
  });
});

describe('users', () => {
  test('only your own doc', async () => {
    await assertSucceeds(setDoc(doc(as('bob'), 'users', 'bob'), { displayName: 'Bob' }));
    await assertFails(setDoc(doc(as('bob'), 'users', 'alice'), { displayName: 'Bob' }));
    await assertFails(getDoc(doc(as('bob'), 'users', 'alice')));
  });

  test('pointing at a household requires being in it', async () => {
    await assertFails(setDoc(doc(as('bob'), 'users', 'bob'), { displayName: 'Bob', householdId: HID }));
  });

  test('names are required and bounded, unknown fields refused', async () => {
    await assertFails(setDoc(doc(as('bob'), 'users', 'bob'), { displayName: '' }));
    await assertFails(setDoc(doc(as('bob'), 'users', 'bob'), { displayName: 'x'.repeat(41) }));
    await assertFails(setDoc(doc(as('bob'), 'users', 'bob'), { displayName: 'Bob', admin: true }));
  });
});

describe('stores and items', () => {
  const store = (db, id, data) => setDoc(doc(db, 'households', HID, 'stores', id), data);
  const item = (db, id) => doc(db, 'households', HID, 'items', id);
  const milk = {
    name: 'חלב',
    nameKey: 'חלב',
    storeRules: [{ storeId: 'sup' }],
    need: { qty: 2, addedBy: 'alice', addedAt: 1 },
    purchaseCount: 0,
    createdAt: 1,
  };

  test('members add stores and categories with valid names', async () => {
    const db = as('alice');
    await assertSucceeds(store(db, 'sup', { name: 'סופרמרקט', kind: 'CATEGORY', includes: [], sortOrder: 0, archived: false, starter: 'supermarket' }));
    await assertSucceeds(store(db, 'shu', { name: 'Shufersal', kind: 'STORE', includes: ['sup'], sortOrder: 1 }));
    await assertFails(store(db, 'x', { name: '', kind: 'CATEGORY' }));
    await assertFails(store(db, 'x', { name: 'a'.repeat(41), kind: 'CATEGORY' }));
    await assertFails(store(db, 'x', { name: 'Shop', kind: 'SHOP' }));
    await assertFails(store(db, 'x', { name: 'Shop', kind: 'STORE', owner: 'alice' }));
    await assertFails(store(as('mallory'), 'x', { name: 'Shop', kind: 'STORE' }));
  });

  test('members add items with bounded text and known fields only', async () => {
    const db = as('alice');
    await assertSucceeds(setDoc(item(db, 'milk'), milk));
    await assertSucceeds(setDoc(item(db, 'long'), { ...milk, name: 'א'.repeat(80), note: 'ב'.repeat(200) }));
    await assertFails(setDoc(item(db, 'x'), { ...milk, name: 'א'.repeat(81) }));
    await assertFails(setDoc(item(db, 'x'), { ...milk, note: 'x'.repeat(201) }));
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
    await assertSucceeds(updateDoc(item(db, 'milk'), { name: 'Milk', unit: 'l', storeRules: [] }));
    await assertFails(updateDoc(item(as('mallory'), 'milk'), { name: 'Mine' }));
    await assertFails(getDoc(item(as('mallory'), 'milk')));
    await assertSucceeds(deleteDoc(item(db, 'milk')));
  });
});

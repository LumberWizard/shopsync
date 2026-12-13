import { signInAnonymously } from 'firebase/auth';
import {
  arrayRemove,
  arrayUnion,
  collection,
  deleteField,
  doc,
  getDocFromServer,
  serverTimestamp,
  Timestamp,
  writeBatch,
  type DocumentReference,
  type Firestore,
  type WriteBatch,
} from 'firebase/firestore';
import {
  Collections,
  HouseholdFields,
  InviteFields,
  Invites,
  Limits,
  parseInvite,
  UserFields,
} from './domain';
import { isPermissionDenied, withServer } from './errors';
import { firebase } from './firebase';

// Household data in Firestore, written exactly as the Android app writes it (app/.../FirestoreHouseholdRepository.kt):
// the security rules check batch shapes, e.g. that a join records the invite code in the user's document.

export const userDoc = (db: Firestore, uid: string): DocumentReference => doc(db, Collections.USERS, uid);
export const householdDoc = (db: Firestore, id: string): DocumentReference =>
  doc(db, Collections.HOUSEHOLDS, id);
const inviteDoc = (db: Firestore, code: string): DocumentReference => doc(db, Collections.INVITES, code);

export async function ensureSignedIn(): Promise<string> {
  const { auth } = await firebase();
  await auth.authStateReady();
  if (auth.currentUser) return auth.currentUser.uid;
  const credential = await withServer(() => signInAnonymously(auth));
  return credential.user.uid;
}

function inviteFields(
  householdId: string,
  uid: string,
  expiresAt: Timestamp | null,
): Record<string, unknown> {
  return {
    [InviteFields.HOUSEHOLD_ID]: householdId,
    [InviteFields.CREATED_BY]: uid,
    [InviteFields.CREATED_AT]: serverTimestamp(),
    [InviteFields.EXPIRES_AT]: expiresAt,
  };
}

function removalFields(uid: string): Record<string, unknown> {
  return {
    [HouseholdFields.MEMBER_IDS]: arrayRemove(uid),
    [`${HouseholdFields.MEMBERS}.${uid}`]: deleteField(),
  };
}

/** Adds the recovery-invite swap to [batch]; returns the household field update that goes with it. */
function replaceRecoveryCode(
  db: Firestore,
  batch: WriteBatch,
  householdId: string,
  uid: string,
  oldCode: string,
): Record<string, unknown> {
  const newCode = Invites.newRecovery();
  if (oldCode !== '') batch.delete(inviteDoc(db, oldCode));
  batch.set(inviteDoc(db, newCode), inviteFields(householdId, uid, null));
  return { [HouseholdFields.RECOVERY_CODE]: newCode };
}

let wasRemoved = false;

/** Whether another member removed this user; kept until they create or join, so the notice stays up. */
export const removedFlag = {
  get: (): boolean => wasRemoved,
  set: (): void => {
    wasRemoved = true;
  },
};

export async function createHousehold(displayName: string, householdName: string): Promise<void> {
  const uid = await ensureSignedIn();
  const { db } = await firebase();
  const householdId = doc(collection(db, Collections.HOUSEHOLDS)).id;
  const recovery = Invites.newRecovery();
  const batch = writeBatch(db);
  batch.set(householdDoc(db, householdId), {
    [HouseholdFields.NAME]: householdName,
    [HouseholdFields.MEMBER_IDS]: [uid],
    [HouseholdFields.MEMBERS]: { [uid]: displayName },
    [HouseholdFields.CREATED_BY]: uid,
    [HouseholdFields.CREATED_AT]: serverTimestamp(),
    [HouseholdFields.RECOVERY_CODE]: recovery,
  });
  batch.set(inviteDoc(db, recovery), inviteFields(householdId, uid, null));
  batch.set(
    userDoc(db, uid),
    { [UserFields.DISPLAY_NAME]: displayName, [UserFields.HOUSEHOLD_ID]: householdId },
    { merge: true },
  );
  await withServer(() => batch.commit());
  wasRemoved = false;
}

export type JoinResult = 'joined' | 'invalidCode' | 'notFound' | 'expired' | 'refused';

export async function joinHousehold(displayName: string, code: string): Promise<JoinResult> {
  const normalized = Invites.normalize(code);
  if (normalized == null) return 'invalidCode';
  const uid = await ensureSignedIn();
  const { db } = await firebase();
  const snapshot = await withServer(() => getDocFromServer(inviteDoc(db, normalized)));
  const invite = parseInvite(snapshot.data(), Date.now());
  if (invite == null) return 'notFound';
  if (invite.expired) return 'expired';

  const batch = writeBatch(db);
  batch.set(
    userDoc(db, uid),
    {
      [UserFields.DISPLAY_NAME]: displayName,
      [UserFields.HOUSEHOLD_ID]: invite.householdId,
      [UserFields.JOINED_WITH]: normalized,
    },
    { merge: true },
  );
  batch.update(householdDoc(db, invite.householdId), {
    [HouseholdFields.MEMBER_IDS]: arrayUnion(uid),
    [`${HouseholdFields.MEMBERS}.${uid}`]: displayName,
  });
  try {
    await withServer(() => batch.commit());
  } catch (error) {
    // The server's clock disagreed about expiry, or the invite was revoked meanwhile.
    if (isPermissionDenied(error)) return 'refused';
    throw error;
  }
  wasRemoved = false;
  return 'joined';
}

export interface Invite {
  code: string;
  expiresAtMillis: number;
}

export async function createInvite(householdId: string): Promise<Invite> {
  const uid = await ensureSignedIn();
  const { db } = await firebase();
  const code = Invites.newInvite();
  const expiresAtMillis = Date.now() + Limits.INVITE_LIFETIME_MILLIS;
  const write = writeBatch(db);
  write.set(inviteDoc(db, code), inviteFields(householdId, uid, Timestamp.fromMillis(expiresAtMillis)));
  await withServer(() => write.commit());
  return { code, expiresAtMillis };
}

export async function regenerateRecoveryCode(householdId: string, oldCode: string): Promise<void> {
  const uid = await ensureSignedIn();
  const { db } = await firebase();
  const batch = writeBatch(db);
  batch.update(householdDoc(db, householdId), replaceRecoveryCode(db, batch, householdId, uid, oldCode));
  await withServer(() => batch.commit());
}

// Every member sees the recovery code, so removing someone without replacing it would let them rejoin.
export async function removeMember(householdId: string, uid: string, recoveryCode: string): Promise<void> {
  const myUid = await ensureSignedIn();
  const { db } = await firebase();
  const batch = writeBatch(db);
  batch.update(householdDoc(db, householdId), {
    ...removalFields(uid),
    ...replaceRecoveryCode(db, batch, householdId, myUid, recoveryCode),
  });
  await withServer(() => batch.commit());
}

export async function leaveHousehold(householdId: string): Promise<void> {
  const uid = await ensureSignedIn();
  const { db } = await firebase();
  const batch = writeBatch(db);
  batch.update(householdDoc(db, householdId), removalFields(uid));
  batch.update(userDoc(db, uid), { [UserFields.HOUSEHOLD_ID]: null });
  await withServer(() => batch.commit());
}

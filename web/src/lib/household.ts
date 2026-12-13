import { signInAnonymously } from 'firebase/auth';
import {
  arrayRemove,
  arrayUnion,
  collection,
  deleteField,
  doc,
  getDocFromServer,
  runTransaction,
  serverTimestamp,
  Timestamp,
  updateDoc,
  writeBatch,
  type DocumentReference,
  type Firestore,
} from 'firebase/firestore';
import {
  chainEntry,
  deriveInvite,
  linkKey,
  linkKeyText,
  newHouseholdKey,
  unwrapInvite,
  wrapForMember,
  wrapInvite,
  type InviteSecret,
  type VersionedKey,
} from './crypto';
import {
  Collections,
  HouseholdCollections,
  HouseholdFields,
  InviteFields,
  Invites,
  Limits,
  parseHousehold,
  parseInvite,
  UserFields,
  type WebHousehold,
  type WebLinkKey,
} from './domain';
import { isPermissionDenied, withServer } from './errors';
import { firebase } from './firebase';
import { keyring, localName } from './keyring';
import { DocCipher } from './sealing';

// Household data in Firestore, written exactly as the Android app writes it (app/.../FirestoreHouseholdRepository.kt):
// the security rules check batch shapes, e.g. that a join records the invite in the user's document. Names and the
// recovery code are sealed with the household key (lib/crypto.ts); see docs/PLAN.md → "Privacy and encryption".

export const userDoc = (db: Firestore, uid: string): DocumentReference => doc(db, Collections.USERS, uid);
export const householdDoc = (db: Firestore, id: string): DocumentReference =>
  doc(db, Collections.HOUSEHOLDS, id);
const inviteDoc = (db: Firestore, id: string): DocumentReference => doc(db, Collections.INVITES, id);
export const memberKeyDoc = (db: Firestore, householdId: string, uid: string): DocumentReference =>
  doc(db, Collections.HOUSEHOLDS, householdId, HouseholdCollections.KEYS, uid);

/** Users' documents from before encryption held their name; it goes whenever the document is written. */
const LEGACY_DISPLAY_NAME = 'displayName';

/** The user doc update for no longer being in a household. */
export const leftHousehold = (): Record<string, unknown> => ({
  [UserFields.HOUSEHOLD_ID]: null,
  [LEGACY_DISPLAY_NAME]: deleteField(),
});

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
  wrappedKey?: string,
): Record<string, unknown> {
  return {
    [InviteFields.HOUSEHOLD_ID]: householdId,
    [InviteFields.CREATED_BY]: uid,
    [InviteFields.CREATED_AT]: serverTimestamp(),
    [InviteFields.EXPIRES_AT]: expiresAt,
    ...(wrappedKey == null ? {} : { [InviteFields.WRAPPED_KEY]: wrappedKey }),
  };
}

function removalFields(uid: string): Record<string, unknown> {
  return {
    [HouseholdFields.MEMBER_IDS]: arrayRemove(uid),
    [`${HouseholdFields.MEMBERS}.${uid}`]: deleteField(),
    [`${HouseholdFields.MEMBER_KEYS}.${uid}`]: deleteField(),
  };
}

/** A new recovery code: its invite (holding [key]) and the household fields that point at it. */
async function newRecovery(
  householdId: string,
  uid: string,
  key: VersionedKey,
): Promise<{ id: string; invite: Record<string, unknown>; fields: Record<string, unknown> }> {
  const code = Invites.newRecovery();
  const secret = await deriveInvite(code);
  const cipher = new DocCipher(householdId, new Map([[key.version, key.key]]));
  return {
    id: secret.id,
    invite: inviteFields(householdId, uid, null, await wrapInvite(secret, key)),
    fields: {
      [HouseholdFields.RECOVERY_ID]: secret.id,
      ...(await cipher.sealHousehold({ [HouseholdFields.RECOVERY_CODE]: code })),
    },
  };
}

/** The newest household key this browser holds, or an error: it can't write for the household without one. */
async function currentKey(householdId: string): Promise<VersionedKey> {
  const current = new DocCipher(householdId, await keyring.householdKeys(householdId)).current;
  if (current == null) throw new Error('No household key in this browser yet');
  return current;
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
  const device = await keyring.device(uid);
  const key: VersionedKey = { version: 1, key: await newHouseholdKey() };
  const cipher = new DocCipher(householdId, new Map([[1, key.key]]));
  const recovery = await newRecovery(householdId, uid, key);
  const batch = writeBatch(db);
  batch.set(householdDoc(db, householdId), {
    ...(await cipher.sealHousehold({
      [HouseholdFields.NAME]: householdName,
      [HouseholdFields.MEMBERS]: { [uid]: displayName },
    })),
    ...recovery.fields,
    [HouseholdFields.MEMBER_IDS]: [uid],
    [HouseholdFields.CREATED_BY]: uid,
    [HouseholdFields.CREATED_AT]: serverTimestamp(),
    [HouseholdFields.KEY_VERSION]: 1,
    [HouseholdFields.MEMBER_KEYS]: { [uid]: device.publicKey },
  });
  batch.set(inviteDoc(db, recovery.id), recovery.invite);
  batch.set(
    userDoc(db, uid),
    { [UserFields.HOUSEHOLD_ID]: householdId, [LEGACY_DISPLAY_NAME]: deleteField() },
    { merge: true },
  );
  // The key goes in first, so the household opens as soon as the listener sees it.
  await keyring.add(householdId, [key]);
  localName.set(displayName);
  await withServer(() => batch.commit());
  wasRemoved = false;
}

export type JoinResult = 'joined' | 'invalidCode' | 'notFound' | 'expired' | 'refused' | 'needsLink';

/**
 * Joins with a code, typed or from a link. A link carries the household key ([fromLink], for the code it came with);
 * a typed code unlocks the key its invite holds, if it was shown to be typed.
 */
export async function joinHousehold(
  displayName: string,
  code: string,
  fromLink: { code: string; key: WebLinkKey } | null = null,
): Promise<JoinResult> {
  const normalized = Invites.normalize(code);
  if (normalized == null) return 'invalidCode';
  const uid = await ensureSignedIn();
  const { db } = await firebase();
  const secret = await deriveInvite(normalized);
  const snapshot = await withServer(() => getDocFromServer(inviteDoc(db, secret.id)));
  const invite = parseInvite(snapshot.data(), Date.now());
  if (invite == null) return 'notFound';
  if (invite.expired) return 'expired';
  const key =
    fromLink != null && Invites.normalize(fromLink.code) === normalized
      ? await linkKey(fromLink.key.version, fromLink.key.key)
      : invite.wrappedKey == null
        ? null
        : await unwrapInvite(secret, invite.wrappedKey);
  if (key == null) return 'needsLink';

  const device = await keyring.device(uid);
  const cipher = new DocCipher(invite.householdId, new Map([[key.version, key.key]]));
  const batch = writeBatch(db);
  batch.set(
    userDoc(db, uid),
    {
      [UserFields.HOUSEHOLD_ID]: invite.householdId,
      [UserFields.JOINED_WITH]: secret.id,
      [LEGACY_DISPLAY_NAME]: deleteField(),
    },
    { merge: true },
  );
  batch.update(householdDoc(db, invite.householdId), {
    [HouseholdFields.MEMBER_IDS]: arrayUnion(uid),
    ...(await cipher.sealHousehold({ [`${HouseholdFields.MEMBERS}.${uid}`]: displayName })),
    [`${HouseholdFields.MEMBER_KEYS}.${uid}`]: device.publicKey,
  });
  await keyring.add(invite.householdId, [key]);
  localName.set(displayName);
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
  /** The key the link carries, `version.base64url`, for Invites.buildLink. */
  linkVersion: number;
  linkKey: string;
  secret: InviteSecret;
  householdId: string;
  /** Whether the code can be typed: its invite holds the wrapped key. */
  typable: boolean;
}

/** A 24-hour invite, shared as a link or QR code carrying the key; nothing on the server can unlock the key. */
export async function createInvite(householdId: string): Promise<Invite> {
  const uid = await ensureSignedIn();
  const { db } = await firebase();
  const key = await currentKey(householdId);
  const code = Invites.newInvite();
  const secret = await deriveInvite(code);
  const expiresAtMillis = Date.now() + Limits.INVITE_LIFETIME_MILLIS;
  const write = writeBatch(db);
  write.set(inviteDoc(db, secret.id), inviteFields(householdId, uid, Timestamp.fromMillis(expiresAtMillis)));
  await withServer(() => write.commit());
  return {
    code,
    expiresAtMillis,
    linkVersion: key.version,
    linkKey: await linkKeyText(key),
    secret,
    householdId,
    typable: false,
  };
}

/** "Show a code to type instead": the invite gets the household key, wrapped by its code, until it expires. */
export async function makeTypable(invite: Invite): Promise<Invite> {
  const { db } = await firebase();
  const key = await currentKey(invite.householdId);
  const wrapped = await wrapInvite(invite.secret, key);
  await withServer(() => updateDoc(inviteDoc(db, invite.secret.id), { [InviteFields.WRAPPED_KEY]: wrapped }));
  return { ...invite, typable: true };
}

export async function regenerateRecoveryCode(household: WebHousehold): Promise<void> {
  const uid = await ensureSignedIn();
  const { db } = await firebase();
  const recovery = await newRecovery(household.id, uid, await currentKey(household.id));
  const batch = writeBatch(db);
  replaceRecoveryInvite(db, batch, household.recoveryId, recovery);
  batch.update(householdDoc(db, household.id), recovery.fields);
  await withServer(() => batch.commit());
}

/** What a batch and a transaction have in common. */
interface Writer {
  delete(ref: DocumentReference): unknown;
  set(ref: DocumentReference, data: Record<string, unknown>): unknown;
}

function replaceRecoveryInvite(
  db: Firestore,
  writer: Writer,
  oldId: string,
  recovery: { id: string; invite: Record<string, unknown> },
): void {
  if (oldId !== '') writer.delete(inviteDoc(db, oldId));
  writer.set(inviteDoc(db, recovery.id), recovery.invite);
}

/**
 * Rotates the household key: the next version, the old key chained to it, a new recovery code (the old one unlocks
 * the old key) and the new key delivered to each remaining member's device. One transaction on the household, so
 * only one device rotates for a given version. [removing] is a member to remove in the same write.
 */
export async function rotate(householdId: string, removing: string | null = null): Promise<void> {
  const uid = await ensureSignedIn();
  const { db } = await firebase();
  const held = await keyring.householdKeys(householdId);
  // The transaction may run more than once; the key of the attempt that committed is kept.
  const result: { rotated: VersionedKey | null } = { rotated: null };
  await withServer(() =>
    runTransaction(db, async (tx) => {
      result.rotated = null;
      const snapshot = await tx.get(householdDoc(db, householdId));
      const household = parseHousehold(snapshot.id, snapshot.data());
      if (household == null) return;
      if (removing == null && !household.rotationNeeded) return; // another device got there first
      const version = household.keyVersion;
      const current = held.get(version);
      if (current == null) throw new Error('This browser lacks the current household key');
      const next: VersionedKey = { version: version + 1, key: await newHouseholdKey() };
      const recovery = await newRecovery(householdId, uid, next);
      replaceRecoveryInvite(db, tx, household.recoveryId, recovery);
      for (const member of household.memberKeys) {
        if (member.uid === removing) continue;
        const wrap = await wrapForMember(householdId, member.uid, member.publicKey, next);
        if (wrap != null) tx.set(memberKeyDoc(db, householdId, member.uid), { ...wrap });
      }
      tx.update(householdDoc(db, householdId), {
        [HouseholdFields.KEY_VERSION]: next.version,
        [`${HouseholdFields.KEY_CHAIN}.${String(version)}`]: await chainEntry(
          householdId,
          { version, key: current },
          next.key,
        ),
        ...recovery.fields,
        [HouseholdFields.ROTATION_NEEDED]: false,
        ...(removing == null ? {} : removalFields(removing)),
      });
      result.rotated = next;
    }),
  );
  if (result.rotated != null) await keyring.add(householdId, [result.rotated]);
}

// Removing someone rotates the key, which also replaces the recovery code they saw.
export async function removeMember(householdId: string, uid: string): Promise<void> {
  await rotate(householdId, uid);
}

/** Leaving asks the remaining members' devices to rotate the key: this browser has it and shouldn't make the next. */
export async function leaveHousehold(householdId: string): Promise<void> {
  const uid = await ensureSignedIn();
  const { db } = await firebase();
  const batch = writeBatch(db);
  batch.update(householdDoc(db, householdId), {
    ...removalFields(uid),
    [HouseholdFields.ROTATION_NEEDED]: true,
  });
  batch.update(userDoc(db, uid), leftHousehold());
  await withServer(() => batch.commit());
}

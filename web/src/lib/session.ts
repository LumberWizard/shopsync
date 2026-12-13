import {
  getDocFromServer,
  onSnapshot,
  updateDoc,
  waitForPendingWrites,
  type Firestore,
  type Unsubscribe,
} from 'firebase/firestore';
import { parseHousehold, parseUser, UserFields, type WebHousehold } from './domain';
import { isPermissionDenied, withServer } from './errors';
import { firebase } from './firebase';
import { ensureSignedIn, householdDoc, removedFlag, userDoc } from './household';
import { keyring, localName } from './keyring';
import { watchKeys } from './keySync';
import { DocCipher } from './sealing';

export type Session =
  | { kind: 'loading' }
  | { kind: 'unavailable' }
  | { kind: 'noHousehold'; uid: string; displayName: string | null; removed: boolean }
  | {
      kind: 'inHousehold';
      uid: string;
      displayName: string;
      household: WebHousehold;
      /** This browser doesn't have the household's current key yet, so its text can't be shown. */
      locked: boolean;
    };

const MAX_LISTEN_RETRIES = 3;

/**
 * A refused listener doesn't always mean removal: the listener starts as soon as this browser's own create or join
 * is written locally, and can reach the server before that write does. So let pending writes land, then ask the
 * server directly. Offline counts as still a member; the listener retries.
 */
async function isStillMember(db: Firestore, householdId: string): Promise<boolean> {
  try {
    await withServer(async () => {
      await waitForPendingWrites(db);
      await getDocFromServer(householdDoc(db, householdId));
    });
    return true;
  } catch (error) {
    return !isPermissionDenied(error);
  }
}

/**
 * Follows this browser's user document and, through it, its household. Calls [onChange] with every new state until
 * the returned function is called. Mirrors the Android app's FirestoreHouseholdRepository.session().
 */
export function watchSession(onChange: (session: Session) => void): () => void {
  let stopped = false;
  let stopUser: Unsubscribe | undefined;
  let stopHousehold: Unsubscribe | undefined;
  let stopKeys: (() => void) | undefined;
  let stopKeyChanges: (() => void) | undefined;
  let following: string | undefined; // the household the listeners were started for

  const stopFollowing = (): void => {
    stopHousehold?.();
    stopKeys?.();
    stopKeyChanges?.();
    stopHousehold = undefined;
    stopKeys = undefined;
    stopKeyChanges = undefined;
    following = undefined;
  };

  const emit = (session: Session): void => {
    if (!stopped) onChange(session);
  };

  // Opens the household's sealed text with the keys this browser holds; again whenever it gains one.
  let latest: { id: string; data: Record<string, unknown> } | null = null;
  let opening = 0;
  const show = async (uid: string): Promise<void> => {
    const current = latest;
    if (current == null) return;
    const ticket = ++opening;
    const keys = await keyring.householdKeys(current.id);
    const opened = await new DocCipher(current.id, keys).openHousehold(current.data);
    const household = parseHousehold(current.id, opened);
    if (household == null || ticket !== opening) return;
    const me = household.members.find((member) => member.uid === uid)?.name;
    const displayName = me != null && me !== '' ? me : (localName.get() ?? '');
    emit({ kind: 'inHousehold', uid, displayName, household, locked: !keys.has(household.keyVersion) });
  };

  const followHousehold = (db: Firestore, uid: string, householdId: string, attempt = 0): void => {
    stopHousehold?.();
    stopHousehold = onSnapshot(
      householdDoc(db, householdId),
      (snapshot) => {
        const data = snapshot.data();
        if (data != null) {
          latest = { id: snapshot.id, data };
          void show(uid);
        } else if (snapshot.metadata.fromCache) {
          emit({ kind: 'loading' });
        } else {
          emit({ kind: 'noHousehold', uid, displayName: localName.get(), removed: false });
        }
      },
      (error) => {
        void (async () => {
          if (!isPermissionDenied(error)) {
            emit({ kind: 'unavailable' });
            return;
          }
          if (attempt < MAX_LISTEN_RETRIES && (await isStillMember(db, householdId))) {
            if (!stopped && following === householdId) followHousehold(db, uid, householdId, attempt + 1);
            return;
          }
          // Another member removed us: forget the household so the next visit starts at onboarding.
          removedFlag.set();
          stopFollowing();
          emit({ kind: 'noHousehold', uid, displayName: localName.get(), removed: true });
          updateDoc(userDoc(db, uid), { [UserFields.HOUSEHOLD_ID]: null }).catch(() => {
            // Offline: the household listener refuses again next visit and this runs again.
          });
        })();
      },
    );
  };

  const start = async (): Promise<void> => {
    let uid: string;
    let db: Firestore;
    try {
      uid = await ensureSignedIn();
      db = (await firebase()).db;
    } catch {
      emit({ kind: 'unavailable' });
      return;
    }
    if (stopped) return;
    stopUser = onSnapshot(
      userDoc(db, uid),
      (snapshot) => {
        const householdId = parseUser(snapshot.data()).householdId ?? null;
        if (!snapshot.exists() && snapshot.metadata.fromCache) {
          emit({ kind: 'loading' });
        } else if (householdId == null) {
          stopFollowing();
          latest = null;
          emit({ kind: 'noHousehold', uid, displayName: localName.get(), removed: removedFlag.get() });
        } else if (following !== householdId) {
          stopFollowing();
          following = householdId;
          latest = null;
          followHousehold(db, uid, householdId);
          stopKeys = watchKeys(db, uid, householdId);
          stopKeyChanges = keyring.onChange(householdId, () => void show(uid));
        }
      },
      () => {
        emit({ kind: 'unavailable' });
      },
    );
  };

  void start();
  return () => {
    stopped = true;
    stopUser?.();
    stopFollowing();
  };
}

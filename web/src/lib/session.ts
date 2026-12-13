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

export type Session =
  | { kind: 'loading' }
  | { kind: 'unavailable' }
  | { kind: 'noHousehold'; uid: string; displayName: string | null; removed: boolean }
  | { kind: 'inHousehold'; uid: string; displayName: string; household: WebHousehold };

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
  let following: string | undefined; // "householdId/name" the household listener was started for

  const emit = (session: Session): void => {
    if (!stopped) onChange(session);
  };

  const followHousehold = (
    db: Firestore,
    uid: string,
    name: string,
    householdId: string,
    attempt = 0,
  ): void => {
    stopHousehold?.();
    stopHousehold = onSnapshot(
      householdDoc(db, householdId),
      (snapshot) => {
        const household = parseHousehold(snapshot.id, snapshot.data());
        if (household != null) emit({ kind: 'inHousehold', uid, displayName: name, household });
        else if (snapshot.metadata.fromCache) emit({ kind: 'loading' });
        else emit({ kind: 'noHousehold', uid, displayName: name, removed: false });
      },
      (error) => {
        void (async () => {
          if (!isPermissionDenied(error)) {
            emit({ kind: 'unavailable' });
            return;
          }
          if (attempt < MAX_LISTEN_RETRIES && (await isStillMember(db, householdId))) {
            if (!stopped && following?.startsWith(`${householdId}/`)) {
              followHousehold(db, uid, name, householdId, attempt + 1);
            }
            return;
          }
          // Another member removed us: forget the household so the next visit starts at onboarding.
          removedFlag.set();
          following = undefined;
          emit({ kind: 'noHousehold', uid, displayName: name, removed: true });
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
        const user = parseUser(snapshot.data());
        const name = user.displayName ?? null;
        const householdId = user.householdId ?? null;
        if (!snapshot.exists() && snapshot.metadata.fromCache) {
          emit({ kind: 'loading' });
        } else if (householdId == null || name == null) {
          stopHousehold?.();
          stopHousehold = undefined;
          following = undefined;
          emit({ kind: 'noHousehold', uid, displayName: name, removed: removedFlag.get() });
        } else if (following !== `${householdId}/${name}`) {
          following = `${householdId}/${name}`;
          followHousehold(db, uid, name, householdId);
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
    stopHousehold?.();
  };
}

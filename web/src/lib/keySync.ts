import {
  collection,
  onSnapshot,
  setDoc,
  waitForPendingWrites,
  type DocumentData,
  type Firestore,
  type FirestoreError,
} from 'firebase/firestore';
import { extendKeys, unwrapForMember, wrapForMember, type MemberKeyWrap } from './crypto';
import { Collections, HouseholdCollections, KeyFields, parseHousehold, type WebHousehold } from './domain';
import { householdDoc, memberKeyDoc, rotate } from './household';
import { keyring } from './keyring';

const MAX_LISTEN_RETRIES = 3;

/**
 * Keeps this browser's household keys complete while it's in a household, as the Android app's KeySync does:
 * - older versions, opened from the household's key chain;
 * - a newer version delivered to this device (`keys/{me}`) after a rotation;
 * - a rotation, when a member has left and asked for one;
 * - the current key delivered to members whose devices lack it (they joined with a link from before a rotation).
 * Runs until the returned function is called.
 */
export function watchKeys(db: Firestore, uid: string, householdId: string): () => void {
  const state = { stopped: false };
  // A function, so checks after an await read the current value.
  const isStopped = (): boolean => state.stopped;
  let household: WebHousehold | null = null;
  let delivered = new Map<string, MemberKeyWrap>();
  let rotating = false;
  const stops: (() => void)[] = [];

  const reconcile = async (): Promise<void> => {
    const current = household;
    if (state.stopped || current == null) return;
    const chain = new Map(current.keyChain.map((entry) => [entry.version, entry.sealed]));
    const mine = delivered.get(uid);
    if (mine != null) {
      const held = await keyring.householdKeys(householdId);
      if (!held.has(mine.keyVersion)) {
        const key = await unwrapForMember(householdId, uid, await keyring.device(uid), mine);
        if (key != null) await keyring.add(householdId, [key]);
      }
    }
    const held = await keyring.householdKeys(householdId);
    const extended = await extendKeys(householdId, held, chain);
    await keyring.add(
      householdId,
      [...extended].filter(([version]) => !held.has(version)).map(([version, key]) => ({ version, key })),
    );

    const currentKey = held.get(current.keyVersion);
    if (currentKey == null || isStopped()) return;
    if (current.rotationNeeded && !rotating) {
      rotating = true;
      rotate(householdId)
        .catch((error: unknown) => {
          console.warn('Key rotation failed', error);
        })
        .finally(() => {
          rotating = false;
        });
      return;
    }
    for (const member of current.memberKeys) {
      if (member.uid === uid || (delivered.get(member.uid)?.keyVersion ?? 0) >= current.keyVersion) continue;
      const wrap = await wrapForMember(householdId, member.uid, member.publicKey, {
        version: current.keyVersion,
        key: currentKey,
      });
      if (wrap == null || isStopped()) continue;
      setDoc(memberKeyDoc(db, householdId, member.uid), { ...wrap }).catch((error: unknown) => {
        console.warn('Key delivery refused', error);
      });
    }
  };

  const run = (): void => {
    reconcile().catch((error: unknown) => {
      console.warn('Key sync failed', error);
    });
  };

  // Listeners can start before the server has this browser's own create or join: retry after pending writes land.
  const follow = (start: (onError: (error: FirestoreError) => void) => () => void, attempt = 0): void => {
    const stop = start((error) => {
      if (state.stopped || error.code !== 'permission-denied' || attempt >= MAX_LISTEN_RETRIES) return;
      void waitForPendingWrites(db).then(() => {
        if (!state.stopped) follow(start, attempt + 1);
      });
    });
    stops.push(stop);
  };

  follow((onError) =>
    onSnapshot(
      householdDoc(db, householdId),
      (snapshot) => {
        household = parseHousehold(snapshot.id, snapshot.data()) ?? null;
        run();
      },
      onError,
    ),
  );
  follow((onError) =>
    onSnapshot(
      collection(db, Collections.HOUSEHOLDS, householdId, HouseholdCollections.KEYS),
      (snapshot) => {
        delivered = new Map(snapshot.docs.map((document) => [document.id, toWrap(document.data())]));
        run();
      },
      onError,
    ),
  );
  stops.push(keyring.onChange(householdId, run));

  return () => {
    state.stopped = true;
    for (const stop of stops) stop();
  };
}

function toWrap(data: DocumentData): MemberKeyWrap {
  const version: unknown = data[KeyFields.KEY_VERSION];
  const epk: unknown = data[KeyFields.EPHEMERAL_KEY];
  const key: unknown = data[KeyFields.KEY];
  return {
    keyVersion: typeof version === 'number' ? version : 0,
    epk: typeof epk === 'string' ? epk : '',
    key: typeof key === 'string' ? key : '',
  };
}

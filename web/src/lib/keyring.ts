import { newDeviceKeys, type DeviceKeys, type VersionedKey } from './crypto';

// This browser's keys, in IndexedDB: its device key pair (the private key can't be exported, even by this page) and
// every household key version it has, as CryptoKeys. Mirrors the Android app's Keyring.

const DATABASE = 'shopsync-keys';
const STORE = 'keys';
const NAME_KEY = 'shopsync.displayName';

let opening: Promise<IDBDatabase> | null = null;

function database(): Promise<IDBDatabase> {
  opening ??= new Promise((resolve, reject) => {
    const request = indexedDB.open(DATABASE, 1);
    request.onupgradeneeded = () => {
      request.result.createObjectStore(STORE);
    };
    request.onsuccess = () => {
      resolve(request.result);
    };
    request.onerror = () => {
      reject(request.error ?? new Error('IndexedDB unavailable'));
    };
  });
  return opening;
}

function request<T>(mode: IDBTransactionMode, run: (store: IDBObjectStore) => IDBRequest): Promise<T> {
  return database().then(
    (db) =>
      new Promise<T>((resolve, reject) => {
        const req = run(db.transaction(STORE, mode).objectStore(STORE));
        req.onsuccess = () => {
          resolve(req.result as T);
        };
        req.onerror = () => {
          reject(req.error ?? new Error('IndexedDB request failed'));
        };
      }),
  );
}

const deviceSlot = (uid: string): string => `device/${uid}`;
const householdPrefix = (householdId: string): string => `household/${householdId}/`;

const cache = new Map<string, Map<number, CryptoKey>>();
const listeners = new Map<string, Set<() => void>>();
let creatingDevice: Promise<DeviceKeys> | null = null;

export const keyring = {
  /** This browser's device key pair for [uid], created the first time. */
  async device(uid: string): Promise<DeviceKeys> {
    const stored = await request<DeviceKeys | undefined>('readonly', (store) => store.get(deviceSlot(uid)));
    if (stored != null) return stored;
    creatingDevice ??= newDeviceKeys().then(async (keys) => {
      await request('readwrite', (store) => store.put(keys, deviceSlot(uid)));
      return keys;
    });
    try {
      return await creatingDevice;
    } finally {
      creatingDevice = null;
    }
  },

  /** Every version of [householdId]'s key this browser holds. */
  async householdKeys(householdId: string): Promise<Map<number, CryptoKey>> {
    const cached = cache.get(householdId);
    if (cached != null) return cached;
    const prefix = householdPrefix(householdId);
    const range = IDBKeyRange.bound(prefix, `${prefix}￿`);
    const [keys, values] = await Promise.all([
      request<IDBValidKey[]>('readonly', (store) => store.getAllKeys(range)),
      request<CryptoKey[]>('readonly', (store) => store.getAll(range)),
    ]);
    const held = new Map<number, CryptoKey>();
    keys.forEach((slot, index) => {
      const value = values[index];
      if (value != null && typeof slot === 'string') held.set(Number(slot.slice(prefix.length)), value);
    });
    cache.set(householdId, held);
    return held;
  },

  /** Stores the versions not held yet, and tells listeners if there were any. */
  async add(householdId: string, keys: VersionedKey[]): Promise<void> {
    const held = await this.householdKeys(householdId);
    const fresh = keys.filter((key) => !held.has(key.version));
    if (fresh.length === 0) return;
    for (const key of fresh) {
      await request('readwrite', (store) =>
        store.put(key.key, `${householdPrefix(householdId)}${String(key.version)}`),
      );
      held.set(key.version, key.key);
    }
    for (const listener of listeners.get(householdId) ?? []) listener();
  },

  /** Calls [listener] whenever [householdId] gains a key version, until the returned function is called. */
  onChange(householdId: string, listener: () => void): () => void {
    const set = listeners.get(householdId) ?? new Set();
    set.add(listener);
    listeners.set(householdId, set);
    return () => set.delete(listener);
  },
};

/** The person's own name, kept on this device: the server has it only sealed, in the household's members. */
export const localName = {
  get: (): string | null => localStorage.getItem(NAME_KEY),
  set: (name: string): void => {
    localStorage.setItem(NAME_KEY, name);
  },
};

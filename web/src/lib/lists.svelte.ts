import {
  collection,
  doc,
  onSnapshot,
  waitForPendingWrites,
  writeBatch,
  type CollectionReference,
  type Firestore,
  type FirestoreError,
  type QuerySnapshot,
  type WriteBatch,
} from 'firebase/firestore';
import { Collections, HouseholdCollections, WebLists, type WebChange } from './domain';
import { toFirestore } from './fieldOps';
import { firebase } from './firebase';
import { keyring } from './keyring';
import { DocCipher } from './sealing';

// The household's stores and items, mirroring the Android app's FirestoreListRepository. The shared facade
// (WebLists) parses snapshots and builds every write, so the list rules and document shapes match on both apps.
// Text fields are sealed on the way out and opened on the way in (lib/sealing.ts).

type Fields = Record<string, unknown>;

const MAX_LISTEN_RETRIES = 3;

/** A write to undo, from a check-off or a removal. */
export interface Undo {
  itemId: string;
  name: string;
  kind: 'bought' | 'removed';
  fields: Fields;
}

interface Snapshot {
  ids: string[];
  data: unknown[];
}

const toSnapshot = (snapshot: QuerySnapshot): Snapshot => ({
  ids: snapshot.docs.map((document) => document.id),
  data: snapshot.docs.map((document) => document.data()),
});

/**
 * Live lists for one household. [view] is replaced with a fresh facade after every snapshot, so anything that reads
 * it inside `$derived` updates by itself.
 */
export class Lists {
  view = $state.raw(new WebLists());
  loaded = $state(false);
  /** Documents this browser can't open yet: sealed with a key version it hasn't received. */
  unreadable = $state(0);
  #stores: Snapshot | null = null;
  #items: Snapshot | null = null;
  #db: Firestore | null = null;
  #rebuilds = 0;

  constructor(
    readonly householdId: string,
    readonly uid: string,
  ) {}

  /** Follows the household's stores and items until the returned function is called. */
  start(): () => void {
    let stopped = false;
    const stops: Partial<Record<string, () => void>> = {};

    // A refused listener doesn't always mean removal: lists start as soon as this browser's own create or join is
    // written locally, which can be before the server has it. So let pending writes land and listen again; after a
    // few refusals the session has noticed the removal and taken the page back to onboarding.
    const follow = (db: Firestore, name: string, onData: (snapshot: Snapshot) => void, attempt = 0): void => {
      stops[name]?.();
      stops[name] = onSnapshot(
        this.#collection(db, name),
        (snapshot) => {
          onData(toSnapshot(snapshot));
        },
        (error: FirestoreError) => {
          if (stopped) return;
          if (error.code !== 'permission-denied' || attempt >= MAX_LISTEN_RETRIES) {
            console.warn('List listener stopped', error.code);
            return;
          }
          void waitForPendingWrites(db).then(() => {
            if (!stopped) follow(db, name, onData, attempt + 1);
          });
        },
      );
    };

    const stopKeys = keyring.onChange(this.householdId, () => void this.#rebuild());
    void firebase().then(({ db }) => {
      if (stopped) return;
      this.#db = db;
      follow(db, HouseholdCollections.STORES, (snapshot) => {
        this.#stores = snapshot;
        void this.#rebuild();
      });
      follow(db, HouseholdCollections.ITEMS, (snapshot) => {
        this.#items = snapshot;
        void this.#rebuild();
      });
    });
    return () => {
      stopped = true;
      stopKeys();
      for (const stop of Object.values(stops)) stop?.();
    };
  }

  async #cipher(): Promise<DocCipher> {
    return new DocCipher(this.householdId, await keyring.householdKeys(this.householdId));
  }

  /** Opens both snapshots and replaces [view]; a later rebuild that finishes first wins. */
  async #rebuild(): Promise<void> {
    const ticket = ++this.#rebuilds;
    const cipher = await this.#cipher();
    const [stores, items] = await Promise.all([
      this.#open(cipher, HouseholdCollections.STORES, this.#stores),
      this.#open(cipher, HouseholdCollections.ITEMS, this.#items),
    ]);
    if (ticket !== this.#rebuilds) return;
    const next = new WebLists();
    if (stores) next.setStores(stores.ids, stores.data);
    if (items) next.setItems(items.ids, items.data);
    this.view = next;
    this.unreadable = (stores?.skipped ?? 0) + (items?.skipped ?? 0);
    this.loaded = this.#stores != null && this.#items != null;
  }

  async #open(
    cipher: DocCipher,
    name: string,
    snapshot: Snapshot | null,
  ): Promise<(Snapshot & { skipped: number }) | null> {
    if (snapshot == null) return null;
    const opened = await Promise.all(
      snapshot.ids.map((id, index) => cipher.openFields(name, id, snapshot.data[index] as Fields)),
    );
    const readable = snapshot.ids.flatMap((id, index) => {
      const data = opened[index];
      return data == null ? [] : [{ id, data }];
    });
    return {
      ids: readable.map((entry) => entry.id),
      data: readable.map((entry) => entry.data),
      skipped: snapshot.ids.length - readable.length,
    };
  }

  #collection(db: Firestore, name: string): CollectionReference {
    return collection(db, Collections.HOUSEHOLDS, this.householdId, name);
  }

  /**
   * Seals and writes one batch without waiting for the server: Firestore shows it at once and sends it when it can.
   * Only writes the rules refuse fail, which the shared facade shouldn't produce.
   */
  #write(build: (batch: WriteBatch, db: Firestore, seal: Sealer) => Promise<void>): void {
    const db = this.#db;
    if (db == null) return;
    void (async () => {
      const cipher = await this.#cipher();
      const batch = writeBatch(db);
      await build(batch, db, async (name, id, fields) =>
        toFirestore(await cipher.sealFields(name, id, fields)),
      );
      await batch.commit();
    })().catch((error: unknown) => {
      console.warn('List write refused', error);
    });
  }

  #update(collectionName: string, id: string, fields: Fields): void {
    this.#write(async (batch, db, seal) => {
      batch.update(doc(this.#collection(db, collectionName), id), await seal(collectionName, id, fields));
    });
  }

  /** Puts [name] on the list: the catalog item with that name, or a new one. */
  addItem(
    name: string,
    storeIds: string[],
    options: { qty?: number | null; note?: string | null; onlyThisTime?: boolean } = {},
  ): void {
    const write = this.view.addItem(
      name,
      storeIds,
      options.qty ?? null,
      options.note ?? null,
      options.onlyThisTime ?? false,
      this.uid,
      Date.now(),
    );
    this.addItems([write]);
  }

  /** Several adds in one batch, as the import preview makes them. */
  addItems(writes: { itemId: string | null | undefined; fields: unknown }[]): void {
    this.#write(async (batch, db, seal) => {
      const items = this.#collection(db, HouseholdCollections.ITEMS);
      for (const write of writes) {
        // A new item's id is chosen first: its sealed text is bound to it.
        const ref = write.itemId == null ? doc(items) : doc(items, write.itemId);
        const fields = await seal(HouseholdCollections.ITEMS, ref.id, write.fields as Fields);
        if (write.itemId == null) batch.set(ref, fields);
        else batch.update(ref, fields);
      }
    });
  }

  /** Checks an item off as bought, at [storeId] if the list was a store's. Returns what Undo needs. */
  checkOff(itemId: string, storeId: string | null): Undo | null {
    const now = Date.now();
    const name = this.view.item(itemId)?.name ?? '';
    const change = this.view.checkOff(itemId, storeId, now);
    if (change == null) return null;
    const storeUsed = storeId == null ? null : (this.view.storeUsed(now) as Fields);
    this.#write(async (batch, db, seal) => {
      batch.update(
        doc(this.#collection(db, HouseholdCollections.ITEMS), itemId),
        await seal(HouseholdCollections.ITEMS, itemId, fields(change)),
      );
      if (storeId != null && storeUsed != null) {
        batch.update(doc(this.#collection(db, HouseholdCollections.STORES), storeId), storeUsed);
      }
    });
    return { itemId, name, kind: 'bought', fields: change.undo as Fields };
  }

  removeFromList(itemId: string): Undo | null {
    const name = this.view.item(itemId)?.name ?? '';
    const change = this.view.removeFromList(itemId);
    if (change == null) return null;
    this.#update(HouseholdCollections.ITEMS, itemId, fields(change));
    return { itemId, name, kind: 'removed', fields: change.undo as Fields };
  }

  undo(undo: Undo): void {
    this.#update(HouseholdCollections.ITEMS, undo.itemId, undo.fields);
  }

  editItem(
    itemId: string,
    edit: { name: string; storeIds: string[]; unit: string; defaultQty: number | null; note: string },
  ): void {
    const fieldsToWrite = this.view.editItem(
      itemId,
      edit.name,
      edit.storeIds,
      edit.unit,
      edit.defaultQty,
      edit.note,
    ) as Fields | null;
    if (fieldsToWrite != null) this.#update(HouseholdCollections.ITEMS, itemId, fieldsToWrite);
  }

  deleteItem(itemId: string): void {
    this.#write((batch, db) => {
      batch.delete(doc(this.#collection(db, HouseholdCollections.ITEMS), itemId));
      return Promise.resolve();
    });
  }

  newStore(name: string, kind: string, includes: string[]): void {
    const fieldsToWrite = this.view.newStore(
      name,
      kind,
      includes,
      this.view.nextSortOrder(),
      Date.now(),
      null,
    ) as Fields;
    this.#write(async (batch, db, seal) => {
      const ref = doc(this.#collection(db, HouseholdCollections.STORES));
      batch.set(ref, await seal(HouseholdCollections.STORES, ref.id, fieldsToWrite));
    });
  }

  /** Adds the starter categories not added yet; [names] gives each key's name in the page's language. */
  addStarters(names: Record<string, string>): void {
    const now = Date.now();
    const first = this.view.nextSortOrder();
    const missing = this.view.missingStarters();
    this.#write(async (batch, db, seal) => {
      for (const [index, key] of missing.entries()) {
        const name = names[key];
        if (name === undefined) continue;
        const fieldsToWrite = this.view.newStore(name, 'CATEGORY', [], first + index, now, key) as Fields;
        const ref = doc(this.#collection(db, HouseholdCollections.STORES));
        batch.set(ref, await seal(HouseholdCollections.STORES, ref.id, fieldsToWrite));
      }
    });
  }

  editStore(storeId: string, name: string, kind: string, includes: string[]): void {
    this.#update(HouseholdCollections.STORES, storeId, this.view.editStore(name, kind, includes) as Fields);
  }

  /** Archives or restores a store; a restored one goes to the end. */
  setArchived(storeId: string, archived: boolean): void {
    const fieldsToWrite = this.view.archiveStore(archived) as Fields;
    const order = archived ? {} : (this.view.sortOrder(this.view.nextSortOrder()) as Fields);
    this.#update(HouseholdCollections.STORES, storeId, { ...fieldsToWrite, ...order });
  }

  /** Moves a store up (-1) or down (+1) in the household's order. */
  move(storeId: string, by: number): void {
    const order = this.view.stores().map((store) => store.id);
    const from = order.indexOf(storeId);
    const to = from + by;
    if (from < 0 || to < 0 || to >= order.length) return;
    order.splice(to, 0, ...order.splice(from, 1));
    this.#write((batch, db) => {
      order.forEach((id, index) => {
        batch.update(
          doc(this.#collection(db, HouseholdCollections.STORES), id),
          this.view.sortOrder(index) as Fields,
        );
      });
      return Promise.resolve();
    });
  }
}

const fields = (change: WebChange): Fields => change.update as Fields;

/** Seals a document's text fields and turns field operations into Firestore's. */
type Sealer = (collectionName: string, docId: string, fields: Fields) => Promise<Fields>;

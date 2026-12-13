import { openText, parseEnvelope, sealText, type VersionedKey } from './crypto';
import { Sealing } from './domain';

type Fields = Record<string, unknown>;

/**
 * Seals and opens the household-text fields of documents with the household keys this browser holds, as the
 * domain's DocCipher does on Android. Writes use the newest key; reads use whichever version a value was sealed with.
 */
export class DocCipher {
  readonly current: VersionedKey | null;

  constructor(
    readonly householdId: string,
    readonly keys: ReadonlyMap<number, CryptoKey>,
  ) {
    const version = Math.max(0, ...keys.keys());
    const key = keys.get(version);
    this.current = key == null ? null : { version, key };
  }

  /** [fields] as written to a household subcollection document, with its text fields sealed. */
  async sealFields(collection: string, docId: string, fields: Fields): Promise<Fields> {
    const sealed = new Set(Sealing.fieldsOf(collection));
    return this.#mapValues(fields, (field, value) =>
      sealed.has(field) && typeof value === 'string'
        ? this.seal(value, Sealing.fieldAad(this.householdId, collection, docId, field))
        : value,
    );
  }

  /** [data] with its text fields opened, or null if any can't be (a key this browser lacks, or tampering). */
  async openFields(collection: string, docId: string, data: Fields): Promise<Fields | null> {
    const sealed = new Set(Sealing.fieldsOf(collection));
    const unreadable: string[] = [];
    const opened = await this.#mapValues(data, async (field, value) => {
      if (!sealed.has(field) || value == null) return value;
      const text = await this.open(value, Sealing.fieldAad(this.householdId, collection, docId, field));
      if (text == null) unreadable.push(field);
      return text;
    });
    return unreadable.length === 0 ? opened : null;
  }

  /** Household fields with their text sealed: name, recovery code, the members map or `members.<uid>` entries. */
  async sealHousehold(fields: Fields): Promise<Fields> {
    return this.#mapValues(fields, async (field, value) => {
      const inMap = Sealing.householdMaps.some((map) => field.startsWith(`${map}.`));
      if (typeof value === 'string' && (Sealing.householdFields.includes(field) || inMap)) {
        return this.seal(value, Sealing.householdAad(this.householdId, field));
      }
      if (Sealing.householdMaps.includes(field) && isRecord(value)) {
        return this.#mapValues(value, (key, entry) =>
          typeof entry === 'string'
            ? this.seal(entry, Sealing.householdAad(this.householdId, `${field}.${key}`))
            : null,
        );
      }
      return value;
    });
  }

  /** The household document with its text opened; values that can't be opened become null. */
  async openHousehold(data: Fields): Promise<Fields> {
    return this.#mapValues(data, async (field, value) => {
      if (Sealing.householdFields.includes(field)) {
        return value == null ? null : this.open(value, Sealing.householdAad(this.householdId, field));
      }
      if (Sealing.householdMaps.includes(field) && isRecord(value)) {
        return this.#mapValues(value, (key, entry) =>
          this.open(entry, Sealing.householdAad(this.householdId, `${field}.${key}`)),
        );
      }
      return value;
    });
  }

  seal(text: string, aad: string): Promise<string> {
    if (this.current == null) return Promise.reject(new Error('No household key in this browser'));
    return sealText(this.current, text, aad);
  }

  /** Null for plaintext (from before encryption), malformed values and values this browser can't open. */
  async open(value: unknown, aad: string): Promise<string | null> {
    const envelope = parseEnvelope(value);
    const key = envelope == null ? undefined : this.keys.get(envelope.version);
    return envelope == null || key == null ? null : openText(key, envelope, aad);
  }

  async #mapValues(fields: Fields, map: (field: string, value: unknown) => unknown): Promise<Fields> {
    const entries = await Promise.all(
      Object.entries(fields).map(async ([field, value]) => [field, await map(field, value)] as const),
    );
    return Object.fromEntries(entries);
  }
}

function isRecord(value: unknown): value is Fields {
  return typeof value === 'object' && value !== null && !Array.isArray(value) && !('toMillis' in value);
}

import { deleteField, increment } from 'firebase/firestore';

export type Fields = Record<string, unknown>;

interface FieldOp {
  __op: 'delete' | 'increment';
  by?: number;
}

function isFieldOp(value: unknown): value is FieldOp {
  return typeof value === 'object' && value !== null && '__op' in value;
}

/** The facade marks deleteField() and increment(n) as `{"__op": …}`; these become Firestore's own sentinels. */
export function toFirestore(fields: Fields): Fields {
  const result: Fields = {};
  for (const [key, value] of Object.entries(fields)) {
    if (isFieldOp(value)) {
      result[key] = value.__op === 'delete' ? deleteField() : increment(value.by ?? 0);
    } else {
      result[key] = value;
    }
  }
  return result;
}

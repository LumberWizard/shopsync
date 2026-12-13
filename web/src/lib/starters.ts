import type { MessageKey } from './i18n';

/** The name of each starter category (domain StarterStores.KEYS) in the page's catalog. */
export const STARTER_NAMES: Partial<Record<string, MessageKey>> = {
  supermarket: 'starter_supermarket',
  greengrocer: 'starter_greengrocer',
  pharmacy: 'starter_pharmacy',
  bakery: 'starter_bakery',
  hardware: 'starter_hardware',
};

/** "2" for whole quantities, "1.5" otherwise. */
export const formatQty = (qty: number): string => String(qty);

/** "2", "1.5" or "1,5"; anything else (or nothing) means no quantity. */
export function parseQty(text: string): number | null {
  const value = Number(text.trim().replace(',', '.'));
  return text.trim() !== '' && Number.isFinite(value) && value > 0 ? value : null;
}

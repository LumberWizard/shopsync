import en from '../i18n/en.json';
import he from '../i18n/he.json';

export type MessageKey = keyof typeof en;
export type Locale = 'en' | 'he';

// `satisfies` makes a missing Hebrew string a type error; tests/i18n.test.ts also catches extra or mismatched ones.
export const catalogs = { en, he } satisfies Record<Locale, Record<MessageKey, string>>;

export function isLocale(value: unknown): value is Locale {
  return value === 'en' || value === 'he';
}

/** The saved choice, else the first browser language we have, else English. */
export function preferredLocale(saved: string | null, browserLanguages: readonly string[]): Locale {
  if (isLocale(saved)) return saved;
  for (const language of browserLanguages) {
    const base = language.toLowerCase().split('-')[0];
    if (base === 'he' || base === 'iw') return 'he';
    if (base === 'en') return 'en';
  }
  return 'en';
}

export function format(template: string, args: readonly string[]): string {
  return template.replace(/\{(\d+)\}/g, (match, index: string) => args[Number(index)] ?? match);
}

export const direction = (locale: Locale): 'ltr' | 'rtl' => (locale === 'he' ? 'rtl' : 'ltr');

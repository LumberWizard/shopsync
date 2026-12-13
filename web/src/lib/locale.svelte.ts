import { catalogs, format, preferredLocale, type Locale, type MessageKey } from './i18n';

const STORAGE_KEY = 'shopsync.locale';

function readSaved(): string | null {
  try {
    return localStorage.getItem(STORAGE_KEY);
  } catch {
    return null; // storage blocked: fall back to the browser's languages
  }
}

export const i18n = $state({ locale: preferredLocale(readSaved(), navigator.languages) });

export function setLocale(locale: Locale): void {
  i18n.locale = locale;
  try {
    localStorage.setItem(STORAGE_KEY, locale);
  } catch {
    // Not saved; the choice still applies until the page is closed.
  }
}

export function t(key: MessageKey, ...args: string[]): string {
  return format(catalogs[i18n.locale][key], args);
}

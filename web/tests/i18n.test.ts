import { describe, expect, it } from 'vitest';
import { catalogs, format, preferredLocale } from '../src/lib/i18n';

const placeholders = (text: string): string[] =>
  [...text.matchAll(/\{\d+\}/g)].map((match) => match[0]).sort();

describe('string catalogs', () => {
  // Android Lint's MissingTranslation does this for the app; this is the web's equivalent.
  it('have the same keys in every language', () => {
    expect(Object.keys(catalogs.he).sort()).toEqual(Object.keys(catalogs.en).sort());
  });

  it('use the same placeholders in every language', () => {
    for (const [key, english] of Object.entries(catalogs.en)) {
      const hebrew = (catalogs.he as Record<string, string>)[key] ?? '';
      expect(placeholders(hebrew), key).toEqual(placeholders(english));
    }
  });

  it('have no empty strings', () => {
    for (const catalog of Object.values(catalogs)) {
      for (const [key, text] of Object.entries(catalog)) expect(text.trim(), key).not.toBe('');
    }
  });
});

describe('preferredLocale', () => {
  it('keeps a saved choice', () => {
    expect(preferredLocale('he', ['en-US'])).toBe('he');
  });

  it('follows the first browser language it knows', () => {
    expect(preferredLocale(null, ['fr-FR', 'he-IL', 'en'])).toBe('he');
    expect(preferredLocale(null, ['iw'])).toBe('he');
    expect(preferredLocale(null, ['en-GB', 'he'])).toBe('en');
  });

  it('falls back to English', () => {
    expect(preferredLocale('xx', ['fr'])).toBe('en');
    expect(preferredLocale(null, [])).toBe('en');
  });
});

describe('format', () => {
  it('fills numbered placeholders', () => {
    expect(format('{1} and {0}', ['a', 'b'])).toBe('b and a');
  });

  it('leaves a placeholder without an argument visible', () => {
    expect(format('Remove {0}?', [])).toBe('Remove {0}?');
  });
});

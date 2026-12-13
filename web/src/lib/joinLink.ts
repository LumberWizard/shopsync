import { Invites } from './domain';

const JOIN_PATH = /^\/join\/?$/i;
const MAX_CODE_TEXT = 40;

/**
 * The invite code from a `https://<site>/join?code=…` address the browser opened, normalized when it's valid and as
 * typed (shortened) otherwise, so the join form shows it with its error. Null for any other address.
 */
export function joinCodeFromUrl(url: URL): string | null {
  if (!JOIN_PATH.test(url.pathname)) return null;
  const raw = url.searchParams.get('code')?.trim() ?? '';
  if (raw === '') return null;
  return Invites.parseLink(raw) ?? raw.slice(0, MAX_CODE_TEXT);
}

/** The link to share for an invite or recovery code, on the site this page was served from. */
export function joinLinkFor(code: string, host: string): string {
  return Invites.buildLink(code, host);
}

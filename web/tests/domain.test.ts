import { describe, expect, it } from 'vitest';
import { Invites, parseHousehold, parseInvite, parseUser } from '../src/lib/domain';
import { joinCodeFromUrl, joinLinkFor } from '../src/lib/joinLink';

// The Kotlin domain compiled to JavaScript, called the way the web app calls it.

const timestamp = (millis: number): { toMillis: () => number } => ({ toMillis: () => millis });

describe('join links', () => {
  it('round-trip through the address the browser opens', () => {
    const code = Invites.newInvite();
    const link = joinLinkFor(code, 'shopsync-dev.web.app');
    expect(link).toBe(`https://shopsync-dev.web.app/join?code=${code}`);
    expect(joinCodeFromUrl(new URL(link))).toBe(code);
  });

  it('accept grouped and lower-case codes', () => {
    const code = Invites.newRecovery();
    const typed = Invites.format(code).toLowerCase();
    expect(joinCodeFromUrl(new URL(`https://example.web.app/join/?code=${typed}`))).toBe(code);
  });

  it('keep an invalid code as typed so the form can show its error', () => {
    expect(joinCodeFromUrl(new URL('https://example.web.app/join?code=nope'))).toBe('nope');
  });

  it('ignore other addresses', () => {
    expect(joinCodeFromUrl(new URL('https://example.web.app/household'))).toBeNull();
    expect(joinCodeFromUrl(new URL('https://example.web.app/join'))).toBeNull();
  });
});

describe('document parsing', () => {
  it('reads a household with its members sorted by name', () => {
    const household = parseHousehold('h1', {
      name: 'בית',
      memberIds: ['b', 'a'],
      members: { b: 'Zoe', a: 'adam' },
      recoveryCode: 'ABCD',
      createdAt: timestamp(5),
    });
    expect(household?.name).toBe('בית');
    expect(household?.members.map((member) => member.name)).toEqual(['adam', 'Zoe']);
    expect(household?.recoveryCode).toBe('ABCD');
  });

  it('treats a missing document as no household', () => {
    expect(parseHousehold('h1', undefined)).toBeNull();
  });

  it('reads invite expiry from Firestore timestamps', () => {
    const now = 1_000_000;
    expect(parseInvite({ householdId: 'h', expiresAt: timestamp(now - 1) }, now)?.expired).toBe(true);
    expect(parseInvite({ householdId: 'h', expiresAt: timestamp(now + 1) }, now)?.expired).toBe(false);
    expect(parseInvite({ householdId: 'h', expiresAt: null }, now)?.expired).toBe(false);
    expect(parseInvite(undefined, now)).toBeNull();
  });

  it('reads a user who has not set up a household yet', () => {
    const user = parseUser({ displayName: 'Dana' });
    expect(user.displayName).toBe('Dana');
    expect(user.householdId ?? null).toBeNull();
  });
});

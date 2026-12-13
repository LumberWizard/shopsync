import { pbkdf2Sync } from 'node:crypto';
import { expect, test } from '@playwright/test';
import {
  addStarters,
  createHousehold,
  enterName,
  goHome,
  householdPaths,
  keyVersionOf,
  members,
  newHouseholdPath,
  newInviteLink,
  newTypedCode,
  openHousehold,
  person,
  quickAdd,
  rows,
  serverView,
} from './people';

// Two people, each in their own browser context (so their own anonymous account), against the emulators.

const FIRESTORE = 'http://127.0.0.1:8080/v1/projects/demo-shopsync/databases/(default)/documents';

/** An invite's document id: derived from its code (KeyParams in the domain). */
const inviteId = (code: string): string =>
  pbkdf2Sync(code, 'shopsync/1/invite', 600_000, 64, 'sha256').subarray(32).toString('base64url');

test('a household is created on the web and joined with an invite link', async ({ browser }) => {
  const ada = await person(browser);
  await createHousehold(ada.page, 'Ada', 'בית אדה');
  await openHousehold(ada.page);
  const link = await newInviteLink(ada.page);
  await expect(ada.page.getByRole('img', { name: 'Invite QR code' })).toBeVisible();
  const code = new URLSearchParams(link.slice(link.indexOf('?'), link.indexOf('#'))).get('code') ?? '';

  const ben = await person(browser);
  await ben.page.goto(link);
  await expect(ben.page).toHaveURL(/\/$/); // the code and the key are taken out of the address bar
  await enterName(ben.page, 'Ben');
  await expect(ben.page.getByLabel('Invite or recovery code')).toHaveValue(code);
  await ben.page.getByRole('button', { name: 'Join', exact: true }).click();
  await expect(ben.page.getByRole('heading', { name: 'בית אדה' })).toBeVisible();

  // Both see each other, live.
  await expect(members(ada.page)).toHaveText([/Ada \(me\)/, /Ben/]);
  await openHousehold(ben.page);
  await expect(members(ben.page)).toHaveText([/Ada/, /Ben \(me\)/]);

  expect(ada.problems).toEqual([]);
  expect(ben.problems).toEqual([]);
});

test('a typed code joins too, the server sees no names, and leaving rotates the key', async ({
  browser,
  request,
}) => {
  const before = await householdPaths(request);
  const hana = await person(browser);
  await createHousehold(hana.page, 'Hana', 'Hana’s place');
  await addStarters(hana.page);
  await quickAdd(hana.page, 'Pharmacy', 'Sunscreen');
  const householdPath = await newHouseholdPath(request, before);

  await openHousehold(hana.page);
  const code = await newTypedCode(hana.page);
  const ivan = await person(browser);
  await ivan.page.goto('/');
  await enterName(ivan.page, 'Ivan');
  await ivan.page.getByRole('button', { name: 'Join an existing household' }).click();
  await ivan.page.getByLabel('Invite or recovery code').fill(code);
  await ivan.page.getByRole('button', { name: 'Join', exact: true }).click();
  await expect(ivan.page.getByRole('heading', { name: 'Hana’s place' })).toBeVisible();
  await quickAdd(ivan.page, 'Pharmacy', 'Plasters');
  await expect(rows(ivan.page)).toHaveText(['Plasters', 'Sunscreen']);

  // Names, the household's name, stores and items reach the server only sealed.
  const stored = await serverView(request, householdPath);
  for (const text of ['Hana', 'Ivan', 'place', 'Pharmacy', 'Sunscreen', 'Plasters', code]) {
    expect(stored).not.toContain(text);
  }
  expect(stored).toContain('e1.1:');
  expect(await keyVersionOf(request, householdPath)).toBe(1);

  // Ivan leaves; Hana's browser rotates the key, and both her old and new items still open.
  await openHousehold(ivan.page);
  await ivan.page.getByRole('button', { name: 'Leave household' }).click();
  await ivan.page.getByRole('dialog').getByRole('button', { name: 'Leave' }).click();
  await expect(ivan.page.getByLabel('Your name')).toHaveValue('Ivan');
  await expect.poll(() => keyVersionOf(request, householdPath)).toBe(2);
  await goHome(hana.page);
  await quickAdd(hana.page, 'Pharmacy', 'Aspirin');
  await expect(rows(hana.page)).toHaveText(['Aspirin', 'Plasters', 'Sunscreen']);
  expect(await serverView(request, householdPath)).toContain('e1.2:');

  expect(hana.problems).toEqual([]);
  expect(ivan.problems).toEqual([]);
});

test('an expired invite is refused', async ({ browser, request }) => {
  const code = 'ABCDEFGH2345';
  // Written past the rules ("owner"), since they rightly refuse an invite that has already expired.
  const written = await request.patch(`${FIRESTORE}/invites/${inviteId(code)}`, {
    headers: { Authorization: 'Bearer owner' },
    data: {
      fields: {
        householdId: { stringValue: 'some-household' },
        createdBy: { stringValue: 'someone' },
        expiresAt: { timestampValue: new Date(Date.now() - 60_000).toISOString() },
      },
    },
  });
  expect(written.ok()).toBe(true);

  const cleo = await person(browser);
  await cleo.page.goto('/');
  await enterName(cleo.page, 'Cleo');
  await cleo.page.getByRole('button', { name: 'Join an existing household' }).click();
  await cleo.page.getByLabel('Invite or recovery code').fill(code);
  await cleo.page.getByRole('button', { name: 'Join', exact: true }).click();
  await expect(cleo.page.getByRole('alert')).toHaveText('This invite has expired. Ask for a new one.');

  await cleo.page.getByLabel('Invite or recovery code').fill('not a code');
  await cleo.page.getByRole('button', { name: 'Join', exact: true }).click();
  await expect(cleo.page.getByRole('alert')).toHaveText('That doesn’t look like a ShopSync code.');
  expect(cleo.problems).toEqual([]);
});

test('a removed member is told, the key rotates and the old recovery code stops working', async ({
  browser,
  request,
}) => {
  const before = await householdPaths(request);
  const dana = await person(browser);
  await createHousehold(dana.page, 'Dana', 'Dana’s flat');
  const householdPath = await newHouseholdPath(request, before);
  await openHousehold(dana.page);
  const recoveryBefore = (await dana.page.getByTestId('recovery-code').textContent()) ?? '';
  const link = await newInviteLink(dana.page);

  const eli = await person(browser);
  await eli.page.goto(link);
  await enterName(eli.page, 'Eli');
  await eli.page.getByRole('button', { name: 'Join', exact: true }).click();
  await expect(eli.page.getByRole('heading', { name: 'Dana’s flat' })).toBeVisible();

  await dana.page.getByRole('button', { name: 'Remove Eli' }).click();
  await dana.page.getByRole('dialog').getByRole('button', { name: 'Remove' }).click();
  await expect(members(dana.page)).toHaveText([/Dana \(me\)/]);
  await expect(dana.page.getByTestId('recovery-code')).not.toHaveText(recoveryBefore);
  expect(await keyVersionOf(request, householdPath)).toBe(2);

  await expect(eli.page.getByText('You were removed from the household.')).toBeVisible();
  await expect(eli.page.getByLabel('Your name')).toHaveValue('Eli');
  // It stays removed after a reload, rather than briefly showing the household again.
  await eli.page.reload();
  await expect(eli.page.getByLabel('Your name')).toBeVisible();

  // The recovery code Eli saw no longer leads anywhere.
  await eli.page.getByRole('button', { name: 'Continue' }).click();
  await eli.page.getByRole('button', { name: 'Join an existing household' }).click();
  await eli.page.getByLabel('Invite or recovery code').fill(recoveryBefore);
  await eli.page.getByRole('button', { name: 'Join', exact: true }).click();
  await expect(eli.page.getByRole('alert')).toHaveText('No invite has this code. Ask for a new one.');

  expect(dana.problems).toEqual([]);
  // The refused listener is the expected signal of removal; Firestore logs it to the console.
  expect(eli.problems.filter((text) => !text.includes('permission'))).toEqual([]);
});

test('the session survives a reload, and an invite link while in a household is explained', async ({
  browser,
}) => {
  const fay = await person(browser);
  await createHousehold(fay.page, 'Fay', 'Fay home');
  await openHousehold(fay.page);
  const link = await newInviteLink(fay.page);

  await fay.page.reload();
  await expect(fay.page.getByRole('heading', { name: 'Members' })).toBeVisible();
  await expect(members(fay.page)).toHaveText([/Fay \(me\)/]);

  await fay.page.goto(link);
  await expect(fay.page.getByRole('status')).toHaveText(/already in a household/);
  await expect(fay.page.getByRole('heading', { name: 'Fay home' })).toBeVisible();

  await openHousehold(fay.page);
  await fay.page.getByRole('button', { name: 'Leave household' }).click();
  await fay.page.getByRole('dialog').getByRole('button', { name: 'Leave' }).click();
  // Onboarding starts over, with the name kept.
  await expect(fay.page.getByLabel('Your name')).toHaveValue('Fay');
  expect(fay.problems).toEqual([]);
});

test('Hebrew mirrors the layout and is remembered', async ({ browser }) => {
  const gil = await person(browser);
  const response = await gil.page.goto('/');
  // The live site's headers (firebase.json) are served here too, so a CSP violation fails these tests.
  expect(response?.headers()['content-security-policy']).toContain("script-src 'self'");
  await gil.page.getByLabel('Language').selectOption('he');
  await expect(gil.page.locator('html')).toHaveAttribute('dir', 'rtl');
  await expect(gil.page.locator('html')).toHaveAttribute('lang', 'he');
  await expect(gil.page.getByRole('heading', { name: 'ברוכים הבאים ל-ShopSync' })).toBeVisible();

  await gil.page.reload();
  await expect(gil.page.locator('html')).toHaveAttribute('dir', 'rtl');
  expect(gil.problems).toEqual([]);
});

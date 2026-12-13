import { expect, test, type Browser, type Page } from '@playwright/test';

// Two people, each in their own browser context (so their own anonymous account), against the emulators.

const FIRESTORE = 'http://127.0.0.1:8080/v1/projects/demo-shopsync/databases/(default)/documents';

interface Person {
  page: Page;
  problems: string[];
}

/** A fresh browser; console errors and CSP violations are collected so every test can check there were none. */
async function person(browser: Browser): Promise<Person> {
  const context = await browser.newContext();
  const page = await context.newPage();
  const problems: string[] = [];
  page.on('console', (message) => {
    if (message.type() === 'error') problems.push(message.text());
  });
  page.on('pageerror', (error) => problems.push(error.message));
  return { page, problems };
}

async function enterName(page: Page, name: string): Promise<void> {
  await page.getByLabel('Your name').fill(name);
  await page.getByRole('button', { name: 'Continue' }).click();
}

async function createHousehold(page: Page, name: string, household: string): Promise<void> {
  await page.goto('/');
  await enterName(page, name);
  await page.getByRole('button', { name: 'Create a new household' }).click();
  await page.getByLabel('Household name').fill(household);
  await page.getByRole('button', { name: 'Create', exact: true }).click();
  await expect(page.getByRole('heading', { name: household })).toBeVisible();
}

async function openHousehold(page: Page): Promise<void> {
  await page.getByRole('link', { name: 'Household' }).click();
  await expect(page.getByRole('heading', { name: 'Members' })).toBeVisible();
}

async function newInviteCode(page: Page): Promise<string> {
  await page.getByRole('button', { name: 'Create invite' }).click();
  const shown = await page.getByTestId('invite-code').textContent();
  return (shown ?? '').replaceAll('-', '');
}

function members(page: Page): ReturnType<Page['locator']> {
  return page.locator('ul.members li');
}

test('a household is created on the web and joined with an invite link', async ({ browser }) => {
  const ada = await person(browser);
  await createHousehold(ada.page, 'Ada', 'בית אדה');
  await openHousehold(ada.page);
  const code = await newInviteCode(ada.page);
  await expect(ada.page.getByRole('img', { name: 'Invite QR code' })).toBeVisible();

  const ben = await person(browser);
  await ben.page.goto(`/join?code=${code}`);
  await expect(ben.page).toHaveURL(/\/$/); // the code is taken out of the address bar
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

test('an expired invite is refused', async ({ browser, request }) => {
  const code = 'ABCDEFGH2345';
  // Written past the rules ("owner"), since they rightly refuse an invite that has already expired.
  const written = await request.patch(`${FIRESTORE}/invites/${code}`, {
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

test('a removed member is told, and the recovery code is replaced', async ({ browser }) => {
  const dana = await person(browser);
  await createHousehold(dana.page, 'Dana', 'Dana’s flat');
  await openHousehold(dana.page);
  const recoveryBefore = await dana.page.getByTestId('recovery-code').textContent();
  const code = await newInviteCode(dana.page);

  const eli = await person(browser);
  await eli.page.goto(`/join?code=${code}`);
  await enterName(eli.page, 'Eli');
  await eli.page.getByRole('button', { name: 'Join', exact: true }).click();
  await expect(eli.page.getByRole('heading', { name: 'Dana’s flat' })).toBeVisible();

  await dana.page.getByRole('button', { name: 'Remove Eli' }).click();
  await dana.page.getByRole('dialog').getByRole('button', { name: 'Remove' }).click();
  await expect(members(dana.page)).toHaveText([/Dana \(me\)/]);
  await expect(dana.page.getByTestId('recovery-code')).not.toHaveText(recoveryBefore ?? '');

  await expect(eli.page.getByText('You were removed from the household.')).toBeVisible();
  await expect(eli.page.getByLabel('Your name')).toHaveValue('Eli');
  // It stays removed after a reload, rather than briefly showing the household again.
  await eli.page.reload();
  await expect(eli.page.getByLabel('Your name')).toBeVisible();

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
  const code = await newInviteCode(fay.page);

  await fay.page.reload();
  await expect(fay.page.getByRole('heading', { name: 'Members' })).toBeVisible();
  await expect(members(fay.page)).toHaveText([/Fay \(me\)/]);

  await fay.page.goto(`/join?code=${code}`);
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

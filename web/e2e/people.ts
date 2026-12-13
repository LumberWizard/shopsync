import { expect, type APIRequestContext, type Browser, type Page } from '@playwright/test';

// Shared steps for the end-to-end tests: people in their own browsers, and the household setup they go through.

export interface Person {
  page: Page;
  problems: string[];
}

/** A fresh browser; console errors and CSP violations are collected so every test can check there were none. */
export async function person(browser: Browser): Promise<Person> {
  const context = await browser.newContext();
  const page = await context.newPage();
  const problems: string[] = [];
  page.on('console', (message) => {
    if (message.type() === 'error') problems.push(message.text());
  });
  page.on('pageerror', (error) => problems.push(error.message));
  return { page, problems };
}

export async function enterName(page: Page, name: string): Promise<void> {
  await page.getByLabel('Your name').fill(name);
  await page.getByRole('button', { name: 'Continue' }).click();
}

export async function createHousehold(page: Page, name: string, household: string): Promise<void> {
  await page.goto('/');
  await enterName(page, name);
  await page.getByRole('button', { name: 'Create a new household' }).click();
  await page.getByLabel('Household name').fill(household);
  await page.getByRole('button', { name: 'Create', exact: true }).click();
  await expect(page.getByRole('heading', { name: household })).toBeVisible();
}

export async function openHousehold(page: Page): Promise<void> {
  await page.getByRole('link', { name: 'Household' }).click();
  await expect(page.getByRole('heading', { name: 'Members' })).toBeVisible();
}

/** A fresh invite's link, as a path with the household key in its fragment: `/join?code=…#k=…`. */
export async function newInviteLink(page: Page): Promise<string> {
  await page.getByRole('button', { name: 'Create invite' }).click();
  const link = new URL(await page.getByLabel('Invite link').inputValue());
  expect(link.hash).toMatch(/^#k=1\./);
  return `${link.pathname}${link.search}${link.hash}`;
}

/** A fresh invite's code, after "Show a code to type instead". */
export async function newTypedCode(page: Page): Promise<string> {
  await page.getByRole('button', { name: 'Create invite' }).click();
  await expect(page.getByTestId('invite-code')).toHaveCount(0);
  await page.getByRole('button', { name: 'Show a code to type instead' }).click();
  const shown = await page.getByTestId('invite-code').textContent();
  return (shown ?? '').replaceAll('-', '');
}

export function members(page: Page): ReturnType<Page['locator']> {
  return page.locator('ul.members li');
}

/** [joiner] joins [inviter]'s household with a fresh invite link. */
export async function joinWithInvite(inviter: Page, joiner: Page, name: string): Promise<void> {
  await openHousehold(inviter);
  await joiner.goto(await newInviteLink(inviter));
  await enterName(joiner, name);
  await joiner.getByRole('button', { name: 'Join', exact: true }).click();
  await expect(joiner.getByRole('link', { name: 'Lists' })).toBeVisible();
}

export async function goHome(page: Page): Promise<void> {
  await page.getByRole('link', { name: 'Lists' }).click();
}

export async function addStarters(page: Page): Promise<void> {
  await page.getByRole('link', { name: 'Stores', exact: true }).click();
  await page.getByRole('button', { name: 'Add them' }).click();
  await expect(page.locator('ul.stores li')).toHaveCount(5);
  await goHome(page);
}

export function tile(page: Page, name: string): ReturnType<Page['locator']> {
  return page.locator('a.tile', { hasText: name });
}

export function rows(page: Page): ReturnType<Page['locator']> {
  return page.locator('ul.rows li .name');
}

/** Adds [names] from a store list's quick-add field. */
export async function quickAdd(page: Page, store: string, ...names: string[]): Promise<void> {
  await tile(page, store).click();
  const field = page.getByLabel('Add to this list');
  for (const name of names) {
    await field.fill(name);
    await field.press('Enter');
  }
}

const FIRESTORE = 'http://127.0.0.1:8080/v1/projects/demo-shopsync/databases/(default)/documents';

/** Everything the server holds for a household and its members, read past the rules as the emulator's owner. */
export async function serverView(request: APIRequestContext, householdPath: string): Promise<string> {
  const get = async (path: string): Promise<unknown> => {
    const response = await request.get(`${FIRESTORE}/${path}`, {
      headers: { Authorization: 'Bearer owner' },
    });
    return response.json();
  };
  const parts = await Promise.all([
    get(householdPath),
    get(`${householdPath}/stores`),
    get(`${householdPath}/items`),
    get(`${householdPath}/keys`),
    get('users'),
    get('invites'),
  ]);
  return JSON.stringify(parts);
}

/** The households on the server, by document path (tests run one at a time, so a new one is the difference). */
export async function householdPaths(request: APIRequestContext): Promise<string[]> {
  const response = await request.get(`${FIRESTORE}/households?pageSize=1000`, {
    headers: { Authorization: 'Bearer owner' },
  });
  const body = (await response.json()) as { documents?: { name: string }[] };
  return (body.documents ?? []).map((document) => document.name.replace(/^.*\/documents\//, ''));
}

/** A household document's key version on the server. */
export async function keyVersionOf(request: APIRequestContext, householdPath: string): Promise<number> {
  const response = await request.get(`${FIRESTORE}/${householdPath}`, {
    headers: { Authorization: 'Bearer owner' },
  });
  const body = (await response.json()) as { fields?: { keyVersion?: { integerValue?: string } } };
  return Number(body.fields?.keyVersion?.integerValue ?? 0);
}

/** The household created since [before] was taken, once the server has it. */
export async function newHouseholdPath(request: APIRequestContext, before: string[]): Promise<string> {
  let found: string | undefined;
  await expect
    .poll(async () => {
      found = (await householdPaths(request)).find((candidate) => !before.includes(candidate));
      return found;
    })
    .toBeDefined();
  return found ?? '';
}

import { expect, type Browser, type Page } from '@playwright/test';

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

export async function newInviteCode(page: Page): Promise<string> {
  await page.getByRole('button', { name: 'Create invite' }).click();
  const shown = await page.getByTestId('invite-code').textContent();
  return (shown ?? '').replaceAll('-', '');
}

export function members(page: Page): ReturnType<Page['locator']> {
  return page.locator('ul.members li');
}

/** [joiner] joins [inviter]'s household with a fresh invite link. */
export async function joinWithInvite(inviter: Page, joiner: Page, name: string): Promise<void> {
  await openHousehold(inviter);
  const code = await newInviteCode(inviter);
  await joiner.goto(`/join?code=${code}`);
  await enterName(joiner, name);
  await joiner.getByRole('button', { name: 'Join', exact: true }).click();
  await expect(joiner.getByRole('link', { name: 'Lists' })).toBeVisible();
}

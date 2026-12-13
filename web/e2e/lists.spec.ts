import { expect, test, type Page } from '@playwright/test';
import { createHousehold, joinWithInvite, person } from './people';

// Lists against the emulators: stores, adding, checking off and pasting, seen live from a second browser.

async function goHome(page: Page): Promise<void> {
  await page.getByRole('link', { name: 'Lists' }).click();
}

async function addStarters(page: Page): Promise<void> {
  await page.getByRole('link', { name: 'Stores', exact: true }).click();
  await page.getByRole('button', { name: 'Add them' }).click();
  await expect(page.locator('ul.stores li')).toHaveCount(5);
  await goHome(page);
}

function tile(page: Page, name: string): ReturnType<Page['locator']> {
  return page.locator('a.tile', { hasText: name });
}

function rows(page: Page): ReturnType<Page['locator']> {
  return page.locator('ul.rows li .name');
}

test('two people share a store list live, with check-off and undo', async ({ browser }) => {
  const ada = await person(browser);
  await createHousehold(ada.page, 'Ada', 'Home');
  await addStarters(ada.page);
  await expect(tile(ada.page, 'Supermarket')).toContainText('To buy: 0');

  const ben = await person(browser);
  await joinWithInvite(ada.page, ben.page, 'Ben');
  await goHome(ada.page);

  await tile(ada.page, 'Supermarket').click();
  const quickAdd = ada.page.getByLabel('Add to this list');
  await quickAdd.fill('Milk');
  await quickAdd.press('Enter');
  await quickAdd.fill('Bread');
  await quickAdd.press('Enter');
  await expect(rows(ada.page)).toHaveText(['Bread', 'Milk']);

  await expect(tile(ben.page, 'Supermarket')).toContainText('To buy: 2');
  await expect(tile(ben.page, 'All items')).toContainText('To buy: 2');
  await tile(ben.page, 'Supermarket').click();
  await expect(rows(ben.page)).toHaveText(['Bread', 'Milk']);

  await ada.page.getByRole('button', { name: 'Bought Milk' }).click();
  await expect(rows(ben.page)).toHaveText(['Bread']);
  await expect(ada.page.getByRole('status')).toContainText('Bought Milk');
  await ada.page.getByRole('button', { name: 'Undo' }).click();
  await expect(rows(ben.page)).toHaveText(['Bread', 'Milk']);

  // The supermarket was just used, so it leads on Home.
  await goHome(ben.page);
  await expect(ben.page.locator('a.tile').nth(1)).toContainText('Supermarket');

  expect(ada.problems).toEqual([]);
  expect(ben.problems).toEqual([]);
});

test('a pasted Hebrew list, a one-off store and niqqud-blind matching', async ({ browser }) => {
  const ada = await person(browser);
  await createHousehold(ada.page, 'Ada', 'בית');
  await addStarters(ada.page);

  await ada.page.getByRole('link', { name: 'Add item' }).click();
  await ada.page.getByRole('link', { name: 'Paste a list' }).click();
  await ada.page.getByLabel('One item per line').fill('- חלב x2\n- לחם, עגבניות');
  await ada.page.getByRole('button', { name: 'Preview' }).click();
  const preview = ada.page.locator('ul.preview > li');
  await expect(preview).toHaveCount(3);
  await preview.nth(0).getByRole('checkbox', { name: 'Supermarket' }).check();
  await ada.page.getByRole('checkbox', { name: 'Add עגבניות' }).uncheck();
  await ada.page.getByRole('button', { name: 'Add to list (2)' }).click();
  await expect(ada.page.getByRole('status')).toContainText('Added to the list: 2');
  await expect(tile(ada.page, 'All items')).toContainText('To buy: 2');
  await expect(tile(ada.page, 'Supermarket')).toContainText('To buy: 1');

  // Bought, then needed again just this once at the pharmacy.
  await tile(ada.page, 'Supermarket').click();
  await ada.page.getByRole('button', { name: 'Bought חלב' }).click();
  await expect(rows(ada.page)).toHaveCount(0);
  await ada.page.getByRole('link', { name: 'Add item' }).click();
  await ada.page.getByLabel('Item').fill('חָלָב');
  await expect(ada.page.getByText('Already in your items')).toBeVisible();
  await expect(ada.page.getByRole('checkbox', { name: 'Supermarket' })).toBeChecked();
  await ada.page.getByRole('checkbox', { name: 'Supermarket' }).uncheck();
  await ada.page.getByRole('checkbox', { name: 'Pharmacy' }).check();
  await ada.page.getByRole('checkbox', { name: /Only this time/ }).check();
  await ada.page.getByRole('button', { name: 'Add to list', exact: true }).click();
  await expect(ada.page.getByRole('status')).toContainText('Added חָלָב');

  await goHome(ada.page);
  await expect(tile(ada.page, 'Pharmacy')).toContainText('To buy: 1');
  await expect(tile(ada.page, 'Supermarket')).toContainText('To buy: 0');

  // Search ignores niqqud too.
  await ada.page.getByRole('link', { name: 'Add item' }).click();
  await ada.page.getByLabel('Item').fill('לָ');
  await expect(ada.page.getByRole('button', { name: 'Add לחם to the list' })).toBeVisible();

  expect(ada.problems).toEqual([]);
});

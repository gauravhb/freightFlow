import { expect, test } from '@playwright/test';
import { advance, book, post, reset, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, true); });

test('LOC-UI-01 building a delay claim: one row per day with sources and a No movement day', async ({ page }) => {
  await signIn(page);
  await page.goto('/bookings?stage=delivered');
  // The long Khodiyar → Ludhiana run of late November waited at the terminal.
  await page.locator('tbody tr.click', { hasText: 'ICD Khodiyar' }).click();
  await page.getByRole('tab', { name: 'Location history' }).click();
  const rows = page.locator('tbody tr');
  await expect(rows).toHaveCount(13); // 25 Nov → 7 Dec, one row per IST day
  await expect(rows.first()).toContainText('7 Dec 2026');
  await expect(rows.last()).toContainText('25 Nov 2026');
  await expect(page.locator('tbody')).toContainText('Terminal');
  await expect(page.locator('tbody')).toContainText('Rail feed');
  await expect(page.locator('tbody').getByText('No movement', { exact: true }).first()).toBeVisible();
  await expect(page.getByText('Not yet committed')).toHaveCount(0);
});

test('LOC-UI-02 manual update is today\'s latest, committed after 21:00', async ({ page, request }) => {
  await reset(request, false);
  await signIn(page);
  const b = await book(page);
  await advance(request, { minutes: 50, runJobs: false }); // 18:30 IST: the truck is on the road
  await page.goto(`/bookings/${b.id}/loc`);
  await page.getByRole('button', { name: 'Add location' }).click();
  await page.getByLabel('Place').fill('Rewari, Haryana');
  await page.getByLabel('State').selectOption('Haryana');
  await page.getByLabel('PIN code').fill('123401');
  await page.getByLabel('Note').fill('Driver called, on NH-48');
  await page.getByRole('dialog').getByRole('button', { name: 'Add location' }).click();
  const today = page.locator('tbody tr').first();
  await expect(today).toContainText('16 Dec 2026');
  await expect(today).toContainText('Rewari, Haryana');
  await expect(today).toContainText('Not yet committed');

  await advance(request, { hours: 3 }); // past 21:00 IST, the snapshot job commits the day
  await page.reload();
  await expect(page.locator('tbody tr').first()).toContainText('Rewari, Haryana');
  await expect(page.getByText('Not yet committed')).toHaveCount(0);
  await post(page, `/api/v1/bookings/${b.id}/gate-in`); // container moves on the next day
});

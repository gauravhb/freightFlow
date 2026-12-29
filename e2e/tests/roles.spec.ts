import { expect, test } from '@playwright/test';
import { reset, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, true); });

test('AUTH-UI-03 Ops staff day: no Settings, "Admins only" on a direct link, bookings work', async ({ page }) => {
  await signIn(page, 'rahul', 'relink@123');
  await expect(page.locator('.who')).toContainText('Ops staff');
  await expect(page.locator('.nav a', { hasText: 'Settings' })).toHaveCount(0);
  await page.goto('/settings');
  await expect(page.getByText('Admins only.')).toBeVisible();
  await page.locator('.nav a', { hasText: 'Bookings' }).click();
  await page.locator('tbody tr.click').first().click();
  await expect(page.getByRole('tab', { name: 'e-Way Bill' })).toBeVisible();
  await expect(page.getByRole('tab', { name: 'Charges' })).toHaveCount(0);
});

test('AUTH-007 an admin sees Settings', async ({ page }) => {
  await signIn(page);
  await expect(page.locator('.who')).toContainText('Admin');
  await page.locator('.nav a', { hasText: 'Settings' }).click();
  await expect(page.getByRole('heading', { name: 'Settings' })).toBeVisible();
  await expect(page.getByText('Ground rent')).toHaveCount(0);
});

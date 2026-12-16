import { expect, test } from '@playwright/test';
import { reset, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, true); });

test('AUTH-UI-01 start of the day: sign in, see the tenant, sign out', async ({ page }) => {
  await page.goto('/tower');
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByText('Every container, every leg, one record.')).toBeVisible();
  await signIn(page);
  await page.getByRole('link', { name: 'Bookings', exact: true }).click(); // a page with data in the history
  await expect(page.locator('tbody tr.click').first()).toBeVisible();
  await expect(page.locator('.tenant')).toContainText('Relink Logistics');
  await expect(page.locator('.tenant')).toContainText('GSTIN 27AAPCR0094M1ZR');
  await expect(page.locator('.who')).toContainText('Neha Kulkarni');

  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page).toHaveURL(/\/login$/);
  await page.goBack(); // back to the Control tower entry: must not show data
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.locator('.kpi')).toHaveCount(0);
  await expect(page.locator('tbody tr.click')).toHaveCount(0);
  // The session is gone on the server too.
  expect((await page.request.get('/api/v1/bookings')).status()).toBe(401);
});

test('AUTH-UI-01 wrong password is refused with a message', async ({ page }) => {
  await page.goto('/login');
  await page.getByLabel('Username').fill('neha');
  await page.getByLabel('Password').fill('not-the-password');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByRole('alert')).toBeVisible();
  await expect(page).toHaveURL(/\/login$/);
});

test('AUTH-UI-02 on the move: sign in with mobile and OTP', async ({ page, request }) => {
  await page.goto('/login');
  await page.getByRole('tab', { name: 'Mobile & OTP' }).click();
  await page.getByLabel('Mobile number').fill('98200 00001');
  await page.getByRole('button', { name: 'Send OTP' }).click();
  await expect(page.getByLabel('OTP sent by SMS')).toBeVisible();
  const code = (await (await request.get('/api/test/sms/last?mobile=9820000001')).json()).code;
  expect(code).toMatch(/^\d{6}$/);
  await page.getByLabel('OTP sent by SMS').fill(code);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL(/\/tower$/);
  await expect(page.locator('.who')).toContainText('Neha Kulkarni');
});

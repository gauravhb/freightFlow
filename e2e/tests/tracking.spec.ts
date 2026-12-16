import { expect, test } from '@playwright/test';
import { advance, bookOnRail, reset, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, false); });

test('TRK-UI-01 customer checks their container on a phone, without signing in', async ({ page, browser, request }) => {
  await signIn(page);
  const b = await bookOnRail(page);
  await advance(request, { hours: 10 });
  await page.goto(`/bookings/${b.id}/lr`);
  await page.context().grantPermissions(['clipboard-read', 'clipboard-write']);
  await page.getByRole('button', { name: 'Copy tracking link' }).click();
  const link = await page.evaluate(() => navigator.clipboard.readText());
  expect(link).toContain('/t/');

  const phone = await browser.newContext({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });
  const p = await phone.newPage();
  await p.goto(new URL(link).pathname);
  await expect(p.getByRole('heading', { name: 'On the train' })).toBeVisible();
  await expect(p.getByText(/Last seen at/)).toBeVisible();
  await expect(p.getByText('Expected delivery')).toBeVisible();
  const text = await p.locator('body').innerText();
  expect(text).not.toContain('₹');
  expect(text).not.toMatch(/\b\d{2}[A-Z]{5}\d{4}[A-Z]\dZ[0-9A-Z]\b/); // no GSTIN values
  expect(text).not.toContain(b.fnr);
  expect(text).not.toContain('HR 55 AB 1234');
  expect(text).not.toContain('9876543210');
  expect(text).not.toContain('Sign out');
  await phone.close();
});

test('TRK-UI-01 an unknown link says so', async ({ page }) => {
  await page.goto('/t/not-a-real-token');
  await expect(page.getByText('Tracking link not found.')).toBeVisible();
});

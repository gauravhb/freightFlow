import { expect, test } from '@playwright/test';
import { advance, book, bookOnRail, fmtContainer, post, reset, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, false); });

test('SET-UI-01 tightening free time raises Over free time', async ({ page, request }) => {
  await signIn(page);
  const b = await bookOnRail(page); // on rail: never counts as terminal dwell
  const t = await book(page);
  await post(page, `/api/v1/bookings/${t.id}/gate-in`);
  await advance(request, { hours: 30, runJobs: false }); // 30 h at the terminal
  await page.goto('/exceptions');
  await expect(page.getByText('All clear.')).toBeVisible();

  await page.getByRole('link', { name: 'Settings' }).click();
  await page.getByLabel('Terminal free time (hours)').fill('24');
  await page.getByRole('button', { name: 'Save settings' }).click();
  await expect(page.getByText('Settings saved.')).toBeVisible();

  await page.getByRole('link', { name: 'Exceptions' }).click();
  const row = page.locator('.row', { hasText: 'Over free time' });
  await expect(row).toContainText(fmtContainer(t.container));
  await expect(row).toContainText('free time 24h');
  await expect(page.locator('.row', { hasText: fmtContainer(b.container) })).toHaveCount(0);
});

test('SET-UI-01 free time outside 1–720 hours is refused', async ({ page }) => {
  await signIn(page);
  await page.goto('/settings');
  await page.getByLabel('Terminal free time (hours)').fill('0');
  await page.getByRole('button', { name: 'Save settings' }).click();
  await expect(page.getByRole('alert')).toBeVisible();
});

test('SET-UI-02 new terms print on the next LR version only', async ({ page, request }) => {
  await signIn(page);
  const b = await bookOnRail(page);
  await page.goto('/settings');
  await page.getByLabel('LR terms and conditions').fill('New terms: claims within 3 days. Thane jurisdiction.');
  await page.getByRole('button', { name: 'Save settings' }).click();
  await expect(page.getByText('Settings saved.')).toBeVisible();

  await advance(request, { hours: 30 });
  await page.goto(`/bookings/${b.id}`);
  await page.getByRole('button', { name: 'Add last-mile truck' }).click();
  await page.getByLabel('Vehicle number').fill('RJ 20 GA 4411');
  await page.getByLabel('Driver name').fill('Vinod Meena');
  await page.getByLabel('Driver mobile').fill('9812345678');
  await page.getByRole('button', { name: 'Save and revise LR' }).click();
  await page.getByRole('tab', { name: 'LR' }).click();
  await expect(page.locator('.paper')).toContainText('Thane jurisdiction');
  await page.getByRole('button', { name: 'v1.0 · superseded' }).click();
  await expect(page.locator('.paper')).not.toContainText('Thane jurisdiction');
});

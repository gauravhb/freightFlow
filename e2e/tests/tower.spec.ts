import { expect, test } from '@playwright/test';
import { reset, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, true); });

test('TWR-UI-01 morning glance: counters agree with the lists they open', async ({ page }) => {
  await signIn(page);
  await expect(page.getByText('Wed 16 Dec 2026')).toBeVisible();
  const kpi = (label: string) => page.locator('.kpi', { hasText: label }).locator('b');

  const attention = Number(await kpi('Need attention').textContent());
  expect(attention).toBeGreaterThan(0);
  await page.locator('.kpi', { hasText: 'Need attention' }).click();
  await expect(page).toHaveURL(/\/exceptions$/);
  await expect(page.getByText(`${attention} items`)).toBeVisible();
  await expect(page.locator('.nav a', { hasText: 'Exceptions' }).locator('.n')).toHaveText(String(attention));

  await page.goBack();
  const inTransit = Number(await kpi('In transit').textContent());
  await page.locator('.kpi', { hasText: 'In transit' }).click();
  await expect(page.locator('tbody tr.click')).toHaveCount(inTransit);

  await page.goBack();
  const soon = page.locator('section', { hasText: 'e-Way Bills expiring soon' }).locator('.row').first();
  await soon.locator('a.tiny').click();
  await expect(page).toHaveURL(/\/extend$/);
  await expect(page.getByRole('heading', { name: 'Auto-extend' })).toBeVisible();
});

test('TWR-UI-01 stage legend opens the bookings at that stage', async ({ page }) => {
  await signIn(page);
  const legend = page.locator('.sleg a', { hasText: 'On rail' });
  const count = Number(await legend.locator('b').textContent());
  await legend.click();
  await expect(page).toHaveURL(/stage=rail/);
  await expect(page.locator('tbody tr.click')).toHaveCount(count);
});

test('TWR-UI-02 tablet: usable at 1024×768 without horizontal scrolling', async ({ page }) => {
  await page.setViewportSize({ width: 1024, height: 768 });
  await signIn(page);
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  expect(overflow).toBeLessThanOrEqual(0);
  await expect(page.locator('.kpi')).toHaveCount(4);
  await expect(page.getByRole('link', { name: 'New booking' }).first()).toBeVisible();
});

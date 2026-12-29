import { expect, test } from '@playwright/test';
import { advance, book, reset, setClock, signIn } from './support';

test('EXC-UI-01 working the queue: take, file Part B, bulk acknowledge, counts agree', async ({ page, request }) => {
  await reset(request, true);
  await signIn(page);
  const navCount = page.locator('.nav a', { hasText: 'Exceptions' }).locator('.n');
  await expect(navCount).toHaveText('6');
  await page.locator('.nav a', { hasText: 'Exceptions' }).click();

  const rows = page.locator('section .row[data-type]');
  await expect(rows).toHaveCount(6);
  const types = await rows.evaluateAll((els) => els.map((e) => (e as HTMLElement).dataset.type));
  // EXC-005: containers waiting in a terminal are not stale (Dwell covers them); the one stale item is on a truck
  expect(types).toEqual(['PARTB', 'EXPIRING', 'STALE', 'DWELL', 'DWELL', 'DWELL']);
  await expect(rows.first()).toContainText('EWB gap');
  await expect(rows.first()).toContainText(/since .*\(\d+/);

  // EXC-013 take the EWB gap, then fix it
  await rows.first().getByRole('button', { name: 'Take' }).click();
  await expect(rows.first()).toContainText('Neha Kulkarni');
  await rows.first().getByRole('button', { name: 'File Part B' }).click();
  await expect(rows).toHaveCount(5);
  await expect(navCount).toHaveText('5');

  // EXC-015 bulk acknowledge two dwell items
  await page.getByRole('button', { name: /^Dwell/ }).click();
  const dwell = page.locator('section .row[data-type="DWELL"]');
  await dwell.nth(0).getByRole('checkbox').check();
  await dwell.nth(1).getByRole('checkbox').check();
  await expect(page.locator('.bulk')).toContainText('2 selected');
  await page.getByRole('button', { name: 'Acknowledge selected' }).click();
  await expect(dwell).toHaveCount(1);
  await expect(navCount).toHaveText('3');

  // a stale item cannot be acknowledged: it has no checkbox, only Add location
  await page.getByRole('button', { name: /^Location stale/ }).click();
  const stale = page.locator('section .row[data-type="STALE"]').first();
  await expect(stale.getByRole('checkbox')).toHaveCount(0);
  await stale.getByRole('button', { name: 'Add location' }).click();
  await expect(page).toHaveURL(/\/loc$/);

  await page.getByRole('link', { name: 'Control tower' }).click();
  await expect(page.locator('.kpi', { hasText: 'Need attention' }).locator('b')).toHaveText('3');
});

test('EXC-UI-02 night risk: window open with auto-extend off, Extend now clears it', async ({ page, request }) => {
  await reset(request, false);
  await setClock(request, '2026-12-14T06:30:00Z'); // 14 Dec 12:00 IST: the 2-day EWB expires 16 Dec 23:59 IST
  await signIn(page);
  const b = await book(page, { ewb: '612299000008' });
  await page.goto(`/bookings/${b.id}`);
  await page.getByText('Extend this e-Way Bill automatically').click();
  await expect(page.getByText('Auto-extend switched off for this e-Way Bill.')).toBeVisible();

  await setClock(request, '2026-12-16T07:30:00Z'); // 16 Dec 13:00 IST
  await advance(request, { hours: 8 }); // 21:00 IST: the window opened at 15:59 and the engine skipped it
  await page.goto('/exceptions');
  const item = page.locator('section .row[data-type="WINDOW_OFF"]');
  await expect(item).toContainText('Window open, auto-extend off');
  await item.getByRole('button', { name: 'Extend now' }).click();
  await expect(item).toHaveCount(0);

  await page.goto(`/bookings/${b.id}`);
  await expect(page.locator('h3:has-text("Extension log") + div tbody tr')).toContainText('Neha Kulkarni');
});

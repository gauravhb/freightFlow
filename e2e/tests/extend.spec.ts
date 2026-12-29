import { expect, test, type Page } from '@playwright/test';
import { advance, book, failGsp, fmtContainer, post, reset, setClock, signIn, TWO_DAY_EWBS } from './support';

/** A container at the origin terminal whose EWB expires tonight (16 Dec 23:59 IST); clock left at 13:00 IST. */
async function expiringTonight(page: Page, request: Parameters<typeof setClock>[0], ewb: string) {
  await setClock(request, '2026-12-14T06:30:00Z'); // 14 Dec 12:00 IST
  await signIn(page);
  const b = await book(page, { ewb, origin: 'ICD Whitefield', dest: 'Chennai Port', vehicle: 'TN 70 AB 1234' });
  await post(page, `/api/v1/bookings/${b.id}/gate-in`);
  await setClock(request, '2026-12-16T07:30:00Z'); // 16 Dec 13:00 IST, window opens 15:59
  return b;
}

test.beforeEach(async ({ request }) => { await reset(request, false); });

test('EXT-UI-01 night cover: the engine extends an EWB that expires tonight', async ({ page, request }) => {
  const b = await expiringTonight(page, request, TWO_DAY_EWBS[0]);
  const c = fmtContainer(b.container);
  await page.goto('/tower');
  await expect(page.locator('.kpi', { hasText: 'EWB expiring in 24h' }).locator('b')).toHaveText('1');
  const soon = page.locator('section', { hasText: 'e-Way Bills expiring soon' }).locator('.row', { hasText: c });
  await expect(soon).toContainText('16 Dec, 23:59');
  await soon.locator('a.tiny').click();
  await expect(page).toHaveURL(/\/extend$/);
  const row = page.locator('tr[data-booking]', { hasText: c });
  await expect(row).toContainText('Auto-extends from 16 Dec 2026, 15:59');

  await advance(request, { hours: 3 }); // into the window; the engine runs every 15 minutes
  // EXT-003: 340 km rail + 16 km last mile left = 2 more days
  await page.reload();
  await expect(row).toContainText('Extended to 18 Dec 2026, 23:59');
  const log = page.locator('section', { hasText: 'Extension log' }).locator('tbody tr', { hasText: c });
  await expect(log).toContainText('ICD Whitefield');
  await expect(log).toContainText('Auto-extend engine');

  await log.getByRole('link').click();
  await page.getByRole('tab', { name: 'e-Way Bill' }).click();
  const ext = page.locator('h3:has-text("Extension log") + div tbody tr');
  await expect(ext).toHaveCount(1);
  await expect(ext).toContainText('ICD Whitefield');
  await expect(ext).toContainText('18 Dec, 23:59');
});

test('EXT-UI-02 failed extension: Retry from Needs attention clears it', async ({ page, request }) => {
  const b = await expiringTonight(page, request, TWO_DAY_EWBS[1]);
  await failGsp(request, 'EXTEND', 'REJECT', b.ewb);
  await advance(request, { hours: 3 });

  await page.goto('/tower');
  // EXT-008: a failed extension turns "EWB expiring in under 24 h" red, with Retry
  const item = page.locator('.row[data-type="EXPIRING"]').filter({ hasText: fmtContainer(b.container) });
  await expect(item).toContainText('Extension failed');
  await expect(item.locator('.b.r')).toHaveText('EWB expiring in under 24 h');
  // It has also been at the terminal for over 48 h, so Dwell over free time is listed too.
  const count = page.locator('.nav a', { hasText: 'Exceptions' }).locator('.n');
  const before = Number(await count.innerText());
  await item.getByRole('button', { name: 'Retry extension' }).click();
  await expect(item).toHaveCount(0);
  await expect(count).toHaveText(String(before - 1));
  await expect(page.locator('.row', { hasText: 'Dwell over free time' })).toBeVisible();

  await page.goto(`/bookings/${b.id}`);
  await expect(page.locator('h3:has-text("Extension log") + div tbody tr')).toContainText('Neha Kulkarni');
  await expect(page.locator('.stat', { hasText: 'Valid until' })).toContainText('18 Dec, 23:59');
});

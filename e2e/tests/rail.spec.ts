import { expect, test } from '@playwright/test';
import { advance, book, bookOnRail, fmtContainer, fnr, post, reset, rrNo, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, false); });

test('RAIL-UI-01 container goes on the train and shows in the Rail tracker', async ({ page, request }) => {
  await signIn(page);
  const b = await book(page);
  await post(page, `/api/v1/bookings/${b.id}/gate-in`);
  await page.goto(`/bookings/${b.id}/rail`);
  const r = rrNo(), f = fnr();
  await page.getByLabel('RR number (FOIS)').fill('12345');
  await page.getByLabel('FNR').fill(f);
  await page.getByRole('button', { name: 'Link and file Part B' }).click();
  await expect(page.getByRole('alert')).toBeVisible(); // short RR refused
  await page.getByLabel('RR number (FOIS)').fill(r);
  await page.getByRole('button', { name: 'Link and file Part B' }).click();
  await expect(page.locator('.st.c')).toContainText('Rail');
  await expect(page.locator('.kv')).toContainText(f);

  await advance(request, { hours: 10 }); // departs after 6 h, passes the first stations
  await page.getByRole('link', { name: 'Rail tracker' }).click();
  await page.getByLabel('Search rail tracker').fill(f);
  const row = page.locator('tbody tr.click');
  await expect(row).toHaveCount(1);
  await expect(row).toContainText(fmtContainer(b.container));
  await expect(row).toContainText('Running');
  await expect(row.locator('td').nth(4)).not.toContainText('Awaiting first report');
  await expect(row.locator('td').nth(5)).toContainText('Dec');
});

test('RAIL-UI-02 morning rail check: Running, then Arrived with no ETA', async ({ page, request }) => {
  await signIn(page);
  const b = await bookOnRail(page);
  await page.goto('/rail');
  await page.getByRole('button', { name: /^Running/ }).click();
  await expect(page.locator('tbody tr.click', { hasText: fmtContainer(b.container) })).toBeVisible();

  await advance(request, { hours: 30 }); // rake reaches MLGC
  await page.reload();
  await expect(page.getByText('No containers on rail match.')).toBeVisible();
  await page.getByRole('button', { name: /^Arrived/ }).click();
  const row = page.locator('tbody tr.click', { hasText: fmtContainer(b.container) });
  await expect(row).toContainText('Arrived');
  await expect(row.locator('td').nth(5)).toHaveText('—');
  await row.click();
  await expect(page).toHaveURL(new RegExp(`/bookings/${b.id}/rail$`));
  await expect(page.locator('.tl')).toContainText('Arrived MLGC');
});

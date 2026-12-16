import { expect, test } from '@playwright/test';
import { book, failGsp, fmtContainer, fnr, post, reset, rrNo, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, false); });

test('EWB-UI-01 checking a container on rail: Part B history road → rail', async ({ page }) => {
  await signIn(page);
  const b = await book(page);
  await post(page, `/api/v1/bookings/${b.id}/gate-in`);
  const rr = rrNo();
  await page.request.put(`/api/v1/bookings/${b.id}/rail`, { data: { rrNo: rr, fnr: fnr() } });
  await page.goto('/bookings?stage=rail');
  await page.locator('tbody tr.click', { hasText: fmtContainer(b.container) }).click();
  await expect(page.getByRole('tab', { name: 'e-Way Bill' })).toHaveAttribute('aria-selected', 'true');
  const rows = page.locator('h3:has-text("Part B history") + div tbody tr');
  await expect(rows).toHaveCount(2);
  await expect(rows.nth(0)).toContainText('Road');
  await expect(rows.nth(0)).toContainText('HR 55 AB 1234');
  await expect(rows.nth(1)).toContainText('Rail');
  await expect(rows.nth(1)).toContainText(rr);
  await expect(rows.nth(1)).toContainText('Filed');
  await expect(page.locator('.stat', { hasText: 'Valid until' })).toContainText('23:59');
});

test('EWB-UI-02 clearing a Part B gap from the control tower', async ({ page, request }) => {
  await signIn(page);
  const b = await book(page);
  await post(page, `/api/v1/bookings/${b.id}/gate-in`);
  await failGsp(request, 'PARTB', 'REJECT', b.ewb);
  const rr = rrNo();
  await page.request.put(`/api/v1/bookings/${b.id}/rail`, { data: { rrNo: rr, fnr: fnr() } });

  await page.goto('/tower');
  const item = page.locator('.row', { hasText: 'Part B not updated' });
  await expect(item).toContainText(fmtContainer(b.container));
  await item.getByRole('link').click();
  await expect(page.locator('.pbl.r')).toContainText(`Rail · ${rr}`);
  await page.getByRole('button', { name: 'File Part B' }).click();
  await expect(page.locator('.pbl.g')).toContainText(`Rail · ${rr}`);
  await expect(page.locator('h3:has-text("Part B history") + div tbody tr').last()).toContainText('Filed');

  await page.getByRole('link', { name: 'Control tower' }).click();
  await expect(page.locator('.row', { hasText: 'Part B not updated' })).toHaveCount(0);
});

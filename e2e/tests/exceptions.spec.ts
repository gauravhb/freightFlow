import { expect, test } from '@playwright/test';
import { reset, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, true); });

test('EXC-UI-01 working the queue: file Part B, bulk acknowledge, counts agree', async ({ page }) => {
  await signIn(page);
  const navCount = page.locator('.nav a', { hasText: 'Exceptions' }).locator('.n');
  await expect(navCount).toHaveText('5');
  await page.locator('.nav a', { hasText: 'Exceptions' }).click();

  const rows = page.locator('section .row[data-type]');
  await expect(rows).toHaveCount(5);
  const types = await rows.evaluateAll((els) => els.map((e) => (e as HTMLElement).dataset.type));
  expect(types).toEqual(['PARTB', 'EXTFAIL', 'DWELL', 'DWELL', 'DWELL']);

  await rows.first().getByRole('button', { name: 'File Part B' }).click();
  await expect(rows).toHaveCount(4);
  await expect(navCount).toHaveText('4');

  await page.getByRole('button', { name: /^Over free time/ }).click();
  const dwell = page.locator('section .row[data-type="DWELL"]');
  await dwell.nth(0).getByRole('checkbox').check();
  await dwell.nth(1).getByRole('checkbox').check();
  await expect(page.locator('.bulk')).toContainText('2 selected');
  await page.getByRole('button', { name: 'Acknowledge selected' }).click();
  await expect(dwell).toHaveCount(1);
  await expect(navCount).toHaveText('2');

  await page.getByRole('link', { name: 'Control tower' }).click();
  await expect(page.locator('.kpi', { hasText: 'Need attention' }).locator('b')).toHaveText('2');
  await expect(page.locator('section', { hasText: 'Needs attention' }).locator('.row')).toHaveCount(2);
});

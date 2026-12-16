import { expect, test } from '@playwright/test';
import { advance, bookOnRail, fmtContainer, reset, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, false); });

test('LR-UI-01 sending the LR to a customer: no rail info, PDF named after the LR', async ({ page }) => {
  await signIn(page);
  const b = await bookOnRail(page);
  await page.goto('/bookings');
  await page.getByRole('link', { name: b.lrNo }).click();
  const paper = page.locator('.paper');
  await expect(paper).toContainText('LORRY RECEIPT');
  await expect(paper).toContainText('Leg 1 · first mile');
  await expect(paper).toContainText('FREIGHT · ROAD');
  await expect(paper).toContainText('₹13,500'); // road legs only: 6,700 + 6,800
  await expect(paper).not.toContainText(b.rr);
  await expect(paper).not.toContainText(b.fnr);
  await expect(paper).not.toContainText('₹23,800'); // rail freight never on the LR
  await expect(paper.locator('.qr img')).toBeVisible();

  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('link', { name: 'Download PDF' }).click()]);
  expect(dl.suggestedFilename()).toBe(`${b.lrNo.replaceAll('/', '-')}.pdf`);
  const bytes = await (await dl.createReadStream()).toArray();
  expect(Buffer.concat(bytes).subarray(0, 5).toString()).toBe('%PDF-');
});

test('LR-UI-02 last-mile truck makes v1.1; v1.0 shows SUPERSEDED and to be assigned', async ({ page, request }) => {
  await signIn(page);
  const b = await bookOnRail(page);
  await advance(request, { hours: 30 });
  await page.goto(`/bookings/${b.id}`);
  await page.getByRole('button', { name: 'Add last-mile truck' }).click();
  await page.getByLabel('Vehicle number').fill('RJ 20 GA 4411');
  await page.getByLabel('Driver name').fill('Vinod Meena');
  await page.getByLabel('Driver mobile').fill('9812345678');
  await page.getByRole('button', { name: 'Save and revise LR' }).click();
  await page.getByRole('tab', { name: 'LR' }).click();

  await expect(page.getByRole('button', { name: 'v1.1 · current' })).toBeVisible();
  await expect(page.locator('.paper')).toContainText('RJ 20 GA 4411');
  await expect(page.locator('.stamp')).toHaveCount(0);

  await page.getByRole('button', { name: 'v1.0 · superseded' }).click();
  await expect(page.locator('.stamp')).toHaveText('SUPERSEDED');
  await expect(page.locator('.paper')).toContainText('To be assigned');
  await expect(page.locator('.paper')).not.toContainText('RJ 20 GA 4411');
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('link', { name: 'Download PDF' }).click()]);
  expect(dl.suggestedFilename()).toBe(`${b.lrNo.replaceAll('/', '-')}-v1.0.pdf`);
  await expect(page.getByRole('heading', { name: fmtContainer(b.container) })).toBeVisible();
});

test('LR-UI-03 print shows only the LR document', async ({ page }) => {
  await signIn(page);
  const b = await bookOnRail(page);
  await page.goto(`/bookings/${b.id}/lr`);
  await expect(page.locator('.paper')).toBeVisible();
  await page.evaluate(() => { (window as unknown as { print: () => void }).print = () => { document.body.dataset.printed = 'yes'; }; });
  await page.getByRole('button', { name: 'Print' }).click();
  await expect(page.locator('body')).toHaveAttribute('data-printed', 'yes');

  await page.emulateMedia({ media: 'print' });
  await expect(page.locator('.paper')).toBeVisible();
  await expect(page.locator('.side')).toBeHidden();
  await expect(page.locator('.tabs')).toBeHidden();
  await expect(page.getByRole('link', { name: 'Download PDF' })).toBeHidden();
});

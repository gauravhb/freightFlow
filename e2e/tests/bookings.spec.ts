import { expect, test } from '@playwright/test';
import { advance, book, containerNo, fmtContainer, post, reset, rrNo, fnr, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, false); });

test('BKG-UI-01 booking a new container from the EWB to LR v1.0', async ({ page }) => {
  await signIn(page);
  await page.getByRole('link', { name: 'New booking' }).last().click();
  await expect(page).toHaveURL(/\/new$/);
  await page.getByLabel('EWB number (12 digits)').fill('6122 2503 1188');
  await page.getByRole('button', { name: 'Fetch e-Way Bill' }).click();
  await expect(page.getByText('You are the transporter')).toBeVisible();
  await expect(page.locator('.kv')).toContainText('Consignor');
  await expect(page.locator('.kv')).toContainText('INV/26-27/');

  const c = containerNo('MSKU');
  await page.getByLabel('Container number').fill(c);
  await page.getByLabel('Seal number').fill('SL7781234');
  await page.getByLabel('Gross weight (t)').fill('21.5');
  await page.getByLabel('Origin terminal').selectOption('DLIB');
  await page.getByLabel('Destination terminal').selectOption('MLGC');
  await page.getByLabel('First mile ₹').fill('6700');
  await page.getByLabel('Rail ₹').fill('23800');
  await page.getByLabel('Last mile ₹').fill('6800');
  await expect(page.getByLabel('All-in door to door')).toHaveValue('₹37,300');
  await page.getByLabel('Vehicle number').fill('HR 55 AB 1234');
  await page.getByLabel('Driver name').fill('Ramesh Yadav');
  await page.getByLabel('Driver mobile').fill('9876543210');
  await page.getByRole('button', { name: 'Create booking and issue LR' }).click();

  await expect(page).toHaveURL(/\/bookings\/\d+\/lr$/);
  await expect(page.getByRole('heading', { name: fmtContainer(c) })).toBeVisible();
  await expect(page.getByRole('button', { name: 'v1.0 · current' })).toBeVisible();
  await expect(page.locator('.paper')).toContainText('RLM/26-27/MMB/000001');
  await expect(page.locator('.pbl.g')).toContainText('Road · HR 55 AB 1234');

  await page.getByLabel('Search').fill(c);
  await page.getByLabel('Search').press('Enter');
  await expect(page.locator('tbody tr.click')).toHaveCount(1);
  await expect(page.locator('tbody tr.click')).toContainText(fmtContainer(c));
  await expect(page.locator('tbody tr.click')).toContainText('First mile');
});

test('BKG-UI-01 an invalid container number is refused before anything is saved', async ({ page }) => {
  await signIn(page);
  await page.goto('/new');
  await page.getByLabel('EWB number (12 digits)').fill('612225031188');
  await page.getByRole('button', { name: 'Fetch e-Way Bill' }).click();
  await page.getByLabel('Container number').fill('MSKU1234560');
  await page.getByRole('button', { name: 'Create booking and issue LR' }).click();
  await expect(page.getByRole('alert')).toContainText('Container number is not valid');
  await page.goto('/bookings');
  await expect(page.getByText('No bookings match.')).toBeVisible();
});

test('BKG-UI-02 wrong transporter blocks the booking', async ({ page }) => {
  await signIn(page);
  await page.goto('/new');
  await page.getByRole('button', { name: /other transporter/ }).click();
  const note = page.locator('.note.r');
  await expect(note).toContainText('is not the assigned transporter');
  await expect(note).toContainText('27AAPCR0094M1ZR');
  await expect(page.getByText('Blocked')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Create booking and issue LR' })).toHaveCount(0);
});

test('BKG-UI-03 following a container from first mile to delivery', async ({ page, request }) => {
  await signIn(page);
  const b = await book(page);
  await page.goto('/bookings');
  await page.locator('tbody tr.click', { hasText: fmtContainer(b.container) }).click();
  await expect(page.locator('.st.c')).toContainText('First mile');

  await page.getByRole('button', { name: 'Record gate-in' }).click();
  await expect(page.locator('.st.c')).toContainText('Origin terminal');

  await page.getByRole('button', { name: 'Enter RR / FNR' }).click();
  await expect(page).toHaveURL(/\/rail$/);
  await page.getByLabel('RR number (FOIS)').fill(rrNo());
  await page.getByLabel('FNR').fill(fnr());
  await page.getByRole('button', { name: 'Link and file Part B' }).click();
  await expect(page.locator('.st.c')).toContainText('Rail');
  await expect(page.locator('.pbl.g')).toContainText('Rail ·');

  await advance(request, { hours: 30 }); // rake departs and reaches MLGC on the mock feed
  await page.reload();
  await expect(page.locator('.st.c')).toContainText('Dest. terminal');

  await page.getByRole('button', { name: 'Add last-mile truck' }).click();
  await page.getByLabel('Vehicle number').fill('RJ 20 GA 4411');
  await page.getByLabel('Driver name').fill('Vinod Meena');
  await page.getByLabel('Driver mobile').fill('9812345678');
  await page.getByRole('button', { name: 'Save and revise LR' }).click();
  await expect(page.locator('.st.c')).toContainText('Last mile');
  await page.getByRole('tab', { name: 'LR' }).click();
  await expect(page.getByRole('button', { name: 'v1.1 · current' })).toBeVisible();

  await page.getByRole('button', { name: 'Mark delivered' }).click();
  await page.getByLabel('Received by').fill('Consignee store');
  await page.getByRole('dialog').getByRole('button', { name: 'Mark delivered' }).click();
  await expect(page.locator('.st.d')).toHaveCount(6);
  await expect(page.locator('.docs')).toContainText('Closed');

  await page.getByRole('link', { name: 'Control tower' }).click();
  await expect(page.locator('.kpi', { hasText: 'In transit' }).locator('b')).toHaveText('0');
});

test('BKG-UI-04 shortcuts: LR and RR links open their tabs, reload keeps the tab', async ({ page }) => {
  await signIn(page);
  const b = await book(page);
  await post(page, `/api/v1/bookings/${b.id}/gate-in`);
  const rr = rrNo();
  await page.request.put(`/api/v1/bookings/${b.id}/rail`, { data: { rrNo: rr, fnr: fnr() } });
  await page.goto('/bookings');
  await page.getByRole('link', { name: b.lrNo }).click();
  await expect(page).toHaveURL(new RegExp(`/bookings/${b.id}/lr$`));
  await expect(page.getByRole('tab', { name: 'LR' })).toHaveAttribute('aria-selected', 'true');
  await expect(page.locator('.paper')).toBeVisible();

  await page.goBack();
  await page.getByRole('link', { name: `RR ${rr}` }).click();
  await expect(page).toHaveURL(new RegExp(`/bookings/${b.id}/rail$`));
  await page.reload();
  await expect(page.getByRole('tab', { name: 'Rail' })).toHaveAttribute('aria-selected', 'true');
  await expect(page.locator('.kv')).toContainText(rr);
});

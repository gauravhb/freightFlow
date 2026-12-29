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

/** An eT-RR-like PDF, printed by the browser (the real sample eT-RR is not yet available). */
async function etRrPdf(page: import('@playwright/test').Page, rr: string, fnrNo: string, containers: string[]) {
  const p = await page.context().newPage();
  const rows = containers.map((c, i) => `<tr><td>${i + 1}</td><td>${c}</td><td>40</td></tr>`).join('');
  await p.setContent(`<h3>INDIAN RAILWAYS - ELECTRONIC TRANSMITTED RAILWAY RECEIPT (eT-RR)</h3>
    <p>RR No: ${rr}</p><p>RR Date: 16-12-2026</p><p>FNR No: ${fnrNo}</p><p>From Station: DLIB</p><p>To Station: MLGC</p>
    <table><tr><th>Sl</th><th>Container No</th><th>Size</th></tr>${rows}</table>`);
  const pdf = await p.pdf();
  await p.close();
  return pdf;
}

test('RAIL-UI-03 loading a rake from the eT-RR: 2 matched, 1 unmatched, confirm links both', async ({ page }) => {
  await signIn(page);
  const a = await book(page), b = await book(page);
  await post(page, `/api/v1/bookings/${a.id}/gate-in`);
  await post(page, `/api/v1/bookings/${b.id}/gate-in`);
  const r = rrNo(), f = fnr();
  const pdf = await etRrPdf(page, r, f, [a.container, b.container, 'MSKU1234565']);

  await page.locator('.nav a', { hasText: 'Rail tracker' }).click();
  await page.locator('input[type=file]').setInputFiles({ name: `eT-RR ${r}.pdf`, mimeType: 'application/pdf', buffer: pdf });
  const card = page.locator('section[aria-label="eT-RR preview"]');
  await expect(card).toContainText(`RR number${r}`);
  await expect(card).toContainText('2 matched · 0 already linked · 1 not matched');
  await expect(card.locator('tr[data-status="UNMATCHED"]')).toContainText('MSKU 123456 5');
  await card.getByRole('button', { name: 'Link 2 and file Part B' }).click();
  await expect(card.locator('tr[data-status="LINKED"]')).toHaveCount(2);

  for (const m of [a, b]) {
    const row = page.locator('tbody tr.click', { hasText: fmtContainer(m.container) });
    await expect(row).toContainText('Running');
    await expect(row).toContainText(`RR ${r}`);
  }
  await page.goto(`/bookings/${a.id}/ewb`);
  const last = page.locator('h3:has-text("Part B history") + div tbody tr').last();
  await expect(last).toContainText('Rail');
  await expect(last).toContainText(`FDLIB${r}`);
  await expect(last).toContainText('Filed');
});

test('RAIL-UI-04 station update by phone: Passed Kota with a new ETA, then Arrived', async ({ page }) => {
  await signIn(page);
  const b = await bookOnRail(page);
  await page.goto(`/bookings/${b.id}/rail`);
  await page.getByRole('button', { name: 'Add station event' }).click();
  const dlg = page.getByRole('dialog', { name: 'Add station event' });
  await dlg.getByLabel('Station').fill('Kota');
  await dlg.getByLabel('Event').selectOption('Passed');
  await dlg.getByLabel('New ETA (optional)').fill('2026-12-17T18:00');
  await dlg.getByRole('button', { name: 'Add event' }).click();
  await expect(page.locator('.tl')).toContainText('Passed Kota');
  await expect(page.locator('.tl')).toContainText('Manual · Neha Kulkarni');

  await page.locator('.nav a', { hasText: 'Rail tracker' }).click();
  const row = page.locator('tbody tr.click', { hasText: fmtContainer(b.container) });
  await expect(row.locator('td').nth(4)).toContainText('Kota');
  await expect(row.locator('td').nth(5)).toContainText('17 Dec, 18:00');

  await row.click();
  await page.getByRole('button', { name: 'Add station event' }).click();
  await dlg.getByLabel('Station').fill('MLGC');
  await dlg.getByLabel('Event').selectOption('Arrived');
  await dlg.getByRole('button', { name: 'Add event' }).click();
  await expect(page.locator('.st.c')).toContainText('Dest. terminal');
  await expect(page.getByRole('button', { name: 'Add last-mile truck' })).toBeVisible();
});

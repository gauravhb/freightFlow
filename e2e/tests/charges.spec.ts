import { expect, test } from '@playwright/test';
import { reset, signIn } from './support';

test.beforeEach(async ({ request }) => { await reset(request, true); });

test('CHG-UI-01 before billing: delivered container shows freight split, ground rent days and total', async ({ page }) => {
  await signIn(page);
  await page.goto('/bookings?stage=delivered');
  await page.locator('tbody tr.click', { hasText: 'ICD Khodiyar' }).click();
  await page.getByRole('tab', { name: 'Charges' }).click();
  const legs = page.locator('table').first();
  await expect(legs).toContainText('First mile');
  await expect(legs).toContainText('Rail');
  await expect(legs).toContainText('Last mile');
  await expect(legs).toContainText('All-in door to door');
  const gr = page.locator('h3:has-text("Ground rent") + div tbody');
  await expect(gr).toContainText('ICD Khodiyar');
  await expect(gr).toContainText('ICD Ludhiana');
  await expect(gr).toContainText('Total with ground rent');
  await expect(page.getByText('Charges are final after delivery.')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Edit freight' })).toHaveCount(0);
});

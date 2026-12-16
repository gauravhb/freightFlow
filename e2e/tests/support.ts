import { expect, type APIRequestContext, type Page } from '@playwright/test';

/** Test-only controls exposed by the backend's e2e profile (backend testsupport/TestController). */
export const T0 = '2026-12-16T12:10:00Z'; // 16 Dec 2026, 17:40 IST

export async function reset(request: APIRequestContext, seed = false) {
  const r = await request.post('/api/test/reset', { data: { seed } });
  expect(r.ok()).toBeTruthy();
}

/** Moves the test clock; the scheduled jobs run every 15 minutes on the way, as in production. */
export async function advance(request: APIRequestContext, a: { hours?: number; minutes?: number; runJobs?: boolean }) {
  const r = await request.post('/api/test/clock/advance', { data: a });
  expect(r.ok()).toBeTruthy();
  return r.json();
}

export async function setClock(request: APIRequestContext, at: string) {
  expect((await request.post('/api/test/clock', { data: { at } })).ok()).toBeTruthy();
}

export async function failGsp(request: APIRequestContext, op: 'FETCH' | 'PARTB' | 'EXTEND', kind: 'TRANSIENT' | 'REJECT', ewbNo?: string, times = 1) {
  expect((await request.post('/api/test/gsp/fail', { data: { op, kind, times, ewbNo } })).ok()).toBeTruthy();
}

export async function job(request: APIRequestContext, name: 'auto-extend' | 'part-b-retry' | 'rail-poll' | 'snapshot') {
  expect((await request.post(`/api/test/jobs/${name}`, { data: {} })).ok()).toBeTruthy();
}

/** Signs Neha in through the login screen and waits for the Control tower. */
export async function signIn(page: Page, username = 'neha', password = 'relink@123') {
  await page.goto('/login');
  await page.getByLabel('Username').fill(username);
  await page.getByLabel('Password').fill(password);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL(/\/tower$/);
  await expect(page.getByRole('heading', { name: 'Control tower' })).toBeVisible();
}

// ---------- data helpers (the API the UI uses, through the signed-in page) ----------

let n = 0;
export const ewbNo = () => `6122${String(Date.now() % 1e6).padStart(6, '0')}${String(++n % 100).padStart(2, '0')}`;

/** ISO 6346 container number with a valid check digit. */
export function containerNo(prefix = 'TGHU') {
  const six = String(Math.floor(Math.random() * 1e6)).padStart(6, '0');
  const s = prefix + six;
  const letterValue: Record<string, number> = {};
  for (let c = 65, x = 10; c <= 90; c++) { if (x % 11 === 0) x++; letterValue[String.fromCharCode(c)] = x++; }
  const v = (c: string) => (/\d/.test(c) ? Number(c) : letterValue[c]);
  let sum = 0;
  for (let i = 0; i < 10; i++) sum += v(s[i]) * 2 ** i;
  return s + String((sum % 11) % 10);
}

export const fmtContainer = (c: string) => `${c.slice(0, 4)} ${c.slice(4, 10)} ${c.slice(10)}`;

export interface Made { id: number; container: string; ewb: string; lrNo: string; trackingUrl: string; token: string }

export async function book(page: Page, o: Partial<{ origin: string; dest: string; vehicle: string; ewb: string }> = {}): Promise<Made> {
  const ewb = o.ewb ?? ewbNo();
  const container = containerNo();
  const r = await page.request.post('/api/v1/bookings', {
    data: {
      ewbNo: ewb, containerNo: container, containerSize: '40', sealNo: 'SL1234567', grossWeightTonnes: 21.5,
      originTerminal: o.origin ?? 'DLIB', destTerminal: o.dest ?? 'MLGC', paymentMode: 'PAID',
      freightFirstMile: 6700, freightRail: 23800, freightLastMile: 6800,
      vehicle: o.vehicle ?? 'HR55AB1234', driver: 'Ramesh Yadav', driverMobile: '9876543210',
    },
  });
  expect(r.status(), await r.text()).toBe(201);
  const d = await r.json();
  return { id: d.booking.id, container, ewb, lrNo: d.lr.lrNo, trackingUrl: d.trackingUrl, token: d.booking.trackingToken };
}

export async function post(page: Page, url: string, data: unknown = {}) {
  const r = await page.request.post(url, { data });
  expect(r.ok(), await r.text()).toBeTruthy();
  return r.json();
}

export async function put(page: Page, url: string, data: unknown) {
  const r = await page.request.put(url, { data });
  expect(r.ok(), await r.text()).toBeTruthy();
  return r.json();
}

let rr = 0;
export const rrNo = () => `28${String(Date.now() % 1e5).padStart(5, '0')}${String(++rr % 100).padStart(2, '0')}`;
export const fnr = () => `2612${String(Date.now() % 1e5).padStart(5, '0')}${String(rr % 100).padStart(2, '0')}`;

/** Booking at the origin terminal, then on a rake. */
export async function bookOnRail(page: Page) {
  const b = await book(page);
  await post(page, `/api/v1/bookings/${b.id}/gate-in`);
  const r = rrNo(), f = fnr();
  await put(page, `/api/v1/bookings/${b.id}/rail`, { rrNo: r, fnr: f });
  return { ...b, rr: r, fnr: f };
}

/** Mock EWB numbers on the 400 km route (2 days' validity): created on 14 Dec, they expire 16 Dec 23:59 IST. */
export const TWO_DAY_EWBS = ['612299000008', '612299000013', '612299000022', '612299000027'];

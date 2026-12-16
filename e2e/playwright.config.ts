import { defineConfig } from '@playwright/test';

// One backend, one database, one movable clock: journeys run one after another.
export default defineConfig({
  testDir: './tests',
  fullyParallel: false,
  workers: 1,
  timeout: 60_000,
  expect: { timeout: 10_000 },
  reporter: [['list']],
  use: {
    baseURL: process.env.FF_BASE_URL ?? 'http://localhost:8080',
    viewport: { width: 1360, height: 900 },
    trace: 'off',
    acceptDownloads: true,
  },
});

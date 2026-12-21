import { defineConfig, devices } from '@playwright/test';

export function resolveE2ePort(raw: string | undefined): number {
  if (raw === undefined) {
    return 5173;
  }

  const port = Number(raw);
  if (!Number.isInteger(port) || port < 1 || port > 65535 || raw.trim() === '') {
    throw new Error('WHARTONTO_E2E_PORT must be an integer from 1 through 65535');
  }

  return port;
}

export function resolveReuseExistingServer(raw: string | undefined): boolean {
  if (raw === undefined) {
    return true;
  }

  if (raw === 'true') {
    return true;
  }

  if (raw === 'false') {
    return false;
  }

  throw new Error('WHARTONTO_E2E_REUSE_EXISTING_SERVER must be literal true or false');
}

const e2ePort = resolveE2ePort(process.env.WHARTONTO_E2E_PORT);
const reuseExistingServer = resolveReuseExistingServer(
  process.env.WHARTONTO_E2E_REUSE_EXISTING_SERVER
);
const serverUrl = `http://127.0.0.1:${e2ePort}`;

export default defineConfig({
  testDir: './tests/e2e',
  timeout: 30000,
  use: {
    baseURL: serverUrl,
    ...devices['Desktop Chrome']
  },
  webServer: {
    command: `npm run dev -- --host 127.0.0.1 --port ${e2ePort} --strictPort`,
    url: serverUrl,
    reuseExistingServer,
    timeout: 120000
  }
});

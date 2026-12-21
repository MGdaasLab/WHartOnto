import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { afterEach, describe, expect, it, vi } from 'vitest';

const originalPort = process.env.WHARTONTO_E2E_PORT;
const originalReuse = process.env.WHARTONTO_E2E_REUSE_EXISTING_SERVER;

async function loadConfig(port?: string, reuse?: string) {
  vi.resetModules();

  if (port === undefined) {
    delete process.env.WHARTONTO_E2E_PORT;
  } else {
    process.env.WHARTONTO_E2E_PORT = port;
  }

  if (reuse === undefined) {
    delete process.env.WHARTONTO_E2E_REUSE_EXISTING_SERVER;
  } else {
    process.env.WHARTONTO_E2E_REUSE_EXISTING_SERVER = reuse;
  }

  return import('./playwright.config');
}

afterEach(() => {
  if (originalPort === undefined) {
    delete process.env.WHARTONTO_E2E_PORT;
  } else {
    process.env.WHARTONTO_E2E_PORT = originalPort;
  }

  if (originalReuse === undefined) {
    delete process.env.WHARTONTO_E2E_REUSE_EXISTING_SERVER;
  } else {
    process.env.WHARTONTO_E2E_REUSE_EXISTING_SERVER = originalReuse;
  }
});

describe('Playwright server isolation', () => {
  it('keeps direct developer defaults', async () => {
    const { default: config, resolveE2ePort, resolveReuseExistingServer } = await loadConfig();

    expect(resolveE2ePort(undefined)).toBe(5173);
    expect(resolveReuseExistingServer(undefined)).toBe(true);
    expect(config.use?.baseURL).toBe('http://127.0.0.1:5173');
    expect(config.webServer).toMatchObject({
      url: 'http://127.0.0.1:5173',
      reuseExistingServer: true
    });
  });

  it('applies repository check overrides to one shared server URL and command', async () => {
    const { default: config } = await loadConfig('15173', 'false');

    expect(config.use?.baseURL).toBe('http://127.0.0.1:15173');
    expect(config.webServer).toMatchObject({
      command: 'npm run dev -- --host 127.0.0.1 --port 15173 --strictPort',
      url: 'http://127.0.0.1:15173',
      reuseExistingServer: false
    });
  });

  it.each(['0', '65536', 'abc', ''])('rejects invalid E2E port %j', async (raw) => {
    const { resolveE2ePort } = await loadConfig();

    expect(() => resolveE2ePort(raw)).toThrow(/WHARTONTO_E2E_PORT/);
  });

  it.each(['TRUE', 'FALSE', '1', 'yes', ''])('rejects invalid reuse value %j', async (raw) => {
    const { resolveReuseExistingServer } = await loadConfig();

    expect(() => resolveReuseExistingServer(raw)).toThrow(
      /WHARTONTO_E2E_REUSE_EXISTING_SERVER/
    );
  });

  it('wires repository checks through the scoped isolated environment defaults', () => {
    const checkScript = readFileSync(resolve(process.cwd(), '../../scripts/check.ps1'), 'utf8');
    const helperScript = readFileSync(
      resolve(process.cwd(), '../../scripts/playwright-check-environment.ps1'),
      'utf8'
    );

    expect(checkScript).toMatch(
      /\.\s+["']\$PSScriptRoot\\playwright-check-environment\.ps1["']/
    );
    expect(checkScript).toMatch(
      /Invoke-WithPlaywrightCheckEnvironment\s*\{[\s\S]*?Invoke-CheckedCommand[\s\S]*?test:e2e[\s\S]*?\}/
    );
    expect(helperScript).toMatch(
      /Name\s*=\s*'WHARTONTO_E2E_PORT';\s*Default\s*=\s*'15173'/
    );
    expect(helperScript).toMatch(
      /Name\s*=\s*'WHARTONTO_E2E_REUSE_EXISTING_SERVER';\s*Default\s*=\s*'false'/
    );
  });
});

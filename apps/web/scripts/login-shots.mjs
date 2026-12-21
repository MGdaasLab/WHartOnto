import { chromium } from '@playwright/test';
import { mkdirSync } from 'node:fs';
import { join } from 'node:path';

const BASE = 'http://localhost:5174';
const OUT = join(process.cwd(), '..', '..', 'docs', 'superpowers', 'specs', 'assets', 'ui-refresh');
mkdirSync(OUT, { recursive: true });

const browser = await chromium.launch();
const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1 });
const page = await ctx.newPage();
page.on('pageerror', (e) => console.log('[pageerror]', e.message));

for (const theme of ['light', 'dark']) {
  await page.addInitScript((t) => localStorage.setItem('whartonto.theme', t), theme);
  await page.goto(BASE + '/');
  await page.waitForSelector('.login-card input[name="username"]', { timeout: 15000 });
  await page.waitForTimeout(600);
  const file = join(OUT, `${theme}-login.png`);
  await page.screenshot({ path: file });
  console.log('saved', file);
}

// 窄屏：品牌区收起
await page.setViewportSize({ width: 900, height: 900 });
await page.waitForTimeout(400);
const narrow = join(OUT, 'light-login-narrow.png');
await page.screenshot({ path: narrow });
console.log('saved', narrow);

await browser.close();

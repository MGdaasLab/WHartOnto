import { chromium } from '@playwright/test';
import { mkdirSync } from 'node:fs';
import { join } from 'node:path';

const BASE = 'http://localhost:5174';
const OUT = join(process.cwd(), '..', '..', 'docs', 'superpowers', 'specs', 'assets', 'ui-refresh');
mkdirSync(OUT, { recursive: true });

const browser = await chromium.launch();
const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } });
const page = await ctx.newPage();
page.on('pageerror', (e) => console.log('[pageerror]', e.message));

await page.goto(BASE + '/');
await page.getByLabel('用户名').fill('admin');
await page.getByRole('textbox', { name: '密码' }).fill('admin');
await page.getByRole('button', { name: '登录' }).click();
await page.waitForSelector('.sidebar', { timeout: 15000 });

for (const theme of ['light', 'dark']) {
  await page.evaluate((t) => localStorage.setItem('whartonto.theme', t), theme);
  await page.goto(BASE + '/');
  await page.waitForSelector('.home-hero', { timeout: 15000 });
  await page.waitForTimeout(700);
  await page.screenshot({ path: join(OUT, `${theme}-shell-home.png`) });
  // 用户下拉展开态
  await page.getByRole('button', { name: /用户菜单/ }).click();
  await page.waitForTimeout(300);
  await page.screenshot({ path: join(OUT, `${theme}-shell-usermenu.png`) });
  await page.keyboard.press('Escape');
  await page.getByRole('button', { name: /用户菜单/ }).click();
  console.log('saved', theme);
}

// 窄屏（顶栏折叠）
await page.evaluate(() => localStorage.setItem('whartonto.theme', 'light'));
await page.setViewportSize({ width: 1000, height: 800 });
await page.goto(BASE + '/ontology');
await page.waitForSelector('.canvas-view, .canvas-page', { timeout: 15000 });
await page.waitForTimeout(500);
await page.screenshot({ path: join(OUT, 'light-shell-1000.png') });
console.log('saved narrow');
await browser.close();

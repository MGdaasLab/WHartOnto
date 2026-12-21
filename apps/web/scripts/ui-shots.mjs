import { chromium } from '@playwright/test';
import { mkdirSync } from 'node:fs';
import { join } from 'node:path';

const BASE = process.env.BASE_URL ?? 'http://localhost:5174';
const OUT = join(process.cwd(), '..', '..', 'docs', 'superpowers', 'specs', 'assets', 'ui-refresh');
mkdirSync(OUT, { recursive: true });

const PAGES = [
  { name: 'login', path: '/', ready: 'form' },
  { name: 'home', path: '/', ready: '.home-hero' },
  { name: 'ontology', path: '/ontology', ready: '.canvas-view, .canvas-page, .react-flow' },
  { name: 'object-explorer', path: '/object-sets', ready: '.object-explorer-page, .page-stack, .content-card' },
  { name: 'action-types', path: '/action-types', ready: '.content-card, .tab-row' },
  { name: 'data-sources', path: '/data-sources', ready: '.data-source-detail, .content-card, .page-stack' }
];

async function shoot(page, name) {
  const file = join(OUT, `${name}.png`);
  await page.waitForTimeout(600);
  await page.screenshot({ path: file, fullPage: false });
  console.log('saved', file);
}

const browser = await chromium.launch();
const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1 });
const page = await ctx.newPage();
page.on('pageerror', (e) => console.log('[pageerror]', e.message));

await page.goto(BASE);
await page.getByLabel('用户名').fill('admin');
await page.getByRole('textbox', { name: '密码' }).fill('admin');
await page.getByRole('button', { name: '登录' }).click();
await page.waitForURL((u) => !u.pathname.startsWith('/login'), { timeout: 15000 }).catch(() => {});
await page.waitForSelector('.sidebar', { timeout: 15000 });

for (const theme of ['light', 'dark']) {
  await page.evaluate((t) => localStorage.setItem('whartonto.theme', t), theme);
  for (const p of PAGES) {
    if (p.name === 'login') continue;
    await page.goto(BASE + p.path);
    await page.waitForSelector(p.ready, { timeout: 15000 }).catch(() => console.log('[timeout]', p.name));
    await shoot(page, `${theme}-${p.name}`);
  }
}

await browser.close();

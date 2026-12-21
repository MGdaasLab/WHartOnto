import { chromium } from '@playwright/test';
import { join } from 'node:path';

const BASE = 'http://localhost:5174';
const OUT = join(process.cwd(), '..', '..', 'docs', 'superpowers', 'specs', 'assets', 'ui-refresh');

const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
await page.addInitScript(() => localStorage.setItem('whartonto.theme', 'light'));
await page.goto(BASE + '/');
const username = page.locator('.login-card input[name="username"]');
await username.waitFor({ timeout: 15000 });
await username.fill('zhangqian');
await page.locator('.login-card input[name="password"]').fill('secret12');

// 量一下图标右边缘 vs 文字起点，确认没有重叠
const metrics = await page.evaluate(() => {
  const input = document.querySelector('.login-card input[name="username"]');
  const icon = document.querySelector('.login-card .login-input-wrap .login-input-icon');
  const cs = getComputedStyle(input);
  const ir = input.getBoundingClientRect();
  const xr = icon.getBoundingClientRect();
  return {
    paddingLeft: cs.paddingLeft,
    minHeight: cs.minHeight,
    borderRadius: cs.borderRadius,
    iconRight: Math.round(xr.right - ir.left),
    textStart: Math.round(ir.left + parseFloat(cs.paddingLeft) - ir.left)
  };
});
console.log(JSON.stringify(metrics));

const card = page.locator('.login-card');
await card.screenshot({ path: join(OUT, 'light-login-filled.png') });
console.log('saved light-login-filled.png');
await browser.close();

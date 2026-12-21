import { chromium } from "playwright";

const launchOptions = process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH
  ? { executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH }
  : {};
const browser = await chromium.launch(launchOptions);
const page = await browser.newPage();
const logs = [];
page.on("console", (msg) => logs.push(`[${msg.type()}] ${msg.text()}`));
page.on("pageerror", (err) => logs.push(`[pageerror] ${err.message}`));

await page.goto("http://localhost:8901/", { waitUntil: "networkidle" });
await page.waitForTimeout(1500);

const status = await page.textContent("#proc-status");
const stageHtml = await page.evaluate(() => document.getElementById("stage-1")?.innerHTML.length ?? 0);
const svgCount = await page.evaluate(() => document.querySelectorAll("svg").length);
const noteCount = await page.evaluate(() => document.querySelectorAll(".wt-note").length);
const kpiCards = await page.evaluate(() => document.querySelectorAll(".wt-kpi-card").length);

console.log("proc-status:", status?.trim());
console.log("stage html bytes:", stageHtml);
console.log("svg count:", svgCount);
console.log("disclosure notes:", noteCount);
console.log("kpi cards:", kpiCards);
if (logs.length) console.log("console:\n" + logs.join("\n").slice(0, 3000));

const ok = status?.includes("processed") && svgCount >= 2 && noteCount >= 2 && kpiCards >= 2;
await browser.close();
console.log(ok ? "\nE2E PASS" : "\nE2E FAIL");
process.exit(ok ? 0 : 1);

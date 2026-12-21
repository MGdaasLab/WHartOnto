#!/usr/bin/env node
/**
 * UTF-8 守卫：扫出被 Windows PowerShell 5.1 搞坏的文件。
 *
 * 背景：本机 shell 是 Windows PowerShell 5.1（非 pwsh 7），
 *   - Get-Content 不带 -Encoding 时按系统 ANSI（gb2312/cp936）解码，
 *     所以读 UTF-8 文件直接变乱码；
 *   - Set-Content -Encoding UTF8 写出来带 BOM。
 * 一次 Get-Content | Set-Content 往返 = 双重编码 + BOM，中文全毁。
 *
 * 用法：
 *   node scripts/check-encoding.mjs                # 扫默认目录
 *   node scripts/check-encoding.mjs docs apps/web/src
 *   node scripts/check-encoding.mjs docs/demo/x.html
 *
 * 退出码 1 表示有问题（可直接挂进 CI / check.ps1）。
 */
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative, resolve, extname } from 'node:path';

const ROOT = process.cwd();
const DEFAULT_TARGETS = ['docs', 'apps/web/src', 'services/api/src', 'scripts', 'README.md', 'AGENTS.md', 'CLAUDE.md'];
const TEXT_EXT = new Set([
  '.md', '.html', '.htm', '.css', '.js', '.mjs', '.cjs', '.ts', '.tsx', '.jsx',
  '.json', '.java', '.xml', '.yml', '.yaml', '.sql', '.ps1', '.sh', '.txt', '.csv',
]);
const SKIP_DIR = new Set([
  'node_modules', 'target', 'dist', 'build', 'coverage', '.git', 'test-results',
  'playwright-report', 'out', '.idea', '.vscode', '_shots', 'superpowers',
]);
// UTF-8 字节被当成 GBK 解码后最常出现的字，正常中文文档里几乎不会出现
const MOJIBAKE_TOKENS = ['锟斤拷', '锛', '銆', '鍦', '鐨', '鏄', '鍜', '浣', '鐢', '鑳', '鏂', '绫', '鍒', '鐐'];
const MOJIBAKE_THRESHOLD = 3;

const targets = process.argv.slice(2).length ? process.argv.slice(2) : DEFAULT_TARGETS;

// 已知损坏、待修复的文件（每行一个相对路径，# 后面是原因）。命中的只提示、不判失败。
const ALLOWLIST_FILE = join(ROOT, 'scripts', 'encoding-allowlist.txt');
let allow = new Set();
try {
  allow = new Set(
    readFileSync(ALLOWLIST_FILE, 'utf8')
      .split(/\r?\n/)
      .map((l) => l.split('#')[0].trim().replace(/\\/g, '/'))
      .filter(Boolean),
  );
} catch {
  /* 没有豁免清单也照常跑 */
}

function walk(target, out) {
  let st;
  try {
    st = statSync(target);
  } catch {
    return out;
  }
  if (st.isFile()) {
    if (TEXT_EXT.has(extname(target).toLowerCase())) out.push(target);
    return out;
  }
  for (const name of readdirSync(target)) {
    if (SKIP_DIR.has(name)) continue;
    walk(join(target, name), out);
  }
  return out;
}

const files = [...new Set(targets.flatMap((t) => walk(t, [])))];
const problems = [];
const strict = new TextDecoder('utf-8', { fatal: true });
let scanned = 0;

const SELF = resolve(ROOT, 'scripts', 'check-encoding.mjs');

for (const file of files) {
  if (resolve(file) === SELF) continue; // 本脚本里就写着乱码样例，跳过自己
  const buf = readFileSync(file);
  if (buf.length === 0) continue;
  if (buf.includes(0)) continue; // 二进制
  scanned++;

  const issues = [];

  try {
    strict.decode(buf);
  } catch {
    issues.push('invalid-utf8（不是合法 UTF-8，可能已被转成别的编码）');
  }

  const bom = buf[0] === 0xef && buf[1] === 0xbb && buf[2] === 0xbf;
  if (bom) issues.push('bom（UTF-8 BOM；本仓库约定不带 BOM，多半是 PowerShell Set-Content 写的）');

  const text = buf.toString('utf8');
  if (text.includes('\uFFFD')) issues.push(`replacement-char（U+FFFD x${(text.match(/\uFFFD/g) || []).length}，有字节已丢失）`);

  const hits = MOJIBAKE_TOKENS.reduce((n, t) => n + (text.split(t).length - 1), 0);
  if (hits >= MOJIBAKE_THRESHOLD) {
    const first = text.search(new RegExp(MOJIBAKE_TOKENS.filter((t) => text.includes(t)).map((t) => t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')).join('|')));
    const sample = text.slice(Math.max(0, first - 20), first + 30).replace(/\s+/g, ' ');
    issues.push(`mojibake（双编码痕迹 x${hits}，例：…${sample}…）`);
  }

  if (issues.length) {
    const rel = relative(ROOT, file).replace(/\\/g, '/') || file;
    problems.push({ file: rel, issues, allowed: allow.has(rel) });
  }
}

const blocking = problems.filter((p) => !p.allowed);
const exempted = problems.filter((p) => p.allowed);

if (exempted.length) {
  console.log(`已豁免 ${exempted.length} 个已知损坏文件（见 scripts/encoding-allowlist.txt）：`);
  for (const p of exempted) console.log(`  · ${p.file} — ${p.issues.length} 项问题`);
}

if (blocking.length === 0) {
  console.log(`OK · ${scanned} 个文本文件均为 UTF-8 无 BOM`);
  process.exit(0);
}

console.error(`发现 ${blocking.length} 个文件编码异常（共扫 ${scanned} 个）：`);
for (const p of blocking) {
  console.error(`\n  ${p.file}`);
  for (const i of p.issues) console.error(`    - ${i}`);
}
console.error(`
修复思路：
  · 带 BOM / 只是 BOM：用 node 或编辑器重存为 UTF-8（无 BOM）
  · invalid-utf8 或 mojibake：内容已丢字节，只能从备份/版本库还原后重做改动
  · 以后改文本：用 node 脚本，或 PowerShell 里
      $t = [IO.File]::ReadAllText($path)
      [IO.File]::WriteAllText($path, $t, (New-Object System.Text.UTF8Encoding($false)))
    不要用 Get-Content / Set-Content 往返非 ASCII 文本。`);
process.exit(1);

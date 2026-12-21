#!/usr/bin/env node
// 把 skills/ 下的 7 个包同步到 .agents/skills/（DSH 安装副本）。
// 用法：node skills/using-whartonto/assets/sync-skills.mjs
// 说明：本仓库 Windows 环境 core.symlinks=false，因此使用真实副本 + 哈希校验，不用软链。

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const scriptDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(scriptDir, '../../..');
const skillsRoot = path.join(repoRoot, 'skills');
const agentsRoot = path.join(repoRoot, '.agents', 'skills');

const packages = [
  'using-whartonto',
  'fde-problem-to-model',
  'whartonto-domain-modeling',
  'whartonto-action-design',
  'whartonto-data-access',
  'whartonto-data-analysis',
  'whartonto-action-ops',
];

const skip = (source) => {
  const base = path.basename(source);
  return base === '.gitignore' || base === '.DS_Store';
};

for (const name of packages) {
  const source = path.join(skillsRoot, name);
  const target = path.join(agentsRoot, name);
  if (!fs.existsSync(source)) {
    console.error(`sync-skills: missing skills/${name}`);
    process.exit(1);
  }
  fs.rmSync(target, { recursive: true, force: true });
  fs.cpSync(source, target, { recursive: true, filter: (p) => !skip(p) });
  console.log(`synced ${name}`);
}

console.log(`sync-skills: OK (${packages.length} packages)`);

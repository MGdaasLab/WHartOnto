#!/usr/bin/env node
// 校验 skills/ 目录、路由表、README 包表、.agents/skills 安装副本四方一致。
// 用法：node skills/using-whartonto/assets/verify-routing.mjs

import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const scriptDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(scriptDir, '../../..');
const skillsRoot = path.join(repoRoot, 'skills');
const agentsRoot = path.join(repoRoot, '.agents', 'skills');
const routerName = 'using-whartonto';

const packages = [
  'using-whartonto',
  'fde-problem-to-model',
  'whartonto-domain-modeling',
  'whartonto-action-design',
  'whartonto-data-access',
  'whartonto-data-analysis',
  'whartonto-action-ops',
];

const errors = [];

function read(p) {
  return fs.readFileSync(p, 'utf8');
}

function frontmatterOf(text) {
  const match = text.match(/^---\r?\n([\s\S]*?)\r?\n---/);
  return match ? match[1] : null;
}

function listFiles(root) {
  const files = [];
  const walk = (dir, prefix = '') => {
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      if (entry.name === '.gitignore' || entry.name === '.DS_Store') continue;
      const rel = prefix ? `${prefix}/${entry.name}` : entry.name;
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) walk(full, rel);
      else if (entry.isFile()) files.push(rel);
    }
  };
  walk(root);
  return files.sort();
}

function hashFile(file) {
  let buffer = fs.readFileSync(file);
  if (/\.(md|json|mjs|js|html|css|txt)$/i.test(file)) {
    const normalized = buffer.toString('utf8').replace(/\r\n/g, '\n');
    buffer = Buffer.from(normalized, 'utf8');
  }
  return crypto.createHash('sha256').update(buffer).digest('hex');
}

const readmePath = path.join(skillsRoot, 'README.md');
if (!fs.existsSync(readmePath)) {
  errors.push('skills/README.md 不存在');
}
const readme = fs.existsSync(readmePath) ? read(readmePath) : '';

let routerSkill = '';
const routerSkillPath = path.join(skillsRoot, routerName, 'SKILL.md');
if (fs.existsSync(routerSkillPath)) {
  routerSkill = read(routerSkillPath);
} else {
  errors.push(`路由技能缺失: skills/${routerName}/SKILL.md`);
}

for (const name of packages) {
  const dir = path.join(skillsRoot, name);
  const skillPath = path.join(dir, 'SKILL.md');

  if (!fs.existsSync(dir)) {
    errors.push(`skills/${name}: 目录不存在`);
    continue;
  }
  if (!fs.existsSync(skillPath)) {
    errors.push(`skills/${name}: SKILL.md 不存在`);
    continue;
  }

  const text = read(skillPath);
  const fm = frontmatterOf(text);
  if (!fm) {
    errors.push(`skills/${name}: 缺少 frontmatter`);
  } else {
    const nameMatch = fm.match(/^name:\s*(.+)$/m);
    if (!nameMatch) {
      errors.push(`skills/${name}: frontmatter 缺少 name`);
    } else if (nameMatch[1].trim() !== name) {
      errors.push(`skills/${name}: frontmatter name=${nameMatch[1].trim()} 与目录不一致`);
    }
    const descMatch = fm.match(/^description:\s*/m);
    if (!descMatch) {
      errors.push(`skills/${name}: frontmatter 缺少 description`);
    } else if (!fm.includes('Use when')) {
      errors.push(`skills/${name}: description 未以 "Use when" 说明触发条件`);
    }
  }

  if (!readme.includes(`\`${name}\``)) {
    errors.push(`skills/README.md: 包表缺少 \`${name}\``);
  }

  if (name !== routerName && !routerSkill.includes(`\`${name}\``)) {
    errors.push(`skills/${routerName}/SKILL.md: 路由表缺少 \`${name}\``);
  }

  const installed = path.join(agentsRoot, name);
  const installedSkill = path.join(installed, 'SKILL.md');
  if (!fs.existsSync(installedSkill)) {
    errors.push(`.agents/skills/${name}: 安装副本缺失（运行同步后再校验）`);
  } else {
    const installedFm = frontmatterOf(read(installedSkill));
    const installedName = installedFm ? installedFm.match(/^name:\s*(.+)$/m) : null;
    if (!installedName || installedName[1].trim() !== name) {
      errors.push(`.agents/skills/${name}: 安装副本 frontmatter name 不一致`);
    }

    const sourceFiles = listFiles(dir);
    const installedFiles = listFiles(installed);
    for (const rel of sourceFiles) {
      if (!installedFiles.includes(rel)) {
        errors.push(`.agents/skills/${name}/${rel}: 安装副本缺少文件（运行 sync-skills.mjs）`);
      } else if (hashFile(path.join(dir, rel)) !== hashFile(path.join(installed, rel))) {
        errors.push(`.agents/skills/${name}/${rel}: 内容与 skills/ 不一致（运行 sync-skills.mjs）`);
      }
    }
    for (const rel of installedFiles) {
      if (!sourceFiles.includes(rel)) {
        errors.push(`.agents/skills/${name}/${rel}: 安装副本多出文件（运行 sync-skills.mjs）`);
      }
    }
  }
}

if (errors.length) {
  console.error(`verify-routing: FAILED (${errors.length})`);
  for (const error of errors) console.error(`- ${error}`);
  process.exit(1);
}

console.log(`verify-routing: OK (${packages.length} packages)`);

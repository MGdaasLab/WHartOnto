import { expect, test, type Page } from '@playwright/test';

const adminPermissions = [
  'PROJECT_READ',
  'MEMBER_READ',
  'MEMBER_MANAGE',
  'AUDIT_READ',
  'ONTOLOGY_READ',
  'ONTOLOGY_EDIT',
  'ONTOLOGY_BRANCH_WRITE',
  'ONTOLOGY_PROPOSAL_SUBMIT',
  'ONTOLOGY_PROPOSAL_REVIEW',
  'ONTOLOGY_PUBLISH',
  'OBJECT_EXPLORE',
  'ANALYTICS_READ'
];

const project = {
  id: 'p1',
  code: 'general-ops',
  name: '通用经营项目',
  status: 'ACTIVE',
  role: 'PROJECT_ADMIN',
  permissions: adminPermissions
};

const user = {
  id: 'u1',
  username: 'admin',
  displayName: '平台管理员',
  email: 'admin@local'
};

type Branch = {
  id: string;
  projectId: string;
  name: string;
  baseVersionNo: number;
  status: string;
  createdAt: string;
  updatedAt: string;
};

type Commit = {
  id: string;
  projectId: string;
  branchId: string;
  commitNo: number;
  title: string;
  diffJson: string;
  createdAt: string;
};

type Proposal = {
  id: string;
  projectId: string;
  branchId: string;
  title: string;
  status: string;
  diffJson: string;
  createdAt: string;
  updatedAt: string;
};

test('login, create a branch canvas change, and publish a merge proposal', async ({ page }) => {
  const { requests } = await stubOntologyApi(page);
  await loginAsAdmin(page);

  await page.getByRole('link', { name: /本体建模/ }).click();
  await page.getByRole('button', { name: '打开变更工作流' }).click();
  await page.getByRole('button', { name: '新建分支' }).click();
  await expect(page.getByText('feature/new-ontology')).toBeVisible();

  await page.getByRole('button', { name: '对象类型' }).click();
  await expect(page.getByRole('heading', { name: '新建对象类型' })).toBeVisible();
  await page.getByLabel('对象类型名称').fill('资产');
  await page.getByLabel('标识符').fill('asset');
  await page.getByRole('button', { name: '保存对象类型' }).click();
  await expect(page.getByText('资产').first()).toBeVisible();

  await page.getByRole('tab', { name: '工作区' }).click();
  await expect(page.getByText('新增对象：资产')).toBeVisible();

  await page.getByRole('tab', { name: '提交' }).click();
  await page.getByLabel('提交标题').fill('新增资产节点');
  await page.getByRole('button', { name: '创建 commit' }).click();
  await expect(page.getByText(/#1 新增资产节点/)).toBeVisible();

  await page.getByRole('tab', { name: '合并提案' }).click();
  await page.getByLabel('提案标题').fill('合并资产模型');
  await page.getByRole('button', { name: '创建提案' }).click();
  await expect(page.getByText('DRAFT', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: '提交评审' }).click();
  await expect(page.getByText('SUBMITTED', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: '批准' }).click();
  await expect(page.getByText('APPROVED', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: '发布' }).click();
  await expect.poll(() => requests.some((request) => request.method === 'POST' && request.path === '/projects/p1/ontology/proposals/pr1/publish')).toBe(true);
  await expect(page.getByText('MERGED')).toBeVisible();
});

test('commits canvas changes before leaving the ontology page', async ({ page }) => {
  const { commits } = await stubOntologyApi(page, { seedBranch: true });
  await loginAsAdmin(page);

  await page.getByRole('link', { name: /本体建模/ }).click();
  await page.getByRole('button', { name: '打开变更工作流' }).click();
  await page.getByText('feature/new-ontology', { exact: true }).click();
  await page.getByRole('button', { name: '对象类型' }).click();
  await page.getByLabel('对象类型名称').fill('待提交对象');
  await page.getByLabel('标识符').fill('pending_object');
  await page.getByRole('button', { name: '保存对象类型' }).click();

  await page.getByRole('link', { name: /工作台/ }).click();
  await expect(page.getByRole('dialog', { name: '未提交的建模变更' })).toBeVisible();
  await page.getByLabel('提交标题').fill('离开前提交对象模型');
  await page.getByRole('button', { name: '提交并继续' }).click();

  await expect.poll(() => commits[0]?.title).toBe('离开前提交对象模型');
  await expect(page.getByRole('heading', { name: '工作台' })).toBeVisible();
});

async function loginAsAdmin(page: Page) {
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'WHartOnto' })).toBeVisible();
  await page.getByLabel('用户名').fill('admin');
  await page.getByRole('textbox', { name: '密码' }).fill('admin');
  await page.getByRole('button', { name: '登录' }).click();

  await expect(page.getByRole('heading', { name: '工作台' })).toBeVisible();
  await expect(page.getByRole('combobox', { name: '当前项目' })).toHaveValue('p1');
}

async function stubOntologyApi(page: Page, options: { seedBranch?: boolean } = {}) {
  const branches: Branch[] = options.seedBranch ? [createBranch()] : [];
  const commits: Commit[] = [];
  const proposals: Proposal[] = [];
  const requests: Array<{ method: string; path: string }> = [];

  let authenticated = false;

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace('/api/v1', '');
    const method = request.method();
    requests.push({ method, path });

    async function ok(data: unknown) {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data, timestamp: '2026-07-02T00:00:00' })
      });
    }

    async function unauthorized() {
      await route.fulfill({
        status: 401,
        contentType: 'application/json',
        body: JSON.stringify({
          success: false,
          data: null,
          errorCode: 'AUTH_SESSION_INVALID',
          message: 'Authentication session is invalid',
          timestamp: '2026-07-02T00:00:00'
        })
      });
    }

    if (method === 'GET' && path === '/auth/config') {
      await ok({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      return;
    }
    if (method === 'POST' && path === '/auth/session') {
      authenticated = true;
      await ok({ user, systemRole: 'SYSTEM_ADMIN', systemPermissions: [], projects: [project] });
      return;
    }
    if (method === 'GET' && path === '/auth/me') {
      if (!authenticated) {
        await unauthorized();
        return;
      }
      await ok({ user, systemRole: 'SYSTEM_ADMIN', systemPermissions: [], projects: [project] });
      return;
    }
    if (method === 'GET' && path === '/system/menu-items') {
      await ok([
        { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
        { itemKey: 'canvas', label: '本体建模', path: '/ontology', iconKey: 'canvas', groupKey: 'modeling', groupLabel: '建模', groupSortOrder: 30, enabled: true, fixed: true, sortOrder: 20 }
      ]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/members') {
      await ok([{ id: 'm1', projectId: 'p1', userId: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local', role: 'PROJECT_ADMIN' }]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/audit-events') {
      await ok([]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types') {
      await ok([]);
      return;
    }
    if (method === 'GET' && /\/projects\/p1\/ontology\/object-types\/[^/]+\/properties/.test(path)) {
      await ok([]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/link-types') {
      await ok([]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/canvas-layout') {
      await ok({ projectId: 'p1', layoutJson: '{"nodes":[],"edges":[],"viewport":{"x":0,"y":0,"zoom":1}}' });
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/versions/latest') {
      await ok({ id: 'v0', projectId: 'p1', versionNo: proposals.some((proposal) => proposal.status === 'PUBLISHED') ? 1 : 0, schemaSnapshot: '{}', publishedAt: '2026-07-02T00:00:00' });
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/branches') {
      await ok(branches);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/ontology/branches') {
      const body = request.postDataJSON();
      const branch = createBranch(body.name);
      branches.splice(0, branches.length, branch);
      await ok(branch);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/branches/b1/commits') {
      await ok(commits);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/ontology/branches/b1/commits') {
      const body = request.postDataJSON();
      const commit = {
        id: 'c1',
        projectId: 'p1',
        branchId: 'b1',
        commitNo: 1,
        title: body.title,
        diffJson: body.diffJson,
        createdAt: '2026-07-02T00:01:00'
      };
      commits.splice(0, commits.length, commit);
      await ok(commit);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/proposals') {
      await ok(proposals);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/ontology/branches/b1/proposal') {
      const body = request.postDataJSON();
      branches[0].status = 'SUBMITTED';
      const proposal = {
        id: 'pr1',
        projectId: 'p1',
        branchId: 'b1',
        title: body.title,
        status: 'DRAFT',
        diffJson: commits[0]?.diffJson ?? '{"changes":[]}',
        createdAt: '2026-07-02T00:02:00',
        updatedAt: '2026-07-02T00:02:00'
      };
      proposals.splice(0, proposals.length, proposal);
      await ok(proposal);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/ontology/proposals/pr1/submit') {
      proposals[0].status = 'SUBMITTED';
      await ok(proposals[0]);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/ontology/proposals/pr1/approve') {
      proposals[0].status = 'APPROVED';
      await ok(proposals[0]);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/ontology/proposals/pr1/publish') {
      proposals[0].status = 'PUBLISHED';
      branches[0].status = 'MERGED';
      await ok({ id: 'v1', projectId: 'p1', versionNo: 1, schemaSnapshot: commits[0]?.diffJson ?? '{}', publishedAt: '2026-07-02T00:03:00' });
      return;
    }

    await ok([]);
  });

  return { branches, commits, proposals, requests };
}

function createBranch(name = 'feature/new-ontology'): Branch {
  return {
    id: 'b1',
    projectId: 'p1',
    name,
    baseVersionNo: 0,
    status: 'OPEN',
    createdAt: '2026-07-02T00:00:00',
    updatedAt: '2026-07-02T00:00:00'
  };
}

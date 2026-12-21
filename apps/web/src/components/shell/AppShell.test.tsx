import { cleanup, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { SystemPermission } from '../../api/types';
import { projectAccess, renderWithProviders } from '../../test/testUtils';
import { AppShell } from './AppShell';

const currentUser = { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' };

function renderShell(systemPermissions: SystemPermission[], initialRoute = '/') {
  return renderWithProviders(
    <AppShell
      projects={[projectAccess()]}
      selectedProjectId="p1"
      selectedProject={projectAccess()}
      currentUser={currentUser}
      systemPermissions={systemPermissions}
      menuItems={[]}
      onProjectChange={vi.fn()}
      onCreateProject={vi.fn()}
      onOpenProfile={vi.fn()}
      onLogout={vi.fn()}
    />,
    { initialEntries: [initialRoute] }
  );
}

/** 侧边栏分组容器：分组标题按钮与其条目同处 .nav-group 内 */
function groupOf(label: string) {
  return screen.getByRole('button', { name: `折叠${label}菜单` }).closest('.nav-group') as HTMLElement;
}

describe('AppShell system admin group', () => {
  afterEach(() => {
    cleanup();
  });

  it('places the oauth clients entry inside the system admin group', () => {
    renderShell(['SYSTEM_OAUTH_CLIENT_READ']);

    expect(within(groupOf('系统管理')).getByRole('link', { name: 'OAuth 应用' }))
      .toHaveAttribute('href', '/system/oauth-clients');
  });

  it('no longer lists the oauth clients entry under the project admin group', () => {
    renderShell(['SYSTEM_OAUTH_CLIENT_READ', 'SYSTEM_USER_READ', 'SYSTEM_MENU_READ']);

    expect(within(groupOf('管理')).queryByRole('link', { name: 'OAuth 应用' })).not.toBeInTheDocument();
  });

  it('hides the oauth clients entry without read permission', () => {
    renderShell(['SYSTEM_USER_READ']);

    expect(screen.queryByRole('link', { name: 'OAuth 应用' })).not.toBeInTheDocument();
  });

  it('titles the header with the relocated oauth clients entry', () => {
    renderShell(['SYSTEM_OAUTH_CLIENT_READ'], '/system/oauth-clients');

    expect(screen.getByRole('heading', { level: 1, name: 'OAuth 应用' })).toBeInTheDocument();
  });

  it('titles detail routes with the owning module instead of the 工作台 fallback', () => {
    renderShell([], '/action-runs/run-1');

    expect(screen.getByRole('heading', { level: 1, name: '动作管理' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { level: 1, name: '工作台' })).not.toBeInTheDocument();
  });

  it('shows the current positioning in the sidebar brand area', () => {
    renderShell([]);

    expect(screen.getByText('企业级智能业务本体平台')).toBeInTheDocument();
  });

  it('navigates to the ontology page when clicking the topbar search trigger', async () => {
    renderShell([]);

    await userEvent.click(screen.getByRole('button', { name: /搜索实体、关系、Action 或规则/ }));
    expect(screen.getByRole('heading', { level: 1, name: '本体建模' })).toBeInTheDocument();
  });
});

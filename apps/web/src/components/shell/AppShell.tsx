import { useQuery } from '@tanstack/react-query';
import { Outlet, useLocation } from 'react-router-dom';
import { api } from '../../api/client';
import type { MenuItem, ProjectAccess, SystemPermission, UserSummary } from '../../api/types';
import { groupMenuItems, normalizeMenuItems, type MenuGroup, type NormalizedMenuItem } from '../../navigation/menu';
import { MainHeader } from './MainHeader';
import { Sidebar } from './Sidebar';

interface AppShellProps {
  projects: ProjectAccess[];
  selectedProjectId?: string;
  selectedProject?: ProjectAccess;
  currentUser?: UserSummary;
  systemPermissions?: SystemPermission[];
  menuItems: MenuItem[];
  onProjectChange: (projectId: string) => void;
  onCreateProject: () => void;
  onOpenProfile: () => void;
  onLogout: () => void;
}

export function AppShell({
  projects,
  selectedProjectId,
  selectedProject,
  currentUser,
  systemPermissions = [],
  menuItems,
  onProjectChange,
  onCreateProject,
  onOpenProfile,
  onLogout
}: AppShellProps) {
  const location = useLocation();
  const projectId = selectedProjectId;
  const normalizedMenu = normalizeMenuItems(menuItems, selectedProject?.permissions);
  const systemMenuGroups = buildSystemMenuGroups(systemPermissions);
  const menuGroups = [...groupMenuItems(normalizedMenu), ...systemMenuGroups];
  const activeItems = [...normalizedMenu, ...systemMenuGroups.flatMap((group) => group.items)];
  const activeItem = activeItems.find((item) => item.routePath === location.pathname);
  const headerTitle = resolveHeaderTitle(location.pathname, activeItem?.label);
  const navBadges = useNavBadges(projectId, menuGroups);

  return (
    <div className="app">
      <MainHeader
        title={headerTitle}
        projects={projects}
        selectedProjectId={selectedProjectId}
        currentUser={currentUser}
        onProjectChange={onProjectChange}
        onCreateProject={onCreateProject}
        onOpenProfile={onOpenProfile}
        onLogout={onLogout}
      />
      <div className="app-workspace">
        <Sidebar menuGroups={menuGroups} navBadges={navBadges} />
        <main className="main">
          <div className="main-body">
            <Outlet />
          </div>
        </main>
      </div>
    </div>
  );
}

/** 导航数量标：只对菜单里实际出现的项发请求，用真实接口的条数，不展示虚构指标。 */
function useNavBadges(projectId: string | undefined, menuGroups: MenuGroup[]): Record<string, string | number> {
  const visibleKeys = new Set(menuGroups.flatMap((group) => group.items.map((item) => item.itemKey)));
  const enabled = (key: string) => Boolean(projectId) && visibleKeys.has(key);
  const objectTypes = useQuery({
    queryKey: ['nav-badge', 'object-types', projectId],
    queryFn: () => api.objectTypes(projectId!),
    enabled: enabled('canvas'),
    staleTime: 60_000
  });
  const actionTypes = useQuery({
    queryKey: ['nav-badge', 'action-types', projectId],
    queryFn: () => api.actionTypes(projectId!, { page: 0, size: 1 }),
    enabled: enabled('action-types'),
    staleTime: 60_000
  });
  const dataSources = useQuery({
    queryKey: ['nav-badge', 'data-sources', projectId],
    queryFn: () => api.dataSources(projectId!),
    enabled: enabled('data-sources'),
    staleTime: 60_000
  });

  const badges: Record<string, string | number> = {};
  if (objectTypes.data) badges.canvas = objectTypes.data.length;
  if (dataSources.data) badges['data-sources'] = dataSources.data.length;
  if (actionTypes.data) badges['action-types'] = actionTypes.data.totalElements;
  return badges;
}

/** 详情类路由不在侧边菜单里，按所属模块给标题，避免顶栏落到「工作台」兜底。 */
const DETAIL_ROUTE_TITLES: Array<{ pattern: RegExp; title: string }> = [
  { pattern: /^\/action-runs\//, title: '动作管理' }
];

export function resolveHeaderTitle(pathname: string, activeLabel?: string): string {
  if (pathname.startsWith('/profile')) return '个人设置';
  const detail = DETAIL_ROUTE_TITLES.find((entry) => entry.pattern.test(pathname));
  if (detail) return detail.title;
  return activeLabel ?? '工作台';
}

function buildSystemMenuGroups(systemPermissions: SystemPermission[]): MenuGroup[] {
  const canReadUsers = systemPermissions.includes('SYSTEM_USER_READ') || systemPermissions.includes('SYSTEM_USER_MANAGE');
  const canReadMenu = systemPermissions.includes('SYSTEM_MENU_READ') || systemPermissions.includes('SYSTEM_MENU_MANAGE');
  const canReadOauthClients = systemPermissions.includes('SYSTEM_OAUTH_CLIENT_READ');

  const items: NormalizedMenuItem[] = [];

  if (canReadUsers) {
    items.push({
      itemKey: 'system-users',
      label: '用户管理',
      path: '/system/users',
      iconKey: 'shield',
      groupKey: 'system',
      groupLabel: '系统管理',
      groupSortOrder: 900,
      enabled: true,
      fixed: true,
      sortOrder: 10,
      routePath: '/system/users'
    });
  }

  if (canReadMenu) {
    items.push({
      itemKey: 'system-menu-settings',
      label: '菜单设置',
      path: '/system/menu',
      iconKey: 'menu',
      groupKey: 'system',
      groupLabel: '系统管理',
      groupSortOrder: 900,
      enabled: true,
      fixed: true,
      sortOrder: 20,
      routePath: '/system/menu'
    });
  }

  if (canReadOauthClients) {
    items.push({
      itemKey: 'system-oauth-clients',
      label: 'OAuth 应用',
      path: '/system/oauth-clients',
      iconKey: 'key',
      groupKey: 'system',
      groupLabel: '系统管理',
      groupSortOrder: 900,
      enabled: true,
      fixed: true,
      sortOrder: 30,
      routePath: '/system/oauth-clients'
    });
  }

  if (!items.length) {
    return [];
  }

  return [{
    key: 'system',
    label: '系统管理',
    sortOrder: 900,
    items: items.sort((a, b) => a.sortOrder - b.sortOrder || a.itemKey.localeCompare(b.itemKey))
  }];
}

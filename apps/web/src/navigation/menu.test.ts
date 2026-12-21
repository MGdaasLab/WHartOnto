import { describe, expect, it } from 'vitest';
import type { MenuItem } from '../api/types';
import { adminPermissions, readOnlyPermissions } from '../test/testUtils';
import { fallbackMenuItems, groupMenuItems, normalizeMenuItems, normalizeRoutePath } from './menu';

describe('menu normalization', () => {
  it('groups menu items by prototype metadata and sort order', () => {
    const items: MenuItem[] = [
      {
        itemKey: 'canvas',
        label: '本体建模',
        path: '/ontology/canvas',
        iconKey: 'canvas',
        groupKey: 'modeling',
        groupLabel: '建模',
        groupSortOrder: 30,
        enabled: true,
        fixed: true,
        sortOrder: 10
      },
      {
        itemKey: 'home',
        label: '工作台',
        path: '/home',
        iconKey: 'home',
        groupKey: 'overview',
        groupLabel: '概览',
        groupSortOrder: 10,
        enabled: true,
        fixed: true,
        sortOrder: 10
      }
    ];

    expect(groupMenuItems(normalizeMenuItems(items))).toEqual([
      {
        key: 'overview',
        label: '概览',
        sortOrder: 10,
        items: [expect.objectContaining({ itemKey: 'home', routePath: '/' })]
      },
      {
        key: 'modeling',
        label: '建模',
        sortOrder: 30,
        items: [expect.objectContaining({ itemKey: 'canvas', routePath: '/ontology' })]
      }
    ]);
  });

  it('maps legacy icon and missing group fields into stable defaults', () => {
    const [item] = normalizeMenuItems([
      {
        itemKey: 'members',
        label: '成员管理',
        path: '/members',
        icon: 'member',
        enabled: true,
        fixed: true,
        sortOrder: 30
      }
    ]);

    expect(item.iconKey).toBe('users');
    expect(item.groupKey).toBe('admin');
    expect(item.groupLabel).toBe('管理');
    expect(item.groupSortOrder).toBe(50);
  });

  it('normalizes prototype paths to React routes', () => {
    expect(normalizeRoutePath('/home')).toBe('/');
    expect(normalizeRoutePath('/ontology/canvas')).toBe('/ontology');
    expect(normalizeRoutePath('/menu-settings')).toBe('/menu');
    expect(normalizeRoutePath('/ai-platform')).toBe('/ai/providers');
    expect(normalizeRoutePath('/audit-events')).toBe('/audit');
  });

  it('groups the action-types item into modeling and hides the legacy actions item', () => {
    const normalized = normalizeMenuItems([
      {
        itemKey: 'action-types',
        label: '动作管理',
        path: '/action-types',
        iconKey: 'action',
        enabled: true,
        fixed: false,
        sortOrder: 40
      },
      {
        itemKey: 'actions',
        label: '动作类型',
        path: '/actions',
        iconKey: 'send',
        enabled: true,
        fixed: false,
        sortOrder: 20
      }
    ]);

    expect(normalized).toHaveLength(1);
    expect(normalized[0].itemKey).toBe('action-types');
    expect(normalized[0].groupKey).toBe('modeling');
    expect(normalized[0].iconKey).toBe('send');
    expect(normalized[0].routePath).toBe('/action-types');
  });

  it('omits the menu settings item from fallback navigation', () => {
    expect(fallbackMenuItems.map((item) => item.itemKey)).not.toContain('menu-settings');
    expect(normalizeMenuItems([], adminPermissions).map((item) => item.itemKey)).not.toContain('menu-settings');
  });

  it('omits the menu settings item returned by the API', () => {
    const items: MenuItem[] = [
      {
        itemKey: 'menu-settings',
        label: '菜单设置',
        path: '/menu-settings',
        iconKey: 'menu',
        groupKey: 'admin',
        groupLabel: '管理',
        groupSortOrder: 50,
        enabled: true,
        fixed: true,
        sortOrder: 20
      },
      {
        itemKey: 'audit-events',
        label: '审计日志',
        path: '/audit-events',
        iconKey: 'shield',
        groupKey: 'admin',
        groupLabel: '管理',
        groupSortOrder: 50,
        enabled: true,
        fixed: true,
        sortOrder: 30
      }
    ];

    expect(normalizeMenuItems(items, adminPermissions).map((item) => item.itemKey)).toEqual(['audit-events']);
  });

  it('omits the oauth clients item from fallback navigation', () => {
    expect(fallbackMenuItems.map((item) => item.itemKey)).not.toContain('oauth-clients');
    expect(normalizeMenuItems([], adminPermissions).map((item) => item.itemKey)).not.toContain('oauth-clients');
  });

  it('omits the oauth clients item returned by the API', () => {
    const items: MenuItem[] = [
      {
        itemKey: 'oauth-clients',
        label: 'OAuth 应用',
        path: '/system/oauth-clients',
        iconKey: 'key',
        groupKey: 'admin',
        groupLabel: '管理',
        groupSortOrder: 50,
        enabled: true,
        fixed: false,
        sortOrder: 40
      },
      {
        itemKey: 'audit-events',
        label: '审计日志',
        path: '/audit-events',
        iconKey: 'shield',
        groupKey: 'admin',
        groupLabel: '管理',
        groupSortOrder: 50,
        enabled: true,
        fixed: true,
        sortOrder: 30
      }
    ];

    expect(normalizeMenuItems(items, adminPermissions).map((item) => item.itemKey)).toEqual(['audit-events']);
  });

  it('adds AI provider config to fallback navigation', () => {
    expect(
      normalizeMenuItems([], adminPermissions).some((item) => item.label === 'AI 供应商配置' && item.routePath === '/ai/providers')
    ).toBe(true);
  });

  it('includes project settings in fallback management navigation', () => {
    const items = normalizeMenuItems([], adminPermissions);
    expect(items.find((item) => item.itemKey === 'project-settings')).toMatchObject({
      label: '项目设置',
      routePath: '/project-settings',
      iconKey: 'settings',
      groupKey: 'admin'
    });
  });

  it('hides AI provider config from fallback navigation without read permission', () => {
    expect(
      normalizeMenuItems([], readOnlyPermissions.filter((permission) => permission !== 'AI_CONFIG_READ')).some(
        (item) => item.label === 'AI 供应商配置' && item.routePath === '/ai/providers'
      )
    ).toBe(false);
  });

  it('places the quiver menu item in the intelligence group', () => {
    const normalized = normalizeMenuItems([
      { itemKey: 'quiver', label: '高级分析看板', path: '/quiver', iconKey: 'chart', groupKey: 'intelligence', groupLabel: '智能', groupSortOrder: 40, enabled: true, fixed: false, sortOrder: 20 }
    ]);
    expect(normalized[0].routePath).toBe('/quiver');
    expect(normalized[0].groupKey).toBe('intelligence');

    // fallback navigation also includes it
    const fallback = normalizeMenuItems([]);
    const quiver = fallback.find((item) => item.itemKey === 'quiver');
    expect(quiver).toBeDefined();
    expect(quiver?.label).toBe('高级分析看板');
    expect(quiver?.groupKey).toBe('intelligence');
  });

  it('includes the ai workbench in the intelligence group before ai provider config', () => {
    const groups = groupMenuItems(normalizeMenuItems([], adminPermissions));
    const intelligence = groups.find((group) => group.key === 'intelligence');
    expect(intelligence).toBeDefined();

    const workbench = intelligence?.items.find((item) => item.itemKey === 'ai-workbench');
    expect(workbench).toMatchObject({ label: '智能工作台', routePath: '/ai/workbench', groupKey: 'intelligence' });

    const providerIndex = intelligence?.items.findIndex((item) => item.itemKey === 'ai-platform') ?? -1;
    const workbenchIndex = intelligence?.items.findIndex((item) => item.itemKey === 'ai-workbench') ?? -1;
    expect(workbenchIndex).toBeGreaterThanOrEqual(0);
    expect(providerIndex).toBeGreaterThan(workbenchIndex);
  });

  it('normalizes the ai workbench item served by the API without extra metadata', () => {
    const [item] = normalizeMenuItems([
      { itemKey: 'ai-workbench', label: '智能工作台', path: '/ai/workbench', iconKey: 'bot', enabled: true, fixed: false, sortOrder: 5 }
    ]);
    expect(item.groupKey).toBe('intelligence');
    expect(item.groupLabel).toBe('智能');
    expect(item.groupSortOrder).toBe(40);
    expect(item.iconKey).toBe('bot');
    expect(item.routePath).toBe('/ai/workbench');
  });

  it('retains only data-sources and mapping in the data group of fallback navigation', () => {
    const groups = groupMenuItems(normalizeMenuItems([], adminPermissions));
    const dataGroup = groups.find((group) => group.key === 'data');
    expect(dataGroup).toBeDefined();
    expect(dataGroup?.items.map((item) => item.itemKey)).toEqual(['data-sources', 'mapping']);
  });
});

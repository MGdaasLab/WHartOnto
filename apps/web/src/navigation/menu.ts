import { hasPermission } from '../api/permissions';
import type { MenuItem, ProjectPermission } from '../api/types';

export interface NormalizedMenuItem extends MenuItem {
  iconKey: string;
  groupKey: string;
  groupLabel: string;
  groupSortOrder: number;
  routePath: string;
}

export interface MenuGroup {
  key: string;
  label: string;
  sortOrder: number;
  items: NormalizedMenuItem[];
}

const DEFAULT_GROUP_BY_ITEM: Record<string, Pick<NormalizedMenuItem, 'groupKey' | 'groupLabel' | 'groupSortOrder' | 'iconKey'>> = {
  home: { groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, iconKey: 'home' },
  'data-sources': { groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, iconKey: 'database' },
  mapping: { groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, iconKey: 'mapping' },
  canvas: { groupKey: 'modeling', groupLabel: '建模', groupSortOrder: 30, iconKey: 'canvas' },
  'object-sets': { groupKey: 'modeling', groupLabel: '建模', groupSortOrder: 30, iconKey: 'layers' },
  'action-types': { groupKey: 'modeling', groupLabel: '建模', groupSortOrder: 30, iconKey: 'send' },
  'ai-workbench': { groupKey: 'intelligence', groupLabel: '智能', groupSortOrder: 40, iconKey: 'bot' },
  'ai-platform': { groupKey: 'intelligence', groupLabel: '智能', groupSortOrder: 40, iconKey: 'bot' },
  quiver: { groupKey: 'intelligence', groupLabel: '智能', groupSortOrder: 40, iconKey: 'chart' },
  members: { groupKey: 'admin', groupLabel: '管理', groupSortOrder: 50, iconKey: 'users' },
  'project-settings': { groupKey: 'admin', groupLabel: '管理', groupSortOrder: 50, iconKey: 'settings' },
  'audit-events': { groupKey: 'admin', groupLabel: '管理', groupSortOrder: 50, iconKey: 'shield' },
  'data-permissions': { groupKey: 'admin', groupLabel: '管理', groupSortOrder: 50, iconKey: 'shield' }
};

const HIDDEN_MENU_ITEM_KEYS = new Set(['menu-settings', 'actions', 'oauth-clients']);

const LEGACY_ICON_KEY: Record<string, string> = {
  action: 'send',
  ai: 'sparkles',
  member: 'users',
  set: 'layers'
};

export const fallbackMenuItems: MenuItem[] = [
  { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
  { itemKey: 'data-sources', label: '数据源', path: '/data-sources', iconKey: 'database', groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, enabled: true, fixed: false, sortOrder: 10 },
  { itemKey: 'mapping', label: '数据映射', path: '/mapping', iconKey: 'mapping', groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, enabled: true, fixed: false, sortOrder: 20 },
  { itemKey: 'canvas', label: '本体建模', path: '/ontology/canvas', iconKey: 'canvas', groupKey: 'modeling', groupLabel: '建模', groupSortOrder: 30, enabled: true, fixed: true, sortOrder: 10 },
  { itemKey: 'action-types', label: '动作管理', path: '/action-types', iconKey: 'send', groupKey: 'modeling', groupLabel: '建模', groupSortOrder: 30, enabled: true, fixed: false, sortOrder: 40 },
  { itemKey: 'ai-workbench', label: '智能工作台', path: '/ai/workbench', iconKey: 'bot', groupKey: 'intelligence', groupLabel: '智能', groupSortOrder: 40, enabled: true, fixed: false, sortOrder: 5 },
  { itemKey: 'ai-platform', label: 'AI 供应商配置', path: '/ai/providers', iconKey: 'bot', groupKey: 'intelligence', groupLabel: '智能', groupSortOrder: 40, enabled: true, fixed: false, sortOrder: 10 },
  { itemKey: 'quiver', label: '高级分析看板', path: '/quiver', iconKey: 'chart', groupKey: 'intelligence', groupLabel: '智能', groupSortOrder: 40, enabled: true, fixed: false, sortOrder: 20 },
  { itemKey: 'members', label: '成员管理', path: '/members', iconKey: 'users', groupKey: 'admin', groupLabel: '管理', groupSortOrder: 50, enabled: true, fixed: true, sortOrder: 10 },
  { itemKey: 'project-settings', label: '项目设置', path: '/project-settings', iconKey: 'settings', groupKey: 'admin', groupLabel: '管理', groupSortOrder: 50, enabled: true, fixed: true, sortOrder: 20 },
  { itemKey: 'audit-events', label: '审计日志', path: '/audit-events', iconKey: 'shield', groupKey: 'admin', groupLabel: '管理', groupSortOrder: 50, enabled: true, fixed: true, sortOrder: 30 },
  { itemKey: 'data-permissions', label: '数据权限', path: '/data-permissions', iconKey: 'shield', groupKey: 'admin', groupLabel: '管理', groupSortOrder: 50, enabled: true, fixed: false, sortOrder: 55 }
];

export function normalizeRoutePath(path: string) {
  if (path === '/home') return '/';
  if (path === '/ontology/canvas') return '/ontology';
  if (path === '/menu-settings') return '/menu';
  if (path === '/ai-platform') return '/ai/providers';
  if (path === '/audit-events') return '/audit';
  return path;
}

export function normalizeMenuItems(items: MenuItem[], permissions?: readonly ProjectPermission[]): NormalizedMenuItem[] {
  const source = items.length ? items : fallbackMenuItems;
  const canReadAiProviderConfig = permissions === undefined || hasPermission(permissions, 'AI_CONFIG_READ');

  return source
    .filter((item) => !HIDDEN_MENU_ITEM_KEYS.has(item.itemKey))
    .filter((item) => item.itemKey !== 'ai-platform' || canReadAiProviderConfig)
    .map((item) => {
    const defaults = DEFAULT_GROUP_BY_ITEM[item.itemKey] ?? {
      groupKey: 'admin',
      groupLabel: '管理',
      groupSortOrder: 90,
      iconKey: 'circle'
    };
    const rawIcon = item.iconKey ?? item.icon ?? defaults.iconKey;
    return {
      ...item,
      iconKey: LEGACY_ICON_KEY[rawIcon] ?? rawIcon,
      groupKey: item.groupKey ?? defaults.groupKey,
      groupLabel: item.groupLabel ?? defaults.groupLabel,
      groupSortOrder: item.groupSortOrder ?? defaults.groupSortOrder,
      routePath: normalizeRoutePath(item.path)
    };
    });
}

export function groupMenuItems(items: NormalizedMenuItem[]): MenuGroup[] {
  const groups = new Map<string, MenuGroup>();

  items
    .filter((item) => item.enabled)
    .sort((a, b) => a.groupSortOrder - b.groupSortOrder || a.sortOrder - b.sortOrder || a.itemKey.localeCompare(b.itemKey))
    .forEach((item) => {
      const group = groups.get(item.groupKey) ?? {
        key: item.groupKey,
        label: item.groupLabel,
        sortOrder: item.groupSortOrder,
        items: []
      };
      group.items.push(item);
      groups.set(item.groupKey, group);
    });

  return Array.from(groups.values()).sort((a, b) => a.sortOrder - b.sortOrder || a.key.localeCompare(b.key));
}

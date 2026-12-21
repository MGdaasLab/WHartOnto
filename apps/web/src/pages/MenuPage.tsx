import { FormEvent, useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Compass, Lock, Menu, Pencil, Plus, Save, Search } from 'lucide-react';
import { api } from '../api/client';
import type { MenuItem, SystemPermission } from '../api/types';
import { BrandMark } from '../components/BrandMark';
import { Button, EmptyState, Modal, Switch, TextField } from '../components/ui';
import { MenuIcon } from '../navigation/icons';
import { groupMenuItems, normalizeMenuItems, type MenuGroup, type NormalizedMenuItem } from '../navigation/menu';

type MenuFilter = 'ALL' | 'ENABLED' | 'DISABLED' | 'FIXED';

type MenuDraft = {
  itemKey: string;
  label: string;
  path: string;
  iconKey: string;
  groupKey: string;
  groupLabel: string;
  groupSortOrder: string;
  sortOrder: string;
  enabled: boolean;
  fixed: boolean;
};

export function MenuPage({
  systemPermissions
}: {
  systemPermissions?: SystemPermission[];
}) {
  const queryClient = useQueryClient();
  const menuItems = useQuery({ queryKey: ['system-menu-items'], queryFn: api.systemMenuItems });
  const [draftItems, setDraftItems] = useState<NormalizedMenuItem[]>([]);
  const [editingItemKey, setEditingItemKey] = useState<string>();
  const [formDraft, setFormDraft] = useState<MenuDraft>();
  const [formError, setFormError] = useState<string>();
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState<MenuFilter>('ALL');
  const canManageMenu = Boolean(systemPermissions?.includes('SYSTEM_MENU_MANAGE'));
  const saveMutation = useMutation({
    mutationFn: (items: NormalizedMenuItem[]) => api.saveSystemMenuItems(items.map(({ routePath, ...item }) => item)),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['system-menu-items'] })
  });

  const baselineItems = useMemo(() => normalizeMenuItems(menuItems.data ?? []), [menuItems.data]);

  useEffect(() => {
    setDraftItems(baselineItems);
  }, [baselineItems]);

  const previewGroups = useMemo(() => groupMenuItems(draftItems), [draftItems]);
  const filteredConfigItems = useMemo(() => {
    const keyword = query.trim().toLowerCase();
    return draftItems.filter((item) => {
      if (filter === 'ENABLED' && !item.enabled) return false;
      if (filter === 'DISABLED' && item.enabled) return false;
      if (filter === 'FIXED' && !item.fixed) return false;
      if (!keyword) return true;
      return (
        item.label.toLowerCase().includes(keyword) ||
        item.itemKey.toLowerCase().includes(keyword) ||
        item.path.toLowerCase().includes(keyword) ||
        item.groupLabel.toLowerCase().includes(keyword)
      );
    });
  }, [draftItems, filter, query]);
  const configGroups = useMemo(
    () => groupMenuItems(filteredConfigItems.map((item) => ({ ...item, enabled: true }))),
    [filteredConfigItems]
  );
  const allConfigGroupsCount = useMemo(
    () => groupMenuItems(draftItems.map((item) => ({ ...item, enabled: true }))).length,
    [draftItems]
  );
  const enabledCount = draftItems.filter((item) => item.enabled).length;
  const fixedCount = draftItems.filter((item) => item.fixed).length;
  const isDirty = useMemo(
    () => JSON.stringify(draftItems) !== JSON.stringify(baselineItems),
    [draftItems, baselineItems]
  );

  function toggle(itemKey: string) {
    if (!canManageMenu) return;
    setDraftItems((items) => items.map((item) => (item.itemKey === itemKey && !item.fixed ? { ...item, enabled: !item.enabled } : item)));
  }

  function openCreate() {
    setEditingItemKey(undefined);
    setFormError(undefined);
    setFormDraft({
      itemKey: '',
      label: '',
      path: '/',
      iconKey: 'circle',
      groupKey: 'custom',
      groupLabel: '自定义',
      groupSortOrder: '80',
      sortOrder: '10',
      enabled: true,
      fixed: false
    });
  }

  function openEdit(item: NormalizedMenuItem) {
    setEditingItemKey(item.itemKey);
    setFormError(undefined);
    setFormDraft({
      itemKey: item.itemKey,
      label: item.label,
      path: item.path,
      iconKey: item.iconKey,
      groupKey: item.groupKey,
      groupLabel: item.groupLabel,
      groupSortOrder: String(item.groupSortOrder),
      sortOrder: String(item.sortOrder),
      enabled: item.enabled,
      fixed: item.fixed
    });
  }

  function closeForm() {
    setFormDraft(undefined);
    setEditingItemKey(undefined);
    setFormError(undefined);
  }

  function patchForm(patch: Partial<MenuDraft>) {
    setFormDraft((current) => (current ? { ...current, ...patch } : current));
  }

  function submitMenuItem(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!formDraft) return;
    const nextItem = toMenuItem(formDraft);
    if (!nextItem) {
      setFormError('菜单标识、菜单名称和路径不能为空');
      return;
    }
    const duplicate = draftItems.some((item) => item.itemKey === nextItem.itemKey && item.itemKey !== editingItemKey);
    if (duplicate) {
      setFormError('菜单标识不能重复');
      return;
    }
    const normalized = normalizeMenuItems([nextItem])[0];
    if (!normalized) {
      setFormError('该菜单标识已被系统保留，不能作为自定义菜单项');
      return;
    }
    setDraftItems((items) => {
      if (!editingItemKey) {
        return [...items, normalized];
      }
      return items.map((item) => (item.itemKey === editingItemKey ? normalized : item));
    });
    closeForm();
  }

  return (
    <section className="menu-settings-page">
      <div className="menu-settings-top">
        <div className="admin-hero surface-card">
          <div className="admin-hero-glow" aria-hidden="true" />
          <div className="admin-hero-copy">
            <span className="admin-hero-badge">
              <Compass size={12} aria-hidden="true" />
              NAVIGATION STUDIO · 工作台侧栏编排
            </span>
            <h2>工作台导航菜单配置与实时预览</h2>
            <p>配置侧栏菜单的显示与顺序，共 {draftItems.length} 项。</p>
            <div className="project-hero-meta">
              <span className="project-meta-pill is-status font-mono">已启用 {enabledCount}/{draftItems.length}</span>
              <span className="project-meta-pill">分组 {allConfigGroupsCount} 个</span>
              <span className="project-meta-pill">固定入口 {fixedCount} 项</span>
              {isDirty && <span className="project-meta-pill is-warn">存在未保存变更</span>}
            </div>
          </div>
          <div className="admin-hero-actions">
            <Button variant="secondary" onClick={openCreate} disabled={!canManageMenu}>
              <Plus size={14} aria-hidden="true" />
              新增菜单
            </Button>
            <Button
              variant="primary"
              onClick={() => saveMutation.mutate(draftItems)}
              disabled={!canManageMenu || saveMutation.isPending || !draftItems.length}
            >
              <Save size={14} aria-hidden="true" />
              保存配置
            </Button>
          </div>
        </div>

        {!canManageMenu && (
          <div className="ai-provider-notice" role="status">
            <Lock size={14} aria-hidden="true" />
            当前账号仅具备查看权限，需要 <code className="code-inline">SYSTEM_MENU_MANAGE</code> 权限才可新增、修改或保存菜单配置。
          </div>
        )}
      </div>

      <div className="menu-layout">
        <section className="ms-col surface-card">
          <div className="ms-col-header">
            <div className="ms-col-title">
              <h2>实时预览</h2>
              <span className="sub">侧栏分组与激活态实时联动</span>
            </div>
            <span className="pill pill-info font-mono">{enabledCount}/{draftItems.length} 项启用</span>
          </div>
          <MenuPreview groups={previewGroups} />
        </section>

        <section className="ms-col surface-card">
          <div className="ms-col-header">
            <div className="ms-col-title">
              <h2>菜单配置</h2>
              <span className="sub">启用后展示在侧栏，固定入口不可关闭</span>
            </div>
            <span className="pill font-mono">{filteredConfigItems.length} 项</span>
          </div>
          <div className="menu-config-toolbar">
            <div className="query-search-input menu-search-box">
              <Search size={14} aria-hidden="true" />
              <input
                className="input"
                aria-label="搜索菜单项"
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="搜索菜单名称、路径或分组…"
              />
            </div>
            <div className="admin-filter-pills" role="group" aria-label="菜单状态筛选">
              {([
                { id: 'ALL', label: `全部 ${draftItems.length}` },
                { id: 'ENABLED', label: `仅启用 ${enabledCount}` },
                { id: 'DISABLED', label: `未启用 ${draftItems.length - enabledCount}` },
                { id: 'FIXED', label: `固定 ${fixedCount}` }
              ] as const).map((pill) => (
                <button
                  key={pill.id}
                  type="button"
                  className={filter === pill.id ? 'action-filter-pill active' : 'action-filter-pill'}
                  onClick={() => setFilter(pill.id)}
                >
                  {pill.label}
                </button>
              ))}
            </div>
          </div>
          <MenuConfig groups={configGroups} draftItems={draftItems} canManageMenu={canManageMenu} onToggle={toggle} onEdit={openEdit} />
        </section>
      </div>
      <MenuItemModal
        draft={formDraft}
        isEditing={Boolean(editingItemKey)}
        error={formError}
        onClose={closeForm}
        onPatch={patchForm}
        onSubmit={submitMenuItem}
      />
    </section>
  );
}

function MenuPreview({ groups }: { groups: MenuGroup[] }) {
  return (
    <div className="preview-wrap">
      <div className="preview-sidebar">
        <div className="preview-brand">
          <BrandMark className="mk" />
          WHartOnto
        </div>
        {groups.length ? (
          groups.map((group) => (
            <div className="preview-group" key={group.key}>
              <div className="preview-group-header">{group.label}</div>
              {group.items.map((item) => (
                <div className={item.itemKey === 'menu-settings' ? 'preview-item active' : 'preview-item'} key={item.itemKey}>
                  <MenuIcon name={item.iconKey} className="nav-icon" />
                  <span>{item.label}</span>
                </div>
              ))}
            </div>
          ))
        ) : (
          <div className="preview-empty">暂无启用的菜单项</div>
        )}
      </div>
    </div>
  );
}

function MenuConfig({
  groups,
  draftItems,
  canManageMenu,
  onToggle,
  onEdit
}: {
  groups: MenuGroup[];
  draftItems: NormalizedMenuItem[];
  canManageMenu: boolean;
  onToggle: (itemKey: string) => void;
  onEdit: (item: NormalizedMenuItem) => void;
}) {
  if (!groups.length) {
    return (
      <div className="cfg-body">
        <EmptyState compact title="暂无匹配菜单项" description="尝试调整搜索词或切换上方状态筛选标签。" />
      </div>
    );
  }
  return (
    <div className="cfg-body">
      {groups.map((group) => (
        <div className="cfg-group" key={group.key}>
          <div className="cfg-group-head">
            <span className="g-name">{group.label}</span>
            <span className="g-count font-mono">{group.items.length} 项</span>
          </div>
          <div className="cfg-group-items">
            {group.items.map((item) => {
              const draft = draftItems.find((candidate) => candidate.itemKey === item.itemKey) ?? item;
              return (
                <div className={draft.enabled ? 'cfg-item' : 'cfg-item is-disabled'} key={item.itemKey}>
                  <span className="menu-cfg-icon" aria-hidden="true">
                    <MenuIcon name={item.iconKey} className="nav-icon" />
                  </span>
                  <div className="i-main">
                    <div className="i-label-row">
                      <span className="i-label">{item.label}</span>
                      <span className="menu-order-tag font-mono">#{item.sortOrder}</span>
                    </div>
                    <div className="i-path">{item.path}</div>
                  </div>
                  <div className="i-right">
                    {item.fixed && <span className="fixed-tag">固定</span>}
                    <Button
                      size="sm"
                      variant="ghost"
                      aria-label={`编辑 ${item.label}`}
                      onClick={() => onEdit(draft)}
                      disabled={!canManageMenu}
                    >
                      <Pencil size={13} aria-hidden="true" />
                      编辑
                    </Button>
                    <Switch checked={draft.enabled} disabled={item.fixed || !canManageMenu} ariaLabel={`启用 ${item.label}`} onCheckedChange={() => onToggle(item.itemKey)} />
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      ))}
    </div>
  );
}

function MenuItemModal({
  draft,
  isEditing,
  error,
  onClose,
  onPatch,
  onSubmit
}: {
  draft?: MenuDraft;
  isEditing: boolean;
  error?: string;
  onClose: () => void;
  onPatch: (patch: Partial<MenuDraft>) => void;
  onSubmit: (event: FormEvent<HTMLFormElement>) => void;
}) {
  return (
    <Modal
      open={Boolean(draft)}
      size="md"
      icon={<Menu size={17} />}
      eyebrow="NAVIGATION STUDIO · 菜单编排"
      title={isEditing ? '编辑菜单' : '新增菜单'}
      subtitle="配置工作台侧栏导航项、路由路径、分组归属与排序位置。"
      onClose={onClose}
      footer={
        <>
          <Button variant="secondary" type="button" onClick={onClose}>取消</Button>
          <Button variant="primary" type="submit" form="menu-item-form">保存菜单</Button>
        </>
      }
    >
      {draft && (
        <form id="menu-item-form" className="form-grid" onSubmit={onSubmit}>
          <TextField label="菜单标识" value={draft.itemKey} onChange={(event) => onPatch({ itemKey: event.target.value })} disabled={isEditing} required />
          <TextField label="菜单名称" value={draft.label} onChange={(event) => onPatch({ label: event.target.value })} required />
          <TextField label="路径" value={draft.path} onChange={(event) => onPatch({ path: event.target.value })} required />
          <TextField label="图标" value={draft.iconKey} onChange={(event) => onPatch({ iconKey: event.target.value })} />
          <TextField label="分组标识" value={draft.groupKey} onChange={(event) => onPatch({ groupKey: event.target.value })} required />
          <TextField label="分组名称" value={draft.groupLabel} onChange={(event) => onPatch({ groupLabel: event.target.value })} required />
          <TextField label="分组排序" type="number" value={draft.groupSortOrder} onChange={(event) => onPatch({ groupSortOrder: event.target.value })} required />
          <TextField label="菜单排序" type="number" value={draft.sortOrder} onChange={(event) => onPatch({ sortOrder: event.target.value })} required />
          <div className="menu-option-grid">
            <label className="menu-option-row">
              <span className="menu-option-copy">
                <span>启用</span>
                <small>启用后展示在侧栏菜单中</small>
              </span>
              <input type="checkbox" checked={draft.enabled} onChange={(event) => onPatch({ enabled: event.target.checked })} />
            </label>
            <label className="menu-option-row">
              <span className="menu-option-copy">
                <span>固定菜单</span>
                <small>固定菜单保存时会保持启用状态</small>
              </span>
              <input type="checkbox" checked={draft.fixed} onChange={(event) => onPatch({ fixed: event.target.checked, enabled: event.target.checked ? true : draft.enabled })} />
            </label>
          </div>
          {error && <p className="form-error">{error}</p>}
        </form>
      )}
    </Modal>
  );
}

function toMenuItem(draft: MenuDraft): MenuItem | undefined {
  const itemKey = draft.itemKey.trim();
  const label = draft.label.trim();
  const path = normalizeManualPath(draft.path);
  const groupKey = draft.groupKey.trim();
  const groupLabel = draft.groupLabel.trim();
  if (!itemKey || !label || !path || !groupKey || !groupLabel) {
    return undefined;
  }
  return {
    itemKey,
    label,
    path,
    icon: draft.iconKey.trim() || 'circle',
    iconKey: draft.iconKey.trim() || 'circle',
    groupKey,
    groupLabel,
    groupSortOrder: Number(draft.groupSortOrder) || 0,
    enabled: draft.fixed ? true : draft.enabled,
    fixed: draft.fixed,
    sortOrder: Number(draft.sortOrder) || 0
  };
}

function normalizeManualPath(path: string) {
  const trimmed = path.trim();
  if (!trimmed) return '';
  if (trimmed.startsWith('/') || trimmed.startsWith('http://') || trimmed.startsWith('https://')) {
    return trimmed;
  }
  return `/${trimmed}`;
}

import { Fragment, useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { KeyRound, Search, ShieldAlert, ShieldCheck, SlidersHorizontal } from 'lucide-react';
import { api } from '../../api/client';
import { useMemberGrantDetail, useSaveMemberGrants } from '../../api/hooks';
import type {
  ActionTypeSummary,
  GrantEntry,
  MemberGrantSummary,
  OntologyObjectType,
  SecurityMarking
} from '../../api/types';
import { Button, EmptyState, Modal, Switch, Table, TextField } from '../../components/ui';
import {
  buildGrantMatrix,
  buildMemberGrantPayload,
  type GrantMatrixModel
} from '../dataPermissionsModel';
import { MarkingBadge } from './MarkingsTab';
import { useAllProperties } from './sharedHooks';

type MemberFilter = 'ALL' | 'HAS_DENY' | 'HAS_CLEARANCE' | 'OPEN';

const GRANT_LABELS: Record<GrantEntry['grantType'], { label: string; isDanger?: boolean }> = {
  OBJECT_TYPE_DENY: { label: '整类型不可见', isDanger: true },
  PROPERTY_VIEW_DENY: { label: '属性不可见' },
  PROPERTY_EDIT_DENY: { label: '属性不可编辑' },
  ACTION_APPLY_DENY: { label: '动作不可执行' }
};

export function MembersTab({
  projectId,
  canManage,
  members,
  isLoading,
  markings,
  objectTypes
}: {
  projectId?: string;
  canManage: boolean;
  members: MemberGrantSummary[];
  isLoading: boolean;
  markings: SecurityMarking[];
  objectTypes: OntologyObjectType[];
}) {
  const actions = useQuery({
    queryKey: ['data-permission-action-types', projectId],
    queryFn: () => api.actionTypes(projectId!, { size: 200 }),
    enabled: Boolean(projectId)
  });

  const [editingMember, setEditingMember] = useState<MemberGrantSummary>();
  const [selectedUserId, setSelectedUserId] = useState<string>();
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState<MemberFilter>('ALL');

  const filteredMembers = useMemo(() => {
    const q = search.trim().toLowerCase();
    return members.filter((member) => {
      if (filter === 'HAS_DENY' && member.grantCount === 0) return false;
      if (filter === 'HAS_CLEARANCE' && member.clearanceCount === 0) return false;
      if (filter === 'OPEN' && (member.grantCount > 0 || member.clearanceCount > 0)) return false;
      if (!q) return true;
      return member.displayName.toLowerCase().includes(q)
        || member.username.toLowerCase().includes(q)
        || member.role.toLowerCase().includes(q);
    });
  }, [members, search, filter]);

  const activeMember = filteredMembers.find((item) => item.userId === selectedUserId) ?? filteredMembers[0];
  const activeDetail = useMemberGrantDetail(projectId, activeMember?.userId);
  const actionList = (actions.data?.items ?? []) as ActionTypeSummary[];
  const inspectorProps = useAllProperties(
    projectId,
    objectTypes,
    Boolean(activeMember && activeDetail.data && activeDetail.data.grants.length > 0)
  );

  const typeNameById = useMemo(
    () => Object.fromEntries(objectTypes.map((item) => [item.id, item.name])),
    [objectTypes]
  );
  const actionNameById = useMemo(
    () => Object.fromEntries(actionList.map((item) => [item.id, item.name])),
    [actionList]
  );
  const propNameById = useMemo(() => {
    const map: Record<string, string> = {};
    for (const rows of Object.values(inspectorProps.byType)) {
      for (const prop of rows) {
        map[prop.id] = `${prop.name} (${prop.code})`;
      }
    }
    return map;
  }, [inspectorProps.byType]);

  function grantTargetLabel(grant: GrantEntry): string {
    const tName = grant.objectTypeId ? (typeNameById[grant.objectTypeId] ?? grant.objectTypeId) : '未知类型';
    if (grant.grantType === 'OBJECT_TYPE_DENY') return tName;
    if (grant.grantType === 'ACTION_APPLY_DENY') {
      const aName = grant.actionTypeId ? (actionNameById[grant.actionTypeId] ?? grant.actionTypeId) : '未知动作';
      return `${tName} · ${aName}`;
    }
    const pName = grant.propertyId ? (propNameById[grant.propertyId] ?? grant.propertyId.slice(0, 8)) : '未知属性';
    return `${tName} · ${pName}`;
  }

  return (
    <div className="dp-members-grid">
      <div className="surface-card admin-table-card">
        <div className="admin-table-toolbar">
          <div className="query-search-input admin-search-box">
            <Search size={15} aria-hidden="true" />
            <input
              className="input"
              aria-label="搜索成员授权"
              placeholder="搜索成员姓名 / 账号 / 角色"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
            />
          </div>
          <div className="admin-filter-pills" role="group" aria-label="按授权状态筛选成员">
            {([
              ['ALL', '全部'],
              ['HAS_CLEARANCE', '含通行标记'],
              ['HAS_DENY', '含 Deny 限制'],
              ['OPEN', '默认放行']
            ] as Array<[MemberFilter, string]>).map(([key, label]) => (
              <button
                key={key}
                type="button"
                aria-pressed={filter === key}
                className={`action-filter-pill${filter === key ? ' is-active' : ''}`}
                onClick={() => setFilter(key)}
              >
                {label}
              </button>
            ))}
            <span className="pill pill-neutral mono">{filteredMembers.length} 位成员</span>
          </div>
        </div>

        {isLoading ? (
          <p className="muted admin-empty-inline">正在加载成员授权…</p>
        ) : members.length === 0 ? (
          <EmptyState title="暂无成员" description="项目还没有成员，先在成员管理中邀请。" />
        ) : filteredMembers.length === 0 ? (
          <EmptyState
            compact
            title="没有匹配的成员"
            description="尝试调整筛选条件或清空搜索关键词。"
            action={
              <Button
                variant="ghost"
                size="sm"
                onClick={() => {
                  setSearch('');
                  setFilter('ALL');
                }}
              >
                重置筛选
              </Button>
            }
          />
        ) : (
          <Table aria-label="成员授权列表">
            <thead>
              <tr>
                <th>成员</th>
                <th>账号</th>
                <th>角色</th>
                <th>Deny 数</th>
                <th>通行标记</th>
                <th className="col-actions">操作</th>
              </tr>
            </thead>
            <tbody>
              {filteredMembers.map((member) => {
                const isSelected = activeMember?.userId === member.userId;
                const initial = (member.displayName || member.username || '?').slice(0, 1).toUpperCase();
                return (
                  <tr
                    key={member.userId}
                    className={isSelected ? 'audit-row-selected' : undefined}
                    onClick={() => setSelectedUserId(member.userId)}
                    style={{ cursor: 'pointer' }}
                  >
                    <td>
                      <div className="member-user-cell">
                        <span className="member-avatar mono" aria-hidden="true">{initial}</span>
                        <strong>{member.displayName}</strong>
                      </div>
                    </td>
                    <td><code className="code-inline">{member.username}</code></td>
                    <td><span className="pill pill-neutral mono">{member.role}</span></td>
                    <td>
                      {member.grantCount > 0
                        ? <span className="pill pill-warn">{member.grantCount} 条 deny</span>
                        : <span className="muted">—</span>}
                    </td>
                    <td>
                      {member.clearanceCount > 0
                        ? <span className="pill pill-info">{member.clearanceCount} 个标记</span>
                        : <span className="muted">—</span>}
                    </td>
                    <td className="col-actions" onClick={(event) => event.stopPropagation()}>
                      {canManage ? (
                        <Button variant="ghost" size="sm" title="编辑授权" onClick={() => setEditingMember(member)}>✎</Button>
                      ) : (
                        <span className="muted">—</span>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </Table>
        )}
      </div>

      <aside className="surface-card dp-member-inspector" aria-label="成员权限详情检视">
        {activeMember ? (
          <>
            <div className="dp-member-inspector-head">
              <div className="dp-member-inspector-id">
                <span className="member-avatar mono" aria-hidden="true">
                  {(activeMember.displayName || activeMember.username || '?').slice(0, 1).toUpperCase()}
                </span>
                <div>
                  <h3>{activeMember.displayName}</h3>
                  <span className="mono">{activeMember.username} · {activeMember.role}</span>
                </div>
              </div>
              {canManage && (
                <Button variant="secondary" size="sm" onClick={() => setEditingMember(activeMember)}>
                  <SlidersHorizontal size={13} aria-hidden="true" />
                  配置授权
                </Button>
              )}
            </div>

            {activeDetail.isLoading ? (
              <p className="muted small">正在读取该成员的通行标记与限制明细…</p>
            ) : (
              <>
                <section className="dp-inspector-section">
                  <div className="dp-inspector-section-head">
                    <h4>
                      <KeyRound size={13} aria-hidden="true" style={{ verticalAlign: -2, marginRight: 6 }} />
                      持有通行标记（Clearance）
                    </h4>
                    <span className="pill pill-info mono">
                      {(activeDetail.data?.clearanceMarkingIds ?? []).length} 项
                    </span>
                  </div>
                  {(activeDetail.data?.clearanceMarkingIds ?? []).length === 0 ? (
                    <p className="muted small" style={{ margin: 0 }}>
                      未授予任何安全标记通行权 — 被打标的对象记录对该成员隐藏。
                    </p>
                  ) : (
                    <div className="dp-clearance-chips">
                      {activeDetail.data!.clearanceMarkingIds.map((markingId) => (
                        <MarkingBadge key={markingId} markingId={markingId} markings={markings} />
                      ))}
                    </div>
                  )}
                </section>

                <section className="dp-inspector-section">
                  <div className="dp-inspector-section-head">
                    <h4>
                      <ShieldAlert size={13} aria-hidden="true" style={{ verticalAlign: -2, marginRight: 6 }} />
                      显式数据限制（Deny Rules）
                    </h4>
                    <span className="pill pill-warn mono">
                      {(activeDetail.data?.grants ?? []).length} 项
                    </span>
                  </div>
                  {(activeDetail.data?.grants ?? []).length === 0 ? (
                    <span className="status-pill status-ok">
                      <ShieldCheck size={12} aria-hidden="true" />
                      默认放行 · 无显式 Deny 限制
                    </span>
                  ) : (
                    <ul className="dp-deny-summary-list">
                      {activeDetail.data!.grants.map((grant, index) => {
                        const meta = GRANT_LABELS[grant.grantType];
                        return (
                          <li key={`${grant.grantType}-${grant.objectTypeId ?? ''}-${grant.propertyId ?? ''}-${grant.actionTypeId ?? ''}-${index}`} className="dp-deny-summary-item">
                            <span>{grantTargetLabel(grant)}</span>
                            <span className={`dp-deny-badge${meta.isDanger ? ' is-danger' : ''}`}>
                              {meta.label}
                            </span>
                          </li>
                        );
                      })}
                    </ul>
                  )}
                </section>
              </>
            )}
          </>
        ) : (
          <EmptyState
            compact
            title="未选择成员"
            description="点击左侧成员行查看其安全标记通行权限与数据限制明细。"
          />
        )}
      </aside>

      {editingMember && (
        <MemberGrantDrawer
          key={editingMember.userId}
          projectId={projectId}
          member={editingMember}
          markings={markings}
          objectTypes={objectTypes}
          actions={actionList}
          onClose={() => setEditingMember(undefined)}
        />
      )}
    </div>
  );
}

function MemberGrantDrawer({
  projectId,
  member,
  markings,
  objectTypes,
  actions,
  onClose
}: {
  projectId?: string;
  member: MemberGrantSummary;
  markings: SecurityMarking[];
  objectTypes: OntologyObjectType[];
  actions: ActionTypeSummary[];
  onClose: () => void;
}) {
  const detail = useMemberGrantDetail(projectId, member.userId);
  const save = useSaveMemberGrants(projectId);
  const properties = useAllProperties(projectId, objectTypes, Boolean(detail.data));
  const propertiesLoaded = properties.loaded;

  const [matrix, setMatrix] = useState<GrantMatrixModel | undefined>();
  const [clearanceIds, setClearanceIds] = useState<string[] | undefined>();
  const [hydratedFor, setHydratedFor] = useState<string>();
  const [onlyDenied, setOnlyDenied] = useState(false);

  // 明细 + 属性清单都到位后才构建矩阵；用 key 防止列表数据刷新覆盖本地编辑。
  const hydrationKey = member.userId + '@' + (detail.dataUpdatedAt ?? 0) + '@' + propertiesLoaded;
  useEffect(() => {
    if (!detail.data || !propertiesLoaded || hydratedFor === hydrationKey) return;
    setMatrix(buildGrantMatrix(detail.data.grants, objectTypes, properties.byType, actions));
    setClearanceIds(detail.data.clearanceMarkingIds);
    setHydratedFor(hydrationKey);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [detail.data, propertiesLoaded, hydrationKey]);

  const loaded = Boolean(matrix && clearanceIds);
  const [filter, setFilter] = useState('');

  const denyTotal = matrix
    ? matrix.typeRows.reduce((total, row) =>
      total
      + (row.typeDeny ? 1 : 0)
      + row.properties.filter((property) => property.viewDeny || property.editDeny).length
      + row.actions.filter((action) => action.applyDeny).length, 0)
    : 0;
  const clearanceTotal = clearanceIds?.length ?? 0;
  const normalizedFilter = filter.trim().toLowerCase();

  function typeDenyCount(row: GrantMatrixModel['typeRows'][number]) {
    return (row.typeDeny ? 1 : 0)
      + row.properties.filter((property) => property.viewDeny || property.editDeny).length
      + row.actions.filter((action) => action.applyDeny).length;
  }

  const visibleTypeRows = (matrix?.typeRows ?? []).filter((row) => {
    if (onlyDenied && typeDenyCount(row) === 0) return false;
    if (!normalizedFilter) return true;
    return row.typeName.toLowerCase().includes(normalizedFilter)
      || row.properties.some((property) =>
        property.name.toLowerCase().includes(normalizedFilter)
        || property.code.toLowerCase().includes(normalizedFilter))
      || row.actions.some((action) => action.name.toLowerCase().includes(normalizedFilter));
  });

  function toggleTypeDeny(typeId: string, checked: boolean) {
    setMatrix((prev) => prev && {
      typeRows: prev.typeRows.map((row) =>
        row.typeId === typeId ? { ...row, typeDeny: checked } : row)
    });
  }

  function togglePropertyDeny(typeId: string, propertyId: string, field: 'viewDeny' | 'editDeny', checked: boolean) {
    setMatrix((prev) => prev && {
      typeRows: prev.typeRows.map((row) =>
        row.typeId === typeId
          ? {
            ...row,
            properties: row.properties.map((property) =>
              property.id === propertyId ? { ...property, [field]: checked } : property)
          }
          : row)
    });
  }

  function toggleActionDeny(typeId: string, actionId: string, checked: boolean) {
    setMatrix((prev) => prev && {
      typeRows: prev.typeRows.map((row) =>
        row.typeId === typeId
          ? { ...row, actions: row.actions.map((action) => (action.id === actionId ? { ...action, applyDeny: checked } : action)) }
          : row)
    });
  }

  function submit() {
    if (!matrix || !clearanceIds) return;
    const payload = buildMemberGrantPayload(matrix, clearanceIds);
    save.mutate(
      { userId: member.userId, ...payload },
      { onSuccess: () => onClose() }
    );
  }

  return (
    <Modal
      open
      size="xl"
      icon={<KeyRound size={17} />}
      eyebrow="ACCESS CONTROL MATRIX · 成员权限配置"
      title={`编辑授权 — ${member.displayName}`}
      subtitle="配置安全标记通行权（Clearance）以及对象、字段与动作级显式限制（Deny）。"
      onClose={onClose}
      footer={
        <>
          <Button variant="secondary" onClick={onClose}>取消</Button>
          <Button variant="primary" disabled={!loaded || save.isPending} onClick={submit}>
            {save.isPending ? '保存中…' : '保存授权'}
          </Button>
        </>
      }
    >
      {detail.isLoading || !loaded ? (
        <p className="muted">正在加载该成员的授权明细…</p>
      ) : (
        <div className="grant-drawer">
          <header className="grant-member-head">
            <span className="grant-member-avatar mono" aria-hidden="true">{member.displayName.slice(0, 1)}</span>
            <div className="grant-member-meta">
              <strong>{member.displayName}</strong>
              <span className="muted small mono">{member.username} · {member.role}</span>
            </div>
            <span className="pill pill-warn mono">deny {denyTotal}</span>
            <span className="pill pill-info mono">标记 {clearanceTotal}</span>
          </header>

          <section className="grant-section">
            <h4>通行标记（clearance）</h4>
            <p className="muted small">成员可见被标记的数据需要对应标记的通行权限。</p>
            {markings.length === 0 ? (
              <p className="muted small">暂无标记 — 先在「标记目录」创建标记。</p>
            ) : (
              <div className="grant-chip-row">
                {markings.map((marking) => {
                  const checked = clearanceIds!.includes(marking.id);
                  return (
                    <label key={marking.id} className={`grant-chip${checked ? ' is-checked' : ''}`}>
                      <input
                        type="checkbox"
                        aria-label={`通行标记 ${marking.name}`}
                        checked={checked}
                        onChange={(event) =>
                          setClearanceIds((prev) =>
                            prev && (event.target.checked
                              ? [...prev, marking.id]
                              : prev.filter((id) => id !== marking.id)))
                        }
                      />
                      {marking.color && <span className="grant-chip-dot" style={{ background: marking.color }} aria-hidden="true" />}
                      {marking.name}
                    </label>
                  );
                })}
              </div>
            )}
          </section>

          <section className="grant-section">
            <div className="grant-section-head">
              <h4>数据限制（deny）</h4>
              <span className="muted small">默认放行：仅勾选的限制会收紧权限。</span>
              <span className="pill pill-warn mono">已配置 {denyTotal} 项</span>
            </div>
            <div className="grant-toolbar">
              <TextField
                label="筛选对象类型 / 属性 / 动作"
                value={filter}
                placeholder="输入名称或编码过滤…"
                onChange={(event) => setFilter(event.target.value)}
              />
              <div className="grant-toolbar-actions">
                <button
                  type="button"
                  aria-pressed={onlyDenied}
                  className={`action-filter-pill${onlyDenied ? ' is-active' : ''}`}
                  onClick={() => setOnlyDenied((prev) => !prev)}
                >
                  仅看已限制类型
                </button>
              </div>
            </div>

            {visibleTypeRows.length === 0 ? (
              <p className="muted small">没有匹配的对象类型或属性。</p>
            ) : (
              <div className="grant-matrix-wrap">
                <table className="grant-matrix" aria-label="成员数据限制矩阵">
                  <thead>
                    <tr>
                      <th>对象 / 属性 / 动作</th>
                      <th className="grant-matrix-col">整类型不可见</th>
                      <th className="grant-matrix-col">不可见</th>
                      <th className="grant-matrix-col">不可编辑</th>
                      <th className="grant-matrix-col">不可执行</th>
                    </tr>
                  </thead>
                  <tbody>
                    {visibleTypeRows.map((row) => {
                      const typeMatch = !normalizedFilter || row.typeName.toLowerCase().includes(normalizedFilter);
                      const properties = !normalizedFilter || typeMatch
                        ? row.properties
                        : row.properties.filter((property) =>
                          property.name.toLowerCase().includes(normalizedFilter)
                          || property.code.toLowerCase().includes(normalizedFilter));
                      const actions = !normalizedFilter || typeMatch
                        ? row.actions
                        : row.actions.filter((action) => action.name.toLowerCase().includes(normalizedFilter));
                      const denyCount = typeDenyCount(row);
                      return (
                        <Fragment key={row.typeId}>
                          <tr className={`grant-matrix-type-row${row.typeDeny ? ' is-denied' : ''}`}>
                            <td>
                              <strong>{row.typeName}</strong>
                              {denyCount > 0 && <span className="pill pill-warn">{denyCount} 项限制</span>}
                              {row.typeDeny && <span className="pill pill-danger">整类型不可见</span>}
                            </td>
                            <td className="grant-matrix-col">
                              <Switch
                                checked={row.typeDeny}
                                ariaLabel={`整类型不可见 ${row.typeName}`}
                                onCheckedChange={(checked) => toggleTypeDeny(row.typeId, checked)}
                              />
                            </td>
                            <td className="grant-matrix-col muted">—</td>
                            <td className="grant-matrix-col muted">—</td>
                            <td className="grant-matrix-col muted">—</td>
                          </tr>
                          {properties.map((property) => (
                            <tr key={property.id} className="grant-matrix-child-row">
                              <td className="grant-matrix-name">
                                <span className="grant-matrix-kind">属性</span>
                                {property.name}
                                <code className="code-inline">{property.code}</code>
                              </td>
                              <td className="grant-matrix-col muted">—</td>
                              <td className="grant-matrix-col">
                                <Switch
                                  checked={property.viewDeny}
                                  ariaLabel={`${row.typeName} ${property.name} 不可见`}
                                  onCheckedChange={(checked) => togglePropertyDeny(row.typeId, property.id, 'viewDeny', checked)}
                                />
                              </td>
                              <td className="grant-matrix-col">
                                <Switch
                                  checked={property.editDeny}
                                  ariaLabel={`${row.typeName} ${property.name} 不可编辑`}
                                  onCheckedChange={(checked) => togglePropertyDeny(row.typeId, property.id, 'editDeny', checked)}
                                />
                              </td>
                              <td className="grant-matrix-col muted">—</td>
                            </tr>
                          ))}
                          {actions.map((action) => (
                            <tr key={action.id} className="grant-matrix-child-row">
                              <td className="grant-matrix-name">
                                <span className="grant-matrix-kind">动作</span>
                                {action.name}
                              </td>
                              <td className="grant-matrix-col muted">—</td>
                              <td className="grant-matrix-col muted">—</td>
                              <td className="grant-matrix-col muted">—</td>
                              <td className="grant-matrix-col">
                                <Switch
                                  checked={action.applyDeny}
                                  ariaLabel={`动作 deny ${row.typeName} ${action.name}`}
                                  onCheckedChange={(checked) => toggleActionDeny(row.typeId, action.id, checked)}
                                />
                              </td>
                            </tr>
                          ))}
                        </Fragment>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            )}
            <p className="muted small">整类型不可见会隐藏该类型全部数据；属性与动作限制按行单独生效。</p>
          </section>
        </div>
      )}
    </Modal>
  );
}

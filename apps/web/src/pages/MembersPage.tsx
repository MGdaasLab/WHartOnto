import { FormEvent, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Eye, LineChart, PencilRuler, Search, ShieldCheck, UserPlus, Users } from 'lucide-react';
import { api } from '../api/client';
import { hasPermission } from '../api/permissions';
import type { ProjectPermission } from '../api/types';
import { Button, EmptyState, Modal, Select, SelectField, Table, TextField, showErrorToast } from '../components/ui';

const roles = ['PROJECT_ADMIN', 'ONTOLOGY_EDITOR', 'ANALYST', 'VIEWER'] as const;

const ROLE_META: Record<string, { label: string; tone: 'rule' | 'object' | 'event' | 'action'; icon: typeof ShieldCheck }> = {
  PROJECT_ADMIN: { label: '项目管理员', tone: 'rule', icon: ShieldCheck },
  ONTOLOGY_EDITOR: { label: '本体建模编辑', tone: 'object', icon: PencilRuler },
  ANALYST: { label: '数据分析师', tone: 'event', icon: LineChart },
  VIEWER: { label: '只读访客', tone: 'action', icon: Eye }
};

export function MembersPage({ projectId, permissions }: { projectId?: string; permissions?: ProjectPermission[] }) {
  const queryClient = useQueryClient();
  const members = useQuery({ queryKey: ['members', projectId], queryFn: () => api.members(projectId!), enabled: Boolean(projectId) });
  const [rolesByMember, setRolesByMember] = useState<Record<string, string>>({});
  const [isInviteOpen, setInviteOpen] = useState(false);
  const [search, setSearch] = useState('');
  const [roleFilter, setRoleFilter] = useState<string>('ALL');
  const canManageMembers = hasPermission(permissions, 'MEMBER_MANAGE');

  const memberList = members.data ?? [];
  const roleCounts = useMemo(
    () => roles.map((role) => ({ role, count: memberList.filter((member) => member.role === role).length })),
    [memberList]
  );
  const filteredMembers = useMemo(() => {
    const q = search.trim().toLowerCase();
    return memberList.filter((member) => {
      const matchesRole = roleFilter === 'ALL' || member.role === roleFilter;
      const matchesQuery = !q
        || member.displayName.toLowerCase().includes(q)
        || member.username.toLowerCase().includes(q)
        || (member.email ?? '').toLowerCase().includes(q);
      return matchesRole && matchesQuery;
    });
  }, [memberList, roleFilter, search]);

  const invalidateMembers = () => queryClient.invalidateQueries({ queryKey: ['members', projectId] });
  const addMember = useMutation({
    mutationFn: (body: { username: string; role: string }) => api.addMember(projectId!, body),
    onSuccess: () => {
      setInviteOpen(false);
      invalidateMembers();
    }
  });
  const updateRole = useMutation({
    mutationFn: ({ memberId, role }: { memberId: string; role: string }) => api.updateMemberRole(projectId!, memberId, role),
    onSuccess: invalidateMembers
  });
  const removeMember = useMutation({
    mutationFn: (memberId: string) => api.removeMember(projectId!, memberId),
    onSuccess: invalidateMembers
  });

  function onAddMember(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const username = String(data.get('username') ?? '').trim();
    if (!username) {
      showErrorToast('请输入用户账号');
      return;
    }
    addMember.mutate({ username, role: String(data.get('role')) });
    event.currentTarget.reset();
  }

  return (
    <section className="page-stack admin-studio-page">
      <div className="admin-hero surface-card">
        <div className="admin-hero-glow" aria-hidden="true" />
        <div className="admin-hero-copy">
          <span className="admin-hero-badge mono">
            <Users size={12} aria-hidden="true" />
            PROJECT RBAC · 成员与角色治理
          </span>
          <h2>项目成员与访问权限分配</h2>
          <p>管理项目成员与角色，角色决定成员在本项目内可执行的操作。</p>
        </div>
        <div className="admin-hero-actions">
          <span className="pill pill-info mono">{memberList.length} 位成员</span>
          <Button variant="primary" onClick={() => setInviteOpen(true)} disabled={!canManageMembers}>
            <UserPlus size={15} aria-hidden="true" />
            邀请成员
          </Button>
        </div>
      </div>

      <div className="stats-grid members-stats">
        {roleCounts.map((item) => {
          const meta = ROLE_META[item.role];
          const Icon = meta.icon;
          return (
            <article className="stat-card" key={item.role}>
              <div className="stat-head">
                <span className="stat-label">{item.role}</span>
                <span className={`stat-icon stat-icon-${meta.tone}`} aria-hidden="true">
                  <Icon size={16} />
                </span>
              </div>
              <div className="stat-value mono">{item.count}</div>
              <div className="stat-change">{meta.label}</div>
            </article>
          );
        })}
      </div>

      {!canManageMembers && (
        <div className="ai-provider-notice" role="status">
          当前项目角色仅支持查看成员清单，需 MEMBER_MANAGE 权限才能邀请或变更成员角色。
        </div>
      )}

      <div className="surface-card admin-table-card">
        <div className="admin-table-toolbar">
          <div className="query-search-input admin-search-box">
            <Search size={15} aria-hidden="true" />
            <input
              className="input"
              aria-label="搜索成员"
              placeholder="搜索姓名 / 账号 / 邮箱"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
            />
          </div>
          <div className="admin-filter-pills" role="group" aria-label="按角色筛选">
            <button
              type="button"
              aria-pressed={roleFilter === 'ALL'}
              className={`action-filter-pill${roleFilter === 'ALL' ? ' is-active' : ''}`}
              onClick={() => setRoleFilter('ALL')}
            >
              全部 ({memberList.length})
            </button>
            {roles.map((role) => (
              <button
                key={role}
                type="button"
                aria-pressed={roleFilter === role}
                className={`action-filter-pill mono${roleFilter === role ? ' is-active' : ''}`}
                onClick={() => setRoleFilter(role)}
              >
                {role}
              </button>
            ))}
          </div>
        </div>

        <Table>
          <thead>
            <tr>
              <th>用户</th>
              <th>账号</th>
              <th>邮箱</th>
              <th>角色</th>
              <th className="col-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            {members.isLoading ? (
              <tr>
                <td colSpan={5}>
                  <p className="muted admin-empty-inline">正在加载项目成员…</p>
                </td>
              </tr>
            ) : filteredMembers.length === 0 ? (
              <tr>
                <td colSpan={5}>
                  <EmptyState compact title="暂无匹配成员" description="尝试调整搜索词或点击右上角「邀请成员」。" />
                </td>
              </tr>
            ) : (
              filteredMembers.map((member) => {
                const draftRole = rolesByMember[member.id] ?? member.role;
                const isDirty = draftRole !== member.role;
                const initial = (member.displayName || member.username || '?').slice(0, 1).toUpperCase();
                return (
                  <tr key={member.id}>
                    <td>
                      <div className="member-user-cell">
                        <span className="member-avatar mono" aria-hidden="true">{initial}</span>
                        <div className="member-user-meta">
                          <strong>{member.displayName}</strong>
                          {isDirty && <span className="member-dirty-tag mono">待保存变更</span>}
                        </div>
                      </div>
                    </td>
                    <td>
                      <code className="code-inline">{member.username}</code>
                    </td>
                    <td className="muted">{member.email ?? '-'}</td>
                    <td>
                      <Select
                        className="select member-role-select"
                        aria-label="成员角色"
                        value={draftRole}
                        disabled={!canManageMembers}
                        onChange={(event) => setRolesByMember((current) => ({ ...current, [member.id]: event.target.value }))}
                      >
                        {roles.map((role) => (
                          <option key={role} value={role}>
                            {role}
                          </option>
                        ))}
                      </Select>
                    </td>
                    <td className="col-actions">
                      <div className="actions member-row-actions">
                        <Button
                          size="sm"
                          variant={isDirty ? 'primary' : 'secondary'}
                          disabled={!canManageMembers}
                          onClick={() => updateRole.mutate({ memberId: member.id, role: draftRole })}
                        >
                          保存角色
                        </Button>
                        <Button size="sm" variant="danger" disabled={!canManageMembers} onClick={() => removeMember.mutate(member.id)}>
                          移除
                        </Button>
                      </div>
                    </td>
                  </tr>
                );
              })
            )}
          </tbody>
        </Table>
      </div>

      <Modal
        open={isInviteOpen}
        icon={<UserPlus size={17} />}
        eyebrow="PROJECT RBAC · 成员邀请"
        title="邀请成员"
        subtitle="通过已注册系统账号邀请成员加入项目并分配初始权限角色。"
        onClose={() => setInviteOpen(false)}
        footer={
          <>
            <Button type="button" variant="secondary" onClick={() => setInviteOpen(false)}>
              取消
            </Button>
            <Button type="submit" form="invite-member-form" variant="primary" disabled={!canManageMembers || addMember.isPending}>
              添加成员
            </Button>
          </>
        }
      >
        <form id="invite-member-form" className="stack-form" onSubmit={onAddMember}>
          <TextField
            label="用户账号"
            name="username"
            hint="例如 analyst（仅支持已注册系统账号）"
            required
          />
          <SelectField label="新成员角色" name="role" defaultValue="VIEWER">
            {roles.map((role) => (
              <option key={role} value={role}>
                {role}
              </option>
            ))}
          </SelectField>
        </form>
      </Modal>
    </section>
  );
}

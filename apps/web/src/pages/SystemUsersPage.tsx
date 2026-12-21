import { FormEvent, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { KeyRound, Search, ShieldCheck, UserCheck, UserCog, UserPlus, Users } from 'lucide-react';
import { api } from '../api/client';
import type { SystemRole, SystemUser } from '../api/types';
import { Button, EmptyState, Modal, ModalNotice, SelectField, Table, TextField } from '../components/ui';

const systemRoles: SystemRole[] = ['SYSTEM_ADMIN', 'SYSTEM_AUDITOR', 'USER'];
const statuses: SystemUser['status'][] = ['ACTIVE', 'DISABLED'];

type UserFilter = 'ALL' | 'ACTIVE' | 'DISABLED' | 'SYSTEM_ADMIN' | 'SYSTEM_AUDITOR';

export function SystemUsersPage() {
  const queryClient = useQueryClient();
  const users = useQuery({ queryKey: ['system-users'], queryFn: api.systemUsers });
  const [error, setError] = useState<string>();
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState<UserFilter>('ALL');
  const [isCreateOpen, setCreateOpen] = useState(false);
  const [resetTarget, setResetTarget] = useState<SystemUser>();
  const [drafts, setDrafts] = useState<Record<string, { displayName: string; email: string; status: string; systemRole: string }>>({});

  const counts = useMemo(() => {
    const rows = users.data ?? [];
    return {
      total: rows.length,
      active: rows.filter((user) => user.status === 'ACTIVE').length,
      disabled: rows.filter((user) => user.status === 'DISABLED').length,
      admins: rows.filter((user) => user.systemRole === 'SYSTEM_ADMIN').length,
      auditors: rows.filter((user) => user.systemRole === 'SYSTEM_AUDITOR').length
    };
  }, [users.data]);

  const filteredUsers = useMemo(() => {
    const rows = users.data ?? [];
    const keyword = query.trim().toLowerCase();
    return rows.filter((user) => {
      if (filter === 'ACTIVE' && user.status !== 'ACTIVE') return false;
      if (filter === 'DISABLED' && user.status !== 'DISABLED') return false;
      if (filter === 'SYSTEM_ADMIN' && user.systemRole !== 'SYSTEM_ADMIN') return false;
      if (filter === 'SYSTEM_AUDITOR' && user.systemRole !== 'SYSTEM_AUDITOR') return false;
      if (!keyword) return true;
      return (
        user.username.toLowerCase().includes(keyword) ||
        user.displayName.toLowerCase().includes(keyword) ||
        (user.email ?? '').toLowerCase().includes(keyword)
      );
    });
  }, [users.data, query, filter]);

  const invalidateUsers = () => queryClient.invalidateQueries({ queryKey: ['system-users'] });
  const createUser = useMutation({
    mutationFn: api.createSystemUser,
    onSuccess: () => {
      setCreateOpen(false);
      invalidateUsers();
    }
  });
  const updateUser = useMutation({
    mutationFn: ({ userId, body }: { userId: string; body: { displayName: string; email?: string; status: string; systemRole: string } }) =>
      api.updateSystemUser(userId, body),
    onSuccess: invalidateUsers
  });
  const resetPassword = useMutation({
    mutationFn: ({ userId, newPassword }: { userId: string; newPassword: string }) =>
      api.resetSystemUserPassword(userId, newPassword),
    onSuccess: () => {
      setResetTarget(undefined);
      invalidateUsers();
    }
  });

  function onResetPassword(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!resetTarget) return;
    const data = new FormData(event.currentTarget);
    const newPassword = String(data.get('newPassword') ?? '');
    const confirmPassword = String(data.get('confirmPassword') ?? '');
    if (newPassword !== confirmPassword) {
      setError('两次输入的新密码不一致');
      return;
    }
    setError(undefined);
    resetPassword.mutate({ userId: resetTarget.id, newPassword });
  }

  function draftFor(user: SystemUser) {
    return drafts[user.id] ?? {
      displayName: user.displayName,
      email: user.email ?? '',
      status: user.status,
      systemRole: user.systemRole
    };
  }

  function patchDraft(user: SystemUser, patch: Partial<{ displayName: string; email: string; status: string; systemRole: string }>) {
    setDrafts((current) => ({
      ...current,
      [user.id]: {
        ...draftFor(user),
        ...patch
      }
    }));
  }

  function onCreateUser(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    createUser.mutate({
      username: String(data.get('username') ?? '').trim(),
      displayName: String(data.get('displayName') ?? '').trim(),
      email: String(data.get('email') ?? '').trim() || undefined,
      password: String(data.get('password') ?? ''),
      systemRole: String(data.get('systemRole') ?? 'USER')
    });
  }

  function onSaveUser(user: SystemUser) {
    const draft = draftFor(user);
    updateUser.mutate({
      userId: user.id,
      body: {
        displayName: draft.displayName.trim(),
        email: draft.email.trim() || undefined,
        status: draft.status,
        systemRole: draft.systemRole
      }
    });
  }

  return (
    <section className="admin-studio-page">
      <div className="admin-hero surface-card">
        <div className="admin-hero-glow" aria-hidden="true" />
        <div className="admin-hero-copy">
          <span className="admin-hero-badge">
            <Users size={12} aria-hidden="true" />
            SYSTEM RBAC · 平台系统账号管理
          </span>
          <h2>平台系统账号与全局角色治理</h2>
          <p>共 {counts.total} 个账号，可调整显示名称、邮箱、启用状态与系统角色。</p>
        </div>
        <div className="admin-hero-actions">
          <Button variant="primary" onClick={() => setCreateOpen(true)}>
            <UserPlus size={14} aria-hidden="true" />
            新增用户
          </Button>
        </div>
      </div>

      <div className="stats-grid members-stats">
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">TOTAL ACCOUNTS</span>
            <span className="stat-icon stat-icon-object" aria-hidden="true">
              <Users size={15} />
            </span>
          </div>
          <div className="stat-value font-mono">{counts.total}</div>
          <div className="stat-change">平台系统账号总数</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">ACTIVE</span>
            <span className="stat-icon stat-icon-action" aria-hidden="true">
              <UserCheck size={15} />
            </span>
          </div>
          <div className="stat-value font-mono">{counts.active}</div>
          <div className="stat-change">可登录账号</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">SYSTEM_ADMIN</span>
            <span className="stat-icon stat-icon-event" aria-hidden="true">
              <ShieldCheck size={15} />
            </span>
          </div>
          <div className="stat-value font-mono">{counts.admins}</div>
          <div className="stat-change">系统管理员</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">AUDITOR / DISABLED</span>
            <span className="stat-icon stat-icon-rule" aria-hidden="true">
              <UserCog size={15} />
            </span>
          </div>
          <div className="stat-value font-mono">{counts.auditors + counts.disabled}</div>
          <div className="stat-change">审计员 {counts.auditors} · 已停用 {counts.disabled}</div>
        </article>
      </div>

      <div className="surface-card admin-table-card">
        <div className="admin-table-toolbar">
          <div className="query-search-input admin-search-box">
            <Search size={14} aria-hidden="true" />
            <input
              className="input"
              aria-label="搜索系统用户"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="搜索用户名、显示名称或邮箱…"
            />
          </div>
          <div className="admin-filter-pills" role="group" aria-label="系统用户筛选">
            {([
              { id: 'ALL', label: `全部 ${counts.total}` },
              { id: 'ACTIVE', label: `启用 ${counts.active}` },
              { id: 'DISABLED', label: `停用 ${counts.disabled}` },
              { id: 'SYSTEM_ADMIN', label: `管理员 ${counts.admins}` },
              { id: 'SYSTEM_AUDITOR', label: `审计员 ${counts.auditors}` }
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

        <Table>
          <thead>
            <tr>
              <th>用户</th>
              <th>账号</th>
              <th>邮箱</th>
              <th>状态</th>
              <th>系统角色</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            {filteredUsers.map((user) => {
              const draft = draftFor(user);
              const isDirty =
                draft.displayName !== user.displayName ||
                draft.email !== (user.email ?? '') ||
                draft.status !== user.status ||
                draft.systemRole !== user.systemRole;
              const initial = (user.displayName || user.username).trim().charAt(0).toUpperCase() || '?';
              return (
                <tr key={user.id}>
                  <td>
                    <div className="member-user-cell">
                      <span className="member-avatar" aria-hidden="true">{initial}</span>
                      <div className="member-user-meta system-user-field-wrap">
                        <input
                          className="input system-user-input"
                          aria-label="显示名称"
                          value={draft.displayName}
                          onChange={(event) => patchDraft(user, { displayName: event.target.value })}
                        />
                        {isDirty && <span className="member-dirty-tag">未保存变更</span>}
                      </div>
                    </div>
                  </td>
                  <td>
                    <div className="system-user-account">
                      <code className="code-inline">{user.username}</code>
                      {user.hasLocalCredential === false && <span className="pill">SSO</span>}
                    </div>
                  </td>
                  <td>
                    <input
                      className="input system-user-input"
                      aria-label="邮箱"
                      placeholder="未设置邮箱"
                      value={draft.email}
                      onChange={(event) => patchDraft(user, { email: event.target.value })}
                    />
                  </td>
                  <td>
                    <select
                      className="select system-user-status-select"
                      aria-label="账号状态"
                      value={draft.status}
                      onChange={(event) => patchDraft(user, { status: event.target.value })}
                    >
                      {statuses.map((status) => (
                        <option key={status} value={status}>{status}</option>
                      ))}
                    </select>
                  </td>
                  <td>
                    <select
                      className="select member-role-select"
                      aria-label="系统角色"
                      value={draft.systemRole}
                      onChange={(event) => patchDraft(user, { systemRole: event.target.value })}
                    >
                      {systemRoles.map((role) => (
                        <option key={role} value={role}>{role}</option>
                      ))}
                    </select>
                  </td>
                  <td>
                    <div className="row-actions member-row-actions">
                      <Button
                        size="sm"
                        variant={isDirty ? 'primary' : 'secondary'}
                        onClick={() => onSaveUser(user)}
                        disabled={updateUser.isPending}
                      >
                        保存
                      </Button>
                      <Button
                        size="sm"
                        variant="ghost"
                        disabled={user.hasLocalCredential === false}
                        title={user.hasLocalCredential === false ? '该账号使用 SSO 登录，没有本地密码可重置' : undefined}
                        onClick={() => {
                          setError(undefined);
                          setResetTarget(user);
                        }}
                      >
                        重置密码
                      </Button>
                    </div>
                  </td>
                </tr>
              );
            })}
            {!filteredUsers.length && (
              <tr>
                <td colSpan={6}>
                  <EmptyState
                    compact
                    title={users.data?.length ? '暂无匹配账号' : '暂无系统用户'}
                    description={users.data?.length ? '尝试调整搜索词或切换上方筛选标签。' : '点击右上角「新增用户」创建第一个平台账号。'}
                  />
                </td>
              </tr>
            )}
          </tbody>
        </Table>
      </div>


      <Modal
        open={isCreateOpen}
        icon={<UserPlus size={17} />}
        eyebrow="SYSTEM IDENTITY · 账户创建"
        title="新增用户"
        subtitle="创建平台系统账号并分配初始系统级角色。"
        onClose={() => setCreateOpen(false)}
        footer={
          <>
            <Button type="button" variant="secondary" onClick={() => setCreateOpen(false)}>
              取消
            </Button>
            <Button type="submit" form="create-system-user-form" variant="primary" disabled={createUser.isPending}>
              创建用户
            </Button>
          </>
        }
      >
        <form id="create-system-user-form" className="stack-form" onSubmit={onCreateUser}>
          <TextField label="用户名" name="username" required />
          <TextField label="显示名称" name="displayName" required />
          <TextField label="邮箱" name="email" type="email" />
          <TextField label="初始密码" name="password" type="password" required />
          <SelectField label="系统角色" name="systemRole" defaultValue="USER">
            {systemRoles.map((role) => (
              <option key={role} value={role}>{role}</option>
            ))}
          </SelectField>
        </form>
      </Modal>

      <Modal
        open={Boolean(resetTarget)}
        size="sm"
        tone="warning"
        icon={<KeyRound size={17} />}
        eyebrow="SECURITY RESET · 凭据重置"
        title={`重置密码：${resetTarget?.username ?? ''}`}
        subtitle="设置新密码后将强制失效该用户的全部在线会话。"
        onClose={() => setResetTarget(undefined)}
        footer={
          <>
            <Button type="button" variant="secondary" onClick={() => setResetTarget(undefined)}>
              取消
            </Button>
            <Button type="submit" form="reset-password-form" variant="primary" disabled={resetPassword.isPending}>
              确认重置
            </Button>
          </>
        }
      >
        <form id="reset-password-form" className="stack-form" onSubmit={onResetPassword}>
          <ModalNotice tone="warning">
            将为用户 {resetTarget?.displayName} 设置新密码；该用户的所有现有会话将被强制下线。
          </ModalNotice>
          <TextField label="新密码" name="newPassword" type="password" required minLength={8} />
          <TextField label="确认新密码" name="confirmPassword" type="password" required minLength={8} />
          {error && <p className="form-error">{error}</p>}
        </form>
      </Modal>
    </section>
  );
}

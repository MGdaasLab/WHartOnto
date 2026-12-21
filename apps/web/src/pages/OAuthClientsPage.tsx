import { FormEvent, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Boxes, CheckCircle2, KeyRound, Lock, Plus, Search, ShieldCheck } from 'lucide-react';
import { api } from '../api/client';
import { MCP_SCOPES } from '../api/scopes';
import type { OAuthClientSummary, SaveOAuthClientRequest } from '../api/types';
import { Button, EmptyState, Modal, ModalNotice, Table, TextField, showSuccessToast } from '../components/ui';

const ALL_SCOPES: string[] = [...MCP_SCOPES];
const ALL_GRANT_TYPES = ['authorization_code', 'refresh_token', 'client_credentials'];

type OAuthClientFilter = 'ALL' | 'ENABLED' | 'DISABLED' | 'CONFIDENTIAL' | 'PUBLIC';

/**
 * OAuth 应用管理页(WHONTO-103,SYSTEM_ADMIN):
 * 列表/新建/编辑/禁用/启用/轮换 secret;secret 明文仅弹窗一次性展示。
 */
export function OAuthClientsPage() {
  const queryClient = useQueryClient();
  const clients = useQuery({ queryKey: ['system-oauth-clients'], queryFn: api.systemOauthClients });
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState<OAuthClientFilter>('ALL');
  const [isCreateOpen, setCreateOpen] = useState(false);
  const [secretModal, setSecretModal] = useState<{ clientId: string; secret: string }>();

  const rows = clients.data ?? [];

  const counts = useMemo(
    () => ({
      total: rows.length,
      enabled: rows.filter((client) => client.status === 'ENABLED').length,
      disabled: rows.filter((client) => client.status === 'DISABLED').length,
      confidential: rows.filter((client) => client.confidential).length,
      publicCount: rows.filter((client) => !client.confidential).length,
      pkce: rows.filter((client) => client.requireProofKey).length
    }),
    [rows]
  );

  const filteredClients = useMemo(() => {
    const keyword = query.trim().toLowerCase();
    return rows.filter((client) => {
      if (filter === 'ENABLED' && client.status !== 'ENABLED') return false;
      if (filter === 'DISABLED' && client.status !== 'DISABLED') return false;
      if (filter === 'CONFIDENTIAL' && !client.confidential) return false;
      if (filter === 'PUBLIC' && client.confidential) return false;
      if (!keyword) return true;
      return (
        client.clientName.toLowerCase().includes(keyword) ||
        client.clientId.toLowerCase().includes(keyword) ||
        client.redirectUris.some((uri) => uri.toLowerCase().includes(keyword)) ||
        client.scopes.some((scope) => scope.toLowerCase().includes(keyword))
      );
    });
  }, [rows, query, filter]);

  const invalidate = () => queryClient.invalidateQueries({ queryKey: ['system-oauth-clients'] });

  const createClient = useMutation({
    mutationFn: api.createOauthClient,
    onSuccess: (created) => {
      setCreateOpen(false);
      invalidate();
      if (created.clientSecret) {
        setSecretModal({ clientId: created.clientId, secret: created.clientSecret });
      }
    }
  });
  const rotateSecret = useMutation({
    mutationFn: api.rotateOauthClientSecret,
    onSuccess: (rotated) => {
      setSecretModal({ clientId: rotated.clientId, secret: rotated.clientSecret });
      showSuccessToast('密钥已轮换');
    }
  });
  const updateStatus = useMutation({
    mutationFn: ({ id, status }: { id: string; status: 'ENABLED' | 'DISABLED' }) =>
      api.updateOauthClientStatus(id, status),
    onSuccess: invalidate
  });

  function submitCreate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const body: SaveOAuthClientRequest = {
      clientName: String(data.get('clientName') ?? '').trim(),
      confidential: data.get('confidential') === 'on',
      redirectUris: String(data.get('redirectUris') ?? '')
        .split(/\r?\n/)
        .map((line) => line.trim())
        .filter(Boolean),
      scopes: ALL_SCOPES.filter((scope) => data.get(`scope-${scope}`) === 'on'),
      grantTypes: ALL_GRANT_TYPES.filter((grant) => data.get(`grant-${grant}`) === 'on'),
      requireProofKey: data.get('requireProofKey') === 'on',
      requireConsent: data.get('requireConsent') === 'on',
      accessTokenTtlSeconds: Number(data.get('accessTokenTtl') ?? 3600),
      refreshTokenTtlSeconds: Number(data.get('refreshTokenTtl') ?? 2592000)
    };
    createClient.mutate(body);
  }

  return (
    <section className="admin-studio-page">
      <div className="admin-hero surface-card">
        <div className="admin-hero-glow" aria-hidden="true" />
        <div className="admin-hero-copy">
          <span className="admin-hero-badge">
            <KeyRound size={12} aria-hidden="true" />
            OAUTH 2.0 GATEWAY · 第三方应用接入
          </span>
          <h2>OAuth 2.0 客户端与授权凭据管理</h2>
          <p>共 {counts.total} 个应用，管理回调地址、Scopes 与启用状态。</p>
        </div>
        <div className="admin-hero-actions">
          <Button variant="primary" onClick={() => setCreateOpen(true)}>
            <Plus size={14} aria-hidden="true" />
            新建应用
          </Button>
        </div>
      </div>

      <div className="stats-grid members-stats">
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">TOTAL CLIENTS</span>
            <span className="stat-icon stat-icon-object" aria-hidden="true">
              <Boxes size={15} />
            </span>
          </div>
          <div className="stat-value font-mono">{counts.total}</div>
          <div className="stat-change">已接入 OAuth 应用</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">ENABLED</span>
            <span className="stat-icon stat-icon-action" aria-hidden="true">
              <CheckCircle2 size={15} />
            </span>
          </div>
          <div className="stat-value font-mono">{counts.enabled}</div>
          <div className="stat-change">启用中应用</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">CONFIDENTIAL</span>
            <span className="stat-icon stat-icon-rule" aria-hidden="true">
              <Lock size={15} />
            </span>
          </div>
          <div className="stat-value font-mono">{counts.confidential}</div>
          <div className="stat-change">服务端机密 · 公开 {counts.publicCount}</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">PKCE ENFORCED</span>
            <span className="stat-icon stat-icon-event" aria-hidden="true">
              <ShieldCheck size={15} />
            </span>
          </div>
          <div className="stat-value font-mono">{counts.pkce}</div>
          <div className="stat-change">强制 PKCE 校验</div>
        </article>
      </div>

      <div className="surface-card admin-table-card">
        <div className="admin-table-toolbar">
          <div className="query-search-input admin-search-box">
            <Search size={14} aria-hidden="true" />
            <input
              className="input"
              aria-label="搜索 OAuth 应用"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="搜索应用名称、client_id、Scope 或回调地址…"
            />
          </div>
          <div className="admin-filter-pills" role="group" aria-label="OAuth 应用筛选">
            {([
              { id: 'ALL', label: `全部 ${counts.total}` },
              { id: 'ENABLED', label: `启用中 ${counts.enabled}` },
              { id: 'DISABLED', label: `停用 ${counts.disabled}` },
              { id: 'CONFIDENTIAL', label: `机密 ${counts.confidential}` },
              { id: 'PUBLIC', label: `公开 ${counts.publicCount}` }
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
              <th>应用名称</th>
              <th>client_id</th>
              <th>类型</th>
              <th>回调地址</th>
              <th>Scopes</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            {filteredClients.map((client) => (
              <tr key={client.id}>
                <td>
                  <div className="oauth-client-cell">
                    <span className="oauth-client-icon" aria-hidden="true">
                      <KeyRound size={14} />
                    </span>
                    <div className="oauth-client-meta">
                      <strong>{client.clientName}</strong>
                      <span className="oauth-grant-sub font-mono">
                        {client.grantTypes.join(' · ')}
                        {client.requireProofKey ? ' · PKCE' : ''}
                      </span>
                    </div>
                  </div>
                </td>
                <td>
                  <code className="code-inline">{client.clientId}</code>
                </td>
                <td>
                  <span className={client.confidential ? 'pill oauth-type-confidential' : 'pill oauth-type-public'}>
                    {client.confidential ? '机密' : '公开'}
                  </span>
                </td>
                <td>
                  {client.redirectUris.length ? (
                    <div className="oauth-chip-list">
                      {client.redirectUris.map((uri) => (
                        <span className="oauth-uri-chip font-mono" key={uri}>{uri}</span>
                      ))}
                    </div>
                  ) : (
                    <span className="muted">无回调地址</span>
                  )}
                </td>
                <td>
                  {client.scopes.length ? (
                    <div className="oauth-chip-list">
                      {client.scopes.map((scope) => (
                        <span className="oauth-scope-chip font-mono" key={scope}>{scope}</span>
                      ))}
                    </div>
                  ) : (
                    <span className="muted">-</span>
                  )}
                </td>
                <td>
                  {client.status === 'ENABLED'
                    ? (
                      <span className="pill pill-info oauth-status-pill">
                        <span className="status-dot active" aria-hidden="true" />
                        已启用
                      </span>
                    )
                    : (
                      <span className="pill oauth-status-pill">
                        <span className="status-dot" aria-hidden="true" />
                        已禁用
                      </span>
                    )}
                </td>
                <td>
                  <div className="table-actions member-row-actions">
                    {client.confidential && (
                      <Button
                        size="sm"
                        variant="ghost"
                        disabled={rotateSecret.isPending}
                        onClick={() => rotateSecret.mutate(client.id)}
                      >
                        轮换密钥
                      </Button>
                    )}
                    {client.status === 'ENABLED' ? (
                      <Button
                        size="sm"
                        variant="ghost"
                        onClick={() => updateStatus.mutate({ id: client.id, status: 'DISABLED' })}
                      >
                        禁用
                      </Button>
                    ) : (
                      <Button
                        size="sm"
                        variant="secondary"
                        onClick={() => updateStatus.mutate({ id: client.id, status: 'ENABLED' })}
                      >
                        启用
                      </Button>
                    )}
                  </div>
                </td>
              </tr>
            ))}
            {!filteredClients.length && (
              <tr>
                <td colSpan={7}>
                  <EmptyState
                    compact
                    title={rows.length ? '暂无匹配 OAuth 应用' : '暂无已接入的 OAuth 应用'}
                    description={rows.length ? '尝试调整搜索词或切换上方筛选标签。' : '点击右上角「新建应用」注册第一个 OAuth 2.0 客户端。'}
                  />
                </td>
              </tr>
            )}
          </tbody>
        </Table>
      </div>

      <Modal
        open={isCreateOpen}
        size="md"
        icon={<ShieldCheck size={17} />}
        eyebrow="OAUTH 2.0 · 应用接入"
        title="新建 OAuth 应用"
        subtitle="注册外部 OAuth 客户端并配置回调地址、权限作用域与令牌有效期。"
        onClose={() => setCreateOpen(false)}
        footer={
          <>
            <Button variant="secondary" onClick={() => setCreateOpen(false)} disabled={createClient.isPending}>
              取消
            </Button>
            <Button variant="primary" type="submit" form="create-oauth-client-form" disabled={createClient.isPending}>
              {createClient.isPending ? '创建中...' : '创建'}
            </Button>
          </>
        }
      >
        <form id="create-oauth-client-form" className="oauth-client-form" onSubmit={submitCreate}>
          <TextField label="应用名称" name="clientName" required />
          <label className="field">
            <span className="field-label">回调 URI(每行一个)</span>
            <textarea
              className="input"
              aria-label="回调 URI"
              name="redirectUris"
              rows={3}
              required
            />
          </label>
          <fieldset className="oauth-client-options">
            <legend>可用 Scopes</legend>
            <div className="oauth-option-grid">
              {ALL_SCOPES.map((scope) => (
                <label key={scope} className="oauth-option">
                  <input type="checkbox" name={`scope-${scope}`} defaultChecked={scope === 'profile'} />
                  <span>{scope}</span>
                </label>
              ))}
            </div>
          </fieldset>
          <fieldset className="oauth-client-options">
            <legend>授权类型</legend>
            <div className="oauth-option-grid">
              {ALL_GRANT_TYPES.map((grant) => (
                <label key={grant} className="oauth-option">
                  <input type="checkbox" name={`grant-${grant}`} defaultChecked={grant === 'authorization_code'} />
                  <span>{grant}</span>
                </label>
              ))}
            </div>
          </fieldset>
          <div className="oauth-toggles">
            <label className="oauth-option">
              <input type="checkbox" name="confidential" />
              <span>机密客户端(签发 client_secret)</span>
            </label>
            <label className="oauth-option">
              <input type="checkbox" name="requireProofKey" defaultChecked />
              <span>强制 PKCE</span>
            </label>
            <label className="oauth-option">
              <input type="checkbox" name="requireConsent" defaultChecked />
              <span>需要用户同意</span>
            </label>
          </div>
          <TextField label="访问令牌有效期(秒)" name="accessTokenTtl" type="number" defaultValue={3600} />
          <TextField label="刷新令牌有效期(秒)" name="refreshTokenTtl" type="number" defaultValue={2592000} />
        </form>
      </Modal>

      <Modal
        open={Boolean(secretModal)}
        size="sm"
        tone="success"
        icon={<KeyRound size={17} />}
        eyebrow="ONE-TIME SECRET · 密钥凭据"
        title="客户端密钥(仅显示一次)"
        subtitle="请妥善保存该客户端密钥，关闭窗口后系统不再保留明文。"
        onClose={() => setSecretModal(undefined)}
        footer={
          <Button variant="primary" onClick={() => setSecretModal(undefined)}>我已保存</Button>
        }
      >
        <div className="stack-form">
          <ModalNotice tone="warning">
            请立即保存 {secretModal?.clientId} 的密钥，关闭后将无法再次查看：
          </ModalNotice>
          <code className="oauth-secret-value">{secretModal?.secret}</code>
        </div>
      </Modal>
    </section>
  );
}

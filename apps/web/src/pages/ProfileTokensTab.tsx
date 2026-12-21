import { useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { AlertTriangle, Check, Copy, KeyRound, Plus, ShieldCheck, Terminal } from 'lucide-react';
import { api } from '../api/client';
import { MCP_SCOPES, scopeLabel } from '../api/scopes';
import type { ApiTokenSummary, CreatedApiToken } from '../api/types';
import { Button, Card, ConfirmModal, EmptyState, Modal, ModalNotice, Table, TextField, showErrorToast, showSuccessToast } from '../components/ui';
import { ProfileAuthorizedAppsCard } from './ProfileAuthorizedAppsCard';

/** mcp 总开关强制授权,UI 锁定不可取消。 */
const MASTER_SCOPE = 'mcp';
const SELECTABLE_SCOPES: string[] = MCP_SCOPES.filter((scope) => scope !== MASTER_SCOPE);

function formatDateTime(value?: string) {
  if (!value) return undefined;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString('zh-CN', { hour12: false });
}

/**
 * 接入令牌 Tab:个人访问令牌(PAT)的创建/列表/吊销 + MCP 接入说明。
 * 令牌明文仅创建弹窗展示一次;创建时必须勾选 scope(mcp 总开关锁定包含,
 * 其余至少再选 1 个),令牌仅能调用勾选 scope 对应的 MCP 工具。
 */
export function ProfileTokensTab() {
  const queryClient = useQueryClient();
  const tokens = useQuery({ queryKey: ['me', 'tokens'], queryFn: api.apiTokens });
  const [isCreateOpen, setCreateOpen] = useState(false);
  const [tokenName, setTokenName] = useState('');
  const [selectedScopes, setSelectedScopes] = useState<Set<string>>(new Set());
  const [created, setCreated] = useState<CreatedApiToken>();
  const [revoking, setRevoking] = useState<ApiTokenSummary>();
  const [copied, setCopied] = useState(false);

  const createToken = useMutation({
    mutationFn: api.createApiToken,
    onSuccess: (result) => {
      setCreated(result);
      setTokenName('');
      setSelectedScopes(new Set());
      queryClient.invalidateQueries({ queryKey: ['me', 'tokens'] });
    }
  });

  const revokeToken = useMutation({
    mutationFn: api.revokeApiToken,
    onSuccess: () => {
      setRevoking(undefined);
      queryClient.invalidateQueries({ queryKey: ['me', 'tokens'] });
      showSuccessToast('令牌已吊销');
    }
  });

  function toggleScope(scope: string) {
    setSelectedScopes((current) => {
      const next = new Set(current);
      if (next.has(scope)) {
        next.delete(scope);
      } else {
        next.add(scope);
      }
      return next;
    });
  }

  function closeCreateDialog() {
    setCreateOpen(false);
    setTokenName('');
    setSelectedScopes(new Set());
  }

  function submitCreate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const name = tokenName.trim();
    if (!name) {
      showErrorToast('请输入令牌名称');
      return;
    }
    if (selectedScopes.size === 0) {
      showErrorToast('请至少勾选一个权限范围（mcp 之外的 scope）');
      return;
    }
    createToken.mutate({ name, scopes: [MASTER_SCOPE, ...selectedScopes] });
  }

  async function copyToken() {
    if (!created) return;
    try {
      await navigator.clipboard.writeText(created.token);
      setCopied(true);
      showSuccessToast('已复制到剪贴板');
    } catch {
      showErrorToast('复制失败，请手动选择复制');
    }
  }

  function closeCreatedDialog() {
    setCreated(undefined);
    setCopied(false);
    setCreateOpen(false);
  }

  const rows = tokens.data ?? [];
  const activeCount = rows.filter((token) => !token.revokedAt && token.scopes && token.scopes.length > 0).length;

  return (
    <div className="profile-tokens">
      <Card className="surface-card profile-panel profile-panel-divided">
        <div className="profile-panel-head">
          <div className="profile-panel-title">
            <span className="profile-panel-icon" aria-hidden="true">
              <KeyRound size={18} />
            </span>
            <div>
              <h3>接入令牌</h3>
              <p>个人访问令牌（PAT）用于 MCP 等外部 AI 客户端以 Bearer 方式调用本平台。令牌明文仅创建时展示一次，请立即妥善保存。</p>
            </div>
          </div>
          <div className="profile-panel-head-actions">
            <span className="pill pill-info font-mono">生效 {activeCount} / {rows.length}</span>
            <Button variant="primary" onClick={() => setCreateOpen(true)}>
              <Plus aria-hidden="true" size={14} />
              创建令牌
            </Button>
          </div>
        </div>

        {rows.length === 0 && !tokens.isLoading ? (
          <EmptyState
            compact
            title="暂无接入令牌"
            description="创建一个令牌后，即可在支持 MCP 的 AI 客户端中接入本平台。"
          />
        ) : (
          <Table>
            <thead>
              <tr>
                <th>名称</th>
                <th>权限范围</th>
                <th>创建时间</th>
                <th>最近使用</th>
                <th>状态</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((token) => {
                const revoked = Boolean(token.revokedAt);
                const legacy = !revoked && (!token.scopes || token.scopes.length === 0);
                return (
                  <tr key={token.id}>
                    <td>
                      <code className="code-inline">{token.name}</code>
                    </td>
                    <td>
                      {legacy ? (
                        <span className="pill pill-danger">未授权（已失效）</span>
                      ) : (
                        <span className="token-scope-list" title={token.scopes.join(' ')}>
                          {token.scopes.map((scope) => scopeLabel(scope)).join('、')}
                        </span>
                      )}
                    </td>
                    <td className="font-mono">{formatDateTime(token.createdAt)}</td>
                    <td className="font-mono">{formatDateTime(token.lastUsedAt) ?? '从未使用'}</td>
                    <td>
                      <span className={`pill oauth-status-pill ${revoked || legacy ? 'pill-danger' : 'pill-success'}`}>
                        <span className={`status-dot${revoked || legacy ? '' : ' active'}`} aria-hidden="true" />
                        {revoked ? '已吊销' : legacy ? '已失效' : '生效中'}
                      </span>
                    </td>
                    <td>
                      {!revoked && (
                        <Button size="sm" variant="danger" onClick={() => setRevoking(token)}>
                          吊销
                        </Button>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </Table>
        )}
      </Card>

      <Card className="surface-card profile-panel profile-panel-divided">
        <div className="profile-panel-head">
          <div className="profile-panel-title">
            <span className="profile-panel-icon is-terminal" aria-hidden="true">
              <Terminal size={18} />
            </span>
            <div>
              <h3>MCP 接入说明</h3>
              <p>在支持 MCP（Streamable HTTP）的外部客户端中通过 Bearer 鉴权接入本平台。</p>
            </div>
          </div>
        </div>
        <div className="token-guide">
          <p>在支持 MCP（Streamable HTTP）的客户端中按以下方式配置：</p>
          <pre className="font-mono"><code>{`Endpoint:  /mcp\n认证方式:  Authorization: Bearer <你的令牌>`}</code></pre>
          <p className="muted">令牌仅能调用创建时勾选的权限范围对应的 MCP 工具；吊销后立即失效。所有 MCP 工具调用都会记录到项目审计日志。</p>
        </div>
      </Card>

      {/* WHONTO-103:已授权的第三方 OAuth 应用(与 PAT 并列,同为第三方接入管理) */}
      <ProfileAuthorizedAppsCard />

      <Modal
        open={isCreateOpen}
        size="md"
        icon={<KeyRound size={17} />}
        eyebrow="PERSONAL ACCESS TOKEN · 接入凭证"
        title="创建接入令牌"
        subtitle="按最小权限原则勾选业务 Scope，生成后请立即保存。"
        onClose={closeCreateDialog}
        footer={
          <>
            <Button type="button" variant="secondary" onClick={closeCreateDialog}>取消</Button>
            <Button type="submit" form="create-pat-form" variant="primary" disabled={createToken.isPending}>
              {createToken.isPending ? '创建中...' : '生成令牌'}
            </Button>
          </>
        }
      >
        <form id="create-pat-form" className="stack-form" onSubmit={submitCreate}>
          <TextField
            label="令牌名称"
            value={tokenName}
            onChange={(event) => setTokenName(event.target.value)}
            placeholder="如 mcp-claude"
          />
          <p className="muted">名称仅用于备注用途，建议标注接入的客户端。</p>
          <fieldset className="oauth-client-options">
            <legend>权限范围（Scope）</legend>
            <label className="oauth-option" title="MCP 端点总开关，所有令牌必含">
              <input type="checkbox" checked disabled aria-label="mcp（必选）" />
              <span>{MASTER_SCOPE}（必选）· {scopeLabel(MASTER_SCOPE)}</span>
            </label>
            <div className="oauth-option-grid">
              {SELECTABLE_SCOPES.map((scope) => (
                <label key={scope} className="oauth-option" title={scope}>
                  <input
                    type="checkbox"
                    checked={selectedScopes.has(scope)}
                    onChange={() => toggleScope(scope)}
                  />
                  <span>{scopeLabel(scope)}</span>
                </label>
              ))}
            </div>
            <p className="muted">令牌仅能调用勾选范围对应的工具，权限不会超过你的账号权限。至少勾选一项。</p>
          </fieldset>
        </form>
      </Modal>

      <Modal
        open={Boolean(created)}
        size="sm"
        tone="success"
        icon={<ShieldCheck size={17} />}
        eyebrow="TOKEN ISSUED · 仅展示一次"
        title="令牌已创建"
        subtitle="请立即复制并妥善保管，关闭弹窗后系统将不再提供明文。"
        onClose={closeCreatedDialog}
        footer={
          <Button variant="primary" onClick={closeCreatedDialog}>我已保存，关闭</Button>
        }
      >
        <div className="stack-form">
          <ModalNotice tone="warning">
            请立即复制并保存令牌明文 — <strong>仅此一次</strong>展示，关闭后无法再次查看。
          </ModalNotice>
          <div className="token-reveal">
            <code className="font-mono">{created?.token}</code>
            <Button size="sm" variant="secondary" onClick={() => void copyToken()}>
              {copied ? <Check aria-hidden="true" size={14} /> : <Copy aria-hidden="true" size={14} />}
              {copied ? '已复制' : '复制令牌'}
            </Button>
          </div>
          <p className="muted">权限范围：{created?.scopes.map((scope) => scopeLabel(scope)).join('、')}</p>
        </div>
      </Modal>

      <ConfirmModal
        open={Boolean(revoking)}
        tone="danger"
        icon={<AlertTriangle size={17} />}
        eyebrow="REVOKE TOKEN · 安全吊销"
        title="吊销令牌"
        subtitle="吊销后对应客户端的凭证将立即失效，操作不可逆。"
        description={revoking ? `确认吊销「${revoking.name}」？使用该令牌的 MCP 客户端将立即失去访问权限，且无法恢复。` : undefined}
        confirmLabel={revokeToken.isPending ? '吊销中...' : '确认吊销'}
        isPending={revokeToken.isPending}
        onConfirm={() => revoking && revokeToken.mutate(revoking.id)}
        onClose={() => setRevoking(undefined)}
      />
    </div>
  );
}

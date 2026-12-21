import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ShieldCheck, ShieldOff } from 'lucide-react';
import { api } from '../api/client';
import { Button, Card, EmptyState, showSuccessToast } from '../components/ui';

/**
 * 已授权应用卡片(WHONTO-103):
 * 展示使用当前账号授权过的第三方 OAuth 应用,撤销后其令牌立即失效。
 * 挂在「接入令牌」Tab 下,与 PAT 并列覆盖两类第三方接入管理。
 */
export function ProfileAuthorizedAppsCard() {
  const queryClient = useQueryClient();
  const authorizations = useQuery({
    queryKey: ['my-oauth-authorizations'],
    queryFn: api.myOauthAuthorizations
  });
  const revokeAuthorization = useMutation({
    mutationFn: api.revokeOauthAuthorization,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['my-oauth-authorizations'] });
      showSuccessToast('已撤销该应用的授权');
    }
  });
  const authorizedApps = Array.isArray(authorizations.data) ? authorizations.data : [];

  return (
    <Card className="surface-card profile-panel profile-panel-divided">
      <div className="profile-panel-head">
        <div className="profile-panel-title">
          <span className="profile-panel-icon is-oauth" aria-hidden="true">
            <ShieldCheck size={18} />
          </span>
          <div>
            <h3>已授权应用</h3>
            <p>使用你的账号授权过的第三方应用，撤销后其令牌立即失效。</p>
          </div>
        </div>
        <span className="pill font-mono">{authorizedApps.length} 个应用</span>
      </div>
      {authorizedApps.length === 0 ? (
        <EmptyState
          compact
          title="暂无已授权的第三方应用。"
          description="通过 OAuth 2.0 授权接入外部应用后，会显示在这里以便管理或撤销。"
        />
      ) : (
        <ul className="oauth-authorized-apps">
          {authorizedApps.map((authorization) => (
            <li key={authorization.clientId}>
              <div className="oauth-authorized-app-main">
                <div className="oauth-authorized-app-title">
                  <strong>{authorization.clientName}</strong>
                  <code className="code-inline">{authorization.clientId}</code>
                </div>
                <div className="oauth-chip-list">
                  {authorization.scopes.map((scope) => (
                    <span key={scope} className="oauth-scope-chip font-mono">{scope}</span>
                  ))}
                </div>
              </div>
              <Button
                size="sm"
                variant="ghost"
                disabled={revokeAuthorization.isPending}
                onClick={() => revokeAuthorization.mutate(authorization.clientId)}
              >
                <ShieldOff aria-hidden="true" size={14} />
                撤销授权
              </Button>
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}

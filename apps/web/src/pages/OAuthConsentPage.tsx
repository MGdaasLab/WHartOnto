import { useEffect, useMemo, useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { api } from '../api/client';
import type { OAuthConsentInfo } from '../api/types';
import { BrandMark } from '../components/BrandMark';
import { Button, Card, showErrorToast } from '../components/ui';

/**
 * OAuth 授权同意页(WHONTO-103):
 * 由后端 /oauth2/authorize 302 进入,携带原始授权查询参数;
 * 未登录时 App 层会渲染登录页,登录后回到本页继续。
 * 列出客户端开通的全部 scope 由用户勾选(请求的预勾选),令牌只含所选权限。
 */
export function OAuthConsentPage() {
  const query = useMemo(() => window.location.search.slice(1), []);
  const clientId = useMemo(
    () => new URLSearchParams(window.location.search).get('client_id') ?? '',
    []
  );
  const scope = useMemo(
    () => new URLSearchParams(window.location.search).get('scope') ?? '',
    []
  );

  const [info, setInfo] = useState<OAuthConsentInfo>();
  const [infoError, setInfoError] = useState<string>();
  const [selected, setSelected] = useState<Set<string>>(new Set());

  useEffect(() => {
    if (!clientId) {
      return;
    }
    let cancelled = false;
    setInfoError(undefined);
    void api
      .oauthConsentInfo(clientId, scope, query)
      .then((next) => {
        if (!cancelled) {
          setInfo(next);
          // 预勾选客户端请求的 scope
          setSelected(new Set(next.scopes.filter((entry) => entry.requested).map((entry) => entry.name)));
        }
      })
      .catch((exception) => {
        if (!cancelled) {
          setInfoError(exception instanceof Error ? exception.message : '加载授权信息失败');
        }
      });
    return () => {
      cancelled = true;
    };
  }, [clientId, scope, query]);

  const decide = useMutation({
    mutationFn: api.oauthConsentDecide,
    onSuccess: (decision) => {
      window.location.href = decision.continueUri;
    }
  });

  function toggleScope(name: string) {
    setSelected((current) => {
      const next = new Set(current);
      if (next.has(name)) {
        next.delete(name);
      } else {
        next.add(name);
      }
      return next;
    });
  }

  function submitDecision(approve: boolean) {
    if (!clientId) {
      showErrorToast('缺少 client_id 参数');
      return;
    }
    if (approve && selected.size === 0) {
      showErrorToast('请至少勾选一项权限');
      return;
    }
    decide.mutate({
      clientId,
      approve,
      scopes: Array.from(selected),
      query
    });
  }

  if (!clientId) {
    return (
      <main className="login-page">
        <section className="login-card">
          <h1>授权访问</h1>
          <p className="form-error">授权请求缺少 client_id 参数,请从客户端重新发起。</p>
        </section>
      </main>
    );
  }

  return (
    <main className="login-page">
      <section className="login-card oauth-consent-card">
        <div className="login-header">
          <BrandMark className="login-logo" title="WHartOnto" />
          <h1>授权访问</h1>
          <p>第三方应用请求访问你的 WHartOnto 账号</p>
        </div>
        {infoError && <p className="form-error">{infoError}</p>}
        {!info && !infoError && <p className="form-hint">正在加载授权信息...</p>}
        {info && (
          <>
            <Card className="oauth-consent-app">
              <strong data-testid="oauth-consent-client-name">{info.clientName}</strong>
              <p className="form-hint">
                来自 {info.redirectHost} 的应用请求以下权限,取消勾选可缩减该应用的实际访问范围:
              </p>
              <ul className="oauth-consent-scopes">
                {info.scopes.map((entry) => (
                  <li key={entry.name}>
                    <label className="oauth-consent-scope">
                      <input
                        type="checkbox"
                        checked={selected.has(entry.name)}
                        onChange={() => toggleScope(entry.name)}
                        disabled={decide.isPending}
                        aria-label={entry.label}
                      />
                      <span className="pill pill-info">{entry.name}</span>
                      <span>{entry.label}</span>
                    </label>
                  </li>
                ))}
              </ul>
            </Card>
            <div className="login-form oauth-consent-actions">
              <Button variant="secondary" type="button" disabled={decide.isPending} onClick={() => submitDecision(false)}>
                拒绝
              </Button>
              <Button variant="primary" type="button" disabled={decide.isPending} onClick={() => submitDecision(true)}>
                {decide.isPending ? '提交中...' : `同意授权${selected.size > 0 ? `(${selected.size} 项)` : ''}`}
              </Button>
            </div>
            <p className="form-hint">同意后可随时在「个人设置 - 接入令牌 - 已授权应用」中撤销。</p>
          </>
        )}
      </section>
    </main>
  );
}

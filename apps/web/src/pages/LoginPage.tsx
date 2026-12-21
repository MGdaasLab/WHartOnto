import { FormEvent, useEffect, useState } from 'react';
import { ArrowRight, Eye, EyeOff, Lock, Sparkles, User } from 'lucide-react';
import { api } from '../api/client';
import type { AuthConfig, MeResponse } from '../api/types';
import { BrandMark } from '../components/BrandMark';
import { ThemeToggle } from '../components/shell/ThemeToggle';
import { Button, CopyrightFooter } from '../components/ui';

/** 登录错误码 → 用户可理解的中文提示；未映射的错误码回退到原始 message。 */
const LOGIN_ERROR_MESSAGES: Record<string, string> = {
  AUTH_INVALID_CREDENTIALS: '用户名或密码错误',
  AUTH_PASSWORD_RESET_REQUIRED: '密码已被管理员重置，请联系系统管理员重新设置密码后再登录'
};

function isInvalidSessionError(error: unknown) {
  if (!error || typeof error !== 'object') return false;
  const candidate = error as { errorCode?: string; message?: string };
  return candidate.errorCode === 'AUTH_SESSION_INVALID'
    || candidate.message === 'Authentication session is invalid';
}

const FALLBACK_LOCAL_CONFIG: AuthConfig = {
  strategy: 'LOCAL',
  loginPath: '/api/v1/auth/session',
  logoutPath: '/api/v1/auth/session',
  loginMethod: 'PASSWORD'
};

function loginErrorMessage(error: unknown) {
  const errorCode = error instanceof Error || (error && typeof error === 'object')
    ? (error as { errorCode?: string }).errorCode
    : undefined;
  if (errorCode && LOGIN_ERROR_MESSAGES[errorCode]) {
    return LOGIN_ERROR_MESSAGES[errorCode];
  }
  return error instanceof Error ? error.message : '登录失败';
}

/** 左侧品牌区的能力标签：不展示虚构指标，只讲平台做什么。 */
const CAPABILITIES = [
  { title: '对象类型', desc: '规范化定义业务实体与属性约束', tone: 'object' },
  { title: '语义关联', desc: '双向约束对齐，构成可推理图谱', tone: 'action' },
  { title: '版本化发布', desc: '分支 / 提交 / 提案评审后生效', tone: 'event' },
  { title: '动作与守卫', desc: '受控编排可执行动作，前置条件拦截', tone: 'rule' }
] as const;

export function LoginPage({
  onAuthenticated,
  variant
}: {
  onAuthenticated: (session: MeResponse) => void;
  /** oauth-consent:授权同意流程中先登录,登录后停留在原路径继续 */
  variant?: 'oauth-consent';
}) {
  const [config, setConfig] = useState<AuthConfig>();
  const [configError, setConfigError] = useState<string>();
  const [error, setError] = useState<string>();
  const [isSubmitting, setSubmitting] = useState(false);
  const [showPassword, setShowPassword] = useState(false);

  useEffect(() => {
    let cancelled = false;
    setConfigError(undefined);

    async function loadAuthConfig() {
      try {
        const next = await api.authConfig();
        if (!cancelled) {
          setConfig(next);
        }
      } catch (exception) {
        if (cancelled) return;
        if (isInvalidSessionError(exception)) {
          try {
            const retried = await api.authConfig();
            if (!cancelled) {
              setConfig(retried);
            }
            return;
          } catch (retryException) {
            if (cancelled) return;
            if (isInvalidSessionError(retryException)) {
              setConfig(FALLBACK_LOCAL_CONFIG);
              return;
            }
            setConfigError(retryException instanceof Error ? retryException.message : '加载登录方式失败');
            return;
          }
        }
        setConfigError(exception instanceof Error ? exception.message : '加载登录方式失败');
      }
    }

    void loadAuthConfig();
    return () => {
      cancelled = true;
    };
  }, []);

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const username = String(data.get('username') ?? '');
    const password = String(data.get('password') ?? '');
    setError(undefined);
    setSubmitting(true);
    try {
      const session = await api.loginSession({ username, password });
      onAuthenticated(session);
    } catch (exception) {
      setError(loginErrorMessage(exception));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <main className="login-page">
      <header className="login-topbar">
        <div className="login-brand">
          <span className="login-brand-mark"><BrandMark title="WHartOnto" /></span>
          <div className="login-brand-copy">
            <div className="login-brand-name">
              <h1>WHartOnto</h1>
              <span className="version-badge">v0.1.0</span>
            </div>
            <p>企业级智能业务本体平台</p>
          </div>
        </div>
        <ThemeToggle />
      </header>

      <div className="login-stage">
        <section className="login-showcase" aria-label="平台介绍">
          <span className="login-eyebrow">
            <Sparkles aria-hidden="true" size={14} />
            新一代企业认知中枢 · 多 Agent 自治协同底座
          </span>
          <h2 className="login-headline">
            让 AI Agent 读懂业务语义
            <br />
            <span className="brand-grad-text">构建确定性业务本体与执行底座</span>
          </h2>
          <p className="login-lede">
            WHartOnto 在复杂企业系统与智能体之间构筑高可靠语义中枢：贯通异构数据基座、抽象概念实体、构建语义关联、受控编排业务动作，让大模型应用具备可解释性与闭环执行力。
          </p>
          <div className="login-capabilities">
            {CAPABILITIES.map((item) => (
              <div className={`login-capability login-capability-${item.tone}`} key={item.title}>
                <strong>{item.title}</strong>
                <span>{item.desc}</span>
              </div>
            ))}
          </div>
          <p className="login-trust">
            <span className="status-dot" aria-hidden="true" />
            统一身份认证 · 操作行为全程追溯留痕
          </p>
        </section>

        <section className="login-card" aria-label="登录">
          <div className="login-card-glow" aria-hidden="true" />
          <div className="login-card-head">
            <span className="login-iam-badge">
              <Lock aria-hidden="true" size={12} />
              WHartOnto IAM Gateway
            </span>
            <h2>欢迎登录工作台</h2>
            <p>使用企业账号进入智能业务本体平台</p>
          </div>

          {!config && !configError && <p className="form-hint">正在加载登录方式...</p>}
          {configError && <p className="form-error">{configError}</p>}
          {variant === 'oauth-consent' && (
            <p className="form-hint">请先登录 WHartOnto，登录后将自动继续第三方应用的授权流程。</p>
          )}

          {config && (
            <form className="login-form" onSubmit={onSubmit}>
              <label className="login-field">
                <span className="login-field-label">用户名</span>
                <span className="login-input-wrap">
                  <User aria-hidden="true" size={16} className="login-input-icon" />
                  <input
                    className="login-input"
                    name="username"
                    aria-label="用户名"
                    autoComplete="username"
                    placeholder="请输入账号 / 工号 / 邮箱"
                    required
                  />
                </span>
              </label>

              <label className="login-field">
                <span className="login-field-label">
                  密码
                  <small>SSL/TLS 安全通道传输</small>
                </span>
                <span className="login-input-wrap">
                  <Lock aria-hidden="true" size={16} className="login-input-icon" />
                  <input
                    className="login-input login-input-password"
                    name="password"
                    aria-label="密码"
                    type={showPassword ? 'text' : 'password'}
                    autoComplete="current-password"
                    placeholder="请输入访问密码"
                    required
                  />
                  <button
                    type="button"
                    className="login-eye"
                    aria-label={showPassword ? '隐藏密码' : '显示密码'}
                    onClick={() => setShowPassword((value) => !value)}
                  >
                    {showPassword ? <EyeOff aria-hidden="true" size={16} /> : <Eye aria-hidden="true" size={16} />}
                  </button>
                </span>
              </label>

              {error && <p className="form-error" role="alert">{error}</p>}

              <Button variant="primary" className="login-btn" type="submit" disabled={isSubmitting} aria-label="登录">
                {isSubmitting ? '登录中...' : '立即登录进入工作台'}
                {!isSubmitting && <ArrowRight aria-hidden="true" size={16} />}
              </Button>
            </form>
          )}

          <p className="login-footer">企业级高可用集群架构 · 操作行为全程追溯留痕</p>
        </section>
      </div>

      <CopyrightFooter className="login-bottombar" />
    </main>
  );
}

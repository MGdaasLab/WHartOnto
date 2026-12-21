import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LoginPage } from './LoginPage';
import { api } from '../api/client';

vi.mock('../api/client', () => ({
  api: {
    authConfig: vi.fn(),
    loginSession: vi.fn()
  }
}));

const localConfig = {
  strategy: 'LOCAL' as const,
  loginPath: '/api/v1/auth/session',
  logoutPath: '/api/v1/auth/session',
  loginMethod: 'PASSWORD' as const
};

describe('LoginPage', () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
    vi.restoreAllMocks();
  });

  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(api.authConfig).mockResolvedValue(localConfig);
  });

  it('renders only the local password form', async () => {
    render(<LoginPage onAuthenticated={vi.fn()} />);

    expect(await screen.findByLabelText('用户名')).toHaveValue('');
    expect(screen.getByLabelText('密码')).toHaveValue('');
    expect(screen.queryByRole('button', { name: '使用 SSO 登录' })).not.toBeInTheDocument();
    expect(screen.queryByLabelText('记住密码')).not.toBeInTheDocument();
  });

  it('omits the prototype-only persona switcher and SSO connectors', async () => {
    render(<LoginPage onAuthenticated={vi.fn()} />);

    await screen.findByLabelText('用户名');
    expect(screen.queryByText(/快速体验预设角色/)).not.toBeInTheDocument();
    expect(screen.queryByText(/架构师/)).not.toBeInTheDocument();
    expect(screen.queryByText(/飞书/)).not.toBeInTheDocument();
    expect(screen.queryByText(/企业 SSO 单点登录/)).not.toBeInTheDocument();
  });

  it('toggles password visibility without changing the field name', async () => {
    render(<LoginPage onAuthenticated={vi.fn()} />);

    const password = await screen.findByLabelText('密码');
    expect(password).toHaveAttribute('type', 'password');

    await userEvent.click(screen.getByRole('button', { name: '显示密码' }));
    expect(password).toHaveAttribute('type', 'text');
    expect(password).toHaveAttribute('name', 'password');

    await userEvent.click(screen.getByRole('button', { name: '隐藏密码' }));
    expect(password).toHaveAttribute('type', 'password');
  });

  it('logs in through the local session endpoint without storing credentials', async () => {
    const onAuthenticated = vi.fn();
    const me = {
      user: { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' },
      systemRole: 'SYSTEM_ADMIN' as const,
      systemPermissions: [],
      projects: []
    };
    vi.mocked(api.loginSession).mockResolvedValue(me);

    render(<LoginPage onAuthenticated={onAuthenticated} />);

    await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
    await userEvent.type(screen.getByLabelText('密码'), 'admin');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));

    expect(api.loginSession).toHaveBeenCalledWith({ username: 'admin', password: 'admin' });
    expect(onAuthenticated).toHaveBeenCalledWith(me);
    expect(Object.keys(localStorage)).toEqual([]);
  });

  it('shows an error message when login fails', async () => {
    vi.mocked(api.loginSession).mockRejectedValue(new Error('AUTH_INVALID_CREDENTIALS'));

    render(<LoginPage onAuthenticated={vi.fn()} />);

    await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
    await userEvent.type(screen.getByLabelText('密码'), 'wrong');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));

    expect(await screen.findByText('AUTH_INVALID_CREDENTIALS')).toBeInTheDocument();
  });

  it('maps known login error codes to friendly Chinese messages', async () => {
    vi.mocked(api.loginSession).mockRejectedValue(Object.assign(
      new Error('A password reset is required'),
      { errorCode: 'AUTH_PASSWORD_RESET_REQUIRED' }
    ));

    render(<LoginPage onAuthenticated={vi.fn()} />);

    await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
    await userEvent.type(screen.getByLabelText('密码'), 'admin');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));

    expect(await screen.findByText('密码已被管理员重置，请联系系统管理员重新设置密码后再登录'))
      .toBeInTheDocument();
  });

  it('shows oauth-consent hint while keeping the local password form', async () => {
    render(<LoginPage onAuthenticated={vi.fn()} variant="oauth-consent" />);

    expect(await screen.findByText('请先登录 WHartOnto，登录后将自动继续第三方应用的授权流程。')).toBeInTheDocument();
    expect(await screen.findByLabelText('用户名')).toBeInTheDocument();
    expect(screen.getByLabelText('密码')).toBeInTheDocument();
  });

  it('shows a loading state while auth config is loading', async () => {
    let resolveConfig: (value: typeof localConfig) => void = () => undefined;
    vi.mocked(api.authConfig).mockReturnValue(
      new Promise((resolve) => {
        resolveConfig = resolve;
      })
    );

    render(<LoginPage onAuthenticated={vi.fn()} />);

    expect(screen.getByText('正在加载登录方式...')).toBeInTheDocument();
    expect(screen.queryByLabelText('用户名')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '使用 SSO 登录' })).not.toBeInTheDocument();

    resolveConfig(localConfig);
    expect(await screen.findByLabelText('用户名')).toBeInTheDocument();
  });

  it('shows an error when auth config fails to load', async () => {
    vi.mocked(api.authConfig).mockRejectedValue(new Error('AUTH_CONFIG_UNAVAILABLE'));

    render(<LoginPage onAuthenticated={vi.fn()} />);

    expect(await screen.findByText('AUTH_CONFIG_UNAVAILABLE')).toBeInTheDocument();
    expect(screen.queryByLabelText('用户名')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '使用 SSO 登录' })).not.toBeInTheDocument();
  });

  it('retries and renders login form instead of Authentication session is invalid', async () => {
    vi.mocked(api.authConfig)
      .mockRejectedValueOnce(Object.assign(
        new Error('Authentication session is invalid'),
        { status: 401, errorCode: 'AUTH_SESSION_INVALID' }
      ))
      .mockResolvedValueOnce(localConfig);

    render(<LoginPage onAuthenticated={vi.fn()} />);

    expect(await screen.findByLabelText('用户名')).toBeInTheDocument();
    expect(screen.getByLabelText('密码')).toBeInTheDocument();
    expect(screen.queryByText('Authentication session is invalid')).not.toBeInTheDocument();
  });

  it('falls back to local login form if authConfig keeps returning invalid session', async () => {
    vi.mocked(api.authConfig).mockRejectedValue(Object.assign(
      new Error('Authentication session is invalid'),
      { status: 401, errorCode: 'AUTH_SESSION_INVALID' }
    ));

    render(<LoginPage onAuthenticated={vi.fn()} />);

    expect(await screen.findByLabelText('用户名')).toBeInTheDocument();
    expect(screen.getByLabelText('密码')).toBeInTheDocument();
    expect(screen.queryByText('Authentication session is invalid')).not.toBeInTheDocument();
  });

  it('renders the copyright footer on the login screen', async () => {
    render(<LoginPage onAuthenticated={vi.fn()} />);

    const footer = await screen.findByRole('contentinfo', { name: '版权信息' });
    expect(footer).toHaveTextContent('山东麦港数据系统有限公司');
    expect(footer).not.toHaveTextContent('MGDAAS');
  });
});

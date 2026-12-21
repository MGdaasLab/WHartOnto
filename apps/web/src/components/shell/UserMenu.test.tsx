import { cleanup, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { renderWithProviders } from '../../test/testUtils';
import { UserMenu } from './UserMenu';

describe('UserMenu', () => {
  afterEach(() => cleanup());

  it('opens profile and logout actions from the avatar menu', async () => {
    const onOpenProfile = vi.fn();
    const onLogout = vi.fn();

    renderWithProviders(
      <UserMenu
        user={{ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' }}
        onOpenProfile={onOpenProfile}
        onLogout={onLogout}
      />
    );

    await userEvent.click(screen.getByRole('button', { name: /平台管理员/ }));
    const menu = screen.getByRole('menu', { name: '用户菜单' });

    await userEvent.click(within(menu).getByRole('menuitem', { name: '个人资料' }));
    expect(onOpenProfile).toHaveBeenCalledOnce();
    expect(screen.queryByRole('menu', { name: '用户菜单' })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /平台管理员/ }));
    await userEvent.click(screen.getByRole('menuitem', { name: '注销' }));
    expect(onLogout).toHaveBeenCalledOnce();
  });

  it('renders uploaded avatar image when available', () => {
    renderWithProviders(
      <UserMenu
        user={{
          id: 'u1',
          username: 'admin',
          displayName: '平台管理员',
          email: 'admin@local',
          avatarUrl: 'data:image/png;base64,YXZhdGFy'
        }}
        onOpenProfile={vi.fn()}
        onLogout={vi.fn()}
      />
    );

    expect(screen.getByRole('img', { name: '平台管理员头像' })).toHaveAttribute('src', 'data:image/png;base64,YXZhdGFy');
  });
});

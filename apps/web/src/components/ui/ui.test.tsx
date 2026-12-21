import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Button, ContentCard, EmptyState, Modal, PageHeader, Switch, Toast } from '.';

describe('ui components', () => {
  afterEach(cleanup);
  it('renders button variants with stable class names', () => {
    render(<Button variant="primary">保存配置</Button>);

    expect(screen.getByRole('button', { name: '保存配置' })).toHaveClass('btn', 'btn-primary');
  });

  it('exposes switch state and disabled behavior', async () => {
    const onChange = vi.fn();
    render(<Switch checked={false} disabled onCheckedChange={onChange} ariaLabel="启用菜单" />);

    await userEvent.click(screen.getByRole('switch', { name: '启用菜单' }));

    expect(onChange).not.toHaveBeenCalled();
  });

  it('renders modal only when open and calls close', async () => {
    const onClose = vi.fn();
    render(
      <Modal open title="邀请成员" onClose={onClose}>
        正文
      </Modal>
    );

    expect(screen.getByRole('dialog', { name: '邀请成员' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '关闭' }));

    expect(onClose).toHaveBeenCalled();
  });

  it('renders empty state with title, description and next action', async () => {
    const onAction = vi.fn();
    render(
      <EmptyState
        title="还没有数据源"
        description="先连接一个业务库，再配置字段映射。"
        action={<Button onClick={onAction}>新建数据源</Button>}
      />
    );

    expect(screen.getByText('还没有数据源')).toBeInTheDocument();
    expect(screen.getByText('先连接一个业务库，再配置字段映射。')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '新建数据源' }));
    expect(onAction).toHaveBeenCalled();
  });

  it('keeps the page title out of the page header so the shell owns the h1', () => {
    const { container } = render(
      <PageHeader
        meta={<span className="pill pill-info">3 个连接</span>}
        description="连接业务库，为映射提供数据来源。"
        actions={<Button variant="primary">新建数据源</Button>}
      />
    );

    expect(within(container).queryByRole('heading')).not.toBeInTheDocument();
    expect(within(container).getByText('3 个连接')).toBeInTheDocument();
    expect(within(container).getByText('连接业务库，为映射提供数据来源。')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '新建数据源' })).toBeInTheDocument();
  });

  it('renders the content card toolbar inside the card surface', () => {
    const { container } = render(
      <ContentCard toolbar={<span>工具条</span>}>
        <p>内容</p>
      </ContentCard>
    );

    const card = container.querySelector('.content-card');
    expect(card).not.toBeNull();
    expect(card?.querySelector('.content-card-toolbar')).toHaveTextContent('工具条');
    expect(card?.querySelector('.content-card-toolbar')?.parentElement).toBe(card);
  });

  it('renders toast with semantic dot and alert role', () => {
    render(
      <>
        <Toast message="保存成功" tone="success" />
        <Toast message="同步通知" tone="info" />
      </>
    );

    const alerts = screen.getAllByRole('alert');
    expect(alerts).toHaveLength(2);
    expect(alerts[0]).toHaveClass('toast', 'success');
    expect(alerts[0].querySelector('.toast-dot')).not.toBeNull();
    expect(alerts[1]).toHaveClass('toast', 'info');
  });
});

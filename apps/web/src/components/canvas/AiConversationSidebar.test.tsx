import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import type { ComponentProps } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { AiConversationSummary } from '../../api/types';
import { AiConversationSidebar } from './AiConversationSidebar';

describe('AiConversationSidebar', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date(2026, 6, 13, 12, 0));
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
  });

  it('renders conversation titles, compact update times, and the selected row', () => {
    renderSidebar({ selectedConversationId: 'conversation-1' });

    expect(screen.getByRole('navigation', { name: 'AI 会话' })).toBeInTheDocument();
    expect(screen.getByText('创建客户模型')).toBeInTheDocument();
    expect(screen.getByText('09:05')).toBeInTheDocument();
    expect(screen.getByText('7月12日')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '选择会话 创建客户模型' })).toHaveAttribute('aria-current', 'true');
    expect(screen.getByRole('button', { name: '选择会话 创建订单模型' })).not.toHaveAttribute('aria-current');
  });

  it('starts a new conversation and selects an existing conversation', () => {
    const props = renderSidebar();

    fireEvent.click(screen.getByRole('button', { name: '新建会话' }));
    fireEvent.click(screen.getByRole('button', { name: '选择会话 创建订单模型' }));

    expect(props.onNewConversation).toHaveBeenCalledTimes(1);
    expect(props.onSelectConversation).toHaveBeenCalledWith('conversation-2');
  });

  it('preloads and trims a renamed conversation title', () => {
    const props = renderSidebar();

    fireEvent.click(screen.getByRole('button', { name: '重命名会话 创建客户模型' }));

    const titleInput = screen.getByLabelText('会话标题');
    expect(titleInput).toHaveValue('创建客户模型');

    fireEvent.change(titleInput, { target: { value: '  客户主数据模型  ' } });
    fireEvent.click(screen.getByRole('button', { name: '保存' }));

    expect(props.onRenameConversation).toHaveBeenCalledWith('conversation-1', '客户主数据模型');
  });

  it('rejects blank and overlong renamed conversation titles locally', () => {
    const props = renderSidebar();

    fireEvent.click(screen.getByRole('button', { name: '重命名会话 创建客户模型' }));
    const titleInput = screen.getByLabelText('会话标题');

    fireEvent.change(titleInput, { target: { value: '   ' } });
    fireEvent.click(screen.getByRole('button', { name: '保存' }));

    expect(screen.getByText('会话标题不能为空')).toBeInTheDocument();
    expect(props.onRenameConversation).not.toHaveBeenCalled();

    fireEvent.change(titleInput, { target: { value: '会'.repeat(201) } });
    fireEvent.click(screen.getByRole('button', { name: '保存' }));

    expect(screen.getByText('会话标题不能超过 200 个字符')).toBeInTheDocument();
    expect(props.onRenameConversation).not.toHaveBeenCalled();
  });

  it('names the delete target and only deletes after confirmation', () => {
    const props = renderSidebar();

    fireEvent.click(screen.getByRole('button', { name: '删除会话 创建客户模型' }));

    expect(screen.getByRole('dialog', { name: '删除会话' })).toHaveTextContent('确认删除「创建客户模型」？');
    expect(props.onDeleteConversation).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: '确认删除' }));

    expect(props.onDeleteConversation).toHaveBeenCalledWith('conversation-1');
  });

  it('renders loading and empty list states', () => {
    const { rerender } = render(<AiConversationSidebar {...sidebarProps({ conversations: [], loading: true })} />);

    expect(screen.getByText('加载中...')).toBeInTheDocument();
    expect(screen.queryByText('暂无会话')).not.toBeInTheDocument();

    rerender(<AiConversationSidebar {...sidebarProps({ conversations: [], loading: false })} />);

    expect(screen.getByText('暂无会话')).toBeInTheDocument();
  });

  it('disables every conversation management control while running', () => {
    const initialProps = sidebarProps();
    const { rerender } = render(<AiConversationSidebar {...initialProps} />);

    fireEvent.click(screen.getByRole('button', { name: '重命名会话 创建客户模型' }));
    rerender(<AiConversationSidebar {...initialProps} running />);

    expect(screen.getByRole('button', { name: '新建会话' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '选择会话 创建客户模型' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '重命名会话 创建客户模型' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '删除会话 创建客户模型' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '保存' })).toBeDisabled();

    rerender(<AiConversationSidebar {...initialProps} />);
    fireEvent.click(screen.getByRole('button', { name: '取消' }));
    fireEvent.click(screen.getByRole('button', { name: '删除会话 创建客户模型' }));
    rerender(<AiConversationSidebar {...initialProps} running />);

    expect(screen.getByRole('button', { name: '确认删除' })).toBeDisabled();
  });
});

function renderSidebar(overrides: Partial<ComponentProps<typeof AiConversationSidebar>> = {}) {
  const props = sidebarProps(overrides);
  render(<AiConversationSidebar {...props} />);
  return props;
}

function sidebarProps(overrides: Partial<ComponentProps<typeof AiConversationSidebar>> = {}): ComponentProps<typeof AiConversationSidebar> {
  return {
    conversations: conversations(),
    selectedConversationId: undefined,
    loading: false,
    running: false,
    onNewConversation: vi.fn(),
    onSelectConversation: vi.fn(),
    onRenameConversation: vi.fn().mockResolvedValue(undefined),
    onDeleteConversation: vi.fn().mockResolvedValue(undefined),
    ...overrides
  };
}

function conversations(): AiConversationSummary[] {
  return [
    {
      id: 'conversation-1',
      branchId: 'branch-1',
      title: '创建客户模型',
      createdAt: '2026-07-13T08:00:00',
      updatedAt: '2026-07-13T09:05:00'
    },
    {
      id: 'conversation-2',
      branchId: 'branch-1',
      title: '创建订单模型',
      createdAt: '2026-07-12T17:00:00',
      updatedAt: '2026-07-12T18:30:00'
    }
  ];
}

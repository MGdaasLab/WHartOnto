import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ComponentProps } from 'react';
import { useState } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { AiConversationSummary } from '../../api/types';
import { CanvasAiAssistantButton } from './CanvasAiAssistantButton';
import { CanvasAiAssistantPanel } from './CanvasAiAssistantPanel';

describe('CanvasAiAssistantPanel', () => {
  afterEach(() => cleanup());

  it('opens from the floating assistant button', async () => {
    function AssistantHost() {
      const [open, setOpen] = useState(false);
      return (
        <>
          <CanvasAiAssistantButton onClick={() => setOpen(true)} />
          <CanvasAiAssistantPanel {...panelProps({ open })} />
        </>
      );
    }

    render(<AssistantHost />);

    expect(screen.queryByRole('region', { name: 'AI 建模助手' })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));

    expect(screen.getByRole('region', { name: 'AI 建模助手' })).toBeInTheDocument();
  });

  it('renders welcome prompts and sends a typed prompt', async () => {
    const props = renderPanel();

    expect(screen.getByText('AI 建模助手')).toBeInTheDocument();
    expect(screen.getByText('创建客户节点，包含 ID、姓名、电话')).toBeInTheDocument();

    await userEvent.type(screen.getByLabelText('建模指令'), '创建客户节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    expect(props.onSend).toHaveBeenCalledWith('创建客户节点');
  });

  it('composes conversation navigation and the chat workspace', () => {
    renderPanel({ selectedConversationId: 'conversation-1', selectedConversationTitle: '创建客户模型' });

    expect(screen.getByRole('navigation', { name: 'AI 会话' })).toBeInTheDocument();
    expect(screen.getByRole('region', { name: 'AI 对话' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: '创建客户模型' })).toBeInTheDocument();
  });

  it('labels a blank selection as a new conversation', () => {
    renderPanel({ selectedConversationId: undefined, selectedConversationTitle: undefined });

    expect(screen.getByRole('heading', { name: '新会话' })).toBeInTheDocument();
  });

  it('passes conversation navigation callbacks through the composed panel', async () => {
    const props = renderPanel();

    await userEvent.click(screen.getByRole('button', { name: '新建会话' }));
    await userEvent.click(screen.getByRole('button', { name: '选择会话 创建客户模型' }));
    await userEvent.click(screen.getByRole('button', { name: '重命名会话 创建客户模型' }));
    await userEvent.clear(screen.getByLabelText('会话标题'));
    await userEvent.type(screen.getByLabelText('会话标题'), '客户主数据模型');
    await userEvent.click(screen.getByRole('button', { name: '保存' }));
    await userEvent.click(screen.getByRole('button', { name: '删除会话 创建客户模型' }));
    await userEvent.click(screen.getByRole('button', { name: '确认删除' }));

    expect(props.onNewConversation).toHaveBeenCalledTimes(1);
    expect(props.onSelectConversation).toHaveBeenCalledWith('conversation-1');
    expect(props.onRenameConversation).toHaveBeenCalledWith('conversation-1', '客户主数据模型');
    expect(props.onDeleteConversation).toHaveBeenCalledWith('conversation-1');
  });

  it('disables conversation navigation while an AI turn is running', () => {
    renderPanel({ running: true });

    expect(screen.getByRole('button', { name: '新建会话' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '选择会话 创建客户模型' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '重命名会话 创建客户模型' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '删除会话 创建客户模型' })).toBeDisabled();
  });

  it('sends a quick prompt', async () => {
    const props = renderPanel();

    await userEvent.click(screen.getByRole('button', { name: '创建客户节点，包含 ID、姓名、电话' }));

    expect(props.onSend).toHaveBeenCalledWith('创建客户节点，包含 ID、姓名、电话');
  });

  it('does not send Enter while the user is composing text with an IME', async () => {
    const props = renderPanel();
    const input = screen.getByLabelText('建模指令');

    await userEvent.type(input, '创建客户节点');
    fireEvent.keyDown(input, { key: 'Enter', code: 'Enter', isComposing: true });

    expect(props.onSend).not.toHaveBeenCalled();

    fireEvent.keyDown(input, { key: 'Enter', code: 'Enter' });

    expect(props.onSend).toHaveBeenCalledWith('创建客户节点');
  });

  it('renders and changes the selected model', async () => {
    const props = renderPanel({
      modelOptions: [
        { id: 'model-1', providerId: 'provider-1', providerName: 'DeepSeek', providerType: 'deepseek', displayName: 'DeepSeek Chat', modelName: 'deepseek-chat', defaultModel: true },
        { id: 'model-2', providerId: 'provider-2', providerName: 'Ollama', providerType: 'ollama', displayName: 'Qwen Local', modelName: 'qwen2.5', defaultModel: false }
      ],
      selectedModelId: 'model-1'
    });

    await userEvent.selectOptions(screen.getByLabelText('AI 模型'), 'model-2');

    expect(props.onSelectedModelChange).toHaveBeenCalledWith('model-2');
  });

  it('calls stop and undo actions from the footer controls', async () => {
    const props = renderPanel({ running: true, canUndoLatestRun: true });

    await userEvent.click(screen.getByRole('button', { name: '停止' }));
    await userEvent.click(screen.getByRole('button', { name: '撤销本轮' }));

    expect(props.onStop).toHaveBeenCalledTimes(1);
    expect(props.onUndoLatestRun).toHaveBeenCalledTimes(1);
  });

  it('disables authoring controls when the assistant cannot run', async () => {
    const props = renderPanel({ canRun: false, canUndoLatestRun: false });

    expect(screen.getByLabelText('建模指令')).toBeDisabled();
    expect(screen.getByRole('button', { name: '发送建模指令' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '创建客户节点，包含 ID、姓名、电话' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '停止' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '撤销本轮' })).toBeDisabled();

    await userEvent.click(screen.getByRole('button', { name: '创建客户节点，包含 ID、姓名、电话' }));

    expect(props.onSend).not.toHaveBeenCalled();
  });

  it('disables authoring controls when no model is available', async () => {
    const props = renderPanel({ modelOptions: [], selectedModelId: undefined, canRun: true });

    expect(screen.getByLabelText('建模指令')).toBeDisabled();
    expect(screen.getByPlaceholderText('请先配置可用 AI 模型')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '创建客户节点，包含 ID、姓名、电话' }));

    expect(props.onSend).not.toHaveBeenCalled();
  });

  it('shows applied and failed tool events in a live log', () => {
    renderPanel({
      timelineItems: [
        { id: 'assistant-1', kind: 'message', role: 'assistant', content: '已更新画布 diff。' },
        {
          id: 'tool-1',
          kind: 'tool',
          event: { toolCallId: 'call-1', type: 'object.create', status: 'APPLIED', message: 'create_object_type(客户) -> 已写入 diff' }
        },
        {
          id: 'tool-2',
          kind: 'tool',
          event: { toolCallId: 'call-2', type: 'link.create', status: 'FAILED', message: 'Cannot resolve link endpoints', errorCode: 'AI_TOOL_TARGET_NOT_FOUND' }
        }
      ]
    });

    expect(screen.getByRole('log')).toHaveAttribute('aria-live', 'polite');
    expect(screen.getByText('create_object_type(客户) -> 已写入 diff')).toBeInTheDocument();
    expect(screen.getByText('Cannot resolve link endpoints')).toBeInTheDocument();
    expect(screen.getByText('AI_TOOL_TARGET_NOT_FOUND')).toBeInTheDocument();
  });

  it('renders an accessible error card in timeline order', () => {
    renderPanel({
      timelineItems: [
        { id: 'assistant-1', kind: 'message', role: 'assistant', content: '正在连接模型。' },
        {
          id: 'error-1',
          kind: 'error',
          message: '模型响应超时，请稍后重试。',
          errorCode: 'AI_MODEL_TIMEOUT'
        },
        { id: 'user-2', kind: 'message', role: 'user', content: '重新尝试' }
      ]
    });

    const errorCard = screen.getByRole('alert');
    expect(errorCard).toHaveClass('canvas-ai-error');
    expect(errorCard).toHaveTextContent('建模失败');
    expect(errorCard).toHaveTextContent('模型响应超时，请稍后重试。');
    expect(errorCard).toHaveTextContent('AI_MODEL_TIMEOUT');
    expect(screen.getAllByTestId('ai-timeline-item').map((item) => item.textContent)).toEqual([
      '正在连接模型。',
      '建模失败模型响应超时，请稍后重试。AI_MODEL_TIMEOUT',
      '重新尝试'
    ]);
  });

  it('renders assistant segments and tool results in timeline order', () => {
    const toolEvent = {
      toolCallId: 'call-1',
      type: 'object.create' as const,
      status: 'APPLIED' as const,
      message: 'create_object_type(客户) -> 已写入 diff'
    };
    renderPanel({
      timelineItems: [
        { id: 'assistant-1', kind: 'message', role: 'assistant', content: '我先检查现有模型。' },
        { id: 'tool-1', kind: 'tool', event: toolEvent },
        { id: 'assistant-2', kind: 'message', role: 'assistant', content: '客户对象已经创建。' }
      ]
    });

    const items = screen.getAllByTestId('ai-timeline-item');
    expect(items.map((item) => item.textContent)).toEqual([
      '我先检查现有模型。',
      'create_object_type(客户) -> 已写入 diff',
      '客户对象已经创建。'
    ]);
    expect(items[0]).toHaveClass('canvas-ai-message', 'assistant');
    expect(items[2]).toHaveClass('canvas-ai-message', 'assistant');
    expect(items[0]).not.toBe(items[2]);
  });

  it('renders assistant responses as markdown', () => {
    renderPanel({
      timelineItems: [
        {
          id: 'assistant-1',
          kind: 'message',
          role: 'assistant',
          content: '已生成 **客户** 模型。\n\n- ID 字段\n- 姓名字段\n\n```sql\nselect 1;\n```'
        }
      ]
    });

    expect(screen.getByText('客户', { selector: 'strong' })).toBeInTheDocument();
    expect(screen.getByText('ID 字段').closest('ul')).toBeInTheDocument();
    expect(screen.getByText('ID 字段').closest('li')).toBeInTheDocument();
    expect(screen.getByText('select 1;', { selector: 'code' })).toBeInTheDocument();
  });

  it('renders streaming assistant text while running', () => {
    renderPanel({
      running: true,
      timelineItems: [{ id: 'assistant-1', kind: 'message', role: 'assistant', content: '正在生成', streaming: true }]
    });

    expect(screen.getByTestId('ai-timeline-item')).toHaveTextContent('正在生成');
    expect(screen.getByTestId('ai-timeline-item')).toHaveAttribute('data-streaming', 'true');
  });

  it('does not render the legacy auto-create nodes option', () => {
    renderPanel();

    expect(screen.queryByLabelText('自动创建节点')).not.toBeInTheDocument();
  });
});

function renderPanel(overrides: Partial<ComponentProps<typeof CanvasAiAssistantPanel>> = {}) {
  const props = panelProps(overrides);
  render(<CanvasAiAssistantPanel {...props} />);
  return props;
}

function panelProps(overrides: Partial<ComponentProps<typeof CanvasAiAssistantPanel>> = {}): ComponentProps<typeof CanvasAiAssistantPanel> {
  return {
    open: true,
    running: false,
    canRun: true,
    modelOptions: [
      { id: 'model-1', providerId: 'provider-1', providerName: 'DeepSeek', providerType: 'deepseek', displayName: 'DeepSeek Chat', modelName: 'deepseek-chat', defaultModel: true }
    ],
    selectedModelId: 'model-1',
    canUndoLatestRun: true,
    timelineItems: [],
    conversations: conversations(),
    selectedConversationId: undefined,
    selectedConversationTitle: undefined,
    conversationsLoading: false,
    onSelectedModelChange: vi.fn(),
    onSend: vi.fn(),
    onClose: vi.fn(),
    onStop: vi.fn(),
    onUndoLatestRun: vi.fn(),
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
    }
  ];
}

import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest';
import { cleanup, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import { AiRunPanel } from './AiRunPanel';
import * as agentRuns from '../../api/agentRuns';

vi.mock('../../api/agentRuns', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../api/agentRuns')>()),
  getRun: vi.fn(),
  listEvents: vi.fn(),
  listConversationEvents: vi.fn().mockResolvedValue([]),
  streamRunEvents: vi.fn(async () => {}),
  subscribeRunEvents: vi.fn((_projectId, _runId, _after, _onEvent, _signal) => ({
    done: Promise.resolve(),
    cancel: () => undefined
  })),
  cancelRun: vi.fn(),
  submitApproval: vi.fn(),
  createRun: vi.fn()
}));

const runSummary = (
  status: string,
  invocations: Array<{ id: string; toolName: string; status: string; risk: string }> = [],
  conversationId: string | null = null
) => ({
  run: { id: 'r1', projectId: 'p1', conversationId, scenario: 'modeling', skillKey: 'ontology-modeling', skillScope: 'PROJECT', executionMode: 'CONFIRMATION', status, principalType: 'USER', principalId: 'u1', leaseOwner: null, leaseUntil: null, version: 1, createdAt: '2026-09-15T00:00:00Z', updatedAt: '2026-09-15T00:00:00Z', finishedAt: null, errorCode: null, errorMessage: null },
  invocations
});

function panel(onRunCreated: (runId: string) => void = vi.fn()) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <AiRunPanel projectId="p1" runId="r1" onRunCreated={onRunCreated} />
    </QueryClientProvider>
  );
}

describe('AiRunPanel', () => {
  beforeEach(() => {
    vi.mocked(agentRuns.streamRunEvents).mockReset().mockResolvedValue(undefined);
    vi.mocked(agentRuns.subscribeRunEvents).mockReset().mockReturnValue({
      done: Promise.resolve(),
      cancel: () => undefined
    });
    vi.mocked(agentRuns.listEvents).mockReset().mockResolvedValue([]);
    vi.mocked(agentRuns.listConversationEvents).mockReset().mockResolvedValue([]);
    vi.mocked(agentRuns.cancelRun).mockReset();
    vi.mocked(agentRuns.submitApproval).mockReset();
    vi.mocked(agentRuns.createRun).mockReset();
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders run status and event timeline', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(runSummary('RUNNING') as never);
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      { sequence: 1, type: 'run_started', payload: JSON.stringify({ skillKey: 'ontology-modeling', mode: 'CONFIRMATION' }) },
      { sequence: 2, type: 'tool_result', payload: JSON.stringify({ toolName: 'object.search', status: 'SUCCEEDED', result: 'ok' }) }
    ]);
    panel();
    // 头部只显示会话名(首条用户消息/短id),不带状态徽标
    await waitFor(() => expect(screen.queryByText('运行中')).not.toBeInTheDocument());
    // run_started 的技能/模式信息在输入框元信息行展示,时间线不再渲染该事件
    await waitFor(() => expect(screen.queryByText(/run_started/)).not.toBeInTheDocument());
    // DSH 复刻:工具事件渲染为状态行摘要(工具名+状态),不再显示原始事件类型标签
    await waitFor(() => expect(screen.getByText(/object\.search · SUCCEEDED/)).toBeInTheDocument());
    expect(screen.getByText(/ontology-modeling · 人工确认/)).toBeInTheDocument();
    // I-2:事件已由 eventsQuery 全量拉取,组件不再触发 streamRunEvents 重复请求
    await waitFor(() => expect(agentRuns.listConversationEvents).toHaveBeenCalled());
    expect(agentRuns.streamRunEvents).not.toHaveBeenCalled();
  });

  it('renders approval card for approval_required events', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(
      runSummary('WAITING_APPROVAL', [{ id: 'i1', toolName: 'actions.execute', status: 'PENDING_APPROVAL', risk: 'WRITE' }]) as never
    );
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      { sequence: 1, type: 'run_started', payload: '{}' },
      {
        sequence: 2,
        type: 'approval_required',
        payload: JSON.stringify({ invocationId: 'i1', toolName: 'actions.execute', risk: 'WRITE', argsHash: 'h1' })
      }
    ]);
    panel();
    expect(await screen.findByText('actions.execute')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '批准' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '拒绝' })).toBeInTheDocument();
    expect(screen.getByText(/确认操作不等于业务审批/)).toBeInTheDocument();
  });

  it('shows the approval invalidation notice when the decision already happened', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(
      runSummary('WAITING_APPROVAL', [{ id: 'i1', toolName: 'actions.execute', status: 'PENDING_APPROVAL', risk: 'WRITE' }]) as never
    );
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      {
        sequence: 1,
        type: 'approval_required',
        payload: JSON.stringify({ invocationId: 'i1', toolName: 'actions.execute', risk: 'WRITE', argsHash: 'h1' })
      }
    ]);
    vi.mocked(agentRuns.submitApproval).mockRejectedValue(
      Object.assign(new Error('Invocation already decided'), { errorCode: 'AI_INVOCATION_ALREADY_DECIDED' })
    );
    panel();

    expect(await screen.findByRole('button', { name: '批准' })).toBeInTheDocument();
    (screen.getByRole('button', { name: '批准' }) as HTMLButtonElement).click();

    await waitFor(() => expect(screen.getByText('该确认已失效或已被处理')).toBeInTheDocument());
    await waitFor(() => expect(agentRuns.submitApproval).toHaveBeenCalledWith('p1', 'r1', 'i1', { approved: true, expectedArgsHash: 'h1' }));
  });

  it('hides the approval card when the server-side invocation is no longer pending', async () => {
    // I-3:本地 tool_result 事件缺席时,run 详情里已决定的 invocation 也必须拦下卡片
    vi.mocked(agentRuns.getRun).mockResolvedValue(
      runSummary('WAITING_APPROVAL', [{ id: 'i1', toolName: 'actions.execute', status: 'APPROVED', risk: 'WRITE' }]) as never
    );
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      {
        sequence: 1,
        type: 'approval_required',
        payload: JSON.stringify({ invocationId: 'i1', toolName: 'actions.execute', risk: 'WRITE', argsHash: 'h1' })
      }
    ]);
    panel();
    await screen.findByRole('textbox', { name: '运行输入' });
    await waitFor(() => expect(screen.queryByRole('button', { name: '批准' })).not.toBeInTheDocument());
    await waitFor(() => expect(screen.queryByRole('button', { name: '拒绝' })).not.toBeInTheDocument());
    expect(screen.queryByText('actions.execute')).not.toBeInTheDocument();
  });

  it('hides the stop button once the run reaches a terminal status', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(runSummary('COMPLETED') as never);
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      { sequence: 1, type: 'run_status_changed', payload: JSON.stringify({ status: 'COMPLETED' }) }
    ]);
    panel();
    await screen.findByRole('textbox', { name: '运行输入' });
    await waitFor(() => expect(screen.queryByRole('button', { name: '停止' })).not.toBeInTheDocument());
  });

  it('renders user bubble, tool event row and assistant bubble in event order', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(runSummary('COMPLETED') as never);
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      { sequence: 1, type: 'user_input', payload: JSON.stringify({ content: '帮我创建客户对象' }) },
      { sequence: 2, type: 'tool_result', payload: JSON.stringify({ toolName: 'object.search', status: 'SUCCEEDED', result: 'ok' }) },
      { sequence: 3, type: 'assistant_message', payload: JSON.stringify({ content: '已创建客户对象' }) }
    ]);
    panel();

    // DSH 复刻:按容器类定位(dsh-user-bubble / dsh-tool-row / dsh-assistant)——
    // 用户文本在 <p> 内、助手文本被 Markdown 拆进 <p>,向上逐层找容器
    const nodeWithText = (text: string, klass: string) =>
      screen.getAllByText(text)
        .map((node) => node.parentElement)
        .map((parent) => {
          let el = parent;
          while (el && !el.classList.contains(klass)) el = el.parentElement;
          return el;
        })
        .find(Boolean);
    await waitFor(() => expect(nodeWithText('帮我创建客户对象', 'dsh-user-bubble')).toBeTruthy());
    const userBubble = nodeWithText('帮我创建客户对象', 'dsh-user-bubble')!;
    const toolRow = await screen.findByText(/object\.search · SUCCEEDED/);
    await waitFor(() => expect(nodeWithText('已创建客户对象', 'dsh-assistant')).toBeTruthy());
    const assistantNode = nodeWithText('已创建客户对象', 'dsh-assistant')!;

    // 三者按事件序号顺序渲染:user 气泡 → tool 行 → assistant 正文
    expect(userBubble.compareDocumentPosition(toolRow) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(toolRow.compareDocumentPosition(assistantNode) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    // 全文单条渲染,不再有占位提示
    expect(screen.queryByText(/执行器将在 M5-B 接入/)).not.toBeInTheDocument();
  });

  it('aggregates consecutive assistant deltas into one streaming bubble', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(runSummary('RUNNING') as never);
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      { sequence: 1, type: 'user_input', payload: JSON.stringify({ content: '多段分析' }) },
      { sequence: 2, type: 'assistant_delta', payload: JSON.stringify({ delta: '第一段。' }) },
      { sequence: 3, type: 'assistant_delta', payload: JSON.stringify({ delta: '第二段。' }) },
      { sequence: 4, type: 'assistant_delta', payload: JSON.stringify({ delta: '第三段。' }) }
    ]);
    panel();

    // 三块 delta 聚合为一个助手正文:完整文本出现在同一容器内
    const bubble = await screen.findByText('第一段。第二段。第三段。');
    const container = bubble.closest('.dsh-assistant');
    expect(container).toBeTruthy();
    // 整个时间线只有一个助手正文(没有按 delta 拆分)
    expect(document.querySelectorAll('.dsh-assistant')).toHaveLength(1);
  });

  it('renders thinking deltas as a collapsible reasoning row', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(runSummary('RUNNING') as never);
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      { sequence: 1, type: 'user_input', payload: JSON.stringify({ content: '分析模型' }) },
      { sequence: 2, type: 'thinking_delta', payload: JSON.stringify({ delta: '先看对象类型。\n再看属性。' }) },
      { sequence: 3, type: 'assistant_delta', payload: JSON.stringify({ delta: '分析完成。' }) }
    ]);
    panel();

    // 思考折叠行:标题「思考」+ 摘要(运行中取最后一行),正文不直接可见
    const row = await screen.findByRole('button', { name: /展开或收起思考过程/ });
    // 摘要为运行中最后一行(再看属性。);完整正文(含第一行)折叠态不可见——限定思考容器内断言,
    // 避免与会话名等其他节点误撞
    const reasoning = row.closest('.dsh-reasoning')!;
    expect(reasoning.querySelector('.dsh-reasoning-summary')?.textContent).toBe('再看属性。');
    expect(reasoning.textContent).not.toContain('先看对象类型。');
    // 展开后全文可见(含两行)
    await userEvent.click(row);
    expect(reasoning.textContent).toContain('先看对象类型。');
    expect(reasoning.textContent).toContain('再看属性。');
    // 思考行与助手正文并存且有序
    const assistant = screen.getByText('分析完成。');
    expect(reasoning.compareDocumentPosition(assistant) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('renders markdown in assistant bubbles', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(runSummary('COMPLETED') as never);
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      { sequence: 1, type: 'user_input', payload: JSON.stringify({ content: '总结模型' }) },
      {
        sequence: 2,
        type: 'assistant_message',
        payload: JSON.stringify({ content: '## 模型总结\n\n- **客户**:核心对象\n- 支持多属性\n\n```java\nclass Customer {}\n```' })
      }
    ]);
    panel();

    // Markdown 结构化渲染:h2 标题 + 列表 + 加粗 + 代码块
    expect(await screen.findByText('模型总结', { selector: 'h2' })).toBeInTheDocument();
    expect(screen.getByText('客户', { selector: 'strong' })).toBeInTheDocument();
    expect(screen.getByText(/class Customer/)).toBeInTheDocument();
  });

  it('disables input while the run is in progress and shows continuation placeholder after terminal', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(runSummary('RUNNING') as never);
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      { sequence: 1, type: 'user_input', payload: JSON.stringify({ content: '帮我创建客户对象' }) }
    ]);
    panel();
    const input = await screen.findByRole('textbox', { name: '运行输入' });
    // run 详情加载完成后(meta 行出现技能名)才断言按钮形态
    await screen.findByText(/ontology-modeling · 人工确认/);
    // 运行中:输入禁用、停止按钮在场、发送按钮不在场
    expect(input).toBeDisabled();
    expect(screen.getByRole('button', { name: '停止运行' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '发送' })).not.toBeInTheDocument();
    expect(input).toHaveAttribute('placeholder', '输入内容,Enter 发送,Shift+Enter 换行');
  });

  it('shows the continuation placeholder once the run is terminal', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(runSummary('COMPLETED') as never);
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      { sequence: 1, type: 'user_input', payload: JSON.stringify({ content: '帮我创建客户对象' }) }
    ]);
    panel();
    await waitFor(() => expect(screen.getByRole('textbox', { name: '运行输入' })).toHaveAttribute(
      'placeholder',
      '继续对话...'
    ));
  });

  it('sending after terminal creates a new run inheriting model and mode', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(runSummary('COMPLETED', [], 'conv-1') as never);
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      { sequence: 1, type: 'user_input', payload: JSON.stringify({ content: '帮我创建客户对象' }) },
      { sequence: 2, type: 'assistant_message', payload: JSON.stringify({ content: '已创建客户对象' }) }
    ]);
    const onRunCreated = vi.fn();
    panel(onRunCreated);

    const input = await screen.findByRole('textbox', { name: '运行输入' });
    await userEvent.type(input, '继续完善它');
    await userEvent.click(screen.getByRole('button', { name: '发送' }));

    await waitFor(() => expect(agentRuns.createRun).toHaveBeenCalledTimes(1));
    const body = vi.mocked(agentRuns.createRun).mock.calls[0][1];
    // 继承当前 run 的 conversationId/scenario/executionMode/modelId(修复 No default model 回归)
    expect(body.conversationId).toBe('conv-1');
    expect(body.scenario).toBe('modeling');
    expect(body.executionMode).toBe('CONFIRMATION');
    expect(body.skillKey).toBeUndefined();
  });

  it('omits conversationId when the run has none', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(runSummary('COMPLETED') as never);
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([]);
    panel();

    const input = await screen.findByRole('textbox', { name: '运行输入' });
    await userEvent.type(input, '开始新话题');
    await userEvent.click(screen.getByRole('button', { name: '发送' }));

    await waitFor(() => expect(agentRuns.createRun).toHaveBeenCalledTimes(1));
    const body = vi.mocked(agentRuns.createRun).mock.calls[0][1];
    expect(body.conversationId).toBeUndefined();
  });

  it('surfaces create-run failure inline without touching the draft', async () => {
    vi.mocked(agentRuns.getRun).mockResolvedValue(runSummary('COMPLETED', [], 'conv-1') as never);
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([]);
    vi.mocked(agentRuns.createRun).mockRejectedValue(new Error('模型未配置'));
    panel();

    const input = await screen.findByRole('textbox', { name: '运行输入' });
    await userEvent.type(input, '继续完善它');
    await userEvent.click(screen.getByRole('button', { name: '发送' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('继续运行创建失败');
    // 输入内容不丢,用户可修正后重试
    expect(input).toHaveValue('继续完善它');
  });
});

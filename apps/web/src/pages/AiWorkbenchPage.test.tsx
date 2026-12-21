import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import { AiWorkbenchPage } from './AiWorkbenchPage';
import * as agentRuns from '../api/agentRuns';

vi.mock('../api/agentRuns', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/agentRuns')>()),
  listRecentRuns: vi.fn().mockResolvedValue([]),
  listSkills: vi.fn().mockResolvedValue([
    { key: 'ontology-modeling', name: 'Ontology Modeling', description: '建模' },
    { key: 'ontology-analysis', name: 'Ontology Analysis', description: '分析' }
  ]),
  getRun: vi.fn(),
  listEvents: vi.fn().mockResolvedValue([]),
  listConversationEvents: vi.fn().mockResolvedValue([]),
  subscribeRunEvents: vi.fn(() => ({ done: Promise.resolve(), cancel: () => undefined })),
  streamRunEvents: vi.fn(async () => {}),
  createRun: vi.fn()
}));

function page() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <AiWorkbenchPage projectId="p1" />
    </QueryClientProvider>
  );
}

describe('AiWorkbenchPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
    vi.mocked(agentRuns.listRecentRuns).mockResolvedValue([]);
    vi.mocked(agentRuns.listSkills).mockResolvedValue([
      { key: 'ontology-modeling', name: 'Ontology Modeling', description: '建模' },
      { key: 'ontology-analysis', name: 'Ontology Analysis', description: '分析' }
    ]);
  });

  it('renders the workbench shell with header, run sidebar and empty state', async () => {
    page();
    // 页面标题由外层壳渲染，工作台只负责页头说明与内容
    expect(screen.getByText(/本项目可见运行数/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '新对话' })).toBeInTheDocument();
    expect(await screen.findByText(/暂无运行/)).toBeInTheDocument();
  });

  it('new conversation opens a local draft without hitting the backend', async () => {
    page();
    await screen.findByText(/暂无运行/);
    await userEvent.click(screen.getByRole('button', { name: '新对话' }));
    // 草稿会话:右栏出现输入区,但不应调用 createRun
    expect(await screen.findByRole('textbox', { name: '对话输入' })).toBeInTheDocument();
    expect(agentRuns.createRun).not.toHaveBeenCalled();
  });

  it('slash menu lists skills fetched from the catalog', async () => {
    page();
    await screen.findByText(/暂无运行/);
    await userEvent.click(screen.getByRole('button', { name: '新对话' }));
    const input = await screen.findByRole('textbox', { name: '对话输入' });
    await userEvent.type(input, '/');
    expect(await screen.findByRole('listbox', { name: '技能选择' })).toBeInTheDocument();
    expect(screen.getByRole('option', { name: /ontology-modeling/i })).toBeInTheDocument();
    expect(screen.getByRole('option', { name: /ontology-analysis/i })).toBeInTheDocument();
  });

  it('sending a draft message creates the run with selected skill and switches to run view', async () => {
    vi.mocked(agentRuns.createRun).mockResolvedValue({
      runId: 'run-1', status: 'RUNNING', skillKey: 'ontology-modeling', executionMode: 'CONFIRMATION'
    });
    vi.mocked(agentRuns.getRun).mockResolvedValue({
      run: { id: 'run-1', status: 'RUNNING', skillKey: 'ontology-modeling', executionMode: 'CONFIRMATION', scenario: 'GENERAL' },
      invocations: []
    });
    vi.mocked(agentRuns.listEvents).mockResolvedValue([]);
    page();
    await screen.findByText(/暂无运行/);
    await userEvent.click(screen.getByRole('button', { name: '新对话' }));
    const input = await screen.findByRole('textbox', { name: '对话输入' });
    await userEvent.type(input, '帮我分析客户数据');
    await userEvent.click(screen.getByRole('button', { name: '发送' }));
    await waitFor(() => expect(agentRuns.createRun).toHaveBeenCalledWith('p1', {
      scenario: 'GENERAL',
      skillKey: undefined,
      executionMode: 'CONFIRMATION',
      message: '帮我分析客户数据',
      modelId: undefined
    }));
    // 切换到 run 视图后输入区消失(run 面板有自己的展示)
    await waitFor(() => expect(screen.queryByRole('textbox', { name: '对话输入' })).not.toBeInTheDocument());
  });

  it('follow-up message on a terminal run creates a new run with the conversationId', async () => {
    // 首轮 run 已终态且带 conversationId:左栏列表可见,右栏为该 run 面板
    vi.mocked(agentRuns.listRecentRuns).mockResolvedValue([
      { id: 'run-1', title: '帮我创建客户对象', status: 'COMPLETED', skillKey: null, executionMode: 'CONFIRMATION', scenario: 'GENERAL', createdAt: '2026-09-15T00:00:00Z' }
    ]);
    vi.mocked(agentRuns.getRun).mockResolvedValue({
      run: { id: 'run-1', status: 'COMPLETED', conversationId: 'conv-1', skillKey: null, executionMode: 'CONFIRMATION', scenario: 'GENERAL' },
      invocations: []
    });
    vi.mocked(agentRuns.listConversationEvents).mockResolvedValue([
      { sequence: 1, type: 'user_input', payload: JSON.stringify({ content: '帮我创建客户对象' }) },
      { sequence: 2, type: 'assistant_message', payload: JSON.stringify({ content: '已创建客户对象' }) }
    ]);
    vi.mocked(agentRuns.createRun).mockResolvedValue({
      runId: 'run-2', status: 'RUNNING', skillKey: null, executionMode: 'CONFIRMATION'
    });
    page();

    // run 面板出现助手气泡(终态 run 的事件已渲染)
    expect(await screen.findByText('已创建客户对象')).toBeInTheDocument();

    // 终态后输入框 placeholder 提示继续对话将创建新运行
    const input = screen.getByRole('textbox', { name: '运行输入' });
    await waitFor(() => expect(input).toHaveAttribute('placeholder', '继续对话...'));

    await userEvent.type(input, '再补充一个属性');
    await userEvent.click(screen.getByRole('button', { name: '发送' }));

    await waitFor(() => expect(agentRuns.createRun).toHaveBeenCalledWith('p1', {
      scenario: 'GENERAL',
      skillKey: undefined,
      executionMode: 'CONFIRMATION',
      conversationId: 'conv-1',
      message: '再补充一个属性'
    }));
  });

  it('keeps showing earlier turns after a follow-up creates a new run', async () => {
    // 会话聚合:首轮(user+助手回复)已在新 run(run-2) 的 conversation-events 中返回——
    // 追加消息切换到新 run 面板后,第一轮的消息与回复仍然可见
    vi.mocked(agentRuns.listRecentRuns).mockResolvedValue([
      { id: 'run-1', title: '帮我创建客户对象', status: 'COMPLETED', skillKey: null, executionMode: 'CONFIRMATION', scenario: 'GENERAL', createdAt: '2026-09-15T00:00:00Z' }
    ]);
    // mock 按参数分发:run-1 阶段返回首轮会话,run-2(发送后)返回完整历史+新消息
    // ——避免"组件请求先于 mock 更新"的时序竞态
    vi.mocked(agentRuns.getRun).mockImplementation(async (_p: string, runId: string) => ({
      run: runId === 'run-2'
        ? { id: 'run-2', status: 'RUNNING', conversationId: 'conv-1', skillKey: null, executionMode: 'CONFIRMATION', scenario: 'GENERAL' }
        : { id: 'run-1', status: 'COMPLETED', conversationId: 'conv-1', skillKey: null, executionMode: 'CONFIRMATION', scenario: 'GENERAL' },
      invocations: []
    }));
    vi.mocked(agentRuns.listConversationEvents).mockImplementation(async (_p: string, runId: string) =>
      runId === 'run-2'
        ? [
            { sequence: 1, type: 'user_input', payload: JSON.stringify({ content: '帮我创建客户对象' }), runId: 'run-1' },
            { sequence: 2, type: 'assistant_message', payload: JSON.stringify({ content: '已创建客户对象' }), runId: 'run-1' },
            { sequence: 3, type: 'user_input', payload: JSON.stringify({ content: '再补充一个属性' }), runId: 'run-2' }
          ]
        : [
            { sequence: 1, type: 'user_input', payload: JSON.stringify({ content: '帮我创建客户对象' }), runId: 'run-1' },
            { sequence: 2, type: 'assistant_message', payload: JSON.stringify({ content: '已创建客户对象' }), runId: 'run-1' }
          ]);
    vi.mocked(agentRuns.createRun).mockResolvedValue({
      runId: 'run-2', status: 'RUNNING', skillKey: null, executionMode: 'CONFIRMATION'
    });
    page();

    const input = await screen.findByRole('textbox', { name: '运行输入' });
    await userEvent.type(input, '再补充一个属性');
    await userEvent.click(screen.getByRole('button', { name: '发送' }));

    // 发送后切换到 run-2 面板:历史与新增消息同屏(会话聚合完整渲染)
    await waitFor(() => expect(agentRuns.createRun).toHaveBeenCalled());
    expect(await screen.findByText('已创建客户对象', {}, { timeout: 3000 })).toBeInTheDocument();
    expect(await screen.findByText('再补充一个属性', {}, { timeout: 3000 })).toBeInTheDocument();
  });
});

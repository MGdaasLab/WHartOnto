import { ArrowUp, Brain, ChevronDown, Square } from 'lucide-react';
import { useEffect, useMemo, useState, type KeyboardEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import Markdown, { type Components } from 'react-markdown';
import remarkGfm from 'remark-gfm';
import {
  createRun,
  getRun,
  listConversationEvents,
  parseEventPayload,
  submitApproval,
  subscribeRunEvents,
  cancelRun,
  type AgentRunEventDto,
  type AgentRunStatus,
  type ApprovalPayload
} from '../../api/agentRuns';
import { suppressGlobalErrorToastMeta } from '../../api/queryClient';
import { Button } from '../ui';
import { AiApprovalCard } from './AiApprovalCard';

const TERMINAL_STATUSES: AgentRunStatus[] = ['COMPLETED', 'FAILED', 'CANCELLED', 'TIMED_OUT'];
// 时间线只渲染对话与执行事件;运行元数据由头部/输入区承载
const TIMELINE_EVENT_TYPES = new Set([
  'tool_result', 'approval_required', 'user_input', 'assistant_message', 'assistant_delta', 'thinking_delta'
]);
const APPROVAL_STALE_CODES = ['AI_INVOCATION_ALREADY_DECIDED', 'AI_APPROVAL_EXPIRED'];

const markdownComponents: Components = {
  a({ node: _node, children, href, ...props }) {
    return (
      <a {...props} href={href} target="_blank" rel="noreferrer noopener">
        {children}
      </a>
    );
  }
};

/** 时间线条目:连续 delta 按类型聚合(thinking 折叠块 / assistant 气泡正文)。 */
type TimelineItem =
  | { kind: 'user'; key: string; content: string }
  | { kind: 'assistant'; key: string; content: string }
  | { kind: 'thinking'; key: string; content: string; running: boolean }
  | { kind: 'tool'; key: string; type: string; summary: string };

function buildTimeline(events: AgentRunEventDto[], running: boolean): TimelineItem[] {
  const items: TimelineItem[] = [];
  let pending: { kind: 'assistant' | 'thinking'; key: string; parts: string[] } | null = null;
  // flush:被边界事件切开的块已"完成";run 整体仍运行中的 thinking 摘要跟随最后一行(DSH 语义),已完结取第一行
  const flush = (streaming: boolean) => {
    if (pending && pending.parts.length > 0) {
      if (pending.kind === 'thinking') {
        items.push({ kind: 'thinking', key: pending.key, content: pending.parts.join(''), running: streaming });
      } else {
        items.push({ kind: 'assistant', key: pending.key, content: pending.parts.join('') });
      }
    }
    pending = null;
  };
  for (const event of events) {
    if (!TIMELINE_EVENT_TYPES.has(event.type)) continue;
    if (event.type === 'assistant_delta' || event.type === 'thinking_delta') {
      const payload = parseEventPayload<{ delta?: string }>(event.payload) ?? {};
      const delta = String(payload.delta ?? '');
      if (!delta) continue;
      const kind = event.type === 'thinking_delta' ? 'thinking' : 'assistant';
      if (!pending || pending.kind !== kind) {
        flush(running);
        pending = { kind, key: `${kind}-${event.sequence}`, parts: [] };
      }
      pending.parts.push(delta);
      continue;
    }
    flush(running);
    if (event.type === 'user_input') {
      const payload = parseEventPayload<{ content?: string }>(event.payload) ?? {};
      items.push({ kind: 'user', key: `seq-${event.sequence}`, content: String(payload.content ?? '') });
    } else if (event.type === 'assistant_message') {
      const payload = parseEventPayload<{ content?: string; text?: string }>(event.payload) ?? {};
      items.push({ kind: 'assistant', key: `seq-${event.sequence}`, content: String(payload.content ?? payload.text ?? '') });
    } else if (event.type === 'thinking_message') {
      const payload = parseEventPayload<{ content?: string }>(event.payload) ?? {};
      items.push({ kind: 'thinking', key: `seq-${event.sequence}`, content: String(payload.content ?? ''), running: false });
    } else {
      items.push({ kind: 'tool', key: `seq-${event.sequence}`, type: event.type, summary: toolSummary(event) });
    }
  }
  // 流式尾块:thinking 尾块在 run 运行中标记 running(摘要跟随最后一行+扫光),run 已终态则视为完成
  if (pending && pending.parts.length > 0) {
    if (pending.kind === 'thinking') {
      items.push({ kind: 'thinking', key: pending.key, content: pending.parts.join(''), running });
    } else {
      items.push({ kind: 'assistant', key: pending.key, content: pending.parts.join('') });
    }
  }
  return items;
}

function toolSummary(event: AgentRunEventDto): string {
  const payload = parseEventPayload<Record<string, unknown>>(event.payload) ?? {};
  if (event.type === 'tool_result') {
    const actor = payload.toolName ? `工具 ${String(payload.toolName)}` : `调用 ${String(payload.invocationId ?? '')}`;
    return `${actor} · ${String(payload.status ?? '')}`;
  }
  return `工具 ${String(payload.toolName ?? '未知')} 请求确认 · 风险 ${String(payload.risk ?? '未知')}`;
}

function isTerminal(status: AgentRunStatus) {
  return TERMINAL_STATUSES.includes(status);
}

/** 会话名:第一条用户消息截断;没有消息前回退到 run 短 id。 */
function conversationTitle(events: AgentRunEventDto[], runId: string): string {
  const first = events.find((event) => event.type === 'user_input');
  const content = first ? String(parseEventPayload<{ content?: string }>(first.payload)?.content ?? '') : '';
  const text = content.trim();
  if (!text) return runId.slice(0, 8);
  const single = text.replace(/\s+/g, ' ');
  return single.length > 24 ? `${single.slice(0, 24)}…` : single;
}

/** DSH 风格思考折叠行:图标+「思考」+单行摘要;流式中摘要跟随最后一行,流结束取第一行(DSH ReasoningRow 同款语义)。 */
function ThinkingRow({ content, running }: { content: string; running: boolean }) {
  const [expanded, setExpanded] = useState(false);
  const plain = content.replaceAll('**', '');
  const summary = running ? latestLine(plain) : firstLine(plain);
  return (
    <div className={`dsh-reasoning${running ? ' running' : ''}${expanded ? ' expanded' : ''}`}>
      <button
        type="button"
        className="dsh-reasoning-row"
        aria-expanded={expanded}
        aria-label="展开或收起思考过程"
        onClick={() => setExpanded((value) => !value)}
      >
        <Brain aria-hidden="true" size={14} className="dsh-reasoning-icon" />
        <span className="dsh-reasoning-title">思考</span>
        {!expanded && summary && (
          <>
            <span className="dsh-reasoning-sep" aria-hidden="true" />
            <span className="dsh-reasoning-summary">{summary}</span>
          </>
        )}
        <ChevronDown aria-hidden="true" size={13} className={`dsh-reasoning-chevron${expanded ? ' open' : ''}`} />
      </button>
      {expanded && <div className="dsh-reasoning-body">{content}</div>}
    </div>
  );
}

function firstLine(text: string): string {
  return text.split('\n').find((line) => line.trim()) ?? '';
}

function latestLine(text: string): string {
  const lines = text.split('\n').filter((line) => line.trim());
  return lines.length > 0 ? lines[lines.length - 1] : '';
}

/** 单 run 对话视图:SSE 实时 + 轮询兜底,DSH 复刻样式。 */
export function AiRunPanel({
  projectId,
  runId,
  onRunCreated
}: {
  projectId: string;
  runId: string;
  /** 终态后追加消息会创建新 run,由宿主页面切换面板。 */
  onRunCreated: (runId: string) => void;
}) {
  const queryClient = useQueryClient();
  const [draft, setDraft] = useState('');
  const [decidedInvocations, setDecidedInvocations] = useState<Set<string>>(new Set());
  const [approvalError, setApprovalError] = useState<{ message: string; stale: boolean }>();

  // I-1:面板对 run 详情/事件/审批/停止的失败都有内联渲染,抑制全局错误 toast 避免双重提示
  const runQuery = useQuery({
    queryKey: ['agent-run', runId],
    queryFn: () => getRun(projectId, runId),
    refetchInterval: (query) => {
      const status = query.state.data?.run.status;
      if (!status || isTerminal(status)) return false;
      return status === 'WAITING_APPROVAL' ? 1000 : 3000;
    },
    meta: suppressGlobalErrorToastMeta
  });

  // 会话级事件:同 conversationId 全部 run 聚合(跨 run 单调序号)——追加消息后历史不丢。
  const eventsQuery = useQuery({
    queryKey: ['agent-conversation-events', projectId, runId],
    queryFn: async () => {
      const merged = await listConversationEvents(projectId, runId);
      return { events: merged, lastSequence: merged.length > 0 ? merged[merged.length - 1].sequence : 0 };
    },
    refetchInterval: (query) => {
      const status = runQuery.data?.run.status;
      // 聚合是全量重拉:终态停;运行中 SSE 事件触发 refetch,这里只做低频兜底
      if (!status || isTerminal(status)) return query.state.data ? false : 3000;
      return 15000;
    },
    meta: suppressGlobalErrorToastMeta
  });

  // 真 SSE:当前 run 的事件流。SSE 事件携带 run 内局部序号,与聚合流的会话序号空间不同,
  // 不能直接混入——SSE 在此作为"有新事件"的实时信号,节流 400ms 触发聚合流 refetch
  // (全量拉保持单一序号空间;400ms 内多个 delta 合并为一次拉取,打字机粒度仍流畅;
  // 15000ms 兜底轮询覆盖断流)。
  useEffect(() => {
    let refetchTimer: ReturnType<typeof setTimeout> | undefined;
    const scheduleRefetch = () => {
      if (refetchTimer) return;
      refetchTimer = setTimeout(() => {
        refetchTimer = undefined;
        void queryClient.invalidateQueries({ queryKey: ['agent-conversation-events', projectId, runId] });
      }, 400);
    };
    const subscription = subscribeRunEvents(projectId, runId, 0, scheduleRefetch);
    const statusNow = runQuery.data?.run.status;
    if (statusNow && isTerminal(statusNow)) {
      subscription.cancel();
      subscription.done.catch(() => undefined);
      return;
    }
    subscription.done.catch(() => undefined);
    return () => {
      if (refetchTimer) clearTimeout(refetchTimer);
      subscription.cancel();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [projectId, runId]);

  const run = runQuery.data?.run;
  const events = eventsQuery.data?.events ?? [];
  const status = run?.status;
  const running = Boolean(status && !isTerminal(status));
  const timeline = useMemo(() => buildTimeline(events, running), [events, running]);

  const approvalEvents = useMemo(
    () => events
      .filter((event) => event.type === 'approval_required')
      .map((event) => ({ event, payload: parseEventPayload<ApprovalPayload>(event.payload) }))
      .filter((entry): entry is { event: AgentRunEventDto; payload: ApprovalPayload } =>
        Boolean(entry.payload?.invocationId)),
    [events]
  );

  const resolvedInvocationIds = useMemo(() => {
    const resolved = new Set<string>(decidedInvocations);
    for (const event of events) {
      if (event.type !== 'tool_result') continue;
      const payload = parseEventPayload<{ invocationId?: string }>(event.payload);
      if (payload?.invocationId) resolved.add(payload.invocationId);
    }
    for (const invocation of runQuery.data?.invocations ?? []) {
      if (invocation.status !== 'PENDING_APPROVAL') resolved.add(invocation.id);
    }
    return resolved;
  }, [decidedInvocations, events, runQuery.data]);

  const pendingApprovals = approvalEvents.filter(({ payload }) => !resolvedInvocationIds.has(payload.invocationId));

  const refreshRunQueries = async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ['agent-run', runId] }),
      queryClient.invalidateQueries({ queryKey: ['agent-conversation-events', projectId, runId] })
    ]);
  };

  const approvalMutation = useMutation({
    mutationFn: (input: { payload: ApprovalPayload; approved: boolean }) =>
      submitApproval(projectId, runId, input.payload.invocationId, {
        approved: input.approved,
        expectedArgsHash: input.payload.argsHash
      }),
    onSuccess: (_result, input) => {
      setApprovalError(undefined);
      setDecidedInvocations((current) => new Set(current).add(input.payload.invocationId));
      void refreshRunQueries();
    },
    onError: (error: unknown) => {
      const errorCode = (error as { errorCode?: string }).errorCode;
      setApprovalError({
        message: errorCode && APPROVAL_STALE_CODES.includes(errorCode)
          ? '该确认已失效或已被处理'
          : error instanceof Error ? error.message : '确认提交失败',
        stale: Boolean(errorCode && APPROVAL_STALE_CODES.includes(errorCode))
      });
      void refreshRunQueries();
    },
    meta: suppressGlobalErrorToastMeta
  });

  const cancelMutation = useMutation({
    mutationFn: () => cancelRun(projectId, runId),
    onSuccess: () => void refreshRunQueries(),
    meta: suppressGlobalErrorToastMeta
  });

  // 终态 run 上追加消息 = 创建新 run(带当前 conversationId 串联会话),切换面板交由宿主页面。
  // 继承当前 run 的 modelId 与 executionMode:不继承会落到"项目默认模型"分支,默认未配置时直接 FAILED
  const followUpMutation = useMutation({
    mutationFn: (message: string) =>
      createRun(projectId, {
        scenario: run?.scenario ?? 'GENERAL',
        skillKey: undefined,
        executionMode: run?.executionMode ?? 'CONFIRMATION',
        conversationId: typeof run?.conversationId === 'string' ? run.conversationId : undefined,
        modelId: typeof run?.modelId === 'string' ? run.modelId : undefined,
        message
      }),
    onSuccess: (result) => {
      void queryClient.invalidateQueries({ queryKey: ['agent-runs', projectId] });
      onRunCreated(result.runId);
    },
    onError: (_error, message) => setDraft(message),
    meta: suppressGlobalErrorToastMeta
  });

  function send() {
    const text = draft.trim();
    if (!text || followUpMutation.isPending) return;
    followUpMutation.mutate(text);
    setDraft('');
  }

  function handleComposerKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
      event.preventDefault();
      send();
    }
  }

  if (runQuery.isError) {
    return (
      <div className="ai-run-panel">
        <div className="ai-run-error" role="alert">
          运行加载失败：{runQuery.error instanceof Error ? runQuery.error.message : '请稍后重试'}
        </div>
      </div>
    );
  }

  return (
    <div className="ai-run-panel" aria-label="智能运行对话">
      <header className="ai-run-header">
        <div className="ai-run-header-main">
          <h2>{run ? conversationTitle(events, runId) : '加载中...'}</h2>
        </div>
        {run?.errorMessage && <p className="ai-run-error-message">{run.errorMessage}</p>}
      </header>

      <div className="ai-run-messages" role="log" aria-live="polite" aria-relevant="additions text">
        {runQuery.isLoading && <p className="ai-run-hint">正在加载运行...</p>}
        {!runQuery.isLoading && !timeline.length && (
          <p className="ai-run-hint">暂无事件,等待运行产生时间线。</p>
        )}
        <div className="ai-run-column">
          {timeline.map((item) => {
            if (item.kind === 'thinking') {
              return <ThinkingRow key={item.key} content={item.content} running={item.running} />;
            }
            if (item.kind === 'tool') {
              return (
                <div key={item.key} className={`dsh-tool-row dsh-tool-row--${item.type}`}>
                  <span className="dsh-tool-status" aria-hidden="true" />
                  <span className="dsh-tool-summary">{item.summary}</span>
                </div>
              );
            }
            if (item.kind === 'user') {
              return (
                <div key={item.key} className="dsh-user-row">
                  <div className="dsh-user-bubble">
                    <p>{item.content}</p>
                  </div>
                </div>
              );
            }
            return (
              <div key={item.key} className="dsh-assistant">
                <div className="ai-run-markdown">
                  <Markdown remarkPlugins={[remarkGfm]} components={markdownComponents} skipHtml>
                    {item.content}
                  </Markdown>
                </div>
              </div>
            );
          })}
        </div>
      </div>

      <div className="ai-run-input-zone">
        {pendingApprovals.map(({ payload }) => (
          <AiApprovalCard
            key={payload.invocationId}
            payload={payload}
            submitting={approvalMutation.isPending}
            disabled={Boolean(status && isTerminal(status))}
            onApprove={() => approvalMutation.mutate({ payload, approved: true })}
            onReject={() => approvalMutation.mutate({ payload, approved: false })}
          />
        ))}

        {approvalError && (
          <div className="ai-run-inline-error" role="alert">
            {approvalError.message}
          </div>
        )}
        {cancelMutation.isError && (
          <div className="ai-run-inline-error" role="alert">
            停止失败:{cancelMutation.error instanceof Error ? cancelMutation.error.message : '请稍后重试'}
          </div>
        )}
        {followUpMutation.isError && (
          <div className="ai-run-inline-error" role="alert">
            继续运行创建失败:{followUpMutation.error instanceof Error ? followUpMutation.error.message : '请稍后重试'}
          </div>
        )}

        <div className="dsh-composer">
          <textarea
            aria-label="运行输入"
            rows={2}
            value={draft}
            placeholder={status && isTerminal(status) ? '继续对话...' : '输入内容,Enter 发送,Shift+Enter 换行'}
            onChange={(event) => setDraft(event.target.value)}
            onKeyDown={handleComposerKeyDown}
            disabled={followUpMutation.isPending || Boolean(status && !isTerminal(status))}
          />
          <div className="dsh-composer-row">
            <div className="dsh-composer-tools">
              <span className="dsh-composer-meta">
                {run?.skillKey ?? '自动选择技能'} · {run?.executionMode === 'READ_ONLY' ? '只读' : run?.executionMode === 'AUTO_IN_SCOPE' ? '自动执行' : '人工确认'}
              </span>
            </div>
            <div className="dsh-composer-trailing">
              {status && !isTerminal(status) ? (
                <Button
                  variant="secondary"
                  size="sm"
                  className="dsh-send"
                  disabled={cancelMutation.isPending}
                  onClick={() => cancelMutation.mutate()}
                  aria-label="停止运行"
                >
                  <Square aria-hidden="true" size={14} />
                </Button>
              ) : (
                <Button
                  variant="primary"
                  size="sm"
                  className="dsh-send"
                  disabled={!draft.trim() || followUpMutation.isPending}
                  onClick={send}
                  aria-label={followUpMutation.isPending ? '创建中' : '发送'}
                >
                  <ArrowUp aria-hidden="true" size={17} strokeWidth={2.4} />
                </Button>
              )}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}

const API_BASE = '/api/v1';

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const headers: Record<string, string> = { ...(init?.headers as Record<string, string> | undefined) };
  headers['Content-Type'] = 'application/json';
  const csrf = document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='));
  if (csrf) headers['X-XSRF-TOKEN'] = decodeURIComponent(csrf.split('=').slice(1).join('='));
  const response = await fetch(`${API_BASE}${path}`, { ...init, credentials: 'include', headers });
  const payload = (await response.json()) as { success: boolean; data: T; errorCode?: string; message?: string };
  if (!response.ok || !payload.success) {
    throw Object.assign(new Error(payload.message || payload.errorCode || `Request failed: ${response.status}`), { errorCode: payload.errorCode });
  }
  return payload.data;
}

export type AgentRunStatus =
  | 'CREATED' | 'RUNNING' | 'WAITING_APPROVAL' | 'WAITING_INPUT'
  | 'COMPLETED' | 'FAILED' | 'CANCELLED' | 'TIMED_OUT';

export interface AgentRunEventDto {
  sequence: number;
  type: string;
  payload: string;
  /** 产生该事件的 run id(会话聚合流中区分来源;SSE 单 run 流也有) */
  runId?: string;
}

export interface ApprovalPayload {
  invocationId: string;
  toolName: string;
  risk: string;
  reason?: string;
  argsHash: string;
  expiresAt?: string;
  args?: unknown;
}

/** AgentRun record 全量序列化;skillKey/modelId/conversationId 可空。 */
export interface AgentRunRecord {
  id: string;
  status: AgentRunStatus;
  skillKey?: string | null;
  executionMode: string;
  scenario: string;
  conversationId?: string | null;
  modelId?: string | null;
  errorCode?: string | null;
  errorMessage?: string | null;
  [key: string]: unknown;
}

export interface AgentRunInvocationLite {
  id: string;
  toolName: string;
  status: string;
  risk: string;
}

export interface AgentRunSummary {
  run: AgentRunRecord;
  invocations: AgentRunInvocationLite[];
}

export interface AgentRunListItem {
  id: string;
  /** 会话名:首条用户消息截断;无消息时为空 */
  title?: string | null;
  status: AgentRunStatus;
  skillKey?: string | null;
  executionMode: string;
  scenario: string;
  createdAt?: string;
}

export interface CreateRunBody {
  scenario: string;
  skillKey?: string;
  executionMode: string;
  conversationId?: string;
  message?: string;
  modelId?: string;
}

export interface CreateRunResponse {
  runId: string;
  status: string;
  skillKey?: string | null;
  executionMode: string;
}

export interface ApprovalResponse {
  status: string;
  resultJson?: string | null;
  errorCode?: string | null;
}

export const createRun = (projectId: string, body: CreateRunBody) =>
  request<CreateRunResponse>(`/projects/${projectId}/ai/runs`, { method: 'POST', body: JSON.stringify(body) });

export const getRun = (projectId: string, runId: string) =>
  request<AgentRunSummary>(`/projects/${projectId}/ai/runs/${runId}`);

export const cancelRun = (projectId: string, runId: string) =>
  request<AgentRunSummary>(`/projects/${projectId}/ai/runs/${runId}/cancel`, { method: 'POST', body: '{}' });

export const submitApproval = (
  projectId: string,
  runId: string,
  invocationId: string,
  body: { approved: boolean; expectedArgsHash: string }
) =>
  request<ApprovalResponse>(`/projects/${projectId}/ai/runs/${runId}/approvals/${invocationId}`, {
    method: 'POST',
    body: JSON.stringify(body)
  });

export const listEvents = (projectId: string, runId: string, afterSequence: number) =>
  request<AgentRunEventDto[]>(`/projects/${projectId}/ai/runs/${runId}/events?afterSequence=${afterSequence}`);

/**
 * 会话事件聚合:同 conversationId 全部 run 的事件按序拼接(跨 run 单调序号)。
 * 追加消息创建新 run 后,新 run 面板仍展示完整会话历史。
 */
export const listConversationEvents = (projectId: string, runId: string) =>
  request<AgentRunEventDto[]>(`/projects/${projectId}/ai/runs/${runId}/conversation-events`);

export const listRecentRuns = (projectId: string, limit = 50) =>
  request<AgentRunListItem[]>(`/projects/${projectId}/ai/runs?limit=${limit}`);

export interface SkillCatalogItem {
  key: string;
  name: string;
  description: string;
}

/** 技能目录:供 / 选择菜单与自动选择标签展示;正文(instructions)不在此返回。 */
export const listSkills = (projectId: string) =>
  request<SkillCatalogItem[]>(`/projects/${projectId}/ai/skills`);

export interface AgentModelOption {
  id: string;
  providerId: string;
  providerName: string;
  providerType: string;
  displayName: string;
  modelName: string;
  defaultModel: boolean;
}

export interface AgentModelOptions {
  projectId: string;
  defaultModelId?: string;
  models: AgentModelOption[];
}

/** 可用模型选项(复用 AI 供应商配置的启用模型),供草稿会话底部模型下拉。 */
export const listModelOptions = (projectId: string) =>
  request<AgentModelOptions>(`/projects/${projectId}/ai/model-options`);

export interface RunEventsState {
  events: AgentRunEventDto[];
  lastSequence: number;
}

// 纯函数:按 sequence 去重追加,供轮询增量与未来 SSE 断线重连复用
export function applyRunEvents(current: AgentRunEventDto[], incoming: AgentRunEventDto[]): RunEventsState {
  const seen = new Set(current.map((e) => e.sequence));
  const merged = [...current];
  for (const event of [...incoming].sort((a, b) => a.sequence - b.sequence)) {
    if (!seen.has(event.sequence)) {
      seen.add(event.sequence);
      merged.push(event);
    }
  }
  merged.sort((a, b) => a.sequence - b.sequence);
  return { events: merged, lastSequence: merged.length > 0 ? merged[merged.length - 1].sequence : 0 };
}

export const streamRunEvents = async (
  projectId: string,
  runId: string,
  onEvent: (event: AgentRunEventDto) => void
): Promise<void> => {
  // 兼容保留:首拉历史事件(旧轮询模式);新代码用 subscribeRunEvents 真 SSE。
  const events = await listEvents(projectId, runId, 0);
  for (const event of events) {
    onEvent(event);
  }
};

/**
 * 真 SSE 订阅:GET /events/stream——服务端先回放 afterSequence 之后的落库事件,再实时推送;
 * run 终态后流自然结束(resolve)。断线/错误时 done reject,由调用方回退轮询。
 */
export function subscribeRunEvents(
  projectId: string,
  runId: string,
  afterSequence: number,
  onEvent: (event: AgentRunEventDto) => void,
  signal?: AbortSignal
): { done: Promise<void>; cancel: () => void } {
  const controller = new AbortController();
  const onAbort = () => controller.abort();
  signal?.addEventListener('abort', onAbort);
  const done = (async () => {
    try {
      const headers: Record<string, string> = { Accept: 'text/event-stream' };
      const csrf = document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='));
      if (csrf) headers['X-XSRF-TOKEN'] = decodeURIComponent(csrf.split('=').slice(1).join('='));
      const response = await fetch(`${API_BASE}/projects/${projectId}/ai/runs/${runId}/events/stream?afterSequence=${afterSequence}`, {
        method: 'GET',
        credentials: 'include',
        headers,
        signal: controller.signal
      });
      if (!response.ok || !response.body) {
        const payload = (await response.json().catch(() => undefined)) as { message?: string; errorCode?: string } | undefined;
        throw Object.assign(new Error(payload?.message || payload?.errorCode || `Request failed: ${response.status}`), {
          errorCode: payload?.errorCode
        });
      }
      const reader = response.body.getReader();
      const decoder = new TextDecoder();
      let buffer = '';
      for (;;) {
        const { done: readerDone, value } = await reader.read();
        if (readerDone) break;
        buffer += decoder.decode(value, { stream: true });
        let separator = buffer.indexOf('\n\n');
        while (separator >= 0) {
          const frame = buffer.slice(0, separator);
          buffer = buffer.slice(separator + 2);
          const dataLine = frame.split('\n').find((line) => line.startsWith('data:'));
          if (dataLine) {
            try {
              onEvent(JSON.parse(dataLine.slice(5).trim()) as AgentRunEventDto);
            } catch {
              // 非 JSON data 帧忽略(如注释心跳)
            }
          }
          separator = buffer.indexOf('\n\n');
        }
      }
    } finally {
      signal?.removeEventListener('abort', onAbort);
    }
  })();
  return { done, cancel: () => controller.abort() };
}

/** 解析事件 payload JSON 字符串;后端保证 payload 是合法 JSON 文本。 */
export function parseEventPayload<T>(payload: string): T | undefined {
  try {
    return JSON.parse(payload) as T;
  } catch {
    return undefined;
  }
}

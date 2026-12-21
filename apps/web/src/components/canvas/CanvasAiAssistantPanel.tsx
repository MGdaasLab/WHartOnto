import { Bot, CircleAlert, RotateCcw, Send, Square, X } from 'lucide-react';
import { useState } from 'react';
import Markdown, { type Components } from 'react-markdown';
import remarkGfm from 'remark-gfm';
import type { AiConversationSummary, AiModelOption, AiToolEvent } from '../../api/types';
import { Button } from '../ui';
import { AiConversationSidebar } from './AiConversationSidebar';

const QUICK_PROMPTS = [
  '创建客户节点，包含 ID、姓名、电话',
  '创建客户和订单的一对多关系',
  '帮我建立电商核心模型'
];

const markdownComponents: Components = {
  a({ node: _node, children, href, ...props }) {
    return (
      <a {...props} href={href} target="_blank" rel="noreferrer noopener">
        {children}
      </a>
    );
  }
};

export type AiAssistantTimelineItem =
  | {
      id: string;
      kind: 'message';
      role: 'user' | 'assistant';
      content: string;
      streaming?: boolean;
    }
  | {
      id: string;
      kind: 'tool';
      event: AiToolEvent;
    }
  | {
      id: string;
      kind: 'error';
      message: string;
      errorCode?: string;
    };

type Props = {
  open: boolean;
  running: boolean;
  canRun: boolean;
  modelOptions: AiModelOption[];
  selectedModelId?: string;
  canUndoLatestRun: boolean;
  timelineItems: AiAssistantTimelineItem[];
  conversations?: AiConversationSummary[];
  selectedConversationId?: string;
  selectedConversationTitle?: string;
  conversationsLoading?: boolean;
  onSelectedModelChange: (modelId: string) => void;
  onSend: (message: string) => void;
  onClose: () => void;
  onStop: () => void;
  onUndoLatestRun: () => void;
  onNewConversation?: () => void;
  onSelectConversation?: (id: string) => void;
  onRenameConversation?: (id: string, title: string) => Promise<void>;
  onDeleteConversation?: (id: string) => Promise<void>;
};

const EMPTY_CONVERSATIONS: AiConversationSummary[] = [];
const noop = () => undefined;
const noopConversation = (_id: string) => undefined;
const noopConversationMutation = async (_id: string, _title?: string) => undefined;

export function CanvasAiAssistantPanel({
  open,
  running,
  canRun,
  modelOptions,
  selectedModelId,
  canUndoLatestRun,
  timelineItems,
  conversations = EMPTY_CONVERSATIONS,
  selectedConversationId,
  selectedConversationTitle,
  conversationsLoading = false,
  onSelectedModelChange,
  onSend,
  onClose,
  onStop,
  onUndoLatestRun,
  onNewConversation = noop,
  onSelectConversation = noopConversation,
  onRenameConversation = noopConversationMutation,
  onDeleteConversation = noopConversationMutation
}: Props) {
  const [draft, setDraft] = useState('');
  const hasModel = modelOptions.length > 0 && Boolean(selectedModelId);
  const canSend = canRun && hasModel;
  if (!open) return null;

  function send(message: string) {
    const text = message.trim();
    if (!text || running || !canSend) return;
    onSend(text);
    setDraft('');
  }

  return (
    <section className="canvas-ai-panel" aria-label="AI 建模助手">
      <header className="canvas-ai-panel-header">
        <span className="canvas-ai-title">
          <span className="canvas-ai-bot-icon"><Bot aria-hidden="true" size={18} /></span>
          AI 建模助手
        </span>
        <button type="button" className="workflow-icon-button" aria-label="关闭 AI 建模助手" onClick={onClose}>
          <X aria-hidden="true" size={16} />
        </button>
      </header>

      <div className="canvas-ai-workspace">
        <AiConversationSidebar
          conversations={conversations}
          selectedConversationId={selectedConversationId}
          loading={conversationsLoading}
          running={running}
          onNewConversation={onNewConversation}
          onSelectConversation={onSelectConversation}
          onRenameConversation={onRenameConversation}
          onDeleteConversation={onDeleteConversation}
        />

        <section className="canvas-ai-chat" aria-label="AI 对话">
          <header className="canvas-ai-chat-header">
            <h2>{selectedConversationTitle || '新会话'}</h2>
          </header>

          <div className="canvas-ai-messages" role="log" aria-live="polite" aria-relevant="additions text">
            {!timelineItems.length && (
              <div className="canvas-ai-welcome">
                <span className="canvas-ai-bot-icon"><Bot aria-hidden="true" size={18} /></span>
                <div>
                  <p>你好！我可以帮你通过自然语言快速建模。试试说：</p>
                  <div className="canvas-ai-prompts">
                    {QUICK_PROMPTS.map((prompt) => (
                      <button key={prompt} type="button" disabled={running || !canSend} onClick={() => send(prompt)}>
                        {prompt}
                      </button>
                    ))}
                  </div>
                </div>
              </div>
            )}

            {timelineItems.map((item) => {
              if (item.kind === 'message') {
                return (
                  <div
                    className={`canvas-ai-message ${item.role}`}
                    data-streaming={item.streaming || undefined}
                    data-testid="ai-timeline-item"
                    key={item.id}
                  >
                    {item.role === 'assistant' ? <AssistantMarkdown content={item.content} /> : item.content}
                  </div>
                );
              }
              if (item.kind === 'error') {
                return (
                  <div className="canvas-ai-error" data-testid="ai-timeline-item" key={item.id} role="alert">
                    <CircleAlert aria-hidden="true" size={16} />
                    <div>
                      <strong>建模失败</strong>
                      <p>{item.message}</p>
                      {item.errorCode && <small>{item.errorCode}</small>}
                    </div>
                  </div>
                );
              }
              return (
                <div
                  className={`canvas-ai-tool ${item.event.status.toLowerCase()}`}
                  data-testid="ai-timeline-item"
                  key={item.id}
                >
                  <span>{item.event.message}</span>
                  {item.event.errorCode && <small>{item.event.errorCode}</small>}
                </div>
              );
            })}

            {running && <div className="canvas-ai-tool pending">AI 正在建模...</div>}
          </div>

          <footer className="canvas-ai-composer">
            <div className="canvas-ai-input-row">
              <input
                aria-label="建模指令"
                value={draft}
                placeholder={hasModel ? (canRun ? '描述你想要创建的模型...' : '请选择可编辑分支后再使用 AI 建模') : '请先配置可用 AI 模型'}
                disabled={running || !canSend}
                onChange={(event) => setDraft(event.target.value)}
                onKeyDown={(event) => {
                  if (event.key === 'Enter' && !event.nativeEvent.isComposing) send(draft);
                }}
              />
              <Button variant="primary" aria-label="发送建模指令" disabled={running || !canSend || !draft.trim()} onClick={() => send(draft)}>
                <Send aria-hidden="true" size={17} />
              </Button>
            </div>
            <div className="canvas-ai-options">
              <label className="canvas-ai-model-select">
                <span>AI 模型</span>
                <select
                  aria-label="AI 模型"
                  value={selectedModelId ?? ''}
                  disabled={running || !modelOptions.length}
                  onChange={(event) => onSelectedModelChange(event.target.value)}
                >
                  {modelOptions.map((model) => (
                    <option key={model.id} value={model.id}>
                      {model.providerName} / {model.displayName || model.modelName}
                    </option>
                  ))}
                </select>
              </label>
              <button type="button" className="canvas-ai-link-button" disabled={!running} onClick={onStop}>
                <Square aria-hidden="true" size={12} /> 停止
              </button>
              <button type="button" className="canvas-ai-link-button" disabled={!canUndoLatestRun} onClick={onUndoLatestRun}>
                <RotateCcw aria-hidden="true" size={13} /> 撤销本轮
              </button>
            </div>
          </footer>
        </section>
      </div>
    </section>
  );
}

function AssistantMarkdown({ content }: { content: string }) {
  return (
    <div className="canvas-ai-markdown">
      <Markdown remarkPlugins={[remarkGfm]} components={markdownComponents} skipHtml>
        {content}
      </Markdown>
    </div>
  );
}

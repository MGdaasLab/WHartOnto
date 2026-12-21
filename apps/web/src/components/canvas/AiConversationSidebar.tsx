import { Pencil, Plus, Trash2 } from 'lucide-react';
import { useState } from 'react';
import type { AiConversationSummary } from '../../api/types';
import { Button, ConfirmModal, Modal, TextField } from '../ui';

type Props = {
  conversations: AiConversationSummary[];
  selectedConversationId?: string;
  loading: boolean;
  running: boolean;
  onNewConversation: () => void;
  onSelectConversation: (id: string) => void;
  onRenameConversation: (id: string, title: string) => Promise<void>;
  onDeleteConversation: (id: string) => Promise<void>;
};

export function AiConversationSidebar({
  conversations,
  selectedConversationId,
  loading,
  running,
  onNewConversation,
  onSelectConversation,
  onRenameConversation,
  onDeleteConversation
}: Props) {
  const [renamingConversation, setRenamingConversation] = useState<AiConversationSummary>();
  const [renameTitle, setRenameTitle] = useState('');
  const [renameError, setRenameError] = useState<string>();
  const [renamePending, setRenamePending] = useState(false);
  const [deletingConversation, setDeletingConversation] = useState<AiConversationSummary>();
  const [deletePending, setDeletePending] = useState(false);

  function openRename(conversation: AiConversationSummary) {
    setRenamingConversation(conversation);
    setRenameTitle(conversation.title);
    setRenameError(undefined);
  }

  function closeRename() {
    setRenamingConversation(undefined);
    setRenameError(undefined);
  }

  async function submitRename() {
    if (!renamingConversation) return;
    const title = renameTitle.trim();
    if (!title) {
      setRenameError('会话标题不能为空');
      return;
    }
    if (title.length > 200) {
      setRenameError('会话标题不能超过 200 个字符');
      return;
    }

    setRenamePending(true);
    try {
      await onRenameConversation(renamingConversation.id, title);
      closeRename();
    } catch {
      // Request failures are surfaced by the shared API error handler.
    } finally {
      setRenamePending(false);
    }
  }

  async function confirmDelete() {
    if (!deletingConversation) return;
    setDeletePending(true);
    try {
      await onDeleteConversation(deletingConversation.id);
      setDeletingConversation(undefined);
    } catch {
      // Request failures are surfaced by the shared API error handler.
    } finally {
      setDeletePending(false);
    }
  }

  return (
    <>
      <nav className="canvas-ai-conversation-sidebar" aria-label="AI 会话">
        <Button
          type="button"
          size="sm"
          className="canvas-ai-conversation-new"
          disabled={running}
          onClick={onNewConversation}
        >
          <Plus aria-hidden="true" size={14} />
          新建会话
        </Button>

        <div className="canvas-ai-conversation-list" role="list">
          {loading && <p className="muted">加载中...</p>}
          {!loading && !conversations.length && <p className="muted">暂无会话</p>}
          {!loading && conversations.map((conversation) => {
            const selected = conversation.id === selectedConversationId;
            return (
              <div className="canvas-ai-conversation-row" role="listitem" key={conversation.id}>
                <button
                  type="button"
                  className="canvas-ai-conversation-select"
                  aria-label={`选择会话 ${conversation.title}`}
                  aria-current={selected || undefined}
                  disabled={running}
                  onClick={() => onSelectConversation(conversation.id)}
                >
                  <span className="canvas-ai-conversation-title">{conversation.title}</span>
                  <time dateTime={conversation.updatedAt}>{formatConversationTime(conversation.updatedAt)}</time>
                </button>
                <div className="canvas-ai-conversation-actions">
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    title={`重命名会话 ${conversation.title}`}
                    aria-label={`重命名会话 ${conversation.title}`}
                    disabled={running}
                    onClick={() => openRename(conversation)}
                  >
                    <Pencil aria-hidden="true" size={13} />
                  </Button>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    title={`删除会话 ${conversation.title}`}
                    aria-label={`删除会话 ${conversation.title}`}
                    disabled={running}
                    onClick={() => setDeletingConversation(conversation)}
                  >
                    <Trash2 aria-hidden="true" size={13} />
                  </Button>
                </div>
              </div>
            );
          })}
        </div>
      </nav>

      <Modal
        open={Boolean(renamingConversation)}
        size="sm"
        icon={<Pencil size={17} />}
        eyebrow="AI ASSISTANT · 会话命名"
        title="重命名会话"
        subtitle="为当前建模对话设置更易辨识的名称。"
        onClose={closeRename}
        footer={
          <>
            <Button type="button" variant="secondary" disabled={renamePending} onClick={closeRename}>取消</Button>
            <Button type="button" variant="primary" disabled={running || renamePending} onClick={() => void submitRename()}>
              保存
            </Button>
          </>
        }
      >
        <div className="stack-form">
          <TextField
            label="会话标题"
            value={renameTitle}
            maxLength={201}
            disabled={renamePending}
            onChange={(event) => {
              setRenameTitle(event.target.value);
              setRenameError(undefined);
            }}
          />
          {renameError && <p className="form-error" role="alert">{renameError}</p>}
        </div>
      </Modal>

      <ConfirmModal
        open={Boolean(deletingConversation)}
        tone="danger"
        icon={<Trash2 size={17} />}
        eyebrow="DANGER ACTION · 移除会话"
        title="删除会话"
        subtitle="删除后该会话的历史消息与上下文将不可恢复。"
        description={deletingConversation ? `确认删除「${deletingConversation.title}」？` : undefined}
        confirmLabel="确认删除"
        isPending={deletePending}
        confirmDisabled={running}
        onConfirm={() => void confirmDelete()}
        onClose={() => setDeletingConversation(undefined)}
      />
    </>
  );
}

function formatConversationTime(value: string, now = new Date()) {
  const updatedAt = new Date(value);
  const sameDay = updatedAt.getFullYear() === now.getFullYear()
    && updatedAt.getMonth() === now.getMonth()
    && updatedAt.getDate() === now.getDate();
  if (sameDay) {
    return `${pad(updatedAt.getHours())}:${pad(updatedAt.getMinutes())}`;
  }
  return `${updatedAt.getMonth() + 1}月${updatedAt.getDate()}日`;
}

function pad(value: number) {
  return String(value).padStart(2, '0');
}

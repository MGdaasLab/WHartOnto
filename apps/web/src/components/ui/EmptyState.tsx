import type { ReactNode } from 'react';

/**
 * 空态：图标 + 标题 + 说明 +（可选的步骤指引）+ 下一步主操作。
 * 空态是引导用户开始第一个动作的位置，而不是“什么都没有”的告示牌。
 */
export function EmptyState({
  title,
  description,
  action,
  children,
  compact
}: {
  title: string;
  description?: string;
  action?: ReactNode;
  /** 额外内容，如“接入三步”之类的步骤指引 */
  children?: ReactNode;
  compact?: boolean;
}) {
  return (
    <div className={compact ? 'empty empty-compact' : 'empty'}>
      <span className="empty-icon" aria-hidden="true">
        <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round">
          <path d="M4 7.5 12 3l8 4.5M4 7.5v9L12 21l8-4.5v-9M4 7.5 12 12l8-4.5M12 12v9" />
        </svg>
      </span>
      <p className="empty-title">{title}</p>
      {description ? <p className="empty-description">{description}</p> : null}
      {children ? <div className="empty-extra">{children}</div> : null}
      {action ? <div className="empty-action">{action}</div> : null}
    </div>
  );
}

import type { ReactNode } from 'react';

/**
 * 内容卡片：把页签 / 工具条与内容（表格 / 空态 / 列表）收进同一张白卡，
 * 避免页签和工具栏以“裸行”形式漂浮在画布上。
 */
export function ContentCard({
  tabs,
  toolbar,
  children,
  className
}: {
  /** 页签行（卡片头部第一层），与卡片边框连成一体 */
  tabs?: ReactNode;
  toolbar?: ReactNode;
  children: ReactNode;
  className?: string;
}) {
  const head = tabs ? (
    <div className="content-card-head">
      <div className="content-card-tabs">{tabs}</div>
      {toolbar ? <div className="content-card-head-actions">{toolbar}</div> : null}
    </div>
  ) : toolbar ? (
    <div className="content-card-toolbar">{toolbar}</div>
  ) : null;

  return (
    <section className={className ? `content-card ${className}` : 'content-card'}>
      {head}
      {children}
    </section>
  );
}

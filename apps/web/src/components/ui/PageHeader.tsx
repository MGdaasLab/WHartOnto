import type { ReactNode } from 'react';

/**
 * 页面控制条。
 *
 * 壳层顶栏（MainHeader）已经渲染了页面 h1，页内不再重复同名标题；
 * 这里只承载页面级上下文（说明 / 计数 / 状态）与主操作，避免出现一屏两个主标题。
 *
 * 视图切换（tab）属于内容层，请放进 ContentCard 的 tabs 槽，而不是页头。
 */
export function PageHeader({
  description,
  meta,
  actions
}: {
  description?: ReactNode;
  meta?: ReactNode;
  actions?: ReactNode;
}) {
  return (
    <header className="page-header">
      <div className="page-header-main">
        {meta ? <div className="page-header-meta">{meta}</div> : null}
        {description ? <p className="page-header-description">{description}</p> : null}
      </div>
      {actions ? <div className="page-header-actions">{actions}</div> : null}
    </header>
  );
}

import { useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { summarizeProperties } from './objectDetailModel';
import { MASKED_PROPERTY_VALUE, RestrictedValueBadge } from './ObjectResultTable';

const POPOVER_GAP = 6;
const CLOSE_DELAY_MS = 150;

/** 属性摘要单元格:默认渲染前几个键值小片段 + “+N”,hover 经 portal 弹出全部属性浮层。
 * 浮层挂在 body 下并以视口定位,不会被表格滚动容器(overflow:auto)裁剪;
 * 下方空间不足时自动向上翻,滚动时关闭以免错位。 */
export function PropertySummaryCell({ properties, limit = 3 }: { properties: Record<string, unknown>; limit?: number }) {
  const wrapperRef = useRef<HTMLSpanElement | null>(null);
  const closeTimer = useRef<number | undefined>(undefined);
  const [anchor, setAnchor] = useState<{ top: number; left: number; openUpward: boolean; maxHeight: number } | null>(null);
  const all = Object.entries(properties ?? {});
  const summary = summarizeProperties(properties, limit);

  useEffect(() => () => window.clearTimeout(closeTimer.current), []);

  function computeAnchor(): { top: number; left: number; openUpward: boolean; maxHeight: number } | null {
    const rect = wrapperRef.current?.getBoundingClientRect();
    if (!rect) return null;
    const spaceBelow = window.innerHeight - rect.bottom - POPOVER_GAP;
    const spaceAbove = rect.top - POPOVER_GAP;
    const openUpward = spaceBelow < 180 && spaceAbove > spaceBelow;
    const maxHeight = Math.min(280, Math.max(120, (openUpward ? spaceAbove : spaceBelow) - POPOVER_GAP));
    return {
      top: openUpward ? rect.top - POPOVER_GAP : rect.bottom + POPOVER_GAP,
      left: Math.min(rect.left, window.innerWidth - 360),
      openUpward,
      maxHeight
    };
  }

  function open() {
    window.clearTimeout(closeTimer.current);
    setAnchor(computeAnchor());
  }

  function scheduleClose() {
    window.clearTimeout(closeTimer.current);
    closeTimer.current = window.setTimeout(() => setAnchor(null), CLOSE_DELAY_MS);
  }

  useEffect(() => {
    if (!anchor) return;
    const close = () => setAnchor(null);
    window.addEventListener('scroll', close, true);
    window.addEventListener('resize', close);
    return () => {
      window.removeEventListener('scroll', close, true);
      window.removeEventListener('resize', close);
    };
  }, [anchor]);

  if (!all.length) return <span className="muted">—</span>;

  return (
    <span
      ref={wrapperRef}
      className={`property-summary${anchor ? ' property-summary-hover' : ''}`}
      onMouseEnter={open}
      onMouseLeave={scheduleClose}
    >
      {summary.shown.map((item) => (
        <span key={item.key} className="property-summary-chip">
          <span className="property-summary-key">{item.key}</span>
          <span className="property-summary-value">{item.value}</span>
          {item.value === MASKED_PROPERTY_VALUE && <RestrictedValueBadge />}
        </span>
      ))}
      {summary.hiddenCount > 0 && <span className="property-summary-more">+{summary.hiddenCount}</span>}

      {anchor && createPortal(
        <span
          className="property-summary-popover"
          role="tooltip"
          style={{
            position: 'fixed',
            top: anchor.openUpward ? undefined : anchor.top,
            bottom: anchor.openUpward ? window.innerHeight - anchor.top : undefined,
            left: anchor.left,
            maxHeight: anchor.maxHeight
          }}
          onMouseEnter={() => window.clearTimeout(closeTimer.current)}
          onMouseLeave={scheduleClose}
        >
          {all.map(([key, value]) => {
            const preview = summarizeProperties({ [key]: value }).shown[0];
            return (
              <span key={key} className="property-summary-popover-row">
                <span className="property-summary-key">{key}</span>
                <span className="property-summary-popover-value">
                  {preview.value}
                  {preview.value === MASKED_PROPERTY_VALUE && <RestrictedValueBadge />}
                </span>
              </span>
            );
          })}
        </span>,
        document.body
      )}
    </span>
  );
}

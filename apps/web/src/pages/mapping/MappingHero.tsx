import type { ReactNode } from 'react';
import { Pill } from '../../components/ui';

export function MappingHero({
  coverageLabel,
  actions
}: {
  coverageLabel: string;
  actions?: ReactNode;
}) {
  return (
    <div className="mapping-hero">
      <div className="mapping-hero-glow" aria-hidden="true" />
      <div className="mapping-hero-copy">
        <span className="mapping-hero-badge">
          <span className="status-dot" aria-hidden="true" />
          Semantic Mapping Studio · 语义映射与投影引擎
        </span>
        <h2>本体数据语义映射工作台</h2>
        <p>把对象类型属性绑定到数据集字段；映射生效后对象数据按映射注水。</p>
      </div>
      <div className="mapping-hero-actions">
        <Pill tone="info">{coverageLabel}</Pill>
        {actions}
      </div>
    </div>
  );
}

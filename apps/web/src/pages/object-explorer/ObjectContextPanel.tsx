import { ChevronLeft, ChevronRight } from 'lucide-react';
import type { ObjectSetSummary, OntologyObjectType } from '../../api/types';
import { Button } from '../../components/ui';
import type { FilterRow } from './ObjectQueryPanel';

export function ObjectContextPanel({
  collapsed,
  selectedTypeName,
  selectedType,
  propertyCount,
  selectedSet,
  searchText,
  filters,
  sortField,
  sortDirection,
  onToggle
}: {
  collapsed: boolean;
  selectedTypeName?: string;
  selectedType?: OntologyObjectType;
  propertyCount?: number;
  selectedSet?: ObjectSetSummary;
  searchText: string;
  filters: FilterRow[];
  sortField: string;
  sortDirection: 'ASC' | 'DESC';
  onToggle: () => void;
}) {
  if (collapsed) {
    return (
      <aside className="object-set-right object-context-collapsed" aria-label="探索上下文">
        <Button className="object-context-rail-toggle" type="button" variant="ghost" aria-label="展开详情栏" aria-expanded="false" onClick={onToggle}>
          <ChevronLeft size={16} />
        </Button>
      </aside>
    );
  }

  return (
    <aside className="object-set-right" aria-label="探索上下文">
      <div className="object-context-header">
        <h3>探索上下文</h3>
        <Button type="button" variant="ghost" aria-label="收起详情栏" aria-expanded="true" onClick={onToggle}>
          <ChevronRight size={16} />
        </Button>
      </div>

      <div className="object-context-content">
        <div className="context-empty-state">
          <section className="context-card current-query-card" aria-label="当前查询">
            <div className="context-card-title"><h4>当前查询</h4></div>
            <div className="detail-row"><span className="detail-label">对象类型</span><strong className="detail-value">{selectedTypeName ?? '未选择'}</strong></div>
            <div className="detail-row"><span className="detail-label">对象集</span><strong className="detail-value">{selectedSet?.name ?? '全部对象'}</strong></div>
            <div className="detail-row"><span className="detail-label">搜索文本</span><strong className="detail-value">{searchText || '无'}</strong></div>
            <div className="detail-row"><span className="detail-label">筛选条件</span><strong className="detail-value">{filters.length ? `${filters.length} 条` : '无'}</strong></div>
            <div className="detail-row"><span className="detail-label">排序</span><strong className="detail-value">{sortField} · {sortDirection === 'ASC' ? '升序' : '降序'}</strong></div>
          </section>
          {selectedType && (
            <section className="context-card schema-summary-card" aria-label="类型 Schema 摘要">
              <div className="context-card-title"><h4>类型 Schema 摘要</h4></div>
              <div className="detail-row"><span className="detail-label">类型标识</span><code className="detail-value">{selectedType.code}</code></div>
              <div className="detail-row"><span className="detail-label">主键属性</span><code className="detail-value">{selectedType.primaryKeyProperty ?? '-'}</code></div>
              <div className="detail-row"><span className="detail-label">定义字段数</span><strong className="detail-value">{propertyCount ?? 0} 个</strong></div>
            </section>
          )}
          <p className="context-empty-hint">点击结果记录,以大窗口查看对象 360° 详情。</p>
        </div>
      </div>
    </aside>
  );
}

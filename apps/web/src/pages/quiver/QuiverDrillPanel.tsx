import { MousePointerClick, X } from 'lucide-react';
import type { ObjectPage, OntologyProperty } from '../../api/types';
import { Button } from '../../components/ui';
import { displayValue } from '../object-explorer/ObjectResultTable';

export function QuiverDrillPanel({
  bucketKey,
  objectPage,
  properties,
  loading,
  onClearDrill,
  onPageChange,
  onOpenObject
}: {
  /** 空字符串表示还没有选择钻取目标(与页面的 drillBucket 语义一致)。 */
  bucketKey: string;
  objectPage?: ObjectPage;
  properties: OntologyProperty[];
  loading: boolean;
  onClearDrill?: () => void;
  onPageChange: (page: number) => void;
  onOpenObject: (objectTypeId: string, objectKey: string) => void;
}) {
  const columns = [...properties].sort((left, right) => left.sortOrder - right.sortOrder).slice(0, 3);
  const items = objectPage?.items ?? [];

  if (!bucketKey) {
    return (
      <div>
        <h4 className="quiver-panel-heading">钻取</h4>
        <p className="quiver-panel-copy">选择一个图元，这里会把聚合结果还原成本体对象明细。</p>
        <div className="quiver-drill-guide">
          <span className="quiver-drill-guide-icon" aria-hidden="true"><MousePointerClick size={17} /></span>
          <strong>还没有选择钻取目标</strong>
          <p>点击趋势图上的圆点、维度拆分的条形，或任意 KPI 指标卡，即可查看对应的对象明细。</p>
        </div>
      </div>
    );
  }

  return (
    <div>
      <div className="quiver-drill-head">
        <h4 className="quiver-panel-heading" style={{ margin: 0 }}>钻取 · {bucketKey}</h4>
        {onClearDrill && (
          <Button size="sm" variant="ghost" aria-label="清除下钻" onClick={onClearDrill}>
            <X size={13} aria-hidden="true" />
            清除
          </Button>
        )}
      </div>
      <p className="quiver-panel-copy">点击主键可在 360° 视图检视完整属性、关系与血缘。</p>

      <div className="quiver-drill-badge-bar">
        <span>命中范围：<strong className="mono">{bucketKey}</strong></span>
        <span className="pill pill-info mono">共 {objectPage?.totalElements ?? items.length} 条</span>
      </div>

      {loading && <p className="muted">正在加载明细…</p>}
      {!loading && !items.length && <div className="quiver-empty">没有可钻取的对象明细。</div>}
      {items.length > 0 && (
        <table className="table quiver-drill-table">
          <thead>
            <tr><th>主键</th>{columns.map((column) => <th key={column.id}>{column.name}</th>)}</tr>
          </thead>
          <tbody>
            {items.map((item) => (
              <tr key={item.id}>
                <td>
                  <button type="button" className="link-button" onClick={() => onOpenObject(item.objectTypeId, item.objectKey)}>
                    {item.primaryKey}
                  </button>
                </td>
                {columns.map((column) => <td key={column.id}>{displayValue(item.properties[column.code])}</td>)}
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {(objectPage?.totalPages ?? 0) > 1 && (
        <div className="quiver-drill-pager">
          <button type="button" className="quiver-pager-button" disabled={(objectPage?.page ?? 0) === 0} onClick={() => onPageChange((objectPage?.page ?? 0) - 1)}>上一页</button>
          <span className="mono">{(objectPage?.page ?? 0) + 1} / {objectPage?.totalPages}</span>
          <button type="button" className="quiver-pager-button" disabled={(objectPage?.page ?? 0) + 1 >= (objectPage?.totalPages ?? 1)} onClick={() => onPageChange((objectPage?.page ?? 0) + 1)}>下一页</button>
        </div>
      )}
    </div>
  );
}

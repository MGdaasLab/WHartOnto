import type { KeyboardEvent } from 'react';
import type { ObjectPage, OntologyProperty } from '../../api/types';
import { Button, EmptyState } from '../../components/ui';
import { formatDateTime } from '../../utils/format';

export interface ObjectResultTableProps {
  objectPage?: ObjectPage;
  properties: OntologyProperty[];
  selectedObjectKey: string;
  selectedObjectIds: readonly string[];
  selectionEnabled: boolean;
  page: number;
  loading: boolean;
  hasObjectType: boolean;
  hasObjectTypes: boolean;
  onSelectObject: (objectKey: string) => void;
  onToggleObject: (objectId: string, range: boolean) => void;
  onToggleAllObjects: (checked: boolean) => void;
  onPageChange: (page: number) => void;
}

export function displayValue(value: unknown): string {
  if (value === null || value === undefined) return '-';
  if (typeof value === 'string') return value;
  return JSON.stringify(value);
}

/** 后端 View-DENY 掩码哨兵:被拒属性的值以字面量 "***" 返回(键保留),展示原值并附"受限"徽标。 */
export const MASKED_PROPERTY_VALUE = '***';

export function RestrictedValueBadge() {
  return <span className="pill pill-warn restricted-value-badge">受限</span>;
}

export function ObjectResultTable({
  objectPage,
  properties,
  selectedObjectKey,
  selectedObjectIds,
  selectionEnabled,
  page,
  loading,
  hasObjectType,
  hasObjectTypes,
  onSelectObject,
  onToggleObject,
  onToggleAllObjects,
  onPageChange
}: ObjectResultTableProps) {
  const columns = [...properties].sort((left, right) => left.sortOrder - right.sortOrder);
  const items = objectPage?.items ?? [];
  const selectedIdSet = new Set(selectedObjectIds);
  const selectedOnPage = selectionEnabled ? items.filter((object) => selectedIdSet.has(object.id)) : [];
  const allOnPageSelected = selectionEnabled && items.length > 0 && selectedOnPage.length === items.length;
  const someOnPageSelected = selectionEnabled && selectedOnPage.length > 0 && !allOnPageSelected;

  function selectFromKey(event: KeyboardEvent<HTMLTableRowElement>, objectKey: string) {
    if (event.key !== 'Enter' && event.key !== ' ') return;
    event.preventDefault();
    onSelectObject(objectKey);
  }

  if (!hasObjectTypes) {
    return <EmptyState title="暂无对象类型" description="先发布本体对象类型，再执行 Funnel 注水。" />;
  }

  if (!hasObjectType) {
    return <EmptyState title="请选择对象类型" description="对象查询按类型读取统一运行时，不直接访问 staging 数据库。" />;
  }

  if (loading) return <p className="muted">正在加载对象...</p>;

  if (!objectPage?.items?.length) {
    return <EmptyState title="暂无已注水对象" description="请确认对应数据集版本的 Funnel run 已成功。" />;
  }

  return (
    <>
      <div className="table-wrap object-result-table-wrap">
        <table className="table" aria-label="对象列表">
          <thead>
            <tr>
              {selectionEnabled && (
                <th className="object-select-cell">
                  <input
                    type="checkbox"
                    aria-label="全选当页对象"
                    checked={allOnPageSelected}
                    ref={(element) => {
                      if (element) element.indeterminate = someOnPageSelected;
                    }}
                    onChange={(event) => onToggleAllObjects(event.target.checked)}
                  />
                </th>
              )}
              <th>主键</th>
              {columns.map((property) => <th key={property.id}>{property.name}</th>)}
              <th>对象版本</th>
              <th>更新时间</th>
            </tr>
          </thead>
          <tbody>
            {objectPage.items.map((object) => (
              <tr
                className="object-result-row"
                key={object.id}
                tabIndex={0}
                aria-selected={object.objectKey === selectedObjectKey}
                onClick={() => onSelectObject(object.objectKey)}
                onKeyDown={(event) => selectFromKey(event, object.objectKey)}
              >
                {selectionEnabled && (
                  <td className="object-select-cell">
                    <input
                      type="checkbox"
                      aria-label={`选择 ${object.primaryKey}`}
                      checked={selectedIdSet.has(object.id)}
                      onClick={(event) => event.stopPropagation()}
                      onChange={(event) => onToggleObject(object.id, (event.nativeEvent as MouseEvent).shiftKey)}
                    />
                  </td>
                )}
                <td><code className="object-pk-pill mono">{object.primaryKey}</code></td>
                {columns.map((property) => (
                  <td key={property.id}>
                    {displayValue(object.properties[property.code])}
                    {object.properties[property.code] === MASKED_PROPERTY_VALUE && <RestrictedValueBadge />}
                  </td>
                ))}
                <td className="object-num-col mono">{object.objectVersion}</td>
                <td className="object-num-col mono">{formatDateTime(object.updatedAt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className="object-pagination" aria-label="对象分页">
        <Button variant="secondary" disabled={page === 0} onClick={() => onPageChange(page - 1)}>上一页</Button>
        <span>第 {page + 1} / {Math.max(objectPage.totalPages, 1)} 页</span>
        <Button
          variant="secondary"
          disabled={page + 1 >= objectPage.totalPages}
          onClick={() => onPageChange(page + 1)}
        >
          下一页
        </Button>
      </div>
    </>
  );
}

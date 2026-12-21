import { Plus, Save, Search, Trash2 } from 'lucide-react';
import type { OntologyProperty } from '../../api/types';
import { Button, IconButton, SelectField, TextField } from '../../components/ui';
import {
  isOperatorSupportedForDataType,
  normalizeOperatorForDataType,
  parseEnumValues
} from '../../utils/objectQueryOperators';

export interface FilterRow {
  id: number;
  property: string;
  operator: 'EQ' | 'NE' | 'GT' | 'GTE' | 'LT' | 'LTE' | 'CONTAINS' | 'IN' | 'EXISTS';
  value: string;
}

const OBJECT_QUERY_OPERATORS: Array<{ value: FilterRow['operator']; label: string }> = [
  { value: 'EQ', label: '等于' },
  { value: 'NE', label: '不等于' },
  { value: 'CONTAINS', label: '包含' },
  { value: 'GT', label: '大于' },
  { value: 'GTE', label: '大于等于' },
  { value: 'LT', label: '小于' },
  { value: 'LTE', label: '小于等于' },
  { value: 'IN', label: '属于列表' },
  { value: 'EXISTS', label: '存在' }
];

const OBJECT_QUERY_OPERATOR_VALUES: FilterRow['operator'][] = OBJECT_QUERY_OPERATORS.map((item) => item.value);

export interface ObjectQueryPanelProps {
  searchText: string;
  sortField: string;
  sortDirection: 'ASC' | 'DESC';
  filters: FilterRow[];
  properties: OntologyProperty[];
  disabled: boolean;
  resultCount: number;
  onSearchTextChange: (value: string) => void;
  onSortFieldChange: (value: string) => void;
  onSortDirectionChange: (value: 'ASC' | 'DESC') => void;
  onAddFilter: () => void;
  onFilterChange: (id: number, patch: Partial<FilterRow>) => void;
  onFilterRemove: (id: number) => void;
  onRunQuery: () => void;
  onClear: () => void;
  onSave: (mode: 'DYNAMIC' | 'STATIC') => void;
}

export function ObjectQueryPanel({
  searchText,
  sortField,
  sortDirection,
  filters,
  properties,
  disabled,
  resultCount,
  onSearchTextChange,
  onSortFieldChange,
  onSortDirectionChange,
  onAddFilter,
  onFilterChange,
  onFilterRemove,
  onRunQuery,
  onClear,
  onSave
}: ObjectQueryPanelProps) {
  const hasFilters = filters.length > 0;
  const hasActiveConditions = Boolean(searchText.trim()) || hasFilters;

  return (
    <section className="query-panel" aria-label="对象查询">
      <div className="query-line-compact">
        <label className="form-group query-search-field">
          <span>搜索对象</span>
          <div className="query-search-input">
            <Search size={16} aria-hidden="true" />
            <input
              className="input"
              aria-label="搜索对象"
              value={searchText}
              placeholder="输入主键或任意属性值，回车快速查询"
              disabled={disabled}
              onChange={(event) => onSearchTextChange(event.target.value)}
              onKeyDown={(event) => { if (event.key === 'Enter') onRunQuery(); }}
            />
          </div>
        </label>
        <div className="object-query-sort-group">
          <SelectField label="排序字段" value={sortField} disabled={disabled} onChange={(event) => onSortFieldChange(event.target.value)}>
            <option value="primaryKey">主键</option>
            <option value="updatedAt">更新时间</option>
            {properties.map((property) => <option key={property.id} value={property.code}>{property.name}</option>)}
          </SelectField>
          <SelectField label="排序方向" value={sortDirection} disabled={disabled} onChange={(event) => onSortDirectionChange(event.target.value as 'ASC' | 'DESC')}>
            <option value="ASC">升序</option><option value="DESC">降序</option>
          </SelectField>
        </div>
        <div className="object-query-primary-actions">
          <Button type="button" variant="secondary" onClick={onAddFilter} disabled={disabled || !properties.length}>
            <Plus size={15} />添加筛选条件{hasFilters ? ` (${filters.length})` : ''}
          </Button>
          {hasActiveConditions && !hasFilters && (
            <Button type="button" variant="ghost" onClick={onClear} disabled={disabled}>清除条件</Button>
          )}
          <Button variant="primary" onClick={onRunQuery} disabled={disabled}><Search size={15} />运行查询</Button>
        </div>
      </div>

      {hasFilters && (
        <div className="custom-filter-builder">
          <div className="object-filter-list">
            {filters.map((filter, index) => {
              const suffix = index + 1;
              const selectedProperty = properties.find((property) => property.code === filter.property);
              const availableOperators = OBJECT_QUERY_OPERATORS.filter((op) =>
                isOperatorSupportedForDataType(op.value, selectedProperty?.dataType)
              );
              const effectiveOperator = normalizeOperatorForDataType(
                filter.operator,
                OBJECT_QUERY_OPERATOR_VALUES,
                selectedProperty?.dataType
              );
              const enumValues = parseEnumValues(selectedProperty);
              const useEnumSelect = selectedProperty?.dataType?.trim().toLowerCase() === 'enum'
                && enumValues.length > 0
                && (effectiveOperator === 'EQ' || effectiveOperator === 'NE');
              return (
                <div className="object-filter-row" key={filter.id}>
                  <SelectField
                    label={`筛选属性 ${suffix}`}
                    value={filter.property}
                    disabled={disabled}
                    onChange={(event) => {
                      const nextCode = event.target.value;
                      const nextProperty = properties.find((property) => property.code === nextCode);
                      const nextOperator = normalizeOperatorForDataType(
                        filter.operator,
                        OBJECT_QUERY_OPERATOR_VALUES,
                        nextProperty?.dataType
                      );
                      const nextEnumValues = parseEnumValues(nextProperty);
                      const nextValue = nextProperty?.dataType?.trim().toLowerCase() === 'enum'
                        && nextEnumValues.length > 0
                        && (nextOperator === 'EQ' || nextOperator === 'NE')
                        && !nextEnumValues.includes(filter.value)
                        ? ''
                        : filter.value;
                      onFilterChange(filter.id, { property: nextCode, operator: nextOperator, value: nextValue });
                    }}
                  >
                    {properties.map((property) => <option key={property.id} value={property.code}>{property.name} · {property.code}</option>)}
                  </SelectField>
                  <SelectField label={`筛选条件 ${suffix}`} value={effectiveOperator} disabled={disabled} onChange={(event) => onFilterChange(filter.id, { operator: event.target.value as FilterRow['operator'] })}>
                    {availableOperators.map((op) => (
                      <option key={op.value} value={op.value}>{op.label}</option>
                    ))}
                  </SelectField>
                  {effectiveOperator !== 'EXISTS' && (
                    useEnumSelect ? (
                      <SelectField label={`筛选值 ${suffix}`} value={filter.value} disabled={disabled} onChange={(event) => onFilterChange(filter.id, { value: event.target.value })}>
                        <option value="">选择枚举值…</option>
                        {filter.value && !enumValues.includes(filter.value) && (
                          <option value={filter.value}>{filter.value}</option>
                        )}
                        {enumValues.map((option) => (
                          <option key={option} value={option}>{option}</option>
                        ))}
                      </SelectField>
                    ) : (
                      <TextField label={`筛选值 ${suffix}`} value={filter.value} disabled={disabled} onChange={(event) => onFilterChange(filter.id, { value: event.target.value })} />
                    )
                  )}
                  <IconButton title="删除筛选条件" aria-label={`删除筛选条件 ${suffix}`} disabled={disabled} onClick={() => onFilterRemove(filter.id)}>
                    <Trash2 size={16} />
                  </IconButton>
                </div>
              );
            })}
          </div>
          <div className="object-query-actions">
            <Button type="button" size="sm" onClick={onRunQuery} disabled={disabled}>条件查询</Button>
            <Button type="button" size="sm" variant="ghost" onClick={onClear} disabled={disabled}>清除条件</Button>
          </div>
        </div>
      )}

      <div className="object-result-toolbar" role="group" aria-label="对象结果操作">
        <span className="object-result-count-pill mono">{resultCount} 个对象</span>
        <Button size="sm" onClick={() => onSave('DYNAMIC')} disabled={disabled}><Save size={15} />保存动态集</Button>
        <Button size="sm" onClick={() => onSave('STATIC')} disabled={disabled}><Save size={15} />保存静态快照</Button>
      </div>
    </section>
  );
}

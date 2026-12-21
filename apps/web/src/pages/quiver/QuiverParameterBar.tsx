import { useState } from 'react';
import { Filter, Play, Plus, RotateCcw, Trash2 } from 'lucide-react';
import type { OntologyObjectType, OntologyProperty, QuiverFilter, QuiverParams } from '../../api/types';
import { Button, Select, SelectField } from '../../components/ui';
import {
  isOperatorSupportedForDataType,
  normalizeOperatorForDataType,
  parseEnumValues
} from '../../utils/objectQueryOperators';

export interface QuiverParameterBarProps {
  objectTypes: OntologyObjectType[];
  properties?: OntologyProperty[];
  params: QuiverParams;
  hasPendingChanges?: boolean;
  onParamsChange: (patch: Partial<QuiverParams>) => void;
  onRun: () => void;
  onReset: () => void;
  running: boolean;
}

const FILTER_OPERATORS: Array<{ value: QuiverFilter['operator']; label: string }> = [
  { value: 'EQ', label: '等于 (=)' },
  { value: 'NE', label: '不等于 (≠)' },
  { value: 'CONTAINS', label: '包含' },
  { value: 'GT', label: '大于 (>)' },
  { value: 'GTE', label: '大于等于 (≥)' },
  { value: 'LT', label: '小于 (<)' },
  { value: 'LTE', label: '小于等于 (≤)' }
];

const FILTER_OPERATOR_VALUES: QuiverFilter['operator'][] = FILTER_OPERATORS.map((item) => item.value);

const NUMERIC_TYPES = new Set(['integer', 'long', 'number', 'decimal', 'float', 'double']);

function coerceFilterValue(raw: string, propertyCode: string, properties: OntologyProperty[]): unknown {
  const dataType = properties.find((item) => item.code === propertyCode)?.dataType?.toLowerCase() ?? '';
  if (NUMERIC_TYPES.has(dataType) && raw.trim() !== '') {
    const parsed = Number(raw);
    return Number.isNaN(parsed) ? raw : parsed;
  }
  if (dataType === 'boolean') {
    if (raw.toLowerCase() === 'true') return true;
    if (raw.toLowerCase() === 'false') return false;
  }
  return raw;
}

export function QuiverParameterBar({
  objectTypes,
  properties = [],
  params,
  hasPendingChanges = false,
  onParamsChange,
  onRun,
  onReset,
  running
}: QuiverParameterBarProps) {
  const [filtersExpanded, setFiltersExpanded] = useState(false);
  const showFilters = filtersExpanded || params.filters.length > 0;
  const activeFilterCount = params.filters.filter((item) => item.property && String(item.value ?? '').trim() !== '').length;

  function addFilter() {
    setFiltersExpanded(true);
    const defaultProp = properties[0]?.code ?? '';
    onParamsChange({
      filters: [...params.filters, { property: defaultProp, operator: 'EQ', value: '' }]
    });
  }

  function updateFilter(index: number, patch: Partial<QuiverFilter>) {
    onParamsChange({
      filters: params.filters.map((item, idx) => (idx === index ? { ...item, ...patch } : item))
    });
  }

  function handlePropertyChange(index: number, nextPropertyCode: string) {
    const current = params.filters[index];
    if (!current) return;
    const nextProperty = properties.find((prop) => prop.code === nextPropertyCode);
    const nextOperator = normalizeOperatorForDataType(
      current.operator,
      FILTER_OPERATOR_VALUES,
      nextProperty?.dataType
    );
    const rawValue = String(current.value ?? '');
    const nextType = nextProperty?.dataType?.trim().toLowerCase() ?? '';
    const enumValues = parseEnumValues(nextProperty);
    let nextValue: unknown = coerceFilterValue(rawValue, nextPropertyCode, properties);
    if (nextType === 'enum' && enumValues.length > 0 && (nextOperator === 'EQ' || nextOperator === 'NE')) {
      nextValue = enumValues.includes(rawValue) ? rawValue : '';
    } else if (nextType === 'boolean') {
      const lowered = rawValue.toLowerCase();
      nextValue = lowered === 'true' ? true : lowered === 'false' ? false : '';
    }
    updateFilter(index, {
      property: nextPropertyCode,
      operator: nextOperator,
      value: nextValue
    });
  }

  function removeFilter(index: number) {
    const next = params.filters.filter((_, idx) => idx !== index);
    onParamsChange({ filters: next });
    if (next.length === 0) setFiltersExpanded(false);
  }

  return (
    <section className="quiver-parameter-wrap" aria-label="分析参数">
      <div className="quiver-parameter-bar">
        <SelectField
          label="对象类型"
          value={params.objectTypeId}
          onChange={(event) => onParamsChange({ objectTypeId: event.target.value, filters: [], threshold: undefined })}
        >
          <option value="">请选择对象类型</option>
          {objectTypes.map((type) => (
            <option key={type.id} value={type.id}>{type.name} · {type.code}</option>
          ))}
        </SelectField>
        <SelectField
          label="时间窗口"
          value={params.timeWindow?.range ?? '30d'}
          onChange={(event) => onParamsChange({
            timeWindow: {
              property: params.timeWindow?.property || 'updatedAt',
              interval: params.timeWindow?.interval || 'DAY',
              range: event.target.value as '7d' | '30d' | '90d' | 'qtd'
            }
          })}
        >
          <option value="7d">最近 7 天</option>
          <option value="30d">最近 30 天</option>
          <option value="90d">最近 90 天</option>
          <option value="qtd">本季度</option>
        </SelectField>
        <div className="quiver-parameter-actions">
          {hasPendingChanges && <span className="quiver-dirty-pill">参数已变更</span>}
          <Button
            variant="secondary"
            disabled={!params.objectTypeId || properties.length === 0}
            onClick={() => (showFilters ? addFilter() : setFiltersExpanded(true))}
          >
            <Filter size={13} aria-hidden="true" />
            <span>{activeFilterCount > 0 ? `筛选 (${activeFilterCount})` : '筛选'}</span>
          </Button>
          <Button variant="secondary" onClick={onReset}><RotateCcw size={14} aria-hidden="true" />重置</Button>
          <Button variant="primary" onClick={onRun} disabled={!params.objectTypeId || running}>
            <Play size={14} aria-hidden="true" />{running ? '分析中…' : '运行分析'}
          </Button>
        </div>
      </div>

      {showFilters && (
        <div className="quiver-filter-strip" aria-label="属性筛选条件">
          <div className="quiver-filter-head">
            <span>属性过滤条件（AND 组合下发聚合与钻取）</span>
            <Button size="sm" variant="secondary" disabled={properties.length === 0} onClick={addFilter}>
              <Plus size={12} aria-hidden="true" />添加条件
            </Button>
          </div>
          {params.filters.map((filter, index) => {
            const selectedProperty = properties.find((prop) => prop.code === filter.property);
            const selectedType = selectedProperty?.dataType?.trim().toLowerCase() ?? '';
            const availableOperators = FILTER_OPERATORS.filter((op) =>
              isOperatorSupportedForDataType(op.value, selectedProperty?.dataType)
            );
            const effectiveOperator = normalizeOperatorForDataType(
              filter.operator,
              FILTER_OPERATOR_VALUES,
              selectedProperty?.dataType
            );
            const enumValues = parseEnumValues(selectedProperty);
            const rawValue = String(filter.value ?? '');
            const useEnumSelect = selectedType === 'enum'
              && enumValues.length > 0
              && (effectiveOperator === 'EQ' || effectiveOperator === 'NE');
            const useBooleanSelect = selectedType === 'boolean'
              && (effectiveOperator === 'EQ' || effectiveOperator === 'NE');
            return (
              <div key={index} className="quiver-filter-row">
                <Select
                  className="select"
                  aria-label={`筛选属性 ${index + 1}`}
                  value={filter.property}
                  onChange={(event) => handlePropertyChange(index, event.target.value)}
                >
                  <option value="">选择属性…</option>
                  {properties.map((prop) => (
                    <option key={prop.id} value={prop.code}>{prop.name} ({prop.code})</option>
                  ))}
                </Select>
                <Select
                  className="select"
                  aria-label={`筛选操作符 ${index + 1}`}
                  value={effectiveOperator}
                  onChange={(event) => updateFilter(index, { operator: event.target.value as QuiverFilter['operator'] })}
                >
                  {availableOperators.map((op) => (
                    <option key={op.value} value={op.value}>{op.label}</option>
                  ))}
                </Select>
                {useEnumSelect ? (
                  <Select
                    className="select"
                    aria-label={`筛选值 ${index + 1}`}
                    value={rawValue}
                    onChange={(event) =>
                      updateFilter(index, { value: coerceFilterValue(event.target.value, filter.property, properties) })
                    }
                  >
                    <option value="">选择枚举值…</option>
                    {rawValue && !enumValues.includes(rawValue) && (
                      <option value={rawValue}>{rawValue}</option>
                    )}
                    {enumValues.map((option) => (
                      <option key={option} value={option}>{option}</option>
                    ))}
                  </Select>
                ) : useBooleanSelect ? (
                  <Select
                    className="select"
                    aria-label={`筛选值 ${index + 1}`}
                    value={rawValue.toLowerCase() === 'true' || rawValue.toLowerCase() === 'false' ? rawValue.toLowerCase() : ''}
                    onChange={(event) =>
                      updateFilter(index, { value: coerceFilterValue(event.target.value, filter.property, properties) })
                    }
                  >
                    <option value="">选择布尔值…</option>
                    <option value="true">是 (true)</option>
                    <option value="false">否 (false)</option>
                  </Select>
                ) : (
                  <input
                    className="input"
                    aria-label={`筛选值 ${index + 1}`}
                    placeholder={effectiveOperator === 'CONTAINS' ? '输入包含关键字…' : '输入过滤值…'}
                    value={rawValue}
                    onChange={(event) =>
                      updateFilter(index, { value: coerceFilterValue(event.target.value, filter.property, properties) })
                    }
                  />
                )}
                <Button variant="ghost" size="sm" title="移除条件" aria-label={`移除筛选 ${index + 1}`} onClick={() => removeFilter(index)}>
                  <Trash2 size={13} aria-hidden="true" />
                </Button>
              </div>
            );
          })}
        </div>
      )}
    </section>
  );
}

import { useMemo, useState } from 'react';
import { Box, Boxes, Search, X } from 'lucide-react';
import type { MappingSummary, OntologyObjectType } from '../../api/types';
import { EmptyState, Pill } from '../../components/ui';
import { preferredMappingForObject } from '../mappingWorkspace';

export function MappingObjectBar({
  objectTypes,
  mappings,
  selectedObjectTypeId,
  coverageForObject,
  onSelectObjectType
}: {
  objectTypes: OntologyObjectType[];
  mappings: MappingSummary[];
  selectedObjectTypeId: string;
  coverageForObject: (objectType: OntologyObjectType) => string;
  onSelectObjectType: (objectType: OntologyObjectType) => void;
}) {
  const [search, setSearch] = useState('');
  const filteredObjectTypes = useMemo(() => {
    const term = search.trim().toLowerCase();
    if (!term) return objectTypes;
    return objectTypes.filter((item) => (
      item.name.toLowerCase().includes(term)
      || item.code.toLowerCase().includes(term)
      || (item.primaryKeyProperty ?? '').toLowerCase().includes(term)
    ));
  }, [objectTypes, search]);

  return (
    <section className="mapping-object-toolbar" aria-label="对象类型列表">
      <div className="mapping-object-strip-head">
        <div className="mapping-object-strip-title">
          <span className="mapping-badge-icon is-object" aria-hidden="true">
            <Boxes size={14} />
          </span>
          <span>目标本体对象</span>
          <span className="mapping-count-chip mono">{objectTypes.length}</span>
        </div>
        {objectTypes.length > 0 ? (
          <div className="mapping-object-search">
            <Search aria-hidden="true" size={13} className="mapping-object-search-icon" />
            <input
              type="search"
              className="mapping-object-search-input"
              aria-label="搜索对象类型"
              placeholder="搜索对象名称、编码..."
              value={search}
              onChange={(event) => setSearch(event.currentTarget.value)}
            />
            {search ? (
              <button
                type="button"
                className="mapping-sidebar-search-clear"
                aria-label="清除搜索"
                onClick={() => setSearch('')}
              >
                <X size={12} />
              </button>
            ) : null}
          </div>
        ) : null}
      </div>

      {objectTypes.length === 0 ? (
        <EmptyState title="暂无对象类型" description="先在本体建模中创建对象类型。" />
      ) : filteredObjectTypes.length === 0 ? (
        <EmptyState title="无匹配对象类型" description="尝试调整搜索关键词，或清空搜索查看全部对象。" />
      ) : (
        <div className="mapping-object-pills">
          {filteredObjectTypes.map((objectType) => {
            const mapping = preferredMappingForObject(mappings, objectType.id);
            const active = selectedObjectTypeId === objectType.id;
            return (
              <button
                key={objectType.id}
                type="button"
                className={`mapping-object-pill${active ? ' active' : ''}`}
                aria-current={active ? 'true' : undefined}
                onClick={() => onSelectObjectType(objectType)}
              >
                <span className="mapping-obj-icon" aria-hidden="true">
                  <Box size={14} />
                </span>
                <span className="mapping-object-pill-copy">
                  <strong>{objectType.name}</strong>
                  <small className="mono">{objectType.code}</small>
                </span>
                <span className="mapping-object-pill-meta">
                  <span className="mono">{coverageForObject(objectType)}</span>
                  {mapping ? (
                    <Pill tone={mapping.status === 'ACTIVE' ? 'success' : 'neutral'}>{mapping.status}</Pill>
                  ) : null}
                </span>
              </button>
            );
          })}
        </div>
      )}
    </section>
  );
}

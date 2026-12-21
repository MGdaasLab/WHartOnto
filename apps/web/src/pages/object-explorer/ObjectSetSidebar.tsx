import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { ArrowLeft, Bookmark, ChevronDown, Layers, Trash2, X } from 'lucide-react';
import type { ObjectSetSummary, OntologyObjectType } from '../../api/types';
import { Button, IconButton, Select } from '../../components/ui';

export interface SavedObjectSetListProps {
  objectSets: ObjectSetSummary[];
  selectedSetId: string;
  compact?: boolean;
  onSetSelect: (objectSet: ObjectSetSummary) => void;
  onSetDeleteRequest: (objectSet: ObjectSetSummary) => void;
}

/**
 * 已保存对象集卡片列表，用于 Launcher 快捷入口与顶部对象集弹层。
 */
export function SavedObjectSetList({
  objectSets,
  selectedSetId,
  compact = false,
  onSetSelect,
  onSetDeleteRequest
}: SavedObjectSetListProps) {
  if (objectSets.length === 0) {
    return (
      <div className="set-list-empty">
        <Bookmark size={16} aria-hidden="true" />
        <strong>暂无保存的对象集</strong>
        <span>选择对象类型并筛选后，可保存动态集或静态快照以便快速复用。</span>
      </div>
    );
  }

  return (
    <div className={compact ? 'set-list set-list-compact' : 'object-launcher-set-grid'}>
      {objectSets.map((objectSet) => (
        <div
          className={`set-item${objectSet.id === selectedSetId ? ' active' : ''}`}
          key={objectSet.id}
          role="button"
          tabIndex={0}
          aria-pressed={objectSet.id === selectedSetId}
          aria-label={objectSet.name}
          onClick={() => onSetSelect(objectSet)}
          onKeyDown={(event) => {
            if (event.key === 'Enter' || event.key === ' ') {
              event.preventDefault();
              onSetSelect(objectSet);
            }
          }}
        >
          <div className="set-card-title">
            <span className="set-card-select">{objectSet.name}</span>
            <IconButton
              type="button"
              title={`删除 ${objectSet.name}`}
              aria-label={`删除 ${objectSet.name}`}
              onClick={(event) => {
                event.stopPropagation();
                onSetDeleteRequest(objectSet);
              }}
            >
              <Trash2 size={15} />
            </IconButton>
          </div>
          <div className="set-card-meta">
            <span className={`mode-chip ${objectSet.mode.toLowerCase()}`}>{objectSet.mode === 'DYNAMIC' ? '动态更新' : '静态'}</span>
            {objectSet.mode === 'STATIC' && <span className="mode-chip">{objectSet.memberCount} 个对象</span>}
            <span className="mode-chip visibility-chip">{objectSet.visibility === 'PRIVATE' ? '仅自己' : '项目成员'}</span>
          </div>
        </div>
      ))}
    </div>
  );
}

export interface ObjectScopeBarProps {
  objectTypes: OntologyObjectType[];
  objectSets: ObjectSetSummary[];
  selectedObjectTypeId: string;
  selectedSetId: string;
  resultCount: number;
  loading: boolean;
  onBackToTypes: () => void;
  onObjectTypeChange: (objectTypeId: string) => void;
  onSetSelect: (objectSet: ObjectSetSummary) => void;
  onSetClear: () => void;
  onSetDeleteRequest: (objectSet: ObjectSetSummary) => void;
}

/**
 * 已选择对象类型后展示的顶部上下文切换条，替代原先常驻左侧边栏的职责。
 */
export function ObjectScopeBar({
  objectTypes,
  objectSets,
  selectedObjectTypeId,
  selectedSetId,
  resultCount,
  loading,
  onBackToTypes,
  onObjectTypeChange,
  onSetSelect,
  onSetClear,
  onSetDeleteRequest
}: ObjectScopeBarProps) {
  const [popoverOpen, setPopoverOpen] = useState(false);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const popoverRef = useRef<HTMLDivElement>(null);
  const [popoverPos, setPopoverPos] = useState<{ top: number; left: number; width: number; maxHeight: number }>();
  const selectedSet = objectSets.find((objectSet) => objectSet.id === selectedSetId);

  useLayoutEffect(() => {
    if (!popoverOpen) return;
    function updatePosition() {
      const rect = triggerRef.current?.getBoundingClientRect();
      if (!rect) return;
      const width = Math.min(360, Math.max(296, rect.width + 80));
      const left = Math.max(12, Math.min(rect.left, window.innerWidth - width - 12));
      const top = rect.bottom + 6;
      const maxHeight = Math.max(180, window.innerHeight - top - 16);
      setPopoverPos({ top, left, width, maxHeight });
    }
    updatePosition();
    window.addEventListener('resize', updatePosition);
    window.addEventListener('scroll', updatePosition, true);
    return () => {
      window.removeEventListener('resize', updatePosition);
      window.removeEventListener('scroll', updatePosition, true);
    };
  }, [popoverOpen]);

  useEffect(() => {
    if (!popoverOpen) return;
    function handlePointerDown(event: PointerEvent) {
      const target = event.target as Node;
      if (triggerRef.current?.contains(target) || popoverRef.current?.contains(target)) return;
      setPopoverOpen(false);
    }
    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape') setPopoverOpen(false);
    }
    document.addEventListener('pointerdown', handlePointerDown);
    document.addEventListener('keydown', handleKeyDown);
    return () => {
      document.removeEventListener('pointerdown', handlePointerDown);
      document.removeEventListener('keydown', handleKeyDown);
    };
  }, [popoverOpen]);

  return (
    <section className="object-scope-bar" aria-label="对象集导航">
      <div className="object-scope-bar-primary">
        <Button
          type="button"
          variant="ghost"
          size="sm"
          className="object-scope-back"
          onClick={onBackToTypes}
        >
          <ArrowLeft size={14} aria-hidden="true" />
          <span>全部类型</span>
        </Button>

        <span className="object-scope-divider" aria-hidden="true" />

        <div className="object-scope-type-control">
          <span className="object-scope-type-label">
            <span className="object-semantic-dot" aria-hidden="true" />
            <span>对象类型</span>
          </span>
          <Select
            aria-label="对象类型"
            value={selectedObjectTypeId}
            onChange={(event) => onObjectTypeChange(event.target.value)}
          >
            <option value="">请选择对象类型</option>
            {objectTypes.map((objectType) => (
              <option key={objectType.id} value={objectType.id}>
                {objectType.name} · {objectType.code}
              </option>
            ))}
          </Select>
        </div>

        <div className="object-set-picker">
          <button
            ref={triggerRef}
            type="button"
            className={`object-set-picker-trigger${selectedSet ? ' has-active-set' : ''}`}
            aria-label="我的对象集"
            aria-expanded={popoverOpen}
            aria-haspopup="dialog"
            onClick={() => setPopoverOpen((open) => !open)}
          >
            <Layers size={14} aria-hidden="true" />
            <span className="object-set-picker-label">
              {selectedSet ? selectedSet.name : '全部对象'}
            </span>
            <span className="object-set-count-pill mono">{objectSets.length}</span>
            <ChevronDown size={14} aria-hidden="true" className={popoverOpen ? 'is-open' : ''} />
          </button>
          {selectedSet && (
            <button
              type="button"
              className="object-set-clear-btn"
              title="退出当前对象集，查看全部对象"
              aria-label="退出当前对象集"
              onClick={onSetClear}
            >
              <X size={13} aria-hidden="true" />
            </button>
          )}
        </div>
      </div>

      <div className="object-scope-bar-stats">
        <span className="object-scope-stat">
          <span className="object-scope-stat-label">当前结果</span>
          <strong className="object-scope-stat-value mono">{loading ? '-' : resultCount}</strong>
        </span>
        <span className="object-scope-stat">
          <span className="object-scope-stat-label">保存集合</span>
          <strong className="object-scope-stat-value mono">{objectSets.length}</strong>
        </span>
      </div>

      {popoverOpen && createPortal(
        <div
          ref={popoverRef}
          className="object-set-popover"
          role="dialog"
          aria-label="我的对象集列表"
          style={popoverPos ? {
            position: 'fixed',
            top: `${popoverPos.top}px`,
            left: `${popoverPos.left}px`,
            width: `${popoverPos.width}px`,
            maxHeight: `${popoverPos.maxHeight}px`
          } : undefined}
        >
          <div className="object-set-popover-header">
            <span className="object-set-popover-title">
              <Layers size={14} aria-hidden="true" />
              <span>我的对象集（{objectSets.length}）</span>
            </span>
            {selectedSet && (
              <Button
                type="button"
                size="sm"
                variant="ghost"
                onClick={() => {
                  onSetClear();
                  setPopoverOpen(false);
                }}
              >
                全部对象
              </Button>
            )}
          </div>
          <div className="object-set-popover-body">
            <SavedObjectSetList
              objectSets={objectSets}
              selectedSetId={selectedSetId}
              compact
              onSetSelect={(objectSet) => {
                onSetSelect(objectSet);
                setPopoverOpen(false);
              }}
              onSetDeleteRequest={(objectSet) => {
                setPopoverOpen(false);
                onSetDeleteRequest(objectSet);
              }}
            />
          </div>
        </div>,
        document.body
      )}
    </section>
  );
}

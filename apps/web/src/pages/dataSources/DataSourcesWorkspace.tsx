import { useEffect, useRef, useState, type CSSProperties } from 'react';
import {
  Activity,
  Check,
  Database,
  LayoutGrid,
  List,
  Plus,
  RotateCcw,
  Scan,
  Search,
  SearchX,
  Table2,
  Zap
} from 'lucide-react';
import type {
  DataSourceDetail,
  DataSourceSummary,
  DatasetSummary,
  FieldSummary
} from '../../api/types';
import { Button, EmptyState, Table } from '../../components/ui';
import {
  DATA_SOURCE_FILTER_OPTIONS,
  dataSourceEngineTone,
  dataSourceTypeCode,
  displayDataSourceStatus,
  displayDataSourceType,
  displayDatasetType,
  displaySyncMode,
  statusBadgeTone,
  type DataSourceFilter
} from './dataSourceDisplay';

export type DataSourceAction = 'test' | 'discover';

export interface DataSourceActionResult {
  tone: 'success' | 'failed';
  message: string;
}

export interface DataSourcesWorkspaceProps {
  sources: DataSourceSummary[];
  selectedSourceId?: string;
  search: string;
  typeFilter: DataSourceFilter;
  detail?: DataSourceDetail;
  detailLoading: boolean;
  detailError?: string;
  datasets: DatasetSummary[];
  /** 已建立本体映射的数据集 id（用于 已映射/待映射 筛选与角标），由父组件从映射列表算出 */
  mappedDatasetIds?: ReadonlySet<string>;
  fieldsByDataset: Record<string, FieldSummary[]>;
  canManage: boolean;
  activeAction?: DataSourceAction;
  actionResult?: DataSourceActionResult;
  /** 当前展开表结构的数据集 */
  fieldsDatasetId?: string;
  fieldsLoading?: boolean;
  fieldsError?: string;
  hasAnySource?: boolean;
  onSearchChange: (value: string) => void;
  onTypeFilterChange: (value: DataSourceFilter) => void;
  onSelect: (sourceId: string) => void;
  onTest: () => void;
  onDiscover: () => void;
  onEdit: (source: DataSourceSummary) => void;
  onDelete: (source: DataSourceSummary) => void;
  onSelectDataset: (datasetId: string) => void;
}

/** 数据集筛选：全部 / 已映射 / 待映射 */
type DatasetMappingFilter = 'all' | 'mapped' | 'unmapped';
type DatasetViewMode = 'grid' | 'list';

/** 更新时间 → 相对时间（刚刚 / N 分钟前 / MM-DD HH:mm），与原型列表右下角同一密度。 */
function relativeTime(value: string | undefined) {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  const diff = Date.now() - date.getTime();
  const minute = 60_000;
  if (diff < minute) return '刚刚';
  if (diff < 60 * minute) return `${Math.floor(diff / minute)}分钟前`;
  if (diff < 24 * 60 * minute) return `${Math.floor(diff / (60 * minute))}小时前`;
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

/**
 * 数据源页主从工作台（对照 whartonto-portal.html 的 Data Fabric 视图）：
 * 横向工具条（左筛选 / 右搜索）→ 左侧连接卡列表 / 右侧单张 Inspector 卡。
 * 纯展示组件，不发起任何数据请求。
 */
export function DataSourcesWorkspace({
  sources,
  selectedSourceId,
  search,
  typeFilter,
  detail,
  detailLoading,
  detailError,
  datasets,
  mappedDatasetIds,
  fieldsByDataset,
  canManage,
  activeAction,
  actionResult,
  fieldsDatasetId,
  fieldsLoading = false,
  fieldsError,
  hasAnySource = true,
  onSearchChange,
  onTypeFilterChange,
  onSelect,
  onTest,
  onDiscover,
  onEdit,
  onDelete,
  onSelectDataset
}: DataSourcesWorkspaceProps) {
  const datasetCountBySource = new Map<string, number>();
  for (const dataset of datasets) {
    datasetCountBySource.set(dataset.dataSourceId, (datasetCountBySource.get(dataset.dataSourceId) ?? 0) + 1);
  }
  // 工具条吸顶后，左侧列表要吸在工具条下方；工具条窄屏会折行，用 ResizeObserver 同步实际高度
  const toolbarRef = useRef<HTMLDivElement>(null);
  const [toolbarHeight, setToolbarHeight] = useState(0);
  useEffect(() => {
    const el = toolbarRef.current;
    if (!el) return;
    const update = () => setToolbarHeight(Math.ceil(el.getBoundingClientRect().height));
    update();
    // jsdom 等环境没有 ResizeObserver，退化为只量一次
    if (typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(update);
    observer.observe(el);
    return () => observer.disconnect();
  }, []);

  // 工具条是否已吸顶：用一个紧贴在工具条上方的哨兵元素判断——哨兵滚出视口顶部即已吸顶。
  // 只有吸顶后才显示毛玻璃底和下边线，未滚动时和原型一样是裸露的一行控件。
  const sentinelRef = useRef<HTMLDivElement>(null);
  const [isStuck, setStuck] = useState(false);
  useEffect(() => {
    const el = sentinelRef.current;
    if (!el || typeof IntersectionObserver === 'undefined') return;
    const observer = new IntersectionObserver(([entry]) => setStuck(!entry.isIntersecting), {
      root: el.closest('.main-body'),
      rootMargin: '-1px 0px 0px 0px',
      threshold: 0
    });
    observer.observe(el);
    return () => observer.disconnect();
  }, []);

  return (
    <div className="ds-workspace-stack" style={{ '--ds-toolbar-h': `${toolbarHeight}px` } as CSSProperties}>
      <div className="ds-toolbar-sentinel" ref={sentinelRef} aria-hidden="true" />
      <div className={`ds-toolbar${isStuck ? ' is-stuck' : ''}`} ref={toolbarRef}>
        <div className="data-source-type-filter" role="group" aria-label="按类型筛选">
          {DATA_SOURCE_FILTER_OPTIONS.map((option) => (
            <button
              key={option.value}
              type="button"
              className={`data-source-filter${typeFilter === option.value ? ' active' : ''}`}
              aria-pressed={typeFilter === option.value}
              onClick={() => onTypeFilterChange(option.value)}
            >
              {option.label}
            </button>
          ))}
        </div>
        <div className="data-source-search">
          <Search aria-hidden="true" size={14} className="data-source-search-icon" />
          <input
            className="input"
            type="search"
            aria-label="搜索数据源"
            placeholder="搜索数据源名称、编码、驱动..."
            value={search}
            onChange={(event) => onSearchChange(event.currentTarget.value)}
          />
          {search && (
            <Button size="sm" variant="ghost" onClick={() => onSearchChange('')}>清除</Button>
          )}
        </div>
      </div>

      <div className="data-source-workspace">
        <aside className="data-source-sidebar" aria-label="数据源导航">
          <ul className="data-source-list" aria-label="数据源列表">
            {sources.map((source) => {
              const count = datasetCountBySource.get(source.id) ?? 0;
              const selected = selectedSourceId === source.id;
              return (
                <li key={source.id}>
                  <button
                    type="button"
                    className={`ds-card${selected ? ' selected' : ''}`}
                    aria-current={selected ? 'true' : undefined}
                    onClick={() => onSelect(source.id)}
                  >
                    <span className="ds-card-top">
                      <span className="ds-card-id">
                        <span
                          className={`ds-type-badge ds-engine-${dataSourceEngineTone(source.type)}`}
                          aria-hidden="true"
                        >
                          {dataSourceTypeCode(source.type)}
                        </span>
                        <span className="ds-card-title">
                          <strong>{source.name}</strong>
                          <span className="mono">{source.code}</span>
                        </span>
                      </span>
                      <span className={`ds-card-status ds-card-status-${statusBadgeTone(source.status)}`}>
                        <span className="ds-card-dot" aria-hidden="true" />
                        {displayDataSourceStatus(source.status)}
                      </span>
                    </span>
                    <span className="ds-card-foot">
                      <span className="ds-card-stats">
                        <span>数据集: <strong>{count}</strong> 表</span>
                      </span>
                      <span className="mono">{relativeTime(source.updatedAt)}</span>
                    </span>
                  </button>
                </li>
              );
            })}
          </ul>
          {sources.length === 0 && (
            <div className="ds-dashed-empty">
              <span className="ds-empty-icon-tile is-compact is-muted" aria-hidden="true">
                {hasAnySource ? <SearchX size={18} /> : <Database size={18} />}
              </span>
              <h4>{hasAnySource ? '无匹配数据源' : '暂无数据源'}</h4>
              <p>
                {hasAnySource
                  ? '当前筛选类型或搜索关键词下无连接器。'
                  : '尚未配置底层数据库、接口或文件存储连接。'}
              </p>
              {hasAnySource && (search || typeFilter !== 'ALL') && (
                <Button
                  size="sm"
                  variant="secondary"
                  onClick={() => {
                    onSearchChange('');
                    onTypeFilterChange('ALL');
                  }}
                >
                  <RotateCcw size={12} aria-hidden="true" />
                  重置筛选条件
                </Button>
              )}
            </div>
          )}
        </aside>

        <div className="data-source-detail">
          {!selectedSourceId ? (
            hasAnySource && sources.length === 0 ? (
              <div className="ds-dashed-empty is-tall">
                <span className="ds-empty-icon-tile is-muted" aria-hidden="true">
                  <SearchX size={24} />
                </span>
                <h4>未匹配到有效数据源</h4>
                <p>在当前筛选或搜索关键词下没有可用连接器，请重置筛选条件后查看。</p>
                <Button
                  size="sm"
                  variant="secondary"
                  onClick={() => {
                    onSearchChange('');
                    onTypeFilterChange('ALL');
                  }}
                >
                  <RotateCcw size={13} aria-hidden="true" />
                  重置筛选
                </Button>
              </div>
            ) : (
              <div className="ds-dashed-empty is-tall">
                <span className="ds-empty-icon-tile" aria-hidden="true">
                  <Database size={24} />
                </span>
                <h4>选择一个数据源查看详情</h4>
                <p>从左侧列表选择数据源，或点击「新建数据源」添加连接。</p>
              </div>
            )
          ) : detailError ? (
            <EmptyState title="详情加载失败" description={detailError} />
          ) : detailLoading || !detail ? (
            <p className="muted data-source-detail-loading">加载中…</p>
          ) : (
            <DataSourceInspector
              detail={detail}
              datasets={datasets}
              mappedDatasetIds={mappedDatasetIds}
              fieldsByDataset={fieldsByDataset}
              fieldsDatasetId={fieldsDatasetId}
              fieldsLoading={fieldsLoading}
              fieldsError={fieldsError}
              canManage={canManage}
              activeAction={activeAction}
              actionResult={actionResult}
              onTest={onTest}
              onDiscover={onDiscover}
              onEdit={onEdit}
              onDelete={onDelete}
              onSelectDataset={onSelectDataset}
            />
          )}
        </div>
      </div>
    </div>
  );
}

/** 页面顶部 Hero 横幅（对照原型 §4.5）：渐变光斑 + 眉标 + 标题 + 操作按钮。 */
export function DataSourcesHero({
  totalSources,
  onCreate,
  createDisabled
}: {
  totalSources: number;
  onCreate: () => void;
  createDisabled: boolean;
}) {
  return (
    <div className="ds-hero">
      <div className="ds-hero-glow" aria-hidden="true" />
      <div className="ds-hero-copy">
        <span className="ds-hero-badge">
          <span className="status-dot" aria-hidden="true" />
          Data Fabric · 异构多源联邦连接器集群
        </span>
        <h2>数据源连接基座与元数据探查</h2>
        <p>支持关系型数据库、接口、文件与云存储的原生连接。自动探测 Schema 结构，把表登记为数据集，为字段映射与对象注水提供数据来源。</p>
      </div>
      <div className="ds-hero-actions">
        <span className="pill pill-neutral mono">{totalSources} 个连接</span>
        <Button variant="primary" onClick={onCreate} disabled={createDisabled}>
          <Plus aria-hidden="true" size={16} /> 新建数据源
        </Button>
      </div>
    </div>
  );
}

/** 四张 KPI 卡：数字 + 右侧等宽徽章 + 说明，只展示真实可得的数据。 */
export function DataSourcesStats({
  totalSources,
  activeSources,
  totalDatasets
}: {
  totalSources: number;
  activeSources: number;
  totalDatasets: number;
}) {
  const availability = totalSources ? `${Math.round((activeSources / totalSources) * 100)}%` : '—';
  const inactive = totalSources - activeSources;
  const items = [
    {
      key: 'sources',
      icon: <Database aria-hidden="true" size={16} />,
      tone: 'object',
      label: '已接入数据源',
      sub: 'Connectors',
      value: totalSources,
      badge: `${activeSources} 启用`,
      hint: inactive > 0 ? `${inactive} 个连接处于停用状态` : '全部处于启用状态'
    },
    {
      key: 'datasets',
      icon: <Table2 aria-hidden="true" size={16} />,
      tone: 'action',
      label: '已发现数据集',
      sub: 'Datasets',
      value: totalDatasets,
      badge: 'Schema 探查',
      hint: '来自已发现 Schema 的表与视图'
    },
    {
      key: 'active',
      icon: <Activity aria-hidden="true" size={16} />,
      tone: 'event',
      label: '启用中连接',
      sub: 'Active',
      value: activeSources,
      badge: `${totalSources} 总数`,
      hint: '可用于 Schema 发现与同步'
    },
    {
      key: 'rate',
      icon: <Zap aria-hidden="true" size={16} />,
      tone: 'rule',
      label: '连接可用率',
      sub: 'Availability',
      value: availability,
      badge: inactive > 0 ? `${inactive} 停用` : '全部健康',
      hint: '按数据源启用状态计算'
    }
  ];
  return (
    <div className="ds-stats">
      {items.map((item) => (
        <article className="stat-card ds-stat" key={item.key}>
          <div className="stat-head">
            <span className="stat-label">
              {item.label}<small>{item.sub}</small>
            </span>
            <span className={`stat-icon stat-icon-${item.tone}`} aria-hidden="true">{item.icon}</span>
          </div>
          <div className="ds-stat-value-row">
            <div className="stat-value">{item.value}</div>
            <span className="ds-stat-badge mono">{item.badge}</span>
          </div>
          <div className="stat-change">{item.hint}</div>
        </article>
      ))}
    </div>
  );
}

/**
 * 右侧 Inspector：对照原型 dsInspectorPanel，一张卡片内依次是
 * 头部（类型 / 连通状态 / 名称 / 编码 + 操作）→ 已探查数据集瓦片（可搜索/滚动）→ 表结构明细。
 */
function DataSourceInspector({
  detail,
  datasets,
  mappedDatasetIds,
  fieldsByDataset,
  fieldsDatasetId,
  fieldsLoading,
  fieldsError,
  canManage,
  activeAction,
  actionResult,
  onTest,
  onDiscover,
  onEdit,
  onDelete,
  onSelectDataset
}: {
  detail: DataSourceDetail;
  datasets: DatasetSummary[];
  mappedDatasetIds?: ReadonlySet<string>;
  fieldsByDataset: Record<string, FieldSummary[]>;
  fieldsDatasetId?: string;
  fieldsLoading: boolean;
  fieldsError?: string;
  canManage: boolean;
  activeAction?: DataSourceAction;
  actionResult?: DataSourceActionResult;
  onTest: () => void;
  onDiscover: () => void;
  onEdit: (source: DataSourceSummary) => void;
  onDelete: (source: DataSourceSummary) => void;
  onSelectDataset: (datasetId: string) => void;
}) {
  const relatedDatasets = datasets.filter((dataset) => dataset.dataSourceId === detail.id);
  const currentDataset = relatedDatasets.find((dataset) => dataset.id === fieldsDatasetId) ?? relatedDatasets[0];
  const fields = currentDataset ? fieldsByDataset[currentDataset.id] : undefined;
  const busy = Boolean(activeAction);
  const [datasetQuery, setDatasetQuery] = useState('');
  const [mappingFilter, setMappingFilter] = useState<DatasetMappingFilter>('all');
  const [viewMode, setViewMode] = useState<DatasetViewMode>('grid');
  // 切换数据源时清掉上一个源的搜索词/筛选，避免带着旧过滤进入新源看到"空列表"
  useEffect(() => {
    setDatasetQuery('');
    setMappingFilter('all');
  }, [detail.id]);
  const isMapped = (dataset: DatasetSummary) => Boolean(mappedDatasetIds?.has(dataset.id));
  const mappedCount = relatedDatasets.filter(isMapped).length;
  const unmappedCount = relatedDatasets.length - mappedCount;
  const datasetTerm = datasetQuery.trim().toLowerCase();
  const visibleDatasets = relatedDatasets.filter((dataset) => {
    if (mappingFilter === 'mapped' && !isMapped(dataset)) return false;
    if (mappingFilter === 'unmapped' && isMapped(dataset)) return false;
    if (!datasetTerm) return true;
    return dataset.name.toLowerCase().includes(datasetTerm)
      || dataset.code.toLowerCase().includes(datasetTerm)
      || dataset.externalName.toLowerCase().includes(datasetTerm);
  });

  return (
    <section className="ds-inspector-card" aria-label="数据源详情">
      {/* 头部：类型徽标 + 连通状态 + 名称 + 编码/地址 + 操作 */}
      <header className="ds-insp-head">
        <div className="ds-insp-head-main">
          <div className="ds-insp-meta">
            <span className="pill pill-neutral mono">{detail.type}</span>
            <span className={`ds-conn ds-conn-${statusBadgeTone(detail.status)}`}>
              <span className="ds-card-dot" aria-hidden="true" />
              {displayDataSourceStatus(detail.status)}
            </span>
          </div>
          <h3>
            <span
              className={`ds-type-badge ds-type-badge-lg ds-engine-${dataSourceEngineTone(detail.type)}`}
              aria-hidden="true"
            >
              {dataSourceTypeCode(detail.type)}
            </span>
            {detail.name}
          </h3>
          <p className="ds-insp-sub mono">{detail.code}</p>
          <dl className="ds-insp-info">
            <div><dt>编码</dt><dd className="mono">{detail.code}</dd></div>
            <div><dt>类型</dt><dd>{displayDataSourceType(detail.type)}</dd></div>
            <div><dt>配置版本</dt><dd>v{detail.configVersion}</dd></div>
            <div><dt>更新时间</dt><dd>{detail.updatedAt || '—'}</dd></div>
          </dl>
        </div>
        {canManage && (
          <div className="ds-insp-actions">
            <Button size="sm" variant="secondary" onClick={onTest} disabled={busy}>
              <Zap aria-hidden="true" size={14} /> {activeAction === 'test' ? '测试中…' : '测试连接'}
            </Button>
            <Button size="sm" onClick={onDiscover} disabled={busy}>
              {activeAction === 'discover' ? '发现中…' : '发现 Schema'}
            </Button>
            <Button size="sm" variant="ghost" onClick={() => onEdit(detail)} disabled={busy}>编辑</Button>
            <Button size="sm" variant="ghost" onClick={() => onDelete(detail)} disabled={busy}>删除</Button>
          </div>
        )}
      </header>

      {actionResult && (
        <p className={`row-action-result ${actionResult.tone}`} role="status">
          {actionResult.message}
        </p>
      )}
      <section className="ds-insp-block" aria-label="已探查数据集">
        <div className="ds-dataset-toolbar">
          <div className="ds-dataset-toolbar-title">
            <h4><Table2 aria-hidden="true" size={14} /> 已探查物理表与数据集</h4>
            <span className="ds-dataset-count" aria-label={`共 ${relatedDatasets.length} 张表`}>
              <strong>{relatedDatasets.length}</strong>
              <span>/ {relatedDatasets.length} 张表</span>
            </span>
          </div>
          <div className="ds-dataset-toolbar-tools">
            {relatedDatasets.length > 6 && (
              <div className="ds-dataset-search">
                <Search aria-hidden="true" size={12} className="ds-dataset-search-icon" />
                <input
                  type="search"
                  className="ds-dataset-search-input"
                  aria-label="搜索数据集"
                  placeholder="搜索物理表名或别名..."
                  value={datasetQuery}
                  onChange={(event) => setDatasetQuery(event.currentTarget.value)}
                />
              </div>
            )}
            <div className="ds-mapping-filter" role="group" aria-label="按映射状态筛选">
              <button
                type="button"
                className={`ds-mapping-pill${mappingFilter === 'all' ? ' active' : ''}`}
                aria-pressed={mappingFilter === 'all'}
                onClick={() => setMappingFilter('all')}
              >
                全部 ({relatedDatasets.length})
              </button>
              <button
                type="button"
                className={`ds-mapping-pill mapped${mappingFilter === 'mapped' ? ' active' : ''}`}
                aria-pressed={mappingFilter === 'mapped'}
                onClick={() => setMappingFilter('mapped')}
              >
                已映射 ({mappedCount})
              </button>
              <button
                type="button"
                className={`ds-mapping-pill unmapped${mappingFilter === 'unmapped' ? ' active' : ''}`}
                aria-pressed={mappingFilter === 'unmapped'}
                onClick={() => setMappingFilter('unmapped')}
              >
                待映射 ({unmappedCount})
              </button>
            </div>
            <div className="ds-view-toggle" role="group" aria-label="切换视图">
              <button
                type="button"
                className={`ds-view-btn${viewMode === 'grid' ? ' active' : ''}`}
                aria-pressed={viewMode === 'grid'}
                aria-label="网格视图"
                title="网格视图"
                onClick={() => setViewMode('grid')}
              >
                <LayoutGrid aria-hidden="true" size={14} />
              </button>
              <button
                type="button"
                className={`ds-view-btn${viewMode === 'list' ? ' active' : ''}`}
                aria-pressed={viewMode === 'list'}
                aria-label="列表视图"
                title="列表视图"
                onClick={() => setViewMode('list')}
              >
                <List aria-hidden="true" size={14} />
              </button>
            </div>
          </div>
        </div>
        {relatedDatasets.length === 0 ? (
          <div className="ds-dashed-empty">
            <span className="ds-empty-icon-tile is-compact" aria-hidden="true">
              <Scan size={18} />
            </span>
            <h4>{canManage ? '尚未发现 Schema，点击「发现 Schema」拉取表结构' : '尚未发现 Schema'}</h4>
            <p>
              {canManage
                ? '连接测试通过后即可一键探查物理表、视图及字段数据类型，用于后续本体语义映射。'
                : '当前账户为只读权限，请联系项目管理员执行 Schema 发现。'}
            </p>
            {canManage && (
              <Button size="sm" variant="secondary" onClick={onDiscover} disabled={busy}>
                <Scan size={13} aria-hidden="true" />
                {activeAction === 'discover' ? '发现中…' : '立即探测表结构'}
              </Button>
            )}
          </div>
        ) : (
          <>
            <div className="ds-dataset-scroll">
              {visibleDatasets.length === 0 ? (
                <div className="ds-dashed-empty">
                  <span className="ds-empty-icon-tile is-compact is-muted" aria-hidden="true">
                    <SearchX size={18} />
                  </span>
                  <h4>没有匹配的数据集</h4>
                  <p>当前映射状态或关键词筛选下暂无物理表，可清空条件查看全部表。</p>
                  <Button
                    size="sm"
                    variant="secondary"
                    onClick={() => {
                      setDatasetQuery('');
                      setMappingFilter('all');
                    }}
                  >
                    <RotateCcw size={12} aria-hidden="true" />
                    清空筛选
                  </Button>
                </div>
              ) : viewMode === 'grid' ? (
                <div className="ds-dataset-grid">
                  {visibleDatasets.map((dataset) => (
                    <DatasetTile
                      key={dataset.id}
                      dataset={dataset}
                      active={dataset.id === currentDataset?.id}
                      mapped={isMapped(dataset)}
                      columnCount={fieldsByDataset[dataset.id]?.length}
                      onSelect={() => onSelectDataset(dataset.id)}
                    />
                  ))}
                </div>
              ) : (
                <ul className="ds-dataset-rows" aria-label="已探查数据集列表">
                  {visibleDatasets.map((dataset) => (
                    <li key={dataset.id}>
                      <DatasetTile
                        dataset={dataset}
                        active={dataset.id === currentDataset?.id}
                        mapped={isMapped(dataset)}
                        columnCount={fieldsByDataset[dataset.id]?.length}
                        compact
                        onSelect={() => onSelectDataset(dataset.id)}
                      />
                    </li>
                  ))}
                </ul>
              )}
            </div>

            {/* 表结构明细：跟随上方选中的数据集 */}
            <div className="ds-insp-block-head ds-schema-head">
              <h4>
                <Database aria-hidden="true" size={14} /> 表结构明细:
                {currentDataset && <code className="ds-schema-target">{currentDataset.name}</code>}
              </h4>
              <span className="muted small">字段与数据类型就地透视</span>
            </div>
            {!currentDataset ? (
              <p className="data-source-empty-hint">选择上方数据集查看字段结构</p>
            ) : fieldsLoading && !fields ? (
              <p className="muted small">加载字段中…</p>
            ) : fieldsError ? (
              <p className="danger small">{fieldsError}</p>
            ) : fields && fields.length > 0 ? (
              <div className="ds-schema-table">
                <Table aria-label={`${currentDataset.name} 字段`}>
                  <thead>
                    <tr>
                      <th>字段名称</th>
                      <th>存储类型</th>
                      <th>可空</th>
                    </tr>
                  </thead>
                  <tbody>
                    {fields.map((field) => (
                      <tr key={field.id}>
                        <td>
                          <span className="ds-field-cell">
                            {field.ordinal === 1 && <span className="ds-pk">PK</span>}
                            <strong className="mono">{field.code}</strong>
                          </span>
                          <span className="ds-field-desc">{field.name}</span>
                        </td>
                        <td className="mono ds-field-type">{field.dataType}</td>
                        <td className="mono ds-field-type">{field.nullable ? '是' : '否'}</td>
                      </tr>
                    ))}
                  </tbody>
                </Table>
              </div>
            ) : (
              <div className="ds-dashed-empty">
                <span className="ds-empty-icon-tile is-compact is-muted" aria-hidden="true">
                  <Table2 size={18} />
                </span>
                <h4>该数据集暂无字段</h4>
                <p>重新执行「发现 Schema」以同步最新列定义。</p>
              </div>
            )}
          </>
        )}
      </section>
    </section>
  );
}

/**
 * 数据集瓦片：compact=false 为网格卡片（原型三列样式），compact=true 为列表单行。
 * 底部左侧字段数、右侧映射状态：已映射显示绿色 ✓ + 目标对象编码，未映射显示琥珀色「待映射」。
 */
function DatasetTile({
  dataset,
  active,
  mapped,
  columnCount,
  compact = false,
  onSelect
}: {
  dataset: DatasetSummary;
  active: boolean;
  mapped: boolean;
  columnCount?: number;
  compact?: boolean;
  onSelect: () => void;
}) {
  return (
    <button
      type="button"
      className={`ds-dataset-tile${compact ? ' compact' : ''}${active ? ' active' : ''}`}
      aria-pressed={active}
      title={`${dataset.code} · ${dataset.externalName}`}
      onClick={onSelect}
    >
      <span className="ds-tile-head">
        <strong className="mono">{dataset.name}</strong>
        {columnCount !== undefined && <span className="ds-tile-cols">{columnCount} 列</span>}
      </span>
      <span className="ds-tile-alias">{dataset.externalName}</span>
      <span className="ds-tile-foot">
        <span className="ds-tile-kind">
          {displayDatasetType(dataset.datasetType)} · {columnCount !== undefined ? `${columnCount} 个字段` : displaySyncMode(dataset.syncMode)}
        </span>
        {mapped ? (
          <span className="ds-tile-mapped"><Check aria-hidden="true" size={11} /> 已映射</span>
        ) : (
          <span className="ds-tile-unmapped">待映射</span>
        )}
      </span>
    </button>
  );
}

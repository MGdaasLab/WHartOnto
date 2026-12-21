import { useEffect, useMemo, useRef, useState } from 'react';
import { useIsFetching, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { BarChart3, Code2, PanelRightClose, PanelRightOpen, Play, Save, Sparkles } from 'lucide-react';
import { useSearchParams } from 'react-router-dom';
import { api } from '../../api/client';
import { hasPermission } from '../../api/permissions';
import { useDataPermissionMe } from '../../api/hooks';
import { suppressGlobalErrorToastMeta } from '../../api/queryClient';
import type {
  AggregationGroupByRequest,
  ObjectQueryRequest,
  OntologyProperty,
  ProjectPermission,
  QuiverCard,
  QuiverDashboardSummary,
  QuiverParams
} from '../../api/types';
import { Button, ConfirmModal, EmptyState, IconButton, Modal, Select, SelectField, TextField } from '../../components/ui';
import { ObjectDetailModal, type DetailNavEntry } from '../object-explorer/ObjectDetailModal';
import { ExecuteActionModal } from '../object-explorer/ExecuteActionModal';
import { QuiverContextSidebar } from './QuiverContextSidebar';
import { QuiverParameterBar } from './QuiverParameterBar';
import { QuiverKpiGrid } from './QuiverKpiGrid';
import { TrendCard } from './TrendCard';
import { BreakdownCard } from './BreakdownCard';
import { SourceMatrixCard } from './SourceMatrixCard';
import { QuiverDrillPanel } from './QuiverDrillPanel';
import { QuiverActionPanel } from './QuiverActionPanel';
import { buildAggregateWhere, buildCardRequest, buildDrillQuery } from './quiverModel';
import type { AggregateCard } from './quiverModel';
import {
  CARD_UNAVAILABLE_MESSAGE,
  isDateProperty,
  isDimensionProperty,
  isSavableCard,
  resolveQuiverCards
} from './quiverCardConfig';
import type { ResolvedQuiverCard } from './quiverCardConfig';

const DEFAULT_CARDS: QuiverCard[] = [
  { id: 'kpi-1', type: 'KPI', position: 0, metrics: [{ agg: 'COUNT' }] },
  { id: 'trend-1', type: 'TREND', position: 1, wide: true, dateProperty: 'updatedAt', interval: 'DAY', metric: { agg: 'COUNT' } },
  { id: 'breakdown-1', type: 'BREAKDOWN', position: 2, dimension: 'status', metric: { agg: 'COUNT' } },
  { id: 'matrix-1', type: 'SOURCE_MATRIX', position: 3 }
];

const DEFAULT_PARAMS: QuiverParams = {
  objectTypeId: '',
  filters: [],
  timeWindow: { property: 'updatedAt', interval: 'DAY', range: '30d' }
};

/** KPI 卡没有 groupBy,它唯一的桶就是整份参数化对象全集;钻取标签即这一语义。 */
const KPI_DRILL_BUCKET = '全部对象';

type KpiCard = Extract<QuiverCard, { type: 'KPI' }>;
type ChartCard = Exclude<AggregateCard, { type: 'KPI' }>;

/** 图表卡片外壳:KPI 之外的卡片共用同一套标题/内容结构与可选头部交互控件。 */
function QuiverCardShell({
  title,
  wide,
  controls,
  children
}: {
  title: string;
  wide?: boolean;
  controls?: React.ReactNode;
  children: React.ReactNode;
}) {
  return (
    <article className={`quiver-analysis-card${wide ? ' wide' : ''}`}>
      <header className="quiver-analysis-card-header">
        <div>
          <div className="quiver-analysis-card-title">{title}</div>
          <div className="quiver-analysis-card-meta">按参数实时重算 · 点击图元钻取</div>
        </div>
        {controls && <div className="quiver-card-controls">{controls}</div>}
      </header>
      <div className="quiver-chart-area">{children}</div>
    </article>
  );
}

/** KPI 卡容器:每张卡自持一个聚合查询,避免在 map 中调用 useQuery。 */
function QuiverKpiView({ projectId, card, params, where, selected, onDrill }: {
  projectId?: string;
  card: KpiCard;
  params: QuiverParams;
  where?: ObjectQueryRequest;
  selected?: boolean;
  onDrill: () => void;
}) {
  const request = useMemo(() => buildCardRequest(card, params, where), [card, params, where]);
  const aggregate = useQuery({
    queryKey: ['quiver-aggregate', projectId, JSON.stringify(request)],
    queryFn: () => api.aggregateObjects(projectId!, request),
    enabled: Boolean(projectId)
  });
  return <QuiverKpiGrid card={card} result={aggregate.data} loading={aggregate.isLoading} selected={selected} onSelect={onDrill} />;
}

/** 卡片在当前对象类型下无法推导出合法分组属性时的显式空态:不发聚合请求,也不进入保存载荷。 */
function QuiverCardUnavailableView({ title, wide, message }: { title: string; wide?: boolean; message: string }) {
  return (
    <QuiverCardShell title={title} wide={wide}>
      <div className="quiver-empty">{message}</div>
    </QuiverCardShell>
  );
}

/** 图表卡容器(TREND / BREAKDOWN):同样自持聚合查询与卡片内轻量配置。 */
function QuiverChartView({
  projectId,
  card,
  params,
  where,
  properties,
  selectedBucket,
  onUpdateCard,
  onDrill
}: {
  projectId?: string;
  card: ChartCard;
  params: QuiverParams;
  where?: ObjectQueryRequest;
  properties: OntologyProperty[];
  selectedBucket?: string;
  onUpdateCard: (patch: Partial<ChartCard>) => void;
  onDrill: (groupBy: AggregationGroupByRequest, bucketKey: string) => void;
}) {
  const [sortBy, setSortBy] = useState<'value' | 'label'>('value');
  const request = useMemo(() => buildCardRequest(card, params, where), [card, params, where]);
  const aggregate = useQuery({
    queryKey: ['quiver-aggregate', projectId, JSON.stringify(request)],
    queryFn: () => api.aggregateObjects(projectId!, request),
    enabled: Boolean(projectId)
  });

  const dimensionOptions = properties.filter(isDimensionProperty);
  const dateOptions = properties.filter(isDateProperty);

  const controls = card.type === 'TREND' ? (
    <>
      <Select
        className="quiver-card-select"
        aria-label={`趋势粒度 ${card.id}`}
        value={card.interval}
        onChange={(event) => onUpdateCard({ interval: event.target.value as 'DAY' | 'WEEK' | 'MONTH' })}
      >
        <option value="DAY">按日</option>
        <option value="WEEK">按周</option>
        <option value="MONTH">按月</option>
      </Select>
      <Select
        className="quiver-card-select"
        aria-label={`时间属性 ${card.id}`}
        value={card.dateProperty}
        onChange={(event) => onUpdateCard({ dateProperty: event.target.value })}
      >
        <option value="updatedAt">更新时间 (updatedAt)</option>
        <option value="createdAt">创建时间 (createdAt)</option>
        {dateOptions.map((prop) => (
          <option key={prop.id} value={prop.code}>{prop.name} ({prop.code})</option>
        ))}
      </Select>
    </>
  ) : (
    <>
      {dimensionOptions.length > 0 && (
        <Select
          className="quiver-card-select"
          aria-label={`拆分维度 ${card.id}`}
          value={card.dimension}
          onChange={(event) => onUpdateCard({ dimension: event.target.value })}
        >
          {dimensionOptions.map((prop) => (
            <option key={prop.id} value={prop.code}>{prop.name} ({prop.code})</option>
          ))}
        </Select>
      )}
      <Select
        className="quiver-card-select"
        aria-label={`排序方式 ${card.id}`}
        value={sortBy}
        onChange={(event) => setSortBy(event.target.value as 'value' | 'label')}
      >
        <option value="value">按数值降序</option>
        <option value="label">按名称排序</option>
      </Select>
    </>
  );

  return (
    <QuiverCardShell
      title={card.type === 'TREND' ? '时间序列趋势' : '维度拆分'}
      wide={card.type === 'TREND'}
      controls={controls}
    >
      {card.type === 'TREND' && (
        <TrendCard
          card={card}
          result={aggregate.data}
          selectedBucket={selectedBucket}
          onBucketClick={(bucketKey) => onDrill({ type: 'DATE_BUCKET', property: card.dateProperty, interval: card.interval }, bucketKey)}
        />
      )}
      {card.type === 'BREAKDOWN' && (
        <BreakdownCard
          card={card}
          result={aggregate.data}
          selectedBucket={selectedBucket}
          sortBy={sortBy}
          onBucketClick={(bucketKey) => onDrill({ type: 'PROPERTY', property: card.dimension }, bucketKey)}
        />
      )}
    </QuiverCardShell>
  );
}

/** 多数据源矩阵卡:纯展示映射/数据集派生,不产生聚合请求。 */
function QuiverSourceMatrixView({ projectId, objectTypeId }: { projectId?: string; objectTypeId: string }) {
  return (
    <QuiverCardShell title="多数据源联合分析">
      <SourceMatrixCard projectId={projectId} objectTypeId={objectTypeId} />
    </QuiverCardShell>
  );
}

function isKpiCard(card: QuiverCard): card is KpiCard {
  return card.type === 'KPI';
}

/** 推导结果里挑出 KPI 卡:filter/map 组合下需要类型谓词才能让 TS 收窄。 */
function isResolvedKpi(entry: ResolvedQuiverCard): entry is { card: KpiCard } {
  return isKpiCard(entry.card);
}

export function QuiverPage({ projectId, permissions }: { projectId?: string; permissions?: ProjectPermission[] }) {
  const queryClient = useQueryClient();
  const [searchParams, setSearchParams] = useSearchParams();
  const canAnalyze = hasPermission(permissions, 'ANALYTICS_READ') || hasPermission(permissions, 'OBJECT_EXPLORE');
  const [params, setParams] = useState<QuiverParams>(DEFAULT_PARAMS);
  const [cards, setCards] = useState<QuiverCard[]>(DEFAULT_CARDS);
  const [appliedParams, setAppliedParams] = useState<QuiverParams | null>(null);
  const [selectedDashboardId, setSelectedDashboardId] = useState('');
  const [activePanel, setActivePanel] = useState<'drill' | 'actions'>('drill');
  const [rightCollapsed, setRightCollapsed] = useState(false);
  const [drillGroupBy, setDrillGroupBy] = useState<AggregationGroupByRequest | null>(null);
  const [drillBucket, setDrillBucket] = useState('');
  const [drillPage, setDrillPage] = useState(0);
  const [saveOpen, setSaveOpen] = useState(false);
  const [saveName, setSaveName] = useState('');
  const [saveVisibility, setSaveVisibility] = useState<'PRIVATE' | 'PROJECT'>('PRIVATE');
  const [saveAsNew, setSaveAsNew] = useState(false);
  const [dslOpen, setDslOpen] = useState(false);
  const [pendingDelete, setPendingDelete] = useState<QuiverDashboardSummary | null>(null);
  const [executeOpen, setExecuteOpen] = useState(false);
  const [selectedObject, setSelectedObject] = useState<{ objectTypeId: string; objectKey: string } | null>(null);
  const [detailNavStack, setDetailNavStack] = useState<DetailNavEntry[]>([]);
  /** 新卡片 id 的单调序号:数组可以缩短,序号只增不减。 */
  const cardIdSequence = useRef(DEFAULT_CARDS.length);

  const contextId = searchParams.get('contextId') ?? '';
  const effectiveProjectId = projectId;
  const objectTypeId = appliedParams?.objectTypeId ?? params.objectTypeId;
  const runningAggregates = useIsFetching({ queryKey: ['quiver-aggregate'] });

  // WHONTO-38 数据权限:me 简档仅要求项目成员;未加载(undefined)时不过滤,后端执行时仍 403 兜底。
  const meProfile = useDataPermissionMe(projectId);

  const objectTypes = useQuery({
    queryKey: ['object-types', projectId],
    queryFn: () => api.objectTypes(projectId!),
    enabled: Boolean(effectiveProjectId && canAnalyze)
  });
  const properties = useQuery({
    queryKey: ['object-properties', projectId, objectTypeId],
    queryFn: () => api.properties(projectId!, objectTypeId),
    enabled: Boolean(effectiveProjectId && canAnalyze && objectTypeId)
  });
  const dashboards = useQuery({
    queryKey: ['quiver-dashboards', projectId],
    queryFn: () => api.quiverDashboards(projectId!),
    enabled: Boolean(effectiveProjectId && canAnalyze)
  });
  const handoffContext = useQuery({
    queryKey: ['analysis-context', projectId, contextId],
    queryFn: () => api.analysisContext(projectId!, contextId),
    enabled: Boolean(effectiveProjectId && canAnalyze && contextId),
    // §7:过期(无清理任务)或已被创建者删除的上下文静默回退到全局分析空间,不弹全局错误 toast
    meta: suppressGlobalErrorToastMeta
  });
  // OBJECT_SET 上下文按 V49 约束不带 query_json,动态集的条件要回读对象集本身才拿得到
  const handoffObjectSet = useQuery({
    queryKey: ['object-set', projectId, handoffContext.data?.objectSetId],
    queryFn: () => api.objectSet(projectId!, handoffContext.data!.objectSetId!),
    enabled: Boolean(
      effectiveProjectId && canAnalyze && handoffContext.data?.sourceType === 'OBJECT_SET' && handoffContext.data.objectSetId
    )
  });

  const handoffQuery = useMemo<ObjectQueryRequest | undefined>(() => {
    const context = handoffContext.data;
    if (!context) return undefined;
    if (context.query) return context.query;
    // 静态集由成员列表定义、没有可回放的 DSL,只能对齐对象类型
    const set = handoffObjectSet.data;
    if (set && set.mode === 'DYNAMIC' && set.query) return set.query;
    return undefined;
  }, [handoffContext.data, handoffObjectSet.data]);

  const staticHandoffSet = handoffObjectSet.data?.mode === 'STATIC';
  const handoffObjectTypeName = objectTypes.data?.find((type) => type.id === objectTypeId)?.name ?? objectTypeId;

  const propertyRows = properties.data ?? [];
  const resolvedCards = useMemo(() => resolveQuiverCards(cards, properties.data), [cards, properties.data]);
  const savableCards = useMemo(() => resolvedCards.filter(isSavableCard).map((entry) => entry.card), [resolvedCards]);

  // handoff 上下文作为默认参数底座:只对齐对象类型,不覆盖用户已改动的参数
  useEffect(() => {
    const handoffTypeId = handoffContext.data?.objectTypeId;
    if (!handoffTypeId) return;
    setParams((current) => (current.objectTypeId === handoffTypeId ? current : { ...current, objectTypeId: handoffTypeId }));
  }, [handoffContext.data]);

  const where = useMemo(
    () => (appliedParams ? buildAggregateWhere(appliedParams, handoffQuery) : undefined),
    [appliedParams, handoffQuery]
  );

  const drillQuery = useMemo(() => {
    // drillGroupBy 为 null 是 KPI 钻取(null 是合法值),只有“还没选桶”才不查询
    if (!appliedParams || !drillBucket) return undefined;
    return buildDrillQuery(appliedParams, drillGroupBy, drillBucket, drillPage, 50, { handoff: handoffQuery });
  }, [appliedParams, drillGroupBy, drillBucket, drillPage, handoffQuery]);

  const drill = useQuery({
    queryKey: ['quiver-drill', projectId, JSON.stringify(drillQuery)],
    queryFn: () => api.searchObjects(projectId!, drillQuery!),
    enabled: Boolean(effectiveProjectId && canAnalyze && drillQuery)
  });

  const detail = useQuery({
    queryKey: ['object', projectId, selectedObject?.objectTypeId, selectedObject?.objectKey],
    queryFn: () => api.object(projectId!, selectedObject!.objectTypeId, selectedObject!.objectKey),
    enabled: Boolean(effectiveProjectId && selectedObject)
  });
  const detailLineage = useQuery({
    queryKey: ['object-lineage', projectId, selectedObject?.objectTypeId, selectedObject?.objectKey],
    queryFn: () => api.objectLineage(projectId!, selectedObject!.objectTypeId, selectedObject!.objectKey),
    enabled: Boolean(effectiveProjectId && selectedObject)
  });
  const detailLinks = useQuery({
    queryKey: ['object-links', projectId, selectedObject?.objectTypeId, selectedObject?.objectKey],
    queryFn: () => api.objectLinks(projectId!, selectedObject!.objectTypeId, selectedObject!.objectKey),
    enabled: Boolean(effectiveProjectId && selectedObject)
  });

  const saveDashboard = useMutation({
    mutationFn: (body: { name: string; visibility: 'PRIVATE' | 'PROJECT' }) => {
      const dashboard = dashboards.data?.find((entry) => entry.id === selectedDashboardId);
      return api.updateQuiverDashboard(projectId!, dashboard!.id, {
        name: body.name, objectTypeId: params.objectTypeId, visibility: body.visibility,
        params, cards: savableCards, version: dashboard!.version
      });
    },
    onSuccess: async () => {
      setSaveOpen(false);
      setSaveName('');
      setSaveAsNew(false);
      await queryClient.invalidateQueries({ queryKey: ['quiver-dashboards', projectId] });
    }
  });
  const createDashboard = useMutation({
    mutationFn: (body: { name: string; visibility: 'PRIVATE' | 'PROJECT' }) =>
      api.saveQuiverDashboard(projectId!, {
        name: body.name, objectTypeId: params.objectTypeId, visibility: body.visibility, params, cards: savableCards
      }),
    onSuccess: async (created) => {
      setSaveOpen(false);
      setSaveName('');
      setSaveAsNew(false);
      setSelectedDashboardId(created.id);
      await queryClient.invalidateQueries({ queryKey: ['quiver-dashboards', projectId] });
    }
  });
  const deleteDashboard = useMutation({
    mutationFn: (dashboardId: string) => api.deleteQuiverDashboard(projectId!, dashboardId),
    onSuccess: async (_, dashboardId) => {
      if (selectedDashboardId === dashboardId) {
        setSelectedDashboardId('');
        setCards(DEFAULT_CARDS);
        setAppliedParams(null);
      }
      await queryClient.invalidateQueries({ queryKey: ['quiver-dashboards', projectId] });
    }
  });

  function applyParams() {
    setAppliedParams({ ...params });
    setDrillGroupBy(null);
    setDrillBucket('');
    setDrillPage(0);
  }

  function resetParams() {
    setParams({ ...DEFAULT_PARAMS, objectTypeId: params.objectTypeId });
    setAppliedParams(null);
    setDrillGroupBy(null);
    setDrillBucket('');
  }

  function selectDashboard(dashboard: QuiverDashboardSummary) {
    setSelectedDashboardId(dashboard.id);
    setParams(dashboard.params);
    setCards(dashboard.cards);
    setAppliedParams(dashboard.params);
    setDrillGroupBy(null);
    setDrillBucket('');
    setDrillPage(0);
  }

  function addCard(type: QuiverCard['type']) {
    const dimensionProperty = (properties.data ?? []).find((property) => ['string', 'enum', 'boolean'].includes(property.dataType));
    // 卡片数组会缩短,id 必须来自单调递增的序号,不能从 cards.length 派生(否则会复活已删除的 id)
    const taken = new Set(cards.map((card) => card.id));
    const nextId = (prefix: string) => {
      let sequence = cardIdSequence.current + 1;
      while (taken.has(`${prefix}-${sequence}`)) {
        sequence += 1;
      }
      cardIdSequence.current = sequence;
      return `${prefix}-${sequence}`;
    };
    const position = cards.length;
    const next: QuiverCard = type === 'KPI'
      ? { id: nextId('kpi'), type: 'KPI', position, metrics: [{ agg: 'COUNT' }] }
      : type === 'TREND'
        ? { id: nextId('trend'), type: 'TREND', position, wide: true, dateProperty: 'updatedAt', interval: 'DAY', metric: { agg: 'COUNT' } }
        : type === 'BREAKDOWN'
          ? { id: nextId('breakdown'), type: 'BREAKDOWN', position, dimension: dimensionProperty?.code ?? '', metric: { agg: 'COUNT' } }
          : { id: nextId('matrix'), type: 'SOURCE_MATRIX', position };
    setCards((current) => [...current, next]);
  }

  function updateCard(cardId: string, patch: Partial<ChartCard>) {
    setCards((current) => current.map((item) => (item.id === cardId ? { ...item, ...patch } as QuiverCard : item)));
  }

  function removeCard(cardId: string) {
    setCards((current) => current.filter((card) => card.id !== cardId));
  }

  function moveCard(cardId: string, delta: number) {
    setCards((current) => {
      const index = current.findIndex((card) => card.id === cardId);
      const next = index + delta;
      if (index < 0 || next < 0 || next >= current.length) return current;
      const copy = [...current];
      [copy[index], copy[next]] = [copy[next], copy[index]];
      return copy.map((card, position) => ({ ...card, position }));
    });
  }

  /** groupBy 为 null 表示 KPI 卡:没有桶谓词,钻取整份参数化全集。 */
  function openDrill(groupBy: AggregationGroupByRequest | null, bucketKey: string) {
    setDrillGroupBy(groupBy);
    setDrillBucket(bucketKey);
    setDrillPage(0);
    setActivePanel('drill');
    setRightCollapsed(false);
  }

  function clearDrill() {
    setDrillGroupBy(null);
    setDrillBucket('');
    setDrillPage(0);
  }

  function openObject(objectTypeIdToOpen: string, objectKey: string) {
    setSelectedObject({ objectTypeId: objectTypeIdToOpen, objectKey });
    setDetailNavStack([{ objectTypeId: objectTypeIdToOpen, objectKey, label: '' }]);
  }

  if (!canAnalyze) {
    return (
      <section className="page-stack">
        <EmptyState title="当前角色无权访问分析看板" description="需要 ANALYTICS_READ 或 OBJECT_EXPLORE 项目权限。" />
      </section>
    );
  }

  const drillTargetIds = (drill.data?.items ?? []).map((item) => item.id);
  const effectiveParams = appliedParams ?? params;
  const activeDashboard = dashboards.data?.find((entry) => entry.id === selectedDashboardId);
  const canUpdateExisting = Boolean(selectedDashboardId && activeDashboard);
  const hasPendingChanges = Boolean(appliedParams && JSON.stringify(params) !== JSON.stringify(appliedParams));
  const dslPreview = useMemo(() => {
    const firstAggregate = resolvedCards.find((entry) => entry.card.type !== 'SOURCE_MATRIX' && !entry.unavailable);
    if (!effectiveParams.objectTypeId || !firstAggregate || firstAggregate.card.type === 'SOURCE_MATRIX') {
      return effectiveParams;
    }
    return buildCardRequest(firstAggregate.card as AggregateCard, effectiveParams, where);
  }, [resolvedCards, effectiveParams, where]);

  return (
    <section className="quiver-page" aria-label="高级分析看板">
      <header className="quiver-hero">
        <div className="admin-hero-glow" aria-hidden="true" />
        <div className="quiver-hero-copy">
          <span className="admin-hero-badge mono">
            <span className="dp-hero-dot" aria-hidden="true" />
            <BarChart3 size={12} aria-hidden="true" />
            ANALYTICS STUDIO · 多维聚合与闭环下钻
          </span>
          <div className="quiver-hero-title-row">
            <h2>{activeDashboard ? activeDashboard.name : '业务本体多维分析工作台'}</h2>
            {handoffObjectTypeName && (
              <span className="pill pill-info mono">{handoffObjectTypeName}</span>
            )}
            <span className="pill pill-neutral mono">{cards.length} 张分析卡</span>
          </div>
          <p>按对象类型做聚合、趋势与维度拆分，点击任意图元下钻回对象明细并执行业务动作。</p>
        </div>
        <div className="quiver-hero-actions">
          <Button size="sm" variant="secondary" onClick={() => setDslOpen(true)}>
            <Code2 size={14} aria-hidden="true" />
            聚合 DSL
          </Button>
          <Button
            size="sm"
            variant="secondary"
            aria-label={rightCollapsed ? '展开详情栏' : '收起详情栏'}
            onClick={() => setRightCollapsed((prev) => !prev)}
          >
            {rightCollapsed ? <PanelRightOpen size={14} aria-hidden="true" /> : <PanelRightClose size={14} aria-hidden="true" />}
            <span>{rightCollapsed ? '展开钻取栏' : '收起钻取栏'}</span>
          </Button>
        </div>
      </header>

      <div className={`quiver-shell${rightCollapsed ? ' is-right-collapsed' : ''}`}>
        <QuiverContextSidebar
          context={handoffContext.data}
          dashboards={dashboards.data ?? []}
          selectedDashboardId={selectedDashboardId}
          cards={cards}
          savePending={saveDashboard.isPending || createDashboard.isPending}
          deletePending={deleteDashboard.isPending}
          onDashboardSelect={selectDashboard}
          onDashboardDelete={setPendingDelete}
          onSaveDashboard={() => {
            setSaveAsNew(false);
            setSaveOpen(true);
          }}
          onAddCard={addCard}
          onRemoveCard={removeCard}
          onMoveCard={moveCard}
          onClearContext={() => {
            setSearchParams({});
            queryClient.removeQueries({ queryKey: ['analysis-context', projectId, contextId] });
          }}
        />

        <section className="quiver-canvas" aria-label="分析画布">
          <QuiverParameterBar
            objectTypes={objectTypes.data ?? []}
            properties={propertyRows}
            params={params}
            hasPendingChanges={hasPendingChanges}
            onParamsChange={(patch) => setParams((current) => ({ ...current, ...patch }))}
            onRun={applyParams}
            onReset={resetParams}
            running={runningAggregates > 0}
          />
          {handoffContext.data && (
            <div className="quiver-handoff-banner">
              <div>
                <strong>已载入分析上下文</strong>
                <span>{handoffContext.data.summary.hitCount ?? 0} 个对象 · {handoffContext.data.summary.description ?? ''}</span>
              </div>
              {staticHandoffSet && (
                <p className="quiver-handoff-notice">
                  {`静态对象集无法直接作为分析范围，已按对象类型「${handoffObjectTypeName}」分析`}
                </p>
              )}
            </div>
          )}
          {appliedParams ? (
            <>
              {resolvedCards.filter(isResolvedKpi).map((entry) => (
                <QuiverKpiView
                  key={entry.card.id}
                  projectId={projectId}
                  card={entry.card}
                  params={effectiveParams}
                  where={where}
                  selected={drillBucket === KPI_DRILL_BUCKET}
                  onDrill={() => openDrill(null, KPI_DRILL_BUCKET)}
                />
              ))}
              <div className="quiver-card-grid">
                {resolvedCards.map((entry) => {
                  const { card } = entry;
                  // KPI 卡在网格上方单独渲染:这里跳过,但保留其余卡片的原始顺序
                  if (card.type === 'KPI') return null;
                  if (card.type === 'SOURCE_MATRIX') {
                    return <QuiverSourceMatrixView key={card.id} projectId={projectId} objectTypeId={objectTypeId} />;
                  }
                  if (entry.unavailable) {
                    return (
                      <QuiverCardUnavailableView
                        key={card.id}
                        title={card.type === 'TREND' ? '时间序列趋势' : '维度拆分'}
                        wide={card.type === 'TREND'}
                        message={CARD_UNAVAILABLE_MESSAGE[entry.unavailable]}
                      />
                    );
                  }
                  return (
                    <QuiverChartView
                      key={card.id}
                      projectId={projectId}
                      card={card}
                      params={effectiveParams}
                      where={where}
                      properties={propertyRows}
                      selectedBucket={drillBucket}
                      onUpdateCard={(patch) => updateCard(card.id, patch)}
                      onDrill={openDrill}
                    />
                  );
                })}
              </div>
            </>
          ) : (
            <div className="quiver-canvas-empty">
              <span className="ds-empty-icon-tile" aria-hidden="true">
                <Sparkles size={24} />
              </span>
              <div className="ds-first-run-copy">
                <h3>设置参数并运行分析</h3>
                <p>选择对象类型、时间窗口后点击「运行分析」。</p>
              </div>
              <div className="quiver-canvas-empty-steps">
                <div className="ds-first-run-step">
                  <div className="ds-first-run-step-head">
                    <strong>1. 选定对象类型</strong>
                    <span className="ds-first-run-step-num mono">STEP 01</span>
                  </div>
                  <span>在上方参数栏选择待分析的业务实体与时间窗口。</span>
                </div>
                <div className="ds-first-run-step">
                  <div className="ds-first-run-step-head">
                    <strong>2. 叠加属性过滤</strong>
                    <span className="ds-first-run-step-num mono">STEP 02</span>
                  </div>
                  <span>按需添加属性筛选条件，聚焦高风险或重点样本子集。</span>
                </div>
                <div className="ds-first-run-step">
                  <div className="ds-first-run-step-head">
                    <strong>3. 钻取与执行动作</strong>
                    <span className="ds-first-run-step-num mono">STEP 03</span>
                  </div>
                  <span>点击任意图表节点钻取明细，并直接发起 Ontology Actions。</span>
                </div>
              </div>
              {params.objectTypeId && (
                <Button variant="primary" onClick={applyParams}>
                  <Play size={14} aria-hidden="true" />
                  立即开始分析计算
                </Button>
              )}
            </div>
          )}
        </section>

        <aside className="quiver-right" aria-label="分析详情">
          {rightCollapsed ? (
            <div className="quiver-right-collapsed-rail">
              <IconButton
                type="button"
                aria-label="展开分析详情"
                title="展开钻取与动作栏"
                onClick={() => setRightCollapsed(false)}
              >
                <PanelRightOpen size={15} />
              </IconButton>
              <span className="quiver-rail-label">钻取与动作</span>
            </div>
          ) : (
            <>
              <div className="quiver-detail-tabs" role="tablist">
                <button type="button" role="tab" aria-selected={activePanel === 'drill'} className={`quiver-detail-tab${activePanel === 'drill' ? ' active' : ''}`} onClick={() => setActivePanel('drill')}>钻取</button>
                <button type="button" role="tab" aria-selected={activePanel === 'actions'} className={`quiver-detail-tab${activePanel === 'actions' ? ' active' : ''}`} onClick={() => setActivePanel('actions')}>动作</button>
              </div>
              <div className="quiver-detail-content">
                {activePanel === 'drill' && (
                  <QuiverDrillPanel
                    bucketKey={drillBucket}
                    objectPage={drill.data}
                    properties={propertyRows}
                    loading={drill.isFetching}
                    onClearDrill={clearDrill}
                    onPageChange={setDrillPage}
                    onOpenObject={openObject}
                  />
                )}
                {activePanel === 'actions' && (
                  <QuiverActionPanel
                    projectId={effectiveProjectId}
                    targetCount={drillTargetIds.length}
                    totalCount={drill.data?.totalElements ?? 0}
                    objectTypeId={objectTypeId}
                    disabled={!drillBucket}
                    onExecute={() => setExecuteOpen(true)}
                  />
                )}
              </div>
            </>
          )}
        </aside>
      </div>

      {selectedObject && (
        <ObjectDetailModal
          open={Boolean(selectedObject)}
          navStack={detailNavStack}
          selectedTypeName={objectTypes.data?.find((type) => type.id === selectedObject.objectTypeId)?.name}
          detail={detail.data}
          detailLoading={detail.isLoading}
          lineage={detailLineage.data}
          lineageLoading={detailLineage.isLoading}
          links={detailLinks.data}
          linksLoading={detailLinks.isLoading}
          linkTypes={[]}
          objectTypes={objectTypes.data ?? []}
          relationPage={0}
          traversalDepth={1}
          traversalResult={null}
          traversalPending={false}
          graphMode={false}
          onGraphModeChange={() => undefined}
          onRelationPageChange={() => undefined}
          onTraversalDepthChange={() => undefined}
          onTraverse={() => undefined}
          onNavigate={(nextTypeId, nextKey) => {
            setSelectedObject({ objectTypeId: nextTypeId, objectKey: nextKey });
            setDetailNavStack((current) => [...current, { objectTypeId: nextTypeId, objectKey: nextKey, label: '' }]);
          }}
          onNavBack={(index) => {
            const entry = detailNavStack[index];
            if (!entry) return;
            setSelectedObject({ objectTypeId: entry.objectTypeId, objectKey: entry.objectKey });
            setDetailNavStack((current) => current.slice(0, index + 1));
          }}
          onClose={() => { setSelectedObject(null); setDetailNavStack([]); }}
        />
      )}

      {executeOpen && effectiveProjectId && (
        <ExecuteActionModal
          projectId={effectiveProjectId}
          objectTypeId={objectTypeId}
          targetObjectIds={drillTargetIds}
          targetScopeLabel={`钻取结果当前页 ${drillTargetIds.length} 个对象`}
          meProfile={meProfile.data}
          onClose={() => setExecuteOpen(false)}
        />
      )}

      <Modal
        open={saveOpen}
        icon={<Save size={17} />}
        eyebrow="ANALYTICS DASHBOARD · 看板持久化"
        title="保存看板"
        subtitle="将当前对象参数、筛选条件与图表卡片布局保存为可复用看板模板。"
        onClose={() => { if (!saveDashboard.isPending && !createDashboard.isPending) setSaveOpen(false); }}
        footer={
          <>
            <Button variant="secondary" onClick={() => setSaveOpen(false)}>取消</Button>
            <Button
              variant="primary"
              disabled={!saveName.trim() || !params.objectTypeId || saveDashboard.isPending || createDashboard.isPending}
              onClick={() => (canUpdateExisting && !saveAsNew
                ? saveDashboard.mutate({ name: saveName, visibility: saveVisibility })
                : createDashboard.mutate({ name: saveName, visibility: saveVisibility }))}
            >
              保存
            </Button>
          </>
        }
      >
        <div className="object-set-dialog">
          {canUpdateExisting && (
            <div className="quiver-save-mode-row" role="group" aria-label="保存方式">
              <button
                type="button"
                className={`action-filter-pill${!saveAsNew ? ' is-active' : ''}`}
                onClick={() => setSaveAsNew(false)}
              >
                更新当前看板 ({activeDashboard?.name})
              </button>
              <button
                type="button"
                className={`action-filter-pill${saveAsNew ? ' is-active' : ''}`}
                onClick={() => setSaveAsNew(true)}
              >
                另存为新看板
              </button>
            </div>
          )}
          <TextField label="看板名称" value={saveName} maxLength={255} onChange={(event) => setSaveName(event.target.value)} />
          <SelectField label="可见范围" value={saveVisibility} onChange={(event) => setSaveVisibility(event.target.value as 'PRIVATE' | 'PROJECT')}>
            <option value="PRIVATE">仅自己</option><option value="PROJECT">项目成员</option>
          </SelectField>
        </div>
      </Modal>

      <ConfirmModal
        open={Boolean(pendingDelete)}
        tone="danger"
        eyebrow="DANGER ACTION · 移除看板"
        title="删除看板"
        subtitle="删除已保存的看板模板后将无法在侧边栏中找回。"
        description={pendingDelete ? `确定删除“${pendingDelete.name}”吗?删除后无法恢复。` : undefined}
        confirmLabel="确认删除"
        isPending={deleteDashboard.isPending}
        onConfirm={() => pendingDelete && deleteDashboard.mutate(pendingDelete.id)}
        onClose={() => { if (!deleteDashboard.isPending) setPendingDelete(null); }}
      />

      <Modal
        open={dslOpen}
        size="md"
        icon={<Code2 size={17} />}
        eyebrow="QUERY TRANSPARENCY · 聚合查询结构"
        title="当前聚合查询 DSL"
        subtitle="实时展示下发给对象聚合引擎的过滤条件、时间窗口与分桶结构。"
        onClose={() => setDslOpen(false)}
        footer={<Button variant="secondary" onClick={() => setDslOpen(false)}>关闭</Button>}
      >
        <pre className="quiver-dsl-pre mono">{JSON.stringify(dslPreview, null, 2)}</pre>
      </Modal>
    </section>
  );
}

import { useEffect, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowRight, BarChart3, Box, Layers, Save, Search, Sparkles, Tag, X } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { api } from '../api/client';
import { hasPermission } from '../api/permissions';
import { useApplyMarkings, useDataPermissionMe, useMarkings, useRemoveMarkings } from '../api/hooks';
import type { ObjectQueryExpression, ObjectQueryRequest, ObjectSetSummary, ObjectTraversalResult, ProjectPermission } from '../api/types';
import { Button, ConfirmModal, EmptyState, Modal, SelectField, TextField } from '../components/ui';
import { ObjectContextPanel } from './object-explorer/ObjectContextPanel';
import { ObjectDetailModal, type DetailNavEntry } from './object-explorer/ObjectDetailModal';
import { ObjectScopeBar, SavedObjectSetList } from './object-explorer/ObjectSetSidebar';
import { ObjectQueryPanel, type FilterRow } from './object-explorer/ObjectQueryPanel';
import { ObjectResultTable } from './object-explorer/ObjectResultTable';
import { ExecuteActionModal } from './object-explorer/ExecuteActionModal';

const PAGE_SIZE = 50;

export function ObjectExplorerPage({
  projectId,
  permissions
}: {
  projectId?: string;
  permissions?: ProjectPermission[];
}) {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const canExplore = hasPermission(permissions, 'OBJECT_EXPLORE');
  const [objectTypeId, setObjectTypeId] = useState('');
  const [page, setPage] = useState(0);
  const [selectedObjectKey, setSelectedObjectKey] = useState('');
  const [relationPage, setRelationPage] = useState(0);
  const [searchText, setSearchText] = useState('');
  const [filters, setFilters] = useState<FilterRow[]>([]);
  const [nextFilterId, setNextFilterId] = useState(1);
  const [sortField, setSortField] = useState('primaryKey');
  const [sortDirection, setSortDirection] = useState<'ASC' | 'DESC'>('ASC');
  const [appliedQuery, setAppliedQuery] = useState<ObjectQueryRequest | null>(null);
  const [selectedSetId, setSelectedSetId] = useState('');
  const [pendingDeleteSet, setPendingDeleteSet] = useState<ObjectSetSummary | null>(null);
  const [saveMode, setSaveMode] = useState<'DYNAMIC' | 'STATIC' | ''>('');
  const [setName, setSetName] = useState('');
  const [setVisibility, setSetVisibility] = useState<'PRIVATE' | 'PROJECT'>('PRIVATE');
  const [traversalDepth, setTraversalDepth] = useState(1);
  const [traversalResult, setTraversalResult] = useState<ObjectTraversalResult | null>(null);
  const [detailNavStack, setDetailNavStack] = useState<DetailNavEntry[]>([]);
  const [graphMode, setGraphMode] = useState(true);
  const [executeOpen, setExecuteOpen] = useState(false);
  const [selectedObjectIds, setSelectedObjectIds] = useState<string[]>([]);
  const [markingMode, setMarkingMode] = useState<'APPLY' | 'REMOVE' | ''>('');
  const [markingId, setMarkingId] = useState('');
  const [markingReason, setMarkingReason] = useState('');
  const lastToggledIndex = useRef(-1);
  const traversalGeneration = useRef(0);
  const [stateProjectId, setStateProjectId] = useState(projectId);
  const [contextCollapsed, setContextCollapsed] = useState(false);
  const [typeFilter, setTypeFilter] = useState('');
  const currentProjectRef = useRef(projectId);
  currentProjectRef.current = projectId;
  const activeObjectRef = useRef({ projectId: stateProjectId, objectTypeId, selectedObjectKey });
  activeObjectRef.current = { projectId: stateProjectId, objectTypeId, selectedObjectKey };
  const effectiveProjectId = projectId === stateProjectId ? projectId : undefined;
  const objectTypes = useQuery({
    queryKey: ['object-types', projectId],
    queryFn: () => api.objectTypes(projectId!),
    enabled: Boolean(effectiveProjectId && canExplore)
  });
  const linkTypes = useQuery({
    queryKey: ['link-types', projectId],
    queryFn: () => api.linkTypes(projectId!),
    enabled: Boolean(effectiveProjectId && canExplore)
  });
  const properties = useQuery({
    queryKey: ['object-properties', projectId, objectTypeId],
    queryFn: () => api.properties(projectId!, objectTypeId),
    enabled: Boolean(effectiveProjectId && canExplore && objectTypeId)
  });
  const objectSets = useQuery({
    queryKey: ['object-sets', projectId],
    queryFn: () => api.objectSets(projectId!),
    enabled: Boolean(effectiveProjectId && canExplore)
  });
  const objects = useQuery({
    queryKey: ['objects', projectId, objectTypeId, page, PAGE_SIZE],
    queryFn: () => api.objects(projectId!, objectTypeId, page, PAGE_SIZE),
    enabled: Boolean(effectiveProjectId && canExplore && objectTypeId && !appliedQuery && !selectedSetId)
  });
  const searchedObjects = useQuery({
    queryKey: ['object-search', projectId, appliedQuery],
    queryFn: () => api.searchObjects(projectId!, appliedQuery!),
    enabled: Boolean(effectiveProjectId && canExplore && appliedQuery && !selectedSetId)
  });
  const resolvedSet = useQuery({
    queryKey: ['object-set-resolve', projectId, selectedSetId, page, PAGE_SIZE],
    queryFn: () => api.resolveObjectSet(projectId!, selectedSetId, page, PAGE_SIZE),
    enabled: Boolean(effectiveProjectId && canExplore && selectedSetId)
  });
  const detail = useQuery({
    queryKey: ['object', projectId, objectTypeId, selectedObjectKey],
    queryFn: () => api.object(projectId!, objectTypeId, selectedObjectKey),
    enabled: Boolean(effectiveProjectId && canExplore && objectTypeId && selectedObjectKey)
  });
  const links = useQuery({
    queryKey: ['object-links', projectId, objectTypeId, selectedObjectKey, relationPage, PAGE_SIZE],
    queryFn: () => api.objectLinks(projectId!, objectTypeId, selectedObjectKey, 'BOTH', undefined, relationPage, PAGE_SIZE),
    enabled: Boolean(effectiveProjectId && canExplore && objectTypeId && selectedObjectKey)
  });
  const lineage = useQuery({
    queryKey: ['object-lineage', projectId, objectTypeId, selectedObjectKey],
    queryFn: () => api.objectLineage(projectId!, objectTypeId, selectedObjectKey),
    enabled: Boolean(effectiveProjectId && canExplore && objectTypeId && selectedObjectKey)
  });
  const createSet = useMutation({
    mutationFn: (origin: { projectId: string; mode: 'DYNAMIC' | 'STATIC'; name: string; visibility: 'PRIVATE' | 'PROJECT'; query: ObjectQueryRequest }) => api.createObjectSet(origin.projectId, { name: origin.name, mode: origin.mode, visibility: origin.visibility, query: origin.query }),
    onSuccess: async (created, origin) => {
      const isCurrentContext = () => currentProjectRef.current === origin.projectId
        && objectTypeId === origin.query.objectTypeId
        && JSON.stringify(currentQuery(0)) === JSON.stringify(origin.query);
      if (!isCurrentContext()) { setSaveMode(''); return; }
      await queryClient.invalidateQueries({ queryKey: ['object-sets', origin.projectId] });
      if (!isCurrentContext()) { setSaveMode(''); return; }
      setSaveMode('');
      setSetName('');
      setSelectedSetId(created.id);
      setPage(0);
      setSelectedObjectKey('');
      setRelationPage(0);
      setTraversalResult(null);
      setAppliedQuery(null);
    }
  });
  const deleteSet = useMutation({
    mutationFn: (origin: { projectId: string; id: string }) => api.deleteObjectSet(origin.projectId, origin.id),
    onSuccess: async (_, origin) => {
      if (currentProjectRef.current !== origin.projectId) return;
      const id = origin.id;
      if (selectedSetId === id) setSelectedSetId('');
      if (selectedSetId === id) { setSelectedObjectKey(''); setRelationPage(0); setTraversalResult(null); setAppliedQuery(null); }
      await queryClient.invalidateQueries({ queryKey: ['object-sets', origin.projectId] });
      setPendingDeleteSet(null);
    }
  });
  const traverse = useMutation({
    mutationFn: (origin: { projectId: string; objectTypeId: string; objectKey: string; depth: number; generation: number }) => api.traverseObjects(origin.projectId, {
      objectTypeId: origin.objectTypeId,
      objectKey: origin.objectKey,
      direction: 'BOTH',
      linkTypeIds: [],
      maxDepth: origin.depth,
      maxNodes: 100
    }),
    onSuccess: (result, origin) => {
      const activeObject = activeObjectRef.current;
      if (activeObject.projectId === origin.projectId && activeObject.objectTypeId === origin.objectTypeId && activeObject.selectedObjectKey === origin.objectKey && traversalGeneration.current === origin.generation) {
        setTraversalResult(result);
      }
    }
  });
  const sendToAnalysis = useMutation({
    mutationFn: (origin: { projectId: string }) => {
      const source = selectedSetId
        ? { sourceType: 'OBJECT_SET' as const, objectSetId: selectedSetId }
        : { sourceType: 'QUERY' as const, query: currentQuery(0) };
      return api.createAnalysisContext(origin.projectId, source);
    },
    onSuccess: (context, origin) => {
      if (currentProjectRef.current === origin.projectId) {
        navigate(`/quiver?contextId=${encodeURIComponent(context.id)}`);
      }
    }
  });
  const createPendingForProject = createSet.isPending && createSet.variables?.projectId === projectId;
  const deletePendingForProject = deleteSet.isPending && deleteSet.variables?.projectId === projectId;
  const traversePendingForProject = traverse.isPending && traverse.variables?.projectId === projectId;

  // ---- WHONTO-38 数据权限 ----
  // me 简档仅要求项目成员;未加载(undefined)时不做任何入口过滤,后端仍兜底(403/404/掩码)。
  const meProfile = useDataPermissionMe(projectId);
  const markings = useMarkings(projectId);
  const canMarkObjects = hasPermission(permissions, 'MEMBER_MANAGE');
  const applyMarkings = useApplyMarkings(projectId);
  const removeMarkings = useRemoveMarkings(projectId);
  const markingPending = applyMarkings.isPending || removeMarkings.isPending;
  const submitMarking = (selectedMarkingId: string, reason: string) => {
    if (!markingMode || !projectId || selectedObjectIds.length === 0) return;
    const mutation = markingMode === 'APPLY' ? applyMarkings : removeMarkings;
    mutation.mutate(
      { objectIds: [...selectedObjectIds], markingId: selectedMarkingId, reason: reason.trim() || undefined },
      {
        // 成功后关闭对话框并清空勾选;失败走全局错误 toast(对话框保留以便重试)
        onSuccess: () => {
          setMarkingMode('');
          clearSelection();
        }
      }
    );
  };

  useEffect(() => {
    traversalGeneration.current += 1;
    setStateProjectId(projectId);
    setPendingDeleteSet(null);
    setSaveMode('');
    setSetName('');
    setSetVisibility('PRIVATE');
    setObjectTypeId('');
    setTypeFilter('');
    setPage(0);
    setSelectedObjectKey('');
    setRelationPage(0);
    setDetailNavStack([]);
    setGraphMode(true);
    clearSelection();
    resetQuery();
  }, [projectId]);

  useEffect(() => {
    setTraversalResult(null);
  }, [selectedObjectKey]);

  useEffect(() => {
    if (!selectedObjectKey || !projectId || !objectTypeId) return;
    traversalGeneration.current += 1;
    traverse.mutate({ projectId, objectTypeId, objectKey: selectedObjectKey, depth: traversalDepth, generation: traversalGeneration.current });
    // 深度切换即自动重算；选中对象/类型变化同样触发。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selectedObjectKey, objectTypeId, traversalDepth]);

  useEffect(() => {
    const record = detail.data;
    if (!record || detailNavStack.length === 0) return;
    const typeName = (objectTypes.data ?? []).find((type) => type.id === record.objectTypeId)?.name ?? record.objectTypeId;
    const label = `${typeName} ${record.primaryKey}`;
    setDetailNavStack((current) => {
      const last = current[current.length - 1];
      if (!last || last.label === label) return current;
      return [...current.slice(0, -1), { ...last, label }];
    });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [detail.data]);

  const propertyRows = properties.data ?? [];
  const visibleSets = useMemo(() => objectSets.data ?? [], [objectSets.data]);

  function queryValue(filter: FilterRow): unknown {
    if (filter.operator === 'EXISTS') return undefined;
    if (filter.operator === 'IN') return filter.value.split(',').map((value) => value.trim()).filter(Boolean);
    const dataType = propertyRows.find((property) => property.code === filter.property)?.dataType?.toLowerCase();
    if (['integer', 'long', 'number', 'decimal', 'float', 'double'].includes(dataType ?? '')) {
      const parsed = Number(filter.value);
      return Number.isNaN(parsed) ? filter.value : parsed;
    }
    if (dataType === 'boolean') return filter.value.toLowerCase() === 'true';
    return filter.value;
  }

  function currentQuery(targetPage = page): ObjectQueryRequest {
    const predicates: ObjectQueryExpression[] = filters
      .filter((filter) => filter.property && (filter.operator === 'EXISTS' || filter.value.trim()))
      .map((filter) => ({
        kind: 'PREDICATE', operator: filter.operator, property: filter.property, value: queryValue(filter)
      }));
    return {
      objectTypeId,
      text: searchText.trim() || undefined,
      where: predicates.length ? { kind: 'GROUP', operator: 'AND', children: predicates } : undefined,
      sort: [{ field: sortField, direction: sortDirection }],
      page: targetPage,
      size: PAGE_SIZE
    };
  }

  function runSearch(targetPage = 0) {
    setSelectedSetId('');
    setPage(targetPage);
    setSelectedObjectKey('');
    setRelationPage(0);
    setTraversalResult(null);
    clearSelection();
    setAppliedQuery(currentQuery(targetPage));
  }

  function resetQuery() {
    setSearchText('');
    setFilters([]);
    setSortField('primaryKey');
    setSortDirection('ASC');
    setAppliedQuery(null);
    setSelectedSetId('');
    setPage(0);
    setSelectedObjectKey('');
    setRelationPage(0);
    setTraversalResult(null);
    clearSelection();
  }

  function selectObjectType(nextObjectTypeId: string) {
    setObjectTypeId(nextObjectTypeId);
    resetQuery();
    setSelectedObjectKey('');
    setRelationPage(0);
    setTraversalResult(null);
  }

  function selectObjectSet(objectSet: ObjectSetSummary) {
    setObjectTypeId(objectSet.objectTypeId);
    setSearchText('');
    setFilters([]);
    setSortField('primaryKey');
    setSortDirection('ASC');
    setAppliedQuery(null);
    setSelectedSetId(objectSet.id);
    setPage(0);
    setSelectedObjectKey('');
    setRelationPage(0);
    setTraversalResult(null);
    clearSelection();
  }

  function changePage(nextPage: number) {
    setPage(nextPage);
    lastToggledIndex.current = -1;
    if (appliedQuery) setAppliedQuery({ ...appliedQuery, page: nextPage });
  }

  function selectObject(nextObjectKey: string) {
    traversalGeneration.current += 1;
    setRelationPage(0);
    setTraversalResult(null);
    setSelectedObjectKey(nextObjectKey);
    setDetailNavStack([{ objectTypeId, objectKey: nextObjectKey, label: '' }]);
  }

  function openNeighbor(nextObjectTypeId: string, nextObjectKey: string) {
    traversalGeneration.current += 1;
    setObjectTypeId(nextObjectTypeId);
    setSelectedSetId('');
    setAppliedQuery(null);
    setSelectedObjectKey(nextObjectKey);
    setRelationPage(0);
    setTraversalResult(null);
    setDetailNavStack((current) => {
      const last = current[current.length - 1];
      if (last && last.objectTypeId === nextObjectTypeId && last.objectKey === nextObjectKey) return current;
      return [...current, { objectTypeId: nextObjectTypeId, objectKey: nextObjectKey, label: '' }];
    });
  }

  function navBack(index: number) {
    const entry = detailNavStack[index];
    if (!entry || index === detailNavStack.length - 1) return;
    traversalGeneration.current += 1;
    setObjectTypeId(entry.objectTypeId);
    setSelectedObjectKey(entry.objectKey);
    setRelationPage(0);
    setTraversalResult(null);
    setDetailNavStack((current) => current.slice(0, index + 1));
  }

  function closeDetail() {
    traversalGeneration.current += 1;
    setSelectedObjectKey('');
    setTraversalResult(null);
    setDetailNavStack([]);
  }

  function clearSelection() {
    setSelectedObjectIds([]);
    lastToggledIndex.current = -1;
  }

  function toggleObject(objectId: string, range: boolean) {
    const items = objectPage?.items ?? [];
    const currentIndex = items.findIndex((item) => item.id === objectId);
    setSelectedObjectIds((current) => {
      const currentSet = new Set(current);
      if (range && lastToggledIndex.current >= 0 && lastToggledIndex.current < items.length) {
        const [from, to] = lastToggledIndex.current <= currentIndex
          ? [lastToggledIndex.current, currentIndex]
          : [currentIndex, lastToggledIndex.current];
        for (let index = from; index <= to; index += 1) currentSet.add(items[index].id);
        return [...currentSet];
      }
      if (currentSet.has(objectId)) currentSet.delete(objectId);
      else currentSet.add(objectId);
      return [...currentSet];
    });
    lastToggledIndex.current = currentIndex >= 0 ? currentIndex : -1;
  }

  function toggleAllObjects(checked: boolean) {
    const items = objectPage?.items ?? [];
    setSelectedObjectIds((current) => {
      const currentSet = new Set(current);
      items.forEach((item) => {
        if (checked) currentSet.add(item.id);
        else currentSet.delete(item.id);
      });
      return [...currentSet];
    });
    lastToggledIndex.current = -1;
  }

  if (!canExplore) {
    return (
      <section className="page-stack object-explorer-page">
        <h2>对象浏览器</h2>
        <EmptyState title="当前角色无权浏览对象" description="需要 OBJECT_EXPLORE 项目权限。" />
      </section>
    );
  }

  // 对象类型下拉按 me 简档过滤 DENY 类型(UX 层;后端对被拒类型 404 兜底)。
  const allTypeRows = objectTypes.data ?? [];
  const typeRows = meProfile.data
    ? allTypeRows.filter((type) => !meProfile.data?.objectTypeDenyIds?.includes(type.id))
    : allTypeRows;
  const normalizedTypeFilter = typeFilter.trim().toLowerCase();
  const filteredTypeRows = normalizedTypeFilter
    ? typeRows.filter((type) =>
      type.name.toLowerCase().includes(normalizedTypeFilter)
      || type.code.toLowerCase().includes(normalizedTypeFilter)
      || (type.primaryKeyProperty ?? '').toLowerCase().includes(normalizedTypeFilter))
    : typeRows;
  const hasSelectedType = Boolean(objectTypeId);
  const objectPage = selectedSetId ? resolvedSet.data : appliedQuery ? searchedObjects.data : objects.data;
  const objectsLoading = selectedSetId ? resolvedSet.isLoading : appliedQuery ? searchedObjects.isLoading : objects.isLoading;
  const selectedIdSet = new Set(selectedObjectIds);
  const hasSelectionOnPage = (objectPage?.items ?? []).some((item) => selectedIdSet.has(item.id));
  const executeTargets = selectedObjectIds.length > 0
    ? selectedObjectIds
    : (objectPage?.items ?? []).map((item) => item.id);
  const singleSelectedObject = selectedObjectIds.length === 1
    ? (objectPage?.items ?? []).find((item) => item.id === selectedObjectIds[0])
    : undefined;

  function formatTypeStatus(status?: string) {
    if (status === 'ACTIVE') return { label: '运行时就绪', className: 'pill pill-success' };
    if (status === 'DRAFT') return { label: '草稿', className: 'pill pill-neutral' };
    return { label: status ?? '未知', className: 'pill pill-neutral' };
  }

  const savedSetsSection = !hasSelectedType && visibleSets.length > 0 ? (
    <section className="object-launcher-sets" aria-label="我的对象集">
      <div className="object-launcher-sets-head">
        <span className="section-title">
          <Layers size={14} aria-hidden="true" />
          <span>我的对象集</span>
          <span className="object-set-count-pill mono">{visibleSets.length}</span>
        </span>
      </div>
      <SavedObjectSetList
        objectSets={visibleSets}
        selectedSetId={selectedSetId}
        onSetSelect={selectObjectSet}
        onSetDeleteRequest={setPendingDeleteSet}
      />
    </section>
  ) : null;

  return (
    <section className="object-explorer-page" aria-label="对象探索器">
      <div className={`object-set-shell${hasSelectedType ? '' : ' launcher-mode'}${hasSelectedType && contextCollapsed ? ' detail-pane-collapsed' : ''}`}>
        <section className="object-set-main" aria-label="对象探索结果">
      {hasSelectedType && (
        <ObjectScopeBar
          objectTypes={typeRows}
          objectSets={visibleSets}
          selectedObjectTypeId={objectTypeId}
          selectedSetId={selectedSetId}
          resultCount={objectPage?.totalElements ?? 0}
          loading={objectsLoading}
          onBackToTypes={() => selectObjectType('')}
          onObjectTypeChange={selectObjectType}
          onSetSelect={selectObjectSet}
          onSetClear={() => {
            setSelectedSetId('');
            setPage(0);
            setSelectedObjectKey('');
            setRelationPage(0);
            setTraversalResult(null);
            clearSelection();
          }}
          onSetDeleteRequest={setPendingDeleteSet}
        />
      )}

          {objectTypeId && (
            <ObjectQueryPanel
              searchText={searchText}
              sortField={sortField}
              sortDirection={sortDirection}
              filters={filters}
              properties={propertyRows}
              disabled={properties.isLoading}
              resultCount={objectPage?.totalElements ?? 0}
              onSearchTextChange={setSearchText}
              onSortFieldChange={setSortField}
              onSortDirectionChange={setSortDirection}
              onAddFilter={() => {
                setFilters((current) => [...current, { id: nextFilterId, property: propertyRows[0]?.code ?? '', operator: 'EQ', value: '' }]);
                setNextFilterId((current) => current + 1);
              }}
              onFilterChange={(id, patch) => setFilters((current) => current.map((filter) => filter.id === id ? { ...filter, ...patch } : filter))}
              onFilterRemove={(id) => setFilters((current) => current.filter((filter) => filter.id !== id))}
              onRunQuery={() => runSearch(0)}
              onClear={resetQuery}
              onSave={setSaveMode}
            />
          )}

          {objectTypeId && (canExplore && (hasPermission(permissions, 'ACTION_EXECUTE') || hasPermission(permissions, 'ANALYTICS_READ') || canMarkObjects)) && (
            <div className={`object-explorer-command-strip${selectedObjectIds.length > 0 ? ' has-selection' : ''}`}>
              {canExplore && (hasPermission(permissions, 'ACTION_EXECUTE') || hasPermission(permissions, 'ANALYTICS_READ')) && (
                <div className="object-explorer-action-bar">
                  <Button
                    type="button"
                    variant="secondary"
                    size="sm"
                    disabled={!objectTypeId || objectPage?.totalElements === undefined || sendToAnalysis.isPending}
                    onClick={() => projectId && sendToAnalysis.mutate({ projectId })}
                  >
                    <BarChart3 size={16} />发送到高级分析
                  </Button>
                  <Button
                    type="button"
                    variant="primary"
                    size="sm"
                    disabled={!hasPermission(permissions, 'ACTION_EXECUTE') || (!objectPage?.items?.length && selectedObjectIds.length === 0)}
                    onClick={() => setExecuteOpen(true)}
                  >
                    执行动作
                  </Button>
                  {selectedObjectIds.length > 0 ? (
                    <>
                      <span className="muted small">
                        已选 {selectedObjectIds.length} 个对象{hasSelectionOnPage ? '（含当页）' : ''}，仅对选中对象执行
                      </span>
                      <Button type="button" variant="ghost" size="sm" onClick={clearSelection}>清除选择</Button>
                    </>
                  ) : (
                    <span className="muted small">
                      对当前{selectedSetId ? '对象集' : appliedQuery ? '查询结果' : '全部对象'}的 {objectPage?.items?.length ?? 0} 个对象批量执行，勾选可指定对象
                    </span>
                  )}
                </div>
              )}

              {canExplore && canMarkObjects && (
                <div className="object-explorer-marking-bar">
                  <Button
                    type="button"
                    variant="secondary"
                    size="sm"
                    disabled={selectedObjectIds.length === 0 || markingPending}
                    onClick={() => { setMarkingId(''); setMarkingReason(''); setMarkingMode('APPLY'); }}
                  >
                    打标
                  </Button>
                  <Button
                    type="button"
                    variant="secondary"
                    size="sm"
                    disabled={selectedObjectIds.length === 0 || markingPending}
                    onClick={() => { setMarkingId(''); setMarkingReason(''); setMarkingMode('REMOVE'); }}
                  >
                    撤标
                  </Button>
                  <span className="muted small">勾选对象后可批量打标 / 撤标安全标记（需要成员管理权限）</span>
                </div>
              )}
        </div>
      )}

      {objectTypes.isLoading ? <p className="muted">正在加载对象类型...</p> : !objectTypeId && typeRows.length > 0 ? (
        <div className="object-explorer-launcher">
          <div className="object-launcher-hero">
            <div className="object-launcher-hero-glow" aria-hidden="true" />
            <div className="object-launcher-hero-row">
              <div className="object-launcher-hero-copy">
                <span className="object-launcher-badge mono">
                  <Sparkles size={13} aria-hidden="true" />
                  UNIFIED OBJECT RUNTIME
                </span>
                <h2>选择对象类型开始探索</h2>
                <p>按对象类型读取统一运行时实例，支持组合筛选、对象集沉淀与 360° 关系穿透。</p>
              </div>
              <div className="object-launcher-toolbar">
                <div className="object-launcher-search">
                  <Search size={15} aria-hidden="true" />
                  <input
                    className="input"
                    aria-label="筛选对象类型"
                    placeholder="搜索类型名称、编码或主键..."
                    value={typeFilter}
                    onChange={(event) => setTypeFilter(event.target.value)}
                  />
                  {typeFilter && (
                    <button
                      type="button"
                      className="object-launcher-search-clear"
                      aria-label="清空对象类型筛选"
                      onClick={() => setTypeFilter('')}
                    >
                      <X size={14} aria-hidden="true" />
                    </button>
                  )}
                </div>
                <span className="object-launcher-count mono">共 {typeRows.length} 个类型</span>
              </div>
            </div>
          </div>
          {savedSetsSection}
          {filteredTypeRows.length > 0 ? (
            <div className="object-launcher-grid">
              {filteredTypeRows.map((type) => {
                const statusBadge = formatTypeStatus(type.status);
                return (
                  <button
                    key={type.id}
                    type="button"
                    className="object-launcher-card"
                    onClick={() => selectObjectType(type.id)}
                  >
                    <div className="object-launcher-card-head">
                      <span className="object-launcher-card-title">
                        <span className="object-semantic-dot" aria-hidden="true" />
                        <strong>{type.name}</strong>
                      </span>
                      <span className={statusBadge.className}>{statusBadge.label}</span>
                    </div>
                    <div className="object-launcher-card-code mono">
                      <Box size={13} aria-hidden="true" />
                      <span>{type.code}</span>
                    </div>
                    <div className="object-launcher-card-foot">
                      <span className="object-launcher-pk mono">PK: {type.primaryKeyProperty ?? '-'}</span>
                      <span className="object-launcher-go">
                        进入探索 <ArrowRight size={13} aria-hidden="true" />
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          ) : (
            <EmptyState
              title="没有匹配的对象类型"
              description="请尝试调整搜索关键词，或清空筛选查看全部对象类型。"
            />
          )}
        </div>
      ) : (
        <>
          {savedSetsSection}
          <ObjectResultTable
            objectPage={objectPage}
            properties={propertyRows}
            selectedObjectKey={selectedObjectKey}
            selectedObjectIds={selectedObjectIds}
            selectionEnabled={hasPermission(permissions, 'ACTION_EXECUTE') || canMarkObjects}
            page={page}
            loading={objectsLoading}
            hasObjectType={Boolean(objectTypeId)}
            hasObjectTypes={typeRows.length > 0}
            onSelectObject={selectObject}
            onToggleObject={toggleObject}
            onToggleAllObjects={toggleAllObjects}
            onPageChange={changePage}
          />
        </>
      )}

        </section>
        {hasSelectedType && (
          <ObjectContextPanel
            collapsed={contextCollapsed}
            selectedTypeName={typeRows.find((type) => type.id === objectTypeId)?.name}
            selectedType={typeRows.find((type) => type.id === objectTypeId)}
            propertyCount={propertyRows.length}
            selectedSet={visibleSets.find((objectSet) => objectSet.id === selectedSetId)}
            searchText={searchText}
            filters={filters}
            sortField={sortField}
            sortDirection={sortDirection}
            onToggle={() => setContextCollapsed((current) => !current)}
          />
        )}
      </div>

      <ObjectDetailModal
        open={Boolean(selectedObjectKey)}
        navStack={detailNavStack}
        selectedTypeName={typeRows.find((type) => type.id === objectTypeId)?.name}
        detail={detail.data}
        detailLoading={detail.isLoading}
        lineage={lineage.data}
        lineageLoading={lineage.isLoading}
        links={links.data}
        linksLoading={links.isLoading}
        linkTypes={linkTypes.data ?? []}
        objectTypes={typeRows}
        relationPage={relationPage}
        traversalDepth={traversalDepth}
        traversalResult={traversalResult}
        traversalPending={traversePendingForProject}
        graphMode={graphMode}
        onGraphModeChange={setGraphMode}
        onRelationPageChange={setRelationPage}
        onTraversalDepthChange={setTraversalDepth}
        onTraverse={() => projectId && selectedObjectKey && traverse.mutate({ projectId, objectTypeId, objectKey: selectedObjectKey, depth: traversalDepth, generation: traversalGeneration.current })}
        onNavigate={openNeighbor}
        onNavBack={navBack}
        onClose={closeDetail}
        projectId={projectId}
      />

      <Modal
        open={Boolean(saveMode)}
        icon={<Save size={17} />}
        eyebrow="OBJECT SET · 保存对象集"
        title={saveMode === 'STATIC' ? '保存静态对象集' : '保存动态对象集'}
        onClose={() => { if (!createPendingForProject) setSaveMode(''); }}
        footer={
          <>
            <Button variant="secondary" disabled={createPendingForProject} onClick={() => setSaveMode('')}>取消</Button>
            <Button variant="primary" disabled={!setName.trim() || createPendingForProject} onClick={() => saveMode && projectId && createSet.mutate({ projectId, mode: saveMode, name: setName, visibility: setVisibility, query: currentQuery(0) })}>
              <Save size={16} />保存
            </Button>
          </>
        }
      >
        <div className="object-set-dialog">
          <TextField label="对象集名称" value={setName} maxLength={255} onChange={(event) => setSetName(event.target.value)} />
          <SelectField label="可见范围" value={setVisibility} onChange={(event) => setSetVisibility(event.target.value as 'PRIVATE' | 'PROJECT')}>
            <option value="PRIVATE">仅自己</option><option value="PROJECT">项目成员</option>
          </SelectField>
        </div>
      </Modal>
      <ConfirmModal
        open={Boolean(pendingDeleteSet)}
        tone="danger"
        eyebrow="DANGER ACTION · 移除对象集"
        title="删除对象集"
        subtitle="移除保存的对象集快照，不会影响底层对象实例。"
        description={pendingDeleteSet ? `确定删除“${pendingDeleteSet.name}”吗？删除后无法恢复。` : undefined}
        confirmLabel="确认删除"
        isPending={deletePendingForProject}
        onConfirm={() => {
          if (pendingDeleteSet && projectId) deleteSet.mutate({ projectId, id: pendingDeleteSet.id });
        }}
        onClose={() => {
          if (!deletePendingForProject) setPendingDeleteSet(null);
        }}
      />

      <Modal
        open={Boolean(markingMode)}
        icon={<Tag size={17} />}
        eyebrow="SECURITY MARKING · 对象打标"
        title={markingMode === 'REMOVE' ? '对象撤标' : '对象打标'}
        onClose={() => { if (!markingPending) setMarkingMode(''); }}
        footer={
          <>
            <Button variant="secondary" disabled={markingPending} onClick={() => setMarkingMode('')}>取消</Button>
            <Button
              variant="primary"
              disabled={!markingId || markingPending}
              onClick={() => submitMarking(markingId, markingReason)}
            >
              {markingPending ? '提交中…' : markingMode === 'REMOVE' ? '确认撤标' : '确认打标'}
            </Button>
          </>
        }
      >
        <div className="object-set-dialog">
          <p className="hint">将对已勾选的 {selectedObjectIds.length} 个对象{markingMode === 'REMOVE' ? '移除' : '应用'}安全标记。</p>
          <SelectField
            label="安全标记"
            value={markingId}
            onChange={(event) => setMarkingId(event.target.value)}
          >
            <option value="">请选择…</option>
            {(markings.data ?? []).map((marking) => (
              <option key={marking.id} value={marking.id}>{marking.name}</option>
            ))}
          </SelectField>
          <TextField
            label="原因（可选）"
            value={markingReason}
            maxLength={200}
            onChange={(event) => setMarkingReason(event.target.value)}
          />
        </div>
      </Modal>

      {executeOpen && objectTypeId && projectId && (
        <ExecuteActionModal
          projectId={projectId}
          objectTypeId={objectTypeId}
          detail={singleSelectedObject}
          targetObjectIds={executeTargets}
          meProfile={meProfile.data}
          targetScopeLabel={
            selectedObjectIds.length > 0
              ? `已选择 ${selectedObjectIds.length} 个对象（跨页累计）`
              : selectedSetId
                ? `对象集「${visibleSets.find((objectSet) => objectSet.id === selectedSetId)?.name ?? ''}」当前页 ${objectPage?.items?.length ?? 0} 个对象`
                : appliedQuery
                  ? `当前查询结果第 ${page + 1} 页 ${objectPage?.items?.length ?? 0} 个对象`
                  : `全部对象第 ${page + 1} 页 ${objectPage?.items?.length ?? 0} 个对象`
          }
          onClose={() => setExecuteOpen(false)}
        />
      )}
    </section>
  );
}

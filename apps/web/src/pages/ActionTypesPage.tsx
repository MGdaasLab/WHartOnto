import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  Activity,
  AlertTriangle,
  ArrowDown,
  ArrowRight,
  CheckCircle2,
  Clock,
  Pencil,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  Trash2,
  Webhook,
  Zap
} from 'lucide-react';
import { api } from '../api/client';
import { hasPermission } from '../api/permissions';
import {
  useActionRun,
  useActionRuns,
  useActionTypes,
  useRetryActionSideEffect,
  useRevertActionRun,
  useSaveActionType,
  useSetActionTypeStatus
} from '../api/hooks';
import type {
  ActionParameterDefinition,
  ActionPrecondition,
  ActionPropertyRule,
  ActionRunSummary,
  ActionSideEffectSummary,
  ActionTypeSummary,
  ActionWebhookSideEffect,
  OntologyObjectType,
  OntologyProperty,
  ProjectPermission,
  SaveActionTypeRequest
} from '../api/types';
import { Button, EmptyState, Modal, Select, SelectField, TextAreaField, TextField } from '../components/ui';

type EditorTab = 'basic' | 'params' | 'rules' | 'effects';

interface EditorParameter extends ActionParameterDefinition {
  _key: string;
  /** Raw comma-separated text while editing; parsed into enumValues on submit. */
  _enumText?: string;
}

interface EditorState {
  id?: string;
  code: string;
  name: string;
  description: string;
  targetObjectTypeId: string;
  status: 'ENABLED' | 'DISABLED';
  parameters: EditorParameter[];
  propertyRules: (ActionPropertyRule & { _key: string })[];
  preconditions: (ActionPrecondition & { _key: string })[];
  webhooks: (ActionWebhookSideEffect & { _key: string })[];
}

const newKey = () => Math.random().toString(36).slice(2, 10);

function emptyEditor(): EditorState {
  return {
    code: '',
    name: '',
    description: '',
    targetObjectTypeId: '',
    status: 'ENABLED',
    parameters: [],
    propertyRules: [],
    preconditions: [],
    webhooks: []
  };
}

function editorFromType(type: ActionTypeSummary): EditorState {
  return {
    id: type.id,
    code: type.code,
    name: type.name,
    description: type.description ?? '',
    targetObjectTypeId: type.targetObjectTypeId,
    status: type.status,
    parameters: type.parameters.map((p) => ({ ...p, _key: newKey() })),
    propertyRules: type.propertyRules.map((r) => ({ ...r, _key: newKey() })),
    preconditions: type.preconditions.map((c) => ({ ...c, _key: newKey() })),
    webhooks: type.webhooks.map((w) => ({ ...w, _key: newKey() }))
  };
}

const PAGE_SIZE = 20;

const OP_LABELS: Record<ActionPrecondition['operator'], string> = {
  EQ: '=',
  NE: '≠',
  NOT_NULL: '非空'
};

function ruleSourceSummary(rule: ActionPropertyRule): string {
  switch (rule.valueSource) {
    case 'PARAM':
      return `参数 ${rule.paramName || '—'}`;
    case 'STATIC':
      return `常量 "${rule.staticValue ?? ''}"`;
    case 'CURRENT_USER':
      return '当前执行人';
    case 'SUBMIT_TIME':
      return '执行时间戳';
  }
}

function SearchBox({ label, placeholder, value, onChange, onSubmit }: {
  label: string; placeholder: string; value: string; onChange: (v: string) => void; onSubmit: () => void;
}) {
  return (
    <div className="query-search-input action-list-search">
      <Search size={16} aria-hidden="true" />
      <input
        className="input"
        aria-label={label}
        value={value}
        placeholder={placeholder}
        onChange={(e) => onChange(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === 'Enter') onSubmit();
        }}
      />
      {value && (
        <button type="button" className="action-search-clear" aria-label="清空搜索" onClick={() => onChange('')}>×</button>
      )}
    </div>
  );
}

function Pager({ ariaLabel, page, totalPages, onPageChange }: {
  ariaLabel: string; page: number; totalPages: number; onPageChange: (p: number) => void;
}) {
  if (totalPages <= 1) return null;
  return (
    <div className="object-pagination" aria-label={ariaLabel}>
      <Button variant="secondary" disabled={page === 0} onClick={() => onPageChange(page - 1)}>上一页</Button>
      <span>第 {page + 1} / {totalPages} 页</span>
      <Button variant="secondary" disabled={page + 1 >= totalPages} onClick={() => onPageChange(page + 1)}>下一页</Button>
    </div>
  );
}

function runStatusBadgeClass(status: ActionRunSummary['status']): string {
  if (status === 'SUCCEEDED') return 'status-ok';
  if (status === 'FAILED') return 'status-fail';
  return 'status-warn';
}

function effectStatusBadgeClass(status: ActionSideEffectSummary['status']): string {
  if (status === 'DISPATCHED') return 'status-ok';
  if (status === 'DEAD' || status === 'REJECTED') return 'status-fail';
  return 'status-warn';
}

export function ActionTypesPage({ projectId, permissions }: { projectId?: string; permissions?: ProjectPermission[] }) {
  const [pageTab, setPageTab] = useState<'types' | 'runs'>('types');
  const [selectedActionId, setSelectedActionId] = useState<string>();
  const [selectedRunId, setSelectedRunId] = useState<string>();
  const [runStatusFilter, setRunStatusFilter] = useState<'ALL' | 'SUCCEEDED' | 'ISSUE' | 'REVERTED'>('ALL');
  const [runActionError, setRunActionError] = useState<string>();
  const [editor, setEditor] = useState<EditorState>();
  const [editorTab, setEditorTab] = useState<EditorTab>('basic');
  const [formError, setFormError] = useState<string>();
  const [typeSearch, setTypeSearch] = useState('');
  const [appliedTypeSearch, setAppliedTypeSearch] = useState('');
  const [typeObjectTypeId, setTypeObjectTypeId] = useState('');
  const [typeStatus, setTypeStatus] = useState<'ALL' | 'ENABLED'>('ALL');
  const [typePage, setTypePage] = useState(0);
  const [runSearch, setRunSearch] = useState('');
  const [appliedRunSearch, setAppliedRunSearch] = useState('');
  const [runPage, setRunPage] = useState(0);
  const typeSearchTimer = useRef<number | undefined>(undefined);
  const runSearchTimer = useRef<number | undefined>(undefined);
  // 防抖 effect 挂载时不该跑一次，否则 300ms 后会把页码重置回第 1 页
  const typeSearchInitialized = useRef(false);
  const runSearchInitialized = useRef(false);

  useEffect(() => {
    if (!typeSearchInitialized.current) {
      typeSearchInitialized.current = true;
      return;
    }
    window.clearTimeout(typeSearchTimer.current);
    typeSearchTimer.current = window.setTimeout(() => {
      setAppliedTypeSearch(typeSearch.trim());
      setTypePage(0);
    }, 300);
    return () => window.clearTimeout(typeSearchTimer.current);
  }, [typeSearch]);

  useEffect(() => {
    if (!runSearchInitialized.current) {
      runSearchInitialized.current = true;
      return;
    }
    window.clearTimeout(runSearchTimer.current);
    runSearchTimer.current = window.setTimeout(() => {
      setAppliedRunSearch(runSearch.trim());
      setRunPage(0);
    }, 300);
    return () => window.clearTimeout(runSearchTimer.current);
  }, [runSearch]);

  const actionTypes = useActionTypes(projectId, {
    q: appliedTypeSearch || undefined,
    targetObjectTypeId: typeObjectTypeId || undefined,
    enabledOnly: typeStatus === 'ENABLED' ? true : undefined,
    page: typePage,
    size: PAGE_SIZE
  });
  const actionRuns = useActionRuns(projectId, { q: appliedRunSearch || undefined, page: runPage, size: PAGE_SIZE });
  const saveType = useSaveActionType(projectId);
  const setStatus = useSetActionTypeStatus(projectId);
  const revertRun = useRevertActionRun(projectId);
  const retryEffect = useRetryActionSideEffect(projectId);
  const objectTypes = useQuery({
    queryKey: ['object-types', projectId],
    queryFn: () => api.objectTypes(projectId!),
    enabled: Boolean(projectId)
  });
  const canDefine = hasPermission(permissions, 'ACTION_DEFINE');
  const canExecute = hasPermission(permissions, 'ACTION_EXECUTE');
  const items = actionTypes.data?.items ?? [];
  const runItems = actionRuns.data?.items ?? [];
  const typeTotal = actionTypes.data?.totalElements ?? 0;
  const runTotal = actionRuns.data?.totalElements ?? 0;

  const filteredRunItems = runItems.filter((run) => {
    if (runStatusFilter === 'SUCCEEDED') return run.status === 'SUCCEEDED' && !run.reverted;
    if (runStatusFilter === 'ISSUE') return run.status === 'FAILED' || run.status === 'PARTIAL' || run.failed > 0;
    if (runStatusFilter === 'REVERTED') return run.reverted;
    return true;
  });
  const activeRun = filteredRunItems.find((run) => run.id === selectedRunId) ?? filteredRunItems[0];
  const selectedRunDetail = useActionRun(projectId, pageTab === 'runs' ? activeRun?.id : undefined);
  const runDetail: ActionRunSummary | undefined = (
    selectedRunDetail.data
      && typeof selectedRunDetail.data === 'object'
      && 'id' in selectedRunDetail.data
      && selectedRunDetail.data.id === activeRun?.id
      ? selectedRunDetail.data
      : activeRun
  );
  const typeRows = objectTypes.data ?? [];
  const typeName = (typeId: string) => typeRows.find((ot) => ot.id === typeId)?.name;

  const applyTypeSearch = () => {
    window.clearTimeout(typeSearchTimer.current);
    window.clearTimeout(runSearchTimer.current);
    setAppliedTypeSearch(typeSearch.trim());
    setTypePage(0);
  };

  const applyRunSearch = () => {
    window.clearTimeout(typeSearchTimer.current);
    window.clearTimeout(runSearchTimer.current);
    setAppliedRunSearch(runSearch.trim());
    setRunPage(0);
  };

  const hasTypeFilters = Boolean(appliedTypeSearch || typeObjectTypeId || typeStatus !== 'ALL');

  const resetTypeFilters = () => {
    window.clearTimeout(typeSearchTimer.current);
    setTypeSearch('');
    setAppliedTypeSearch('');
    setTypeObjectTypeId('');
    setTypeStatus('ALL');
    setTypePage(0);
  };

  const update = (patch: Partial<EditorState>) => setEditor((prev) => (prev ? { ...prev, ...patch } : prev));

  const submit = () => {
    if (!editor) return;
    setFormError(undefined);
    if (!editor.name.trim() || !editor.code.trim() || !editor.targetObjectTypeId) {
      setFormError('名称、标识、目标对象类型必填');
      setEditorTab('basic');
      return;
    }
    if (!editor.propertyRules.length && !editor.webhooks.filter((w) => w.url).length) {
      setFormError('至少需要定义一条规则（修改对象的属性修改或 Webhook）');
      setEditorTab('effects');
      return;
    }
    const declared = new Set(editor.parameters.map((p) => p.name).filter(Boolean));
    const badParam = editor.propertyRules.find((r) => r.valueSource === 'PARAM' && !declared.has(r.paramName ?? ''));
    if (badParam) {
      setFormError(`属性「${badParam.propertyCode}」引用了未声明的参数`);
      setEditorTab('effects');
      return;
    }
    const body: SaveActionTypeRequest & { id?: string } = {
      id: editor.id,
      code: editor.code.trim(),
      name: editor.name.trim(),
      description: editor.description.trim() || undefined,
      targetObjectTypeId: editor.targetObjectTypeId,
      status: editor.status,
      parameters: editor.parameters
        .filter((p) => p.name.trim())
        .map(({ _key, _enumText, ...rest }) => ({
          ...rest,
          enumValues:
            rest.type === 'enum'
              ? (_enumText ?? (rest.enumValues ?? []).join(','))
                .split(',')
                .map((s) => s.trim())
                .filter(Boolean)
              : undefined
        })),
      propertyRules: editor.propertyRules
        .filter((r) => r.propertyCode)
        .map(({ _key, ...rest }) => rest),
      preconditions: editor.preconditions
        .filter((c) => c.propertyCode)
        .map(({ _key, ...rest }) => rest),
      webhooks: editor.webhooks
        .filter((w) => w.url)
        .map(({ _key, ...rest }) => rest)
    };
    saveType.mutate(body, {
      onSuccess: () => setEditor(undefined),
      onError: (error) => setFormError((error as Error).message)
    });
  };

  const activeAction = items.find((item) => item.id === selectedActionId) ?? items[0];
  const enabledCount = items.filter((item) => item.status === 'ENABLED').length;
  const runSucceededCount = runItems.filter((run) => run.status === 'SUCCEEDED' && !run.reverted).length;
  const runIssueCount = runItems.filter((run) => run.status === 'FAILED' || run.status === 'PARTIAL' || run.failed > 0).length;
  const runEffectCount = runItems.reduce((sum, run) => sum + run.sideEffects.length, 0);

  const runDetailAppliedEdits = runDetail
    ? runDetail.objectResults.reduce((sum, item) => sum + item.appliedEditCount, 0)
    : 0;
  const runDetailRevertable = Boolean(
    runDetail
    && !runDetail.reverted
    && (runDetail.status === 'SUCCEEDED' || runDetail.status === 'PARTIAL')
    && (runDetail.objectResults.some((item) => item.appliedEditCount > 0) || runDetail.succeeded > 0)
  );

  return (
    <section className="page-stack action-studio-page">
      <div className="action-hero surface-card">
        <div className="action-hero-glow" aria-hidden="true" />
        <div className="action-hero-top">
          <div className="action-hero-copy">
            <span className="action-hero-badge mono">
              <Zap size={12} aria-hidden="true" />
              ACTION &amp; RULE ENGINE
            </span>
            <h2>动作与规则编排工作台</h2>
            <p>统一管理动作定义流水线与运行审计记录，实时追踪逐对象生效结果、Webhook 投递与撤销操作。</p>
          </div>
          <div className="action-hero-actions">
            {pageTab === 'runs' && (
              <Button
                variant="secondary"
                onClick={() => void actionRuns.refetch()}
                disabled={actionRuns.isFetching}
              >
                <RefreshCw size={14} aria-hidden="true" />
                {actionRuns.isFetching ? '刷新中…' : '刷新记录'}
              </Button>
            )}
            {canDefine && (
              <Button
                variant="primary"
                onClick={() => {
                  setEditor(emptyEditor());
                  setEditorTab('basic');
                  setFormError(undefined);
                }}
              >
                + 新建动作
              </Button>
            )}
          </div>
        </div>

        <div className="action-hero-footer">
          <div className="action-segmented-tabs" role="tablist" aria-label="动作管理视图">
            <button
              type="button"
              role="tab"
              aria-selected={pageTab === 'types'}
              className={`action-seg-tab${pageTab === 'types' ? ' active' : ''}`}
              onClick={() => setPageTab('types')}
            >
              <Zap size={13} aria-hidden="true" />
              <span>动作类型</span>
              <span className="count-chip">{typeTotal}</span>
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={pageTab === 'runs'}
              className={`action-seg-tab${pageTab === 'runs' ? ' active' : ''}`}
              onClick={() => setPageTab('runs')}
            >
              <Activity size={13} aria-hidden="true" />
              <span>运行历史</span>
              <span className="count-chip">{runTotal}</span>
            </button>
          </div>

          <div className="action-hero-telemetry mono">
            {pageTab === 'types' ? (
              <>
                <span className="action-telemetry-pill is-ok">已启用 {enabledCount} / {items.length}</span>
                <span className="action-telemetry-pill">共 {typeTotal} 条定义</span>
              </>
            ) : (
              <>
                <span className="action-telemetry-pill is-ok">当页成功 {runSucceededCount}</span>
                {runIssueCount > 0 && <span className="action-telemetry-pill is-warn">异常 {runIssueCount}</span>}
                <span className="action-telemetry-pill">副作用投递 {runEffectCount}</span>
                <span className="action-telemetry-pill">累计 {runTotal} 次运行</span>
              </>
            )}
          </div>
        </div>
      </div>

      {pageTab === 'types' && (
        <div className="action-studio-grid">
          <aside className="surface-card action-master-panel" aria-label="动作类型清单">
            <div className="action-master-head">
              <div>
                <h3>动作与自动化规则清单</h3>
                <span className="muted small">点击左侧动作查看右栏三段式执行流水线</span>
              </div>
              <span className="action-enabled-counter mono">{enabledCount} / {items.length} 当页已启用</span>
            </div>

            <div className="action-master-filters">
              <SearchBox
                label="搜索动作类型"
                placeholder="搜索名称 / 标识 / 描述"
                value={typeSearch}
                onChange={setTypeSearch}
                onSubmit={applyTypeSearch}
              />
              <div className="action-filter-row">
                <Select
                  className="select filter-select"
                  aria-label="目标对象类型"
                  value={typeObjectTypeId}
                  onChange={(event) => {
                    setTypePage(0);
                    setTypeObjectTypeId(event.target.value);
                  }}
                >
                  <option value="">全部对象类型</option>
                  {typeRows.map((objectType) => (
                    <option key={objectType.id} value={objectType.id}>{objectType.name}</option>
                  ))}
                </Select>
                <Select
                  className="select filter-select"
                  aria-label="状态"
                  value={typeStatus}
                  onChange={(event) => {
                    setTypePage(0);
                    setTypeStatus(event.target.value as 'ALL' | 'ENABLED');
                  }}
                >
                  <option value="ALL">全部状态</option>
                  <option value="ENABLED">仅启用</option>
                </Select>
                {hasTypeFilters && (
                  <Button variant="ghost" size="sm" onClick={resetTypeFilters}>重置</Button>
                )}
              </div>
            </div>

            <div className="action-master-list">
              {actionTypes.isLoading ? (
                <p className="muted action-list-status">正在加载动作类型…</p>
              ) : items.length === 0 ? (
                <div className="table-empty">
                  <strong>还没有动作类型</strong>
                  <span className="muted">定义动作类型后，分析人员可以在对象探索器中对对象执行动作。</span>
                </div>
              ) : (
                items.map((type) => {
                  const isSelected = activeAction?.id === type.id;
                  const isEnabled = type.status === 'ENABLED';
                  const ruleCount = type.propertyRules.length + type.webhooks.length;
                  return (
                    <div
                      key={type.id}
                      className={`action-master-card${isSelected ? ' is-selected' : ''}${isEnabled ? '' : ' is-disabled'}`}
                    >
                      <div className="action-master-card-top">
                        <button
                          type="button"
                          className="action-master-select"
                          aria-pressed={isSelected}
                          onClick={() => setSelectedActionId(type.id)}
                        >
                          <span className={`action-row-icon${isEnabled ? '' : ' is-off'}`} aria-hidden="true">
                            <Zap size={14} />
                          </span>
                          <span className="action-name-cell">
                            <strong>{type.name}</strong>
                            <code className="code-inline">{type.code}</code>
                          </span>
                        </button>
                        {canDefine ? (
                          <button
                            type="button"
                            role="switch"
                            aria-checked={isEnabled}
                            aria-label={`${isEnabled ? '停用' : '启用'} ${type.name}`}
                            title={isEnabled ? '点击停用动作' : '点击启用动作'}
                            className="switch-control action-card-switch"
                            disabled={setStatus.isPending}
                            onClick={() =>
                              setStatus.mutate({
                                typeId: type.id,
                                status: isEnabled ? 'DISABLED' : 'ENABLED'
                              })
                            }
                          >
                            <span className="switch-thumb" />
                          </button>
                        ) : (
                          <span className={`status-pill ${isEnabled ? 'status-ok' : 'status-off'}`}>
                            <span className="dot" aria-hidden="true" />
                            {isEnabled ? '启用' : '停用'}
                          </span>
                        )}
                      </div>

                      <div className="action-master-card-foot" onClick={() => setSelectedActionId(type.id)}>
                        <span className="type-icon-cell">
                          <span className="object-semantic-dot" aria-hidden="true" />
                          <span>{typeName(type.targetObjectTypeId) ?? type.targetObjectTypeId}</span>
                        </span>
                        <span className="action-master-metrics mono">
                          <span>参数 {type.parameters.length}</span>
                          <span>守卫 {type.preconditions.length}</span>
                          <span>规则 {ruleCount}</span>
                          <span className="action-ver-tag">v{type.version}</span>
                        </span>
                      </div>
                    </div>
                  );
                })
              )}
            </div>

            <Pager
              ariaLabel="动作类型分页"
              page={typePage}
              totalPages={actionTypes.data?.totalPages ?? 0}
              onPageChange={setTypePage}
            />
          </aside>

          <div className="surface-card action-detail-panel" aria-label="动作执行流水线详情">
            {activeAction ? (
              <>
                <div className="action-detail-head">
                  <div className="action-detail-title-block">
                    <div className="action-detail-badges">
                      <span className={`status-pill ${activeAction.status === 'ENABLED' ? 'status-ok' : 'status-off'}`}>
                        <span className="dot" aria-hidden="true" />
                        {activeAction.status === 'ENABLED' ? '实时生效中' : '已停用'}
                      </span>
                      <span className="count-chip mono">v{activeAction.version}</span>
                      <span className="type-icon-cell">
                        <span className="object-semantic-dot" aria-hidden="true" />
                        <span>{typeName(activeAction.targetObjectTypeId) ?? activeAction.targetObjectTypeId}</span>
                      </span>
                    </div>
                    <h3>{activeAction.name} · 执行流水线</h3>
                    {activeAction.description && (
                      <p className="action-detail-desc">{activeAction.description}</p>
                    )}
                  </div>
                  {canDefine && (
                    <Button
                      variant="primary"
                      size="sm"
                      aria-label={`编辑 ${activeAction.name}`}
                      onClick={() => {
                        setEditor(editorFromType(activeAction));
                        setEditorTab('basic');
                        setFormError(undefined);
                      }}
                    >
                      <Pencil size={13} aria-hidden="true" />
                      编辑定义
                    </Button>
                  )}
                </div>

                <div className="action-pipeline-workbench">
                  <div className="action-stage-card is-params">
                    <div className="action-stage-head">
                      <span className="action-stage-kicker mono">
                        <SlidersHorizontal size={13} aria-hidden="true" />
                        1. PARAMETERS · 输入参数契约
                      </span>
                      <span className="count-chip mono">{activeAction.parameters.length} 项</span>
                    </div>
                    {activeAction.parameters.length > 0 ? (
                      <div className="action-stage-chips">
                        {activeAction.parameters.map((param) => (
                          <div key={param.name} className="action-param-chip">
                            <span className="action-param-name">{param.label || param.name}</span>
                            <code className="code-inline">{param.name}</code>
                            <span className="action-param-meta mono">
                              {param.type}
                              {param.required ? ' · 必填' : ''}
                            </span>
                            {param.type === 'enum' && param.enumValues?.length ? (
                              <span className="action-param-enum mono">[{param.enumValues.join(' / ')}]</span>
                            ) : null}
                          </div>
                        ))}
                      </div>
                    ) : (
                      <p className="action-stage-empty">无外部输入参数（选中目标对象后可直接触发执行）</p>
                    )}
                  </div>

                  <div className="action-stage-connector" aria-hidden="true">
                    <ArrowDown size={15} />
                  </div>

                  <div className="action-stage-card is-guards">
                    <div className="action-stage-head">
                      <span className="action-stage-kicker mono">
                        <ShieldCheck size={13} aria-hidden="true" />
                        2. PRECONDITIONS · 前置守卫条件
                      </span>
                      <span className="count-chip mono">{activeAction.preconditions.length} 条</span>
                    </div>
                    {activeAction.preconditions.length > 0 ? (
                      <div className="action-stage-chips">
                        {activeAction.preconditions.map((cond, idx) => (
                          <span key={`${cond.propertyCode}-${idx}`} className="action-guard-chip mono">
                            <strong>{cond.propertyCode}</strong>
                            <span>{OP_LABELS[cond.operator] ?? cond.operator}</span>
                            {cond.operator !== 'NOT_NULL' && <em>{cond.value || '""'}</em>}
                          </span>
                        ))}
                      </div>
                    ) : (
                      <p className="action-stage-empty">无前置守卫限制（目标集合内的全部选中对象均允许执行）</p>
                    )}
                  </div>

                  <div className="action-stage-connector" aria-hidden="true">
                    <ArrowDown size={15} />
                  </div>

                  <div className="action-stage-card is-effects">
                    <div className="action-stage-head">
                      <span className="action-stage-kicker mono">
                        <Zap size={13} aria-hidden="true" />
                        3. RULES &amp; EFFECTS · 属性修改与副作用投递
                      </span>
                      <span className="pill-row">
                        {activeAction.propertyRules.length > 0 && (
                          <span className="pill pill-info" title="修改对象规则">
                            <Pencil size={11} aria-hidden="true" />
                            修改 {activeAction.propertyRules.length} 属性
                          </span>
                        )}
                        {activeAction.webhooks.length === 1 && (
                          <span className="pill pill-webhook" title="Webhook 规则">
                            <Webhook size={11} aria-hidden="true" />
                            Webhook
                          </span>
                        )}
                        {activeAction.webhooks.length > 1 && (
                          <span className="pill pill-webhook" title="多个 Webhook 规则">
                            <Webhook size={11} aria-hidden="true" />
                            Webhook ×{activeAction.webhooks.length}
                          </span>
                        )}
                        {!activeAction.propertyRules.length && !activeAction.webhooks.length && (
                          <span className="danger">无规则</span>
                        )}
                      </span>
                    </div>

                    {activeAction.propertyRules.length > 0 || activeAction.webhooks.length > 0 ? (
                      <div className="action-effect-list">
                        {activeAction.propertyRules.map((rule, idx) => (
                          <div key={`${rule.propertyCode}-${idx}`} className="action-effect-row is-property">
                            <span className="action-effect-tag mono">PATCH</span>
                            <code className="code-inline">{rule.propertyCode}</code>
                            <ArrowRight size={12} className="muted" aria-hidden="true" />
                            <span className="action-effect-val">{ruleSourceSummary(rule)}</span>
                          </div>
                        ))}
                        {activeAction.webhooks.map((hook, idx) => (
                          <div key={`${hook.url}-${idx}`} className="action-effect-row is-webhook">
                            <span className="action-effect-tag mono">{hook.method}</span>
                            <code className="action-effect-url mono">{hook.url}</code>
                            {hook.event && <span className="count-chip mono">{hook.event}</span>}
                          </div>
                        ))}
                      </div>
                    ) : (
                      <p className="action-stage-empty">尚未配置属性修改或 Webhook 副作用规则</p>
                    )}
                  </div>
                </div>

                <div className="action-detail-footer">
                  <span className="muted small">
                    在「对象探索器」选中「{typeName(activeAction.targetObjectTypeId) ?? activeAction.targetObjectTypeId}」实例后可执行此动作，所有变更与 Webhook 投递均写入审计运行记录。
                  </span>
                  {canDefine && (
                    <Button
                      variant="ghost"
                      size="sm"
                      onClick={() => {
                        setEditor(editorFromType(activeAction));
                        setEditorTab('effects');
                        setFormError(undefined);
                      }}
                    >
                      调整规则 ›
                    </Button>
                  )}
                </div>
              </>
            ) : actionTypes.isLoading ? (
              <p className="muted action-list-status">正在加载执行流水线…</p>
            ) : (
              <div className="action-detail-empty">
                <Zap size={24} aria-hidden="true" />
                <strong>暂无可预览的动作流水线</strong>
                <span className="muted">请调整筛选条件，或点击右上角「+ 新建动作」创建新的动作定义。</span>
              </div>
            )}
          </div>
        </div>
      )}

      {pageTab === 'runs' && (
        <div className="action-studio-grid">
          <aside className="surface-card action-master-panel" aria-label="运行历史清单">
            <div className="action-master-head">
              <div>
                <h3>动作运行审计清单</h3>
                <span className="muted small">点击左侧运行记录追踪逐对象明细与副作用投递</span>
              </div>
              <span className="action-enabled-counter mono">{filteredRunItems.length} / {runItems.length} 条记录</span>
            </div>

            <div className="action-master-filters">
              <div className="action-run-search-row">
                <SearchBox
                  label="搜索运行历史"
                  placeholder="搜索动作 / requestId / 执行人"
                  value={runSearch}
                  onChange={setRunSearch}
                  onSubmit={applyRunSearch}
                />
                <Button
                  variant="secondary"
                  size="sm"
                  onClick={() => void actionRuns.refetch()}
                  disabled={actionRuns.isFetching}
                >
                  <RefreshCw size={13} aria-hidden="true" />
                  {actionRuns.isFetching ? '刷新中…' : '刷新'}
                </Button>
              </div>
              <div className="action-run-filter-pills" role="group" aria-label="运行状态筛选">
                {(
                  [
                    { key: 'ALL', label: '全部' },
                    { key: 'SUCCEEDED', label: '仅成功' },
                    { key: 'ISSUE', label: '部分 / 失败' },
                    { key: 'REVERTED', label: '已撤销' }
                  ] as const
                ).map((opt) => (
                  <button
                    key={opt.key}
                    type="button"
                    aria-pressed={runStatusFilter === opt.key}
                    className={`action-filter-pill${runStatusFilter === opt.key ? ' is-active' : ''}`}
                    onClick={() => setRunStatusFilter(opt.key)}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
            </div>

            <div className="action-master-list">
              {actionRuns.isLoading ? (
                <p className="muted action-list-status">正在加载运行历史…</p>
              ) : filteredRunItems.length === 0 ? (
                <div className="table-empty">
                  <strong>{runItems.length === 0 ? '暂无运行记录' : '当前筛选无匹配运行'}</strong>
                  <span className="muted">
                    {runItems.length === 0
                      ? '在对象探索器中对对象执行动作后，运行会出现在这里。'
                      : '可切换上方状态筛选或清空搜索词查看更多运行记录。'}
                  </span>
                </div>
              ) : (
                filteredRunItems.map((run) => {
                  const isSelected = activeRun?.id === run.id;
                  const successRatio = run.targetCount ? (run.succeeded / run.targetCount) * 100 : 0;
                  const failRatio = run.targetCount ? (run.failed / run.targetCount) * 100 : 0;
                  return (
                    <div
                      key={run.id}
                      className={`action-master-card action-run-card${isSelected ? ' is-selected' : ''}`}
                    >
                      <button
                        type="button"
                        className="action-run-card-hit"
                        aria-pressed={isSelected}
                        onClick={() => {
                          setSelectedRunId(run.id);
                          setRunActionError(undefined);
                        }}
                      >
                        <div className="action-run-card-top">
                          <span className={`action-run-icon ${runStatusBadgeClass(run.status)}`} aria-hidden="true">
                            {run.status === 'SUCCEEDED' ? (
                              <CheckCircle2 size={14} />
                            ) : run.status === 'FAILED' ? (
                              <AlertTriangle size={14} />
                            ) : (
                              <Clock size={14} />
                            )}
                          </span>
                          <span className="action-name-cell">
                            <strong>{run.actionTypeName ?? run.actionTypeId}</strong>
                            <span className="action-run-id-line">
                              <code className="code-inline">#{run.id.slice(0, 8)}</code>
                              <span className="muted small mono">{run.requestId}</span>
                            </span>
                          </span>
                          <span className={`status-pill ${runStatusBadgeClass(run.status)}`}>
                            <span className="dot" aria-hidden="true" />
                            {run.status}
                            {run.reverted ? ' · 已撤销' : ''}
                          </span>
                        </div>

                        <div className="stats-bar" aria-hidden="true">
                          <span className="seg-ok" style={{ width: `${successRatio}%` }} />
                          <span className="seg-fail" style={{ width: `${failRatio}%` }} />
                        </div>

                        <div className="action-run-card-foot">
                          <span className="action-master-metrics mono">
                            <span>成功 {run.succeeded} / 失败 {run.failed}</span>
                            <span>{run.targetCount} 对象</span>
                            {run.sideEffects.length > 0 && (
                              <span className="action-ver-tag">Webhook ×{run.sideEffects.length}</span>
                            )}
                          </span>
                          {run.startedAt && <span className="muted small mono">{run.startedAt}</span>}
                        </div>
                      </button>
                    </div>
                  );
                })
              )}
            </div>

            <Pager
              ariaLabel="运行历史分页"
              page={runPage}
              totalPages={actionRuns.data?.totalPages ?? 0}
              onPageChange={setRunPage}
            />
          </aside>

          <div className="surface-card action-detail-panel" aria-label="运行执行审计详情">
            {runDetail ? (
              <>
                <div className="action-detail-head">
                  <div className="action-detail-title-block">
                    <div className="action-detail-badges">
                      <span className={`status-pill ${runStatusBadgeClass(runDetail.status)}`}>
                        <span className="dot" aria-hidden="true" />
                        {runDetail.status === 'SUCCEEDED'
                          ? '执行成功'
                          : runDetail.status === 'FAILED'
                            ? '执行失败'
                            : runDetail.status === 'PARTIAL'
                              ? '部分成功'
                              : runDetail.status}
                        {runDetail.reverted ? ' · 已撤销' : ''}
                      </span>
                      <span className="count-chip mono">#{runDetail.id.slice(0, 8)}</span>
                      <span className="count-chip mono">{runDetail.targetSource}</span>
                    </div>
                    <h3>{runDetail.actionTypeName ?? runDetail.actionTypeId} · 运行审计</h3>
                    <p className="action-detail-desc mono">
                      开始于 {runDetail.startedAt ?? '—'}
                      {runDetail.finishedAt ? ` · 完成于 ${runDetail.finishedAt}` : ''}
                    </p>
                  </div>
                  <div className="action-detail-actions">
                    {canExecute && runDetailRevertable && (
                      <Button
                        variant="secondary"
                        size="sm"
                        disabled={revertRun.isPending}
                        onClick={() => {
                          setRunActionError(undefined);
                          revertRun.mutate(runDetail.id, {
                            onError: (err) => setRunActionError((err as Error).message)
                          });
                        }}
                      >
                        <RotateCcw size={13} aria-hidden="true" />
                        {revertRun.isPending ? '撤销中…' : '撤销此运行'}
                      </Button>
                    )}
                    <Link className="btn btn-primary btn-sm action-run-open-link" to={`/action-runs/${runDetail.id}`}>
                      查看 ›
                    </Link>
                  </div>
                </div>

                {runActionError && <p className="form-error">{runActionError}</p>}

                <div className="action-run-kpi-strip">
                  <div className="action-run-mini-kpi">
                    <span className="muted small">目标对象</span>
                    <strong className="mono">{runDetail.targetCount}</strong>
                  </div>
                  <div className="action-run-mini-kpi is-ok">
                    <span className="muted small">成功</span>
                    <strong className="mono">{runDetail.succeeded}</strong>
                  </div>
                  <div className={`action-run-mini-kpi${runDetail.failed > 0 ? ' is-fail' : ''}`}>
                    <span className="muted small">失败</span>
                    <strong className="mono">{runDetail.failed}</strong>
                  </div>
                  <div className="action-run-mini-kpi">
                    <span className="muted small">应用编辑</span>
                    <strong className="mono">{runDetailAppliedEdits}</strong>
                  </div>
                </div>

                <div className="action-pipeline-workbench">
                  <div className="action-stage-card is-params">
                    <div className="action-stage-head">
                      <span className="action-stage-kicker mono">
                        <Activity size={13} aria-hidden="true" />
                        1. EXECUTION CONTEXT · 触发上下文与异常诊断
                      </span>
                      <span className="count-chip mono">执行人 {runDetail.requestedBy?.slice(0, 8) ?? '—'}</span>
                    </div>
                    <div className="action-stage-chips">
                      <span className="action-guard-chip mono">请求 ID：{runDetail.requestId}</span>
                      <span className="action-guard-chip mono">来源：{runDetail.targetSource}</span>
                    </div>
                    {runDetail.errorMessage && (
                      <div className="action-run-error-box mono">
                        {runDetail.errorCode ? `[${runDetail.errorCode}] ` : ''}{runDetail.errorMessage}
                      </div>
                    )}
                  </div>

                  <div className="action-stage-connector" aria-hidden="true">
                    <ArrowDown size={15} />
                  </div>

                  <div className="action-stage-card is-guards">
                    <div className="action-stage-head">
                      <span className="action-stage-kicker mono">
                        <ShieldCheck size={13} aria-hidden="true" />
                        2. OBJECT RESULTS · 逐对象执行结果
                      </span>
                      <span className="count-chip mono">{runDetail.objectResults.length} 个明细</span>
                    </div>
                    {runDetail.objectResults.length > 0 ? (
                      <div className="action-run-object-list">
                        {runDetail.objectResults.map((item) => (
                          <div key={item.objectId} className="action-effect-row">
                            <span className={`status-pill ${item.status === 'SUCCEEDED' ? 'status-ok' : item.status === 'FAILED' ? 'status-fail' : 'status-off'}`}>
                              <span className="dot" aria-hidden="true" />
                              {item.status}
                            </span>
                            <code className="code-inline">{item.primaryKey ?? item.objectId}</code>
                            <span className="muted small mono">编辑 {item.appliedEditCount} 处</span>
                            {item.errorMessage && <span className="danger small">{item.errorMessage}</span>}
                          </div>
                        ))}
                      </div>
                    ) : (
                      <p className="action-stage-empty">
                        {selectedRunDetail.isLoading
                          ? '正在加载逐对象执行明细…'
                          : '无逐对象明细记录，可点击右上角「查看 ›」进入完整审计详情页。'}
                      </p>
                    )}
                  </div>

                  <div className="action-stage-connector" aria-hidden="true">
                    <ArrowDown size={15} />
                  </div>

                  <div className="action-stage-card is-effects">
                    <div className="action-stage-head">
                      <span className="action-stage-kicker mono">
                        <Webhook size={13} aria-hidden="true" />
                        3. SIDE EFFECTS · 副作用 Webhook 投递追踪
                      </span>
                      <span className="count-chip mono">{runDetail.sideEffects.length} 条投递</span>
                    </div>
                    {runDetail.sideEffects.length > 0 ? (
                      <div className="action-effect-list">
                        {runDetail.sideEffects.map((effect) => {
                          const canRetry = canExecute && (effect.status === 'DEAD' || effect.status === 'REJECTED');
                          return (
                            <div key={effect.id} className="action-effect-row is-webhook">
                              <span className="action-effect-tag mono">{effect.method ?? 'WEBHOOK'}</span>
                              <span className={`status-pill ${effectStatusBadgeClass(effect.status)}`}>
                                <span className="dot" aria-hidden="true" />
                                {effect.status}
                              </span>
                              <span className="muted small mono">尝试 {effect.attempts}/{effect.maxAttempts}</span>
                              {effect.lastError ? (
                                <span className="action-effect-url danger small">{effect.lastError}</span>
                              ) : (
                                <span className="action-effect-url muted small mono">{effect.dispatchedAt ?? effect.nextAttemptAt ?? '等待投递'}</span>
                              )}
                              {canRetry && (
                                <Button
                                  variant="ghost"
                                  size="sm"
                                  disabled={retryEffect.isPending}
                                  onClick={() => {
                                    setRunActionError(undefined);
                                    retryEffect.mutate(
                                      { runId: runDetail.id, effectId: effect.id },
                                      { onError: (err) => setRunActionError((err as Error).message) }
                                    );
                                  }}
                                >
                                  重试投递
                                </Button>
                              )}
                            </div>
                          );
                        })}
                      </div>
                    ) : (
                      <p className="action-stage-empty">本次运行未触发 Webhook 外部副作用。</p>
                    )}
                  </div>
                </div>

                <div className="action-detail-footer">
                  <span className="muted small">
                    支持在工作台直接执行可回滚运行的撤销或失败 Webhook 重试，点击「查看 ›」可展开投递 Payload 原文。
                  </span>
                  <Link className="table-link" to={`/action-runs/${runDetail.id}`}>
                    完整审计报告 ›
                  </Link>
                </div>
              </>
            ) : actionRuns.isLoading ? (
              <p className="muted action-list-status">正在加载运行审计详情…</p>
            ) : (
              <div className="action-detail-empty">
                <Activity size={24} aria-hidden="true" />
                <strong>暂无可查看的运行记录</strong>
                <span className="muted">在对象探索器中选中对象并执行动作后，运行审计记录将自动汇总于此。</span>
              </div>
            )}
          </div>
        </div>
      )}

      {editor && (
        <Modal
          title={`${editor.id ? '编辑' : '新建'}动作类型`}
          size="md"
          icon={<Zap size={17} />}
          eyebrow="ACTION ENGINE · 动作与规则编排"
          subtitle="配置目标对象类型、入参约束、前置守卫以及属性修改与 Webhook 副作用。"
          open
          onClose={() => setEditor(undefined)}
          footer={
            <>
              {formError && <span className="form-error">{formError}</span>}
              <Button variant="secondary" onClick={() => setEditor(undefined)}>
                取消
              </Button>
              <Button variant="primary" onClick={submit} disabled={saveType.isPending}>
                {saveType.isPending ? '保存中…' : '保存'}
              </Button>
            </>
          }
        >
          <ActionTypeEditor
            editor={editor}
            tab={editorTab}
            onTab={setEditorTab}
            onChange={update}
            objectTypes={typeRows}
            projectId={projectId}
          />
        </Modal>
      )}
    </section>
  );
}

function ActionTypeEditor({
  editor,
  tab,
  onTab,
  onChange,
  objectTypes,
  projectId
}: {
  editor: EditorState;
  tab: EditorTab;
  onTab: (tab: EditorTab) => void;
  onChange: (patch: Partial<EditorState>) => void;
  objectTypes: OntologyObjectType[];
  projectId?: string;
}) {
  const targetProperties = useQuery({
    queryKey: ['object-properties', projectId, editor.targetObjectTypeId],
    queryFn: () => api.properties(projectId!, editor.targetObjectTypeId),
    enabled: Boolean(projectId && editor.targetObjectTypeId)
  });
  const properties: OntologyProperty[] = targetProperties.data ?? [];

  const tabs: { key: EditorTab; label: string; count?: number }[] = [
    { key: 'basic', label: '基本信息' },
    { key: 'params', label: '参数', count: editor.parameters.length },
    { key: 'rules', label: '前置条件', count: editor.preconditions.length },
    { key: 'effects', label: '规则 *', count: editor.propertyRules.length + editor.webhooks.length }
  ];

  return (
    <div className="action-type-editor">
      <div className="action-pipeline-strip" aria-label="动作执行流水线">
        <button type="button" className={`action-pipeline-step${tab === 'params' ? ' is-current' : ''}`} onClick={() => onTab('params')}>
          <SlidersHorizontal size={13} aria-hidden="true" />
          <span>1. 入参校验</span>
          <strong className="mono">{editor.parameters.length}</strong>
        </button>
        <ArrowRight size={13} className="action-pipeline-arrow" aria-hidden="true" />
        <button type="button" className={`action-pipeline-step${tab === 'rules' ? ' is-current' : ''}`} onClick={() => onTab('rules')}>
          <ShieldCheck size={13} aria-hidden="true" />
          <span>2. 守卫条件</span>
          <strong className="mono">{editor.preconditions.length}</strong>
        </button>
        <ArrowRight size={13} className="action-pipeline-arrow" aria-hidden="true" />
        <button type="button" className={`action-pipeline-step${tab === 'effects' ? ' is-current' : ''}`} onClick={() => onTab('effects')}>
          <Zap size={13} aria-hidden="true" />
          <span>3. 动作生效</span>
          <strong className="mono">{editor.propertyRules.length + editor.webhooks.length}</strong>
        </button>
      </div>

      <div className="tab-row" role="tablist">
        {tabs.map((t) => (
          <button
            key={t.key}
            type="button"
            role="tab"
            aria-selected={tab === t.key}
            className={`tab ${tab === t.key ? 'active' : ''}`}
            onClick={() => onTab(t.key)}
          >
            {t.label}
          </button>
        ))}
      </div>

      {tab === 'basic' && (
        <div className="form-grid-2">
          <TextField
            label="动作名称 *"
            value={editor.name}
            onChange={(e) => onChange({ name: e.target.value })}
            placeholder="例如：调整客户等级"
          />
          <TextField
            label="动作标识 code"
            value={editor.code}
            onChange={(e) => onChange({ code: e.target.value })}
            placeholder="例如：adjust_customer_level"
            disabled={Boolean(editor.id)}
            hint="项目内唯一，创建后不可改"
          />
          <SelectField
            label="目标对象类型 *"
            value={editor.targetObjectTypeId}
            onChange={(e) => onChange({ targetObjectTypeId: e.target.value })}
          >
            <option value="">请选择…</option>
            {objectTypes.map((ot) => (
              <option key={ot.id} value={ot.id}>
                {ot.name}
              </option>
            ))}
          </SelectField>
          <SelectField
            label="状态"
            value={editor.status}
            onChange={(e) => onChange({ status: e.target.value as 'ENABLED' | 'DISABLED' })}
          >
            <option value="ENABLED">启用（可执行）</option>
            <option value="DISABLED">停用（暂不可执行）</option>
          </SelectField>
          <TextAreaField
            label="描述"
            value={editor.description}
            onChange={(e) => onChange({ description: e.target.value })}
            placeholder="描述这个动作的业务用途…"
          />
        </div>
      )}

      {tab === 'params' && (
        <div>
          <div className="effect-toolbar">
            <h4>参数定义 <span className="muted small">parameters_schema</span></h4>
            <Button
              variant="secondary"
              size="sm"
              onClick={() =>
                onChange({
                  parameters: [
                    ...editor.parameters,
                    { _key: newKey(), name: '', label: '', type: 'string', required: true }
                  ]
                })
              }
            >
              + 添加参数
            </Button>
          </div>
          {editor.parameters.length === 0 && (
            <p className="empty-hint">暂无参数 — 动作可以不需要输入参数</p>
          )}
          {editor.parameters.map((param, index) => (
            <div key={param._key} className="param-row">
              <TextField
                label="参数名（英文标识）"
                value={param.name}
                onChange={(e) =>
                  onChange({ parameters: editor.parameters.map((p, i) => (i === index ? { ...p, name: e.target.value } : p)) })
                }
              />
              <TextField
                label="显示名"
                value={param.label ?? ''}
                onChange={(e) =>
                  onChange({ parameters: editor.parameters.map((p, i) => (i === index ? { ...p, label: e.target.value } : p)) })
                }
              />
              <SelectField
                label="类型"
                value={param.type}
                onChange={(e) =>
                  onChange({
                    parameters: editor.parameters.map((p, i) =>
                      i === index ? { ...p, type: e.target.value as ActionParameterDefinition['type'] } : p)
                  })
                }
              >
                <option value="string">string</option>
                <option value="number">number</option>
                <option value="boolean">boolean</option>
                <option value="enum">enum</option>
              </SelectField>
              <label className="check">
                <input
                  type="checkbox"
                  checked={param.required}
                  onChange={(e) =>
                    onChange({
                      parameters: editor.parameters.map((p, i) =>
                        i === index ? { ...p, required: e.target.checked } : p)
                    })
                  }
                />
                必填
              </label>
              <Button
                variant="ghost"
                size="sm"
                aria-label="删除参数"
                onClick={() => onChange({ parameters: editor.parameters.filter((_, i) => i !== index) })}
              >
                <Trash2 size={14} aria-hidden="true" />
              </Button>
              {param.type === 'enum' && (
                <TextField
                  label="枚举选项（逗号分隔）"
                  value={param._enumText ?? (param.enumValues ?? []).join(',')}
                  onChange={(e) =>
                    onChange({
                      parameters: editor.parameters.map((p, i) =>
                        i === index ? { ...p, _enumText: e.target.value } : p)
                    })
                  }
                  placeholder="如：普通,银卡,金卡,钻石"
                />
              )}
            </div>
          ))}
          <p className="expression-hint">
            M4 参数类型支持 <code>string / number / boolean / enum</code>。执行时未知参数名会被拒绝（
            <code>ACTION_PARAMS_INVALID</code>）。
          </p>
        </div>
      )}

      {tab === 'rules' && (
        <div>
          <div className="effect-toolbar">
            <h4>前置条件 <span className="muted small">preconditions · AND 关系</span></h4>
            <Button
              variant="secondary"
              size="sm"
              onClick={() =>
                onChange({
                  preconditions: [
                    ...editor.preconditions,
                    { _key: newKey(), propertyId: null, propertyCode: '', operator: 'EQ', value: '' }
                  ]
                })
              }
            >
              + 添加条件
            </Button>
          </div>
          {editor.preconditions.length === 0 && (
            <p className="empty-hint">无前置条件 — 动作对目标对象始终可执行</p>
          )}
          {editor.preconditions.map((cond, index) => (
            <div key={cond._key} className="param-row">
              <SelectField
                label="属性"
                value={cond.propertyCode}
                onChange={(e) =>
                  onChange({
                    preconditions: editor.preconditions.map((p, i) =>
                      i === index ? { ...p, propertyCode: e.target.value } : p)
                  })
                }
              >
                <option value="">选择属性…</option>
                {properties.map((p) => (
                  <option key={p.id} value={p.code}>{p.name}（{p.dataType}）</option>
                ))}
              </SelectField>
              {properties.length === 0 && (
                <span className="muted small" style={{ alignSelf: 'center' }}>
                  该对象类型暂无属性 — 请先在「本体建模」中为它添加属性
                </span>
              )}
              <SelectField
                label="操作符"
                value={cond.operator}
                onChange={(e) =>
                  onChange({
                    preconditions: editor.preconditions.map((p, i) =>
                      i === index ? { ...p, operator: e.target.value as ActionPrecondition['operator'] } : p)
                  })
                }
              >
                <option value="EQ">EQ =</option>
                <option value="NE">NE ≠</option>
                <option value="NOT_NULL">NOT_NULL 非空</option>
              </SelectField>
              <TextField
                label="比较值"
                value={cond.value ?? ''}
                onChange={(e) =>
                  onChange({
                    preconditions: editor.preconditions.map((p, i) =>
                      i === index ? { ...p, value: e.target.value } : p)
                  })
                }
                disabled={cond.operator === 'NOT_NULL'}
              />
              <Button
                variant="ghost"
                size="sm"
                aria-label="删除前置条件"
                onClick={() => onChange({ preconditions: editor.preconditions.filter((_, i) => i !== index) })}
              >
                <Trash2 size={14} aria-hidden="true" />
              </Button>
            </div>
          ))}
          <p className="expression-hint">
            操作符支持 <code>EQ / NE / NOT_NULL</code>。条件不满足时该对象结果为{' '}
            <code>ACTION_PRECONDITION_FAILED</code>，批处理中其他对象继续执行。
          </p>
        </div>
      )}

      {tab === 'effects' && (
        <div>
          <div className="effect-toolbar">
            <h4>规则 <span className="muted small">rules · 本体编辑先于 Webhook 执行</span></h4>
            <span className="row-actions">
              <Button
                variant="secondary"
                size="sm"
                onClick={() =>
                  onChange({
                    propertyRules: [
                      ...editor.propertyRules,
                      { _key: newKey(), propertyId: null, propertyCode: '', valueSource: 'PARAM', paramName: '', staticValue: '' }
                    ]
                  })
                }
              >
                + 修改对象
              </Button>
              <Button
                variant="secondary"
                size="sm"
                onClick={() =>
                  onChange({
                    webhooks: [
                      ...editor.webhooks,
                      { _key: newKey(), method: 'POST', url: '', event: '', headersJson: '', hmacSecret: '', payloadTemplate: '' }
                    ]
                  })
                }
              >
                + Webhook
              </Button>
            </span>
          </div>

          {editor.propertyRules.map((rule, index) => (
            <div key={rule._key} className="effect-card is-property">
              <div className="effect-title">
                <span className="pill pill-info">
                  <Pencil size={11} aria-hidden="true" />
                  修改对象
                </span>
                <span className="muted small">叠加层写入 — 注水重放不覆盖，可整运行撤销</span>
                <Button variant="ghost" size="sm" onClick={() => onChange({ propertyRules: editor.propertyRules.filter((_, i) => i !== index) })}>
                  <Trash2 size={13} aria-hidden="true" /> 移除
                </Button>
              </div>
              <div className="param-row">
                <SelectField
                  label="属性"
                  value={rule.propertyCode}
                  onChange={(e) =>
                    onChange({
                      propertyRules: editor.propertyRules.map((r, i) =>
                        i === index ? { ...r, propertyCode: e.target.value } : r)
                    })
                  }
                >
                  <option value="">选择属性…</option>
                  {properties.map((p) => (
                    <option key={p.id} value={p.code}>{p.name}（{p.dataType}）</option>
                  ))}
                </SelectField>
                {properties.length === 0 && (
                  <span className="muted small" style={{ alignSelf: 'center' }}>
                    该对象类型暂无属性 — 请先在「本体建模」中为它添加属性
                  </span>
                )}
                <SelectField
                  label="值来源"
                  value={rule.valueSource}
                  onChange={(e) =>
                    onChange({
                      propertyRules: editor.propertyRules.map((r, i) =>
                        i === index ? { ...r, valueSource: e.target.value as ActionPropertyRule['valueSource'] } : r)
                    })
                  }
                >
                  <option value="PARAM">从参数</option>
                  <option value="STATIC">静态值</option>
                  <option value="CURRENT_USER">当前用户</option>
                  <option value="SUBMIT_TIME">提交时间</option>
                </SelectField>
                {rule.valueSource === 'PARAM' && (
                  <SelectField
                    label="参数"
                    value={rule.paramName ?? ''}
                    onChange={(e) =>
                      onChange({
                        propertyRules: editor.propertyRules.map((r, i) =>
                          i === index ? { ...r, paramName: e.target.value } : r)
                      })
                    }
                  >
                    <option value="">选择参数…</option>
                    {editor.parameters
                      .filter((p) => p.name)
                      .map((p) => (
                        <option key={p._key} value={p.name}>
                          {p.label || p.name}
                        </option>
                      ))}
                  </SelectField>
                )}
                {rule.valueSource === 'STATIC' && (
                  <TextField
                    label="静态值"
                    value={rule.staticValue ?? ''}
                    onChange={(e) =>
                      onChange({
                        propertyRules: editor.propertyRules.map((r, i) =>
                          i === index ? { ...r, staticValue: e.target.value } : r)
                      })
                    }
                  />
                )}
                {(rule.valueSource === 'CURRENT_USER' || rule.valueSource === 'SUBMIT_TIME') && (
                  <span className="muted small" style={{ alignSelf: 'center' }}>
                    {rule.valueSource === 'CURRENT_USER' ? '执行动作的用户' : '动作提交时间'} — 无需配置
                  </span>
                )}
              </div>
            </div>
          ))}

          {editor.webhooks.map((webhook, index) => (
            <div key={webhook._key} className="effect-card is-webhook">
              <div className="effect-title">
                <span className="pill pill-webhook">
                  <Webhook size={11} aria-hidden="true" />
                  Webhook
                </span>
                <span className="muted small">本体编辑成功后触发</span>
                <Button variant="ghost" size="sm" onClick={() => onChange({ webhooks: editor.webhooks.filter((_, i) => i !== index) })}>
                  <Trash2 size={13} aria-hidden="true" /> 移除
                </Button>
              </div>
              <div className="param-row">
                <SelectField
                  label="Method"
                  value={webhook.method}
                  onChange={(e) =>
                    onChange({
                      webhooks: editor.webhooks.map((w, i) =>
                        i === index ? { ...w, method: e.target.value as ActionWebhookSideEffect['method'] } : w)
                    })
                  }
                >
                  {['POST', 'PUT', 'PATCH', 'DELETE', 'GET'].map((m) => (
                    <option key={m} value={m}>{m}</option>
                  ))}
                </SelectField>
                <TextField
                  label="URL *"
                  value={webhook.url}
                  onChange={(e) =>
                    onChange({
                      webhooks: editor.webhooks.map((w, i) => (i === index ? { ...w, url: e.target.value } : w))
                    })
                  }
                  placeholder="https://crm.example.com/api/hooks/level-change"
                  hint="Method 和 URL 只能在定义时配置，执行时不可传入"
                />
              </div>
              {webhook.method !== 'GET' && (
                <>
                  <div className="param-row">
                    <TextField
                      label="事件名 event"
                      value={webhook.event ?? ''}
                      onChange={(e) =>
                        onChange({
                          webhooks: editor.webhooks.map((w, i) => (i === index ? { ...w, event: e.target.value } : w))
                        })
                      }
                      placeholder="customer.level.changed"
                    />
                    <TextField
                      label="HMAC Secret"
                      value={webhook.hmacSecret ?? ''}
                      onChange={(e) =>
                        onChange({
                          webhooks: editor.webhooks.map((w, i) => (i === index ? { ...w, hmacSecret: e.target.value } : w))
                        })
                      }
                      placeholder="whsec_…（可选）"
                      hint="X-Whartonto-Signature: sha256=…"
                    />
                  </div>
                  <TextField
                    label="自定义 Headers (JSON)"
                    value={webhook.headersJson ?? ''}
                    onChange={(e) =>
                      onChange({
                        webhooks: editor.webhooks.map((w, i) => (i === index ? { ...w, headersJson: e.target.value } : w))
                      })
                    }
                    placeholder='{ "X-Audit-Source": "whartonto" }'
                  />
                  <TextAreaField
                    label="Payload 模板（可引用 {{params.参数名}} 与系统变量 — 入队时渲染定稿，重试不重渲染）"
                    value={webhook.payloadTemplate ?? ''}
                    onChange={(e) =>
                      onChange({
                        webhooks: editor.webhooks.map((w, i) => (i === index ? { ...w, payloadTemplate: e.target.value } : w))
                      })
                    }
                    placeholder='{"event": "customer.level.changed", "newLevel": "{{params.newLevel}}"}'
                  />
                </>
              )}
              {webhook.method === 'GET' && (
                <p className="empty-hint">GET 请求不携带请求体 — 参数请编码进 URL 查询串，或改用 POST/PUT/PATCH</p>
              )}
            </div>
          ))}

          {editor.propertyRules.length === 0 && editor.webhooks.length === 0 && (
            <p className="empty-hint">至少需要定义一条规则 — 否则动作执行后什么都不会发生</p>
          )}
          <p className="expression-hint">
            规则语义：「修改对象」在目标对象类型的实例上叠加属性编辑；Webhook 在本体编辑成功后触发外部通知，
            payload 在<b>入队时</b>用当次参数渲染定稿，重试投递同一份内容（幂等）。
          </p>
        </div>
      )}
    </div>
  );
}

import { FormEvent, useEffect, useMemo, useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Activity, Check, ChevronDown, Database, Plus, SlidersHorizontal, Sparkles } from 'lucide-react';
import { api, isNotFoundError } from '../api/client';
import { hasPermission } from '../api/permissions';
import {
  useDataSource,
  useDataSources,
  useDatasets,
  useFields,
  useMappings
} from '../api/hooks';
import type {
  ConnectionTestResponse,
  CreateDataSourceRequest,
  DataSourceSummary,
  DataSourceType,
  FieldSummary,
  ProjectPermission,
  SchemaDiscoveryResponse,
  TestDataSourceConnectionRequest,
  UpdateDataSourceRequest
} from '../api/types';
import { Button, ConfirmModal, Modal, SelectField, TextField, formatErrorMessage, showErrorToast } from '../components/ui';
import {
  DataSourcesHero,
  DataSourcesStats,
  DataSourcesWorkspace,
  type DataSourceAction,
  type DataSourceActionResult
} from './dataSources/DataSourcesWorkspace';
import {
  displayDataSourceType,
  matchesDataSourceFilter,
  type DataSourceFilter
} from './dataSources/dataSourceDisplay';

export type { DataSourceFilter } from './dataSources/dataSourceDisplay';

const dataSourceTypes: DataSourceType[] = ['POSTGRES', 'MYSQL', 'ORACLE', 'SQLSERVER', 'REST_API', 'CSV', 'S3', 'CUSTOM'];
const dataSourceStatuses = ['ACTIVE', 'DISABLED', 'ARCHIVED'];
const databaseSourceTypes = ['POSTGRES', 'MYSQL', 'ORACLE', 'SQLSERVER'] satisfies DataSourceType[];
type DatabaseSourceType = (typeof databaseSourceTypes)[number];

const dataSourceTypeCards: Array<{
  type: DataSourceType;
  label: string;
  badge: string;
  tone: 'object' | 'action' | 'event' | 'warn' | 'rule' | 'neutral';
  desc: string;
}> = [
    { type: 'POSTGRES', label: 'PostgreSQL', badge: '推荐实体库', tone: 'object', desc: '核心业务交易库与本体拓扑' },
    { type: 'MYSQL', label: 'MySQL', badge: '关系型', tone: 'action', desc: '高并发标准业务事务库' },
    { type: 'ORACLE', label: 'Oracle', badge: '企业专有', tone: 'warn', desc: 'ERP / 财务中枢核心数据' },
    { type: 'SQLSERVER', label: 'SQL Server', badge: '企业数仓', tone: 'rule', desc: 'Microsoft SQL Server 实例' },
    { type: 'REST_API', label: 'REST API', badge: '应用接口', tone: 'event', desc: '企业 Open API 与微服务' },
    { type: 'CSV', label: 'CSV 文件', badge: '文本文件', tone: 'neutral', desc: '结构化定界文本数据' },
    { type: 'S3', label: 'S3 对象存储', badge: '数据湖', tone: 'action', desc: 'S3 协议对象桶与批量文件' },
    { type: 'CUSTOM', label: '自定义连接器', badge: '扩展协议', tone: 'neutral', desc: '自定义适配器与专有数据源' }
  ];

const defaultDatabasePorts: Record<DatabaseSourceType, string> = {
  POSTGRES: '5432',
  MYSQL: '3306',
  ORACLE: '1521',
  SQLSERVER: '1433'
};

export function DataSourcesPage({ projectId, permissions }: { projectId?: string; permissions?: ProjectPermission[] }) {
  const queryClient = useQueryClient();
  const dataSources = useDataSources(projectId);
  const datasets = useDatasets(projectId);
  const mappings = useMappings(projectId);
  const [search, setSearch] = useState('');
  const [typeFilter, setTypeFilter] = useState<DataSourceFilter>('ALL');
  const [selectedSourceId, setSelectedSourceId] = useState<string>();
  // 详情 404 的数据源（通常已被删除）不再参与自动选中，避免"选中 -> 404 -> 再次选中"循环。
  const [missingSourceIds, setMissingSourceIds] = useState<string[]>([]);
  const [fieldsDatasetId, setFieldsDatasetId] = useState<string>();
  const [fieldsByDataset, setFieldsByDataset] = useState<Record<string, FieldSummary[]>>({});
  const [isCreateOpen, setCreateOpen] = useState(false);
  const [createType, setCreateType] = useState<DataSourceType>('POSTGRES');
  const [editingSource, setEditingSource] = useState<DataSourceSummary>();
  const [deletingSource, setDeletingSource] = useState<DataSourceSummary>();
  const [replaceEditConfig, setReplaceEditConfig] = useState(false);
  const [modalTestResult, setModalTestResult] = useState<ConnectionTestResponse>();
  const [rowActionResults, setRowActionResults] = useState<Record<string, DataSourceActionResult>>({});
  const [activeTestSourceId, setActiveTestSourceId] = useState<string>();
  const [activeDiscoverSourceId, setActiveDiscoverSourceId] = useState<string>();

  const detail = useDataSource(projectId, selectedSourceId);
  const fields = useFields(projectId, fieldsDatasetId);
  const canManage = hasPermission(permissions, 'INTEGRATION_MANAGE');
  // useDataSource 已抑制全局 toast，这里记录已经提示过的错误对象，确保同一错误只弹一次。
  const notifiedDetailErrorRef = useRef<unknown>(undefined);

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: ['data-sources', projectId] });
    void queryClient.invalidateQueries({ queryKey: ['datasets', projectId] });
  };
  const invalidateDetail = (sourceId?: string) => {
    if (!sourceId) return;
    void queryClient.invalidateQueries({ queryKey: ['data-source', projectId, sourceId] });
  };

  const createDataSource = useMutation({
    mutationFn: (body: CreateDataSourceRequest) => api.createDataSource(projectId!, body),
    onSuccess: async (created) => {
      closeCreate();
      void queryClient.invalidateQueries({ queryKey: ['datasets', projectId] });
      // 等列表刷新后再选中新数据源，避免自动选中 effect 用旧列表把它覆盖掉。
      await queryClient.invalidateQueries({ queryKey: ['data-sources', projectId] });
      if (created?.id) {
        setMissingSourceIds((current) => current.filter((id) => id !== created.id));
        setSelectedSourceId(created.id);
      }
    }
  });
  const updateDataSource = useMutation({
    mutationFn: ({ sourceId, body }: { sourceId: string; body: UpdateDataSourceRequest }) =>
      api.updateDataSource(projectId!, sourceId, body),
    onSuccess: (_updated, variables) => {
      closeEdit();
      invalidate();
      invalidateDetail(variables.sourceId);
    }
  });
  const deleteDataSource = useMutation({
    mutationFn: (sourceId: string) => api.deleteDataSource(projectId!, sourceId),
    onSuccess: async (_result, sourceId) => {
      setDeletingSource(undefined);
      void queryClient.invalidateQueries({ queryKey: ['datasets', projectId] });
      await queryClient.invalidateQueries({ queryKey: ['data-sources', projectId] });
      setSelectedSourceId((current) => (current === sourceId ? undefined : current));
    }
  });
  const testConnection = useMutation({
    mutationFn: (sourceId: string) => api.testDataSource(projectId!, sourceId),
    onMutate: (sourceId) => {
      setActiveTestSourceId(sourceId);
      clearRowActionResult(sourceId);
    },
    onSuccess: (result, sourceId) => {
      setRowActionResult(sourceId, {
        tone: result.success ? 'success' : 'failed',
        message: `${result.success ? '连接测试成功' : '连接测试失败'}：${result.message}`
      });
    },
    onError: (error, sourceId) => {
      setRowActionResult(sourceId, {
        tone: 'failed',
        message: `连接测试失败：${formatErrorMessage(error)}`
      });
    },
    onSettled: () => setActiveTestSourceId(undefined)
  });
  const testModalConnection = useMutation({
    mutationFn: (target: { sourceId: string } | { body: TestDataSourceConnectionRequest }) => (
      'sourceId' in target
        ? api.testDataSource(projectId!, target.sourceId)
        : api.testDataSourceConfig(projectId!, target.body)
    ),
    onSuccess: setModalTestResult
  });
  const discoverSchema = useMutation({
    mutationFn: (sourceId: string) => api.discoverSchema(projectId!, sourceId),
    onMutate: (sourceId) => {
      setActiveDiscoverSourceId(sourceId);
      clearRowActionResult(sourceId);
    },
    onSuccess: (result, sourceId) => {
      setRowActionResult(sourceId, schemaDiscoveryResult(result));
      invalidate();
      invalidateDetail(sourceId);
    },
    onError: (error, sourceId) => {
      setRowActionResult(sourceId, {
        tone: 'failed',
        message: `Schema 发现失败：${formatErrorMessage(error)}`
      });
    },
    onSettled: () => setActiveDiscoverSourceId(undefined)
  });

  useEffect(() => {
    const list = dataSources.data ?? [];
    if (list.length === 0) {
      if (selectedSourceId) setSelectedSourceId(undefined);
      return;
    }
    if (!selectedSourceId || !list.some((source) => source.id === selectedSourceId)) {
      const nextSource = list.find((source) => !missingSourceIds.includes(source.id));
      setSelectedSourceId(nextSource?.id);
    }
  }, [dataSources.data, missingSourceIds, selectedSourceId]);

  useEffect(() => {
    // 404 表示数据源已被删除：静默回到空态并刷新列表，不弹任何 toast（useDataSource 已不重试）。
    if (!selectedSourceId || !detail.error || !isNotFoundError(detail.error)) return;
    const missingId = selectedSourceId;
    setMissingSourceIds((current) => (
      current.includes(missingId) ? current : [...current, missingId]
    ));
    setSelectedSourceId(undefined);
    void queryClient.invalidateQueries({ queryKey: ['data-sources', projectId] });
  }, [detail.error, projectId, queryClient, selectedSourceId]);

  useEffect(() => {
    // 详情查询已抑制全局 toast：非 404 错误由页面在右栏展示「详情加载失败」，
    // 并在这里显式提示一次，ref 保证同一错误不会重复弹窗。
    const error = detail.error;
    if (!error || isNotFoundError(error)) return;
    if (notifiedDetailErrorRef.current === error) return;
    notifiedDetailErrorRef.current = error;
    showErrorToast(formatErrorMessage(error));
  }, [detail.error]);

  useEffect(() => {
    if (!fieldsDatasetId || !fields.data) return;
    setFieldsByDataset((current) => (
      current[fieldsDatasetId] === fields.data
        ? current
        : { ...current, [fieldsDatasetId]: fields.data }
    ));
  }, [fieldsDatasetId, fields.data]);

  useEffect(() => {
    // 选中数据源后默认展开第一张数据集的表结构，右侧详情直接可读
    const currentSourceDatasets = (datasets.data ?? []).filter((dataset) => dataset.dataSourceId === selectedSourceId);
    if (!currentSourceDatasets.length) return;
    if (fieldsDatasetId && currentSourceDatasets.some((dataset) => dataset.id === fieldsDatasetId)) return;
    setFieldsDatasetId(currentSourceDatasets[0].id);
  }, [datasets.data, selectedSourceId, fieldsDatasetId]);

  const filteredSources = useMemo(() => {
    const term = search.trim().toLowerCase();
    return (dataSources.data ?? []).filter((source) => {
      if (!matchesDataSourceFilter(source.type, typeFilter)) return false;
      if (!term) return true;
      return source.name.toLowerCase().includes(term)
        || source.code.toLowerCase().includes(term)
        || source.type.toLowerCase().includes(term)
        || displayDataSourceType(source.type).toLowerCase().includes(term);
    });
  }, [dataSources.data, search, typeFilter]);

  const activeAction = resolveActiveAction();
  const actionResult = selectedSourceId ? rowActionResults[selectedSourceId] : undefined;
  const detailError = detail.error && !isNotFoundError(detail.error)
    ? formatErrorMessage(detail.error)
    : undefined;

  function onCreate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const type = String(data.get('type')) as DataSourceType;
    createDataSource.mutate({
      name: String(data.get('name') ?? '').trim(),
      code: String(data.get('code') ?? '').trim(),
      type,
      configJson: JSON.stringify(buildConnectionConfig(type, data))
    });
  }

  function onUpdate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!editingSource) return;
    const data = new FormData(event.currentTarget);
    const body: UpdateDataSourceRequest = {
      name: String(data.get('name') ?? '').trim(),
      status: String(data.get('status') ?? editingSource.status)
    };
    if (replaceEditConfig) {
      body.configJson = JSON.stringify(buildConnectionConfig(editingSource.type, data));
    }
    updateDataSource.mutate({ sourceId: editingSource.id, body });
  }

  function onTestCreateConnection(form: HTMLFormElement | null) {
    if (!form) return;
    const data = new FormData(form);
    const type = String(data.get('type')) as DataSourceType;
    setModalTestResult(undefined);
    testModalConnection.mutate({ body: buildTestConnectionRequest(type, data) });
  }

  function onTestEditConnection(form: HTMLFormElement | null) {
    if (!editingSource) return;
    setModalTestResult(undefined);
    if (!replaceEditConfig) {
      testModalConnection.mutate({ sourceId: editingSource.id });
      return;
    }
    const data = form ? new FormData(form) : new FormData();
    testModalConnection.mutate({ body: buildTestConnectionRequest(editingSource.type, data) });
  }

  function closeEdit() {
    setEditingSource(undefined);
    setReplaceEditConfig(false);
    setModalTestResult(undefined);
  }

  function closeCreate() {
    setCreateOpen(false);
    setModalTestResult(undefined);
  }

  function setRowActionResult(sourceId: string, result: DataSourceActionResult) {
    setRowActionResults((current) => ({ ...current, [sourceId]: result }));
  }

  function clearRowActionResult(sourceId: string) {
    setRowActionResults((current) => {
      const next = { ...current };
      delete next[sourceId];
      return next;
    });
  }

  function resolveActiveAction(): DataSourceAction | undefined {
    if (!selectedSourceId) return undefined;
    if (testConnection.isPending && activeTestSourceId === selectedSourceId) return 'test';
    if (discoverSchema.isPending && activeDiscoverSourceId === selectedSourceId) return 'discover';
    return undefined;
  }

  function handleSelectSource(sourceId: string) {
    setSelectedSourceId(sourceId);
  }

  function handleOpenFields(datasetId: string) {
    setFieldsDatasetId(datasetId);
  }

  function handleTest() {
    if (selectedSourceId) testConnection.mutate(selectedSourceId);
  }

  function handleDiscover() {
    if (selectedSourceId) discoverSchema.mutate(selectedSourceId);
  }

  function handleEdit(source: DataSourceSummary) {
    setReplaceEditConfig(false);
    setModalTestResult(undefined);
    setEditingSource(source);
  }

  function openCreateDataSource() {
    setCreateType('POSTGRES');
    setModalTestResult(undefined);
    setCreateOpen(true);
  }

  // 首次使用（一个数据源都没有）时不铺主从骨架：直接给一张撑满内容区的引导卡，
  // 避免左列表/右详情两个空壳 + 大片灰色画布。
  const isFirstRun = !dataSources.isLoading && (dataSources.data?.length ?? 0) === 0;

  const allDatasets = datasets.data ?? [];
  const totalSources = dataSources.data?.length ?? 0;
  const activeSources = (dataSources.data ?? []).filter((source) => source.status === 'ACTIVE').length;
  // 已建立本体映射的数据集：映射记录绑定了 datasetId 即视为已映射，用于 已映射/待映射 筛选与角标
  const mappedDatasetIds = new Set(
    (mappings.data ?? []).map((mapping) => mapping.datasetId).filter((id): id is string => Boolean(id))
  );

  return (
    <section className="page-stack data-source-page">
      {!isFirstRun && (
        <>
          <DataSourcesHero
            totalSources={totalSources}
            onCreate={openCreateDataSource}
            createDisabled={!projectId || !canManage}
          />
          <DataSourcesStats
            totalSources={totalSources}
            activeSources={activeSources}
            totalDatasets={allDatasets.length}
          />
        </>
      )}

      {isFirstRun ? (
        <section className="ds-first-run-card" aria-label="数据源接入引导">
          <div className="admin-hero-glow" aria-hidden="true" />
          <div className="ds-first-run-inner">
            <span className="ds-empty-icon-tile" aria-hidden="true">
              <Database size={24} />
            </span>
            <span className="admin-hero-badge mono">
              <Sparkles size={12} aria-hidden="true" />
              DATA FABRIC · 多源连接器就绪
            </span>
            <div className="ds-first-run-copy">
              <h3>还没有接入数据源</h3>
              <p>数据源是数据集、字段映射和对象数据的起点。</p>
            </div>

            <div className="ds-first-run-steps">
              <div className="ds-first-run-step">
                <div className="ds-first-run-step-head">
                  <strong>1. 接入连接器</strong>
                  <span className="ds-first-run-step-num mono">STEP 01</span>
                </div>
                <span>选择数据源类型（数据库 / API / 文件），填写连接信息并先测通连接。</span>
              </div>
              <div className="ds-first-run-step">
                <div className="ds-first-run-step-head">
                  <strong>2. 探测 Schema</strong>
                  <span className="ds-first-run-step-num mono">STEP 02</span>
                </div>
                <span>发现 Schema，把表结构登记为数据集与字段。</span>
              </div>
              <div className="ds-first-run-step">
                <div className="ds-first-run-step-head">
                  <strong>3. 映射与注水</strong>
                  <span className="ds-first-run-step-num mono">STEP 03</span>
                </div>
                <span>在「数据映射」里把字段绑定到对象类型属性，开始注水对象数据。</span>
              </div>
            </div>

            <div className="ds-engine-ribbon mono" aria-hidden="true">
              <span className="ds-engine-chip">PostgreSQL</span>
              <span className="ds-engine-chip">MySQL</span>
              <span className="ds-engine-chip">Oracle</span>
              <span className="ds-engine-chip">SQL Server</span>
              <span className="ds-engine-chip">REST API</span>
              <span className="ds-engine-chip">CSV / S3</span>
            </div>

            <div className="empty-action">
              <Button variant="primary" onClick={openCreateDataSource} disabled={!projectId || !canManage}>
                <Plus size={15} aria-hidden="true" />
                新建数据源
              </Button>
            </div>
          </div>
        </section>
      ) : (

        <DataSourcesWorkspace
          sources={filteredSources}
          selectedSourceId={selectedSourceId}
          search={search}
          typeFilter={typeFilter}
          detail={detail.data}
          detailLoading={detail.isLoading}
          detailError={detailError}
          datasets={datasets.data ?? []}
          mappedDatasetIds={mappedDatasetIds}
          fieldsByDataset={fieldsByDataset}
          canManage={canManage}
          activeAction={activeAction}
          actionResult={actionResult}
          fieldsDatasetId={fieldsDatasetId}
          fieldsLoading={fields.isLoading}
          fieldsError={fields.error ? formatErrorMessage(fields.error) : undefined}
          hasAnySource={(dataSources.data?.length ?? 0) > 0}
          onSearchChange={setSearch}
          onTypeFilterChange={setTypeFilter}
          onSelect={handleSelectSource}
          onTest={handleTest}
          onDiscover={handleDiscover}
          onEdit={handleEdit}
          onDelete={setDeletingSource}
          onSelectDataset={handleOpenFields}
        />
      )}

      <DataSourceFormModal
        mode="create"
        open={isCreateOpen}
        selectedType={createType}
        canManage={canManage}
        isSubmitting={createDataSource.isPending}
        isTesting={testModalConnection.isPending}
        testResult={modalTestResult}
        onClose={closeCreate}
        onSubmit={onCreate}
        onTest={onTestCreateConnection}
        onTypeChange={(type) => {
          setCreateType(type);
          setModalTestResult(undefined);
        }}
        onReplaceConfigChange={() => undefined}
      />

      <DataSourceFormModal
        mode="edit"
        open={Boolean(editingSource)}
        source={editingSource}
        selectedType={editingSource?.type ?? 'POSTGRES'}
        replaceConfig={replaceEditConfig}
        canManage={canManage}
        isSubmitting={updateDataSource.isPending}
        isTesting={testModalConnection.isPending}
        testResult={modalTestResult}
        onClose={closeEdit}
        onSubmit={onUpdate}
        onTest={onTestEditConnection}
        onTypeChange={() => undefined}
        onReplaceConfigChange={(checked) => {
          setReplaceEditConfig(checked);
          setModalTestResult(undefined);
        }}
      />

      <ConfirmModal
        open={Boolean(deletingSource)}
        tone="danger"
        eyebrow="DANGER ACTION · 移除确认"
        title="删除数据源"
        subtitle="该操作将级联清理关联的数据集、字段与映射规则。"
        description={deletingSource ? `确认删除「${deletingSource.name}」？关联的数据集、字段和映射会一并删除。` : undefined}
        confirmLabel="确认删除"
        isPending={deleteDataSource.isPending}
        confirmDisabled={!canManage}
        onConfirm={() => deletingSource && deleteDataSource.mutate(deletingSource.id)}
        onClose={() => setDeletingSource(undefined)}
      />
    </section>
  );
}

function DataSourceFormModal({
  mode,
  open,
  source,
  selectedType,
  replaceConfig = false,
  canManage,
  isSubmitting,
  isTesting,
  testResult,
  onClose,
  onSubmit,
  onTest,
  onTypeChange,
  onReplaceConfigChange
}: {
  mode: 'create' | 'edit';
  open: boolean;
  source?: DataSourceSummary;
  selectedType: DataSourceType;
  replaceConfig?: boolean;
  canManage: boolean;
  isSubmitting: boolean;
  isTesting: boolean;
  testResult?: ConnectionTestResponse;
  onClose: () => void;
  onSubmit: (event: FormEvent<HTMLFormElement>) => void;
  onTest: (form: HTMLFormElement | null) => void;
  onTypeChange: (type: DataSourceType) => void;
  onReplaceConfigChange: (checked: boolean) => void;
}) {
  const formRef = useRef<HTMLFormElement>(null);
  const [advancedOpen, setAdvancedOpen] = useState(true);
  const isCreate = mode === 'create';
  const type = isCreate ? selectedType : source?.type ?? selectedType;
  const formId = `data-source-form-${mode}`;

  return (
    <Modal
      open={open}
      size="md"
      icon={<Database size={17} />}
      eyebrow={isCreate ? 'Data Fabric Connector · 接入配置' : 'Data Fabric Connector · 编辑配置'}
      title={isCreate ? '新建数据源' : '编辑数据源'}
      subtitle={isCreate ? '接入底层多源异构存储基座，自动探测物理 Schema 结构并纳入本体映射工作流。' : '修改数据源基础信息、启用状态或替换连接凭据。'}
      onClose={onClose}
      footer={
        (isCreate || source) ? (
          <div className="ds-modal-footer-row">
            <Button
              type="button"
              variant="secondary"
              onClick={() => onTest(formRef.current)}
              disabled={!canManage || isTesting}
            >
              <Activity size={14} aria-hidden="true" style={{ color: 'var(--brand-sky)' }} />
              <span>测试连接</span>
            </Button>
            <div className="ds-modal-footer-right">
              <Button type="button" variant="secondary" onClick={onClose}>取消</Button>
              <Button type="submit" form={formId} variant="primary" disabled={!canManage || isSubmitting}>
                <Check size={14} aria-hidden="true" />
                <span>{isCreate ? '保存数据源' : '保存修改'}</span>
              </Button>
            </div>
          </div>
        ) : undefined
      }
    >
      {(isCreate || source) && (
        <div className="ds-modal-body">
          {isCreate && (
            <div className="ds-type-section">
              <span className="ds-type-section-label">第一步：选择连接器类型 (Connector Engine)</span>
              <div className="ds-type-grid" role="radiogroup" aria-label="选择数据源连接器类型">
                {dataSourceTypeCards.map((card) => {
                  const selected = type === card.type;
                  return (
                    <button
                      key={card.type}
                      type="button"
                      role="radio"
                      aria-checked={selected}
                      className={`ds-type-card${selected ? ' is-selected' : ''}`}
                      onClick={() => onTypeChange(card.type)}
                    >
                      <div className="ds-type-card-top">
                        <span className="ds-type-card-title">{card.label}</span>
                        <span className={`ds-type-card-tag tone-${card.tone}`}>{card.badge}</span>
                      </div>
                      <span className="ds-type-card-desc">{card.desc}</span>
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          <form id={formId} ref={formRef} className="stack-form" onSubmit={onSubmit}>
            {isCreate && <input type="hidden" name="type" value={type} />}

            <div className="form-grid">
              <TextField label="名称" name="name" placeholder="例如：财务核心库 (pg_finance)" defaultValue={source?.name} required />
              <TextField label="编码" name="code" placeholder="例如：DS_PG_FINANCE" defaultValue={source?.code} readOnly={!isCreate} required />
              {!isCreate && (
                <>
                  <SelectField label="数据源类型" name="type" defaultValue={type} disabled>
                    {dataSourceTypes.map((item) => <option key={item} value={item}>{item}</option>)}
                  </SelectField>
                  <SelectField label="状态" name="status" defaultValue={source?.status}>
                    {dataSourceStatuses.map((status) => <option key={status} value={status}>{status}</option>)}
                  </SelectField>
                </>
              )}
            </div>

            {!isCreate && (
              <label className="checkbox">
                <input
                  type="checkbox"
                  checked={replaceConfig}
                  onChange={(event) => onReplaceConfigChange(event.currentTarget.checked)}
                />
                <span>替换连接信息</span>
              </label>
            )}

            {(isCreate || replaceConfig) && (
              <ConnectionFields
                key={type}
                type={type}
                advancedOpen={advancedOpen}
                onToggleAdvanced={() => setAdvancedOpen((prev) => !prev)}
              />
            )}

            <ConnectionTestResultMessage result={testResult} isTesting={isTesting} />
          </form>
        </div>
      )}
    </Modal>
  );
}

function ConnectionTestResultMessage({ result, isTesting }: { result?: ConnectionTestResponse; isTesting?: boolean }) {
  const toneClass = result
    ? (result.success ? 'is-success' : 'is-failed')
    : (isTesting ? 'is-testing' : '');

  return (
    <div className={`ds-test-banner ${toneClass}`}>
      <div className="ds-test-banner-left">
        <span className="ds-test-banner-dot" aria-hidden="true" />
        {result ? (
          <span role="status">
            {result.success ? '连接测试成功' : '连接测试失败'}：{result.message}
          </span>
        ) : (
          <span>{isTesting ? '正在验证数据源连通性…' : '尚未进行连通性测试，保存前可点击左下角「测试连接」验证。'}</span>
        )}
      </div>
      {result && (
        <span className={`pill ${result.success ? 'pill-success' : 'pill-danger'} mono`}>
          {result.success ? 'READY' : 'FAILED'}
        </span>
      )}
    </div>
  );
}

function schemaDiscoveryResult(result: SchemaDiscoveryResponse): DataSourceActionResult {
  const count = result.datasets.length;
  return {
    tone: 'success',
    message: `Schema 发现完成：${count} 个数据集`
  };
}

function ConnectionFields({
  type,
  advancedOpen,
  onToggleAdvanced
}: {
  type: DataSourceType;
  advancedOpen: boolean;
  onToggleAdvanced: () => void;
}) {
  if (isDatabaseSourceType(type)) {
    return (
      <>
        <div className="ds-form-host-port">
          <TextField label="主机" name="host" placeholder="db.internal.local" autoComplete="off" required />
          <TextField label="端口" name="port" type="number" min={1} max={65535} defaultValue={defaultDatabasePorts[type]} required />
        </div>
        <div className="form-row">
          <TextField label="数据库名" name="database" placeholder="whart_finance_db" autoComplete="off" required />
          <TextField label="Schema" name="schema" placeholder={type === 'SQLSERVER' ? 'dbo' : 'public'} autoComplete="off" />
        </div>
        <div className="form-row">
          <TextField label="用户名" name="username" placeholder="whart_reader" autoComplete="username" required />
          <TextField label="密码" name="password" type="password" placeholder="••••••••••••" autoComplete="new-password" />
        </div>
        <div className="ds-modal-accordion">
          <button
            type="button"
            className="ds-modal-accordion-trigger"
            aria-expanded={advancedOpen}
            onClick={onToggleAdvanced}
          >
            <span className="ds-modal-accordion-title">
              <SlidersHorizontal size={13} aria-hidden="true" style={{ color: 'var(--brand-sky)' }} />
              <span>传输安全协议与高级参数</span>
            </span>
            <ChevronDown size={13} aria-hidden="true" style={{ transform: advancedOpen ? 'rotate(180deg)' : 'none', transition: 'transform .15s' }} />
          </button>
          {advancedOpen && (
            <div className="ds-modal-accordion-body">
              <SelectField label="SSL 模式" name="sslMode" defaultValue="prefer">
                <option value="disable">不启用</option>
                <option value="prefer">自动协商</option>
                <option value="require">必须启用</option>
              </SelectField>
            </div>
          )}
        </div>
      </>
    );
  }

  if (type === 'REST_API') {
    return (
      <>
        <TextField label="接口地址" name="baseUrl" type="url" placeholder="https://api.example.com" autoComplete="off" required />
        <div className="form-row">
          <SelectField label="请求方法" name="method" defaultValue="GET">
            <option value="GET">GET</option>
            <option value="POST">POST</option>
          </SelectField>
          <SelectField label="认证方式" name="authType" defaultValue="NONE">
            <option value="NONE">无认证</option>
            <option value="BEARER">Bearer Token</option>
            <option value="API_KEY">API Key</option>
          </SelectField>
        </div>
        <div className="form-row">
          <TextField label="Header 名称" name="authHeader" placeholder="Authorization" autoComplete="off" />
          <TextField label="认证参数" name="authValue" type="password" autoComplete="new-password" />
        </div>
      </>
    );
  }

  if (type === 'CSV') {
    return (
      <>
        <TextField label="文件路径或地址" name="filePath" placeholder="/data/contracts.csv" autoComplete="off" required />
        <div className="form-row">
          <TextField label="分隔符" name="delimiter" defaultValue="," autoComplete="off" required />
          <TextField label="编码" name="encoding" defaultValue="UTF-8" autoComplete="off" required />
        </div>
        <SelectField label="首行标题" name="hasHeader" defaultValue="true">
          <option value="true">是</option>
          <option value="false">否</option>
        </SelectField>
      </>
    );
  }

  if (type === 'S3') {
    return (
      <>
        <div className="form-row">
          <TextField label="Bucket" name="bucket" autoComplete="off" required />
          <TextField label="Region" name="region" placeholder="ap-southeast-1" autoComplete="off" required />
        </div>
        <TextField label="对象前缀" name="prefix" placeholder="raw/contracts/" autoComplete="off" />
        <TextField label="Endpoint" name="endpoint" type="url" placeholder="https://s3.example.com" autoComplete="off" />
        <div className="form-row">
          <TextField label="Access Key" name="accessKeyId" autoComplete="off" />
          <TextField label="Secret Key" name="secretAccessKey" type="password" autoComplete="new-password" />
        </div>
      </>
    );
  }

  return (
    <>
      <TextField label="连接器名称" name="connectorName" autoComplete="off" required />
      <TextField label="连接地址" name="endpoint" autoComplete="off" required />
      <div className="form-row">
        <TextField label="用户名" name="username" autoComplete="username" />
        <TextField label="密码" name="password" type="password" autoComplete="new-password" />
      </div>
      <div className="form-row">
        <TextField label="参数名" name="parameterName" autoComplete="off" />
        <TextField label="参数值" name="parameterValue" autoComplete="off" />
      </div>
    </>
  );
}

function buildTestConnectionRequest(
  type: DataSourceType,
  data: FormData
): TestDataSourceConnectionRequest {
  return {
    type,
    configJson: JSON.stringify(buildConnectionConfig(type, data))
  };
}

function buildConnectionConfig(type: DataSourceType, data: FormData): Record<string, unknown> {
  if (isDatabaseSourceType(type)) {
    return compactConfig({
      host: formValue(data, 'host'),
      port: formNumber(data, 'port'),
      database: formValue(data, 'database'),
      schema: formValue(data, 'schema'),
      username: formValue(data, 'username'),
      password: formValue(data, 'password'),
      sslMode: formValue(data, 'sslMode')
    });
  }

  if (type === 'REST_API') {
    return compactConfig({
      baseUrl: formValue(data, 'baseUrl'),
      method: formValue(data, 'method'),
      authType: formValue(data, 'authType'),
      authHeader: formValue(data, 'authHeader'),
      authValue: formValue(data, 'authValue')
    });
  }

  if (type === 'CSV') {
    return compactConfig({
      filePath: formValue(data, 'filePath'),
      delimiter: formValue(data, 'delimiter'),
      encoding: formValue(data, 'encoding'),
      hasHeader: formValue(data, 'hasHeader') === 'true'
    });
  }

  if (type === 'S3') {
    return compactConfig({
      bucket: formValue(data, 'bucket'),
      region: formValue(data, 'region'),
      prefix: formValue(data, 'prefix'),
      endpoint: formValue(data, 'endpoint'),
      accessKeyId: formValue(data, 'accessKeyId'),
      secretAccessKey: formValue(data, 'secretAccessKey')
    });
  }

  const parameterName = formValue(data, 'parameterName');
  const parameterValue = formValue(data, 'parameterValue');
  return compactConfig({
    connectorName: formValue(data, 'connectorName'),
    endpoint: formValue(data, 'endpoint'),
    username: formValue(data, 'username'),
    password: formValue(data, 'password'),
    parameters: parameterName && parameterValue ? { [parameterName]: parameterValue } : undefined
  });
}

function isDatabaseSourceType(type: DataSourceType): type is DatabaseSourceType {
  return databaseSourceTypes.includes(type as DatabaseSourceType);
}

function formValue(data: FormData, name: string) {
  return String(data.get(name) ?? '').trim();
}

function formNumber(data: FormData, name: string) {
  const value = Number(formValue(data, name));
  return Number.isFinite(value) ? value : undefined;
}

function compactConfig(config: Record<string, unknown>) {
  return Object.fromEntries(Object.entries(config).filter(([, value]) => value !== undefined && value !== ''));
}

import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  ArrowDown,
  ArrowRight,
  Database,
  Pencil,
  RotateCcw,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  Tag,
  Trash2
} from 'lucide-react';
import { api } from '../../api/client';
import {
  useBackfillRule,
  useCreateMarkingRule,
  useDeleteMarkingRule,
  useUpdateMarkingRule
} from '../../api/hooks';
import type {
  BackfillResult,
  MarkingRule,
  ObjectQueryExpression,
  OntologyObjectType,
  OntologyProperty,
  SecurityMarking
} from '../../api/types';
import {
  Button,
  ConfirmModal,
  DropdownField,
  EmptyState,
  Modal,
  Select,
  Switch,
  TextField,
  showSuccessToast
} from '../../components/ui';
import {
  filterSupportedOperators,
  normalizeOperatorForDataType
} from '../../utils/objectQueryOperators';
import {
  CONDITION_OPERATORS,
  buildCondition,
  conditionFromExpression,
  describeCondition,
  emptyConditionEditorState,
  newPredicateKey,
  type ConditionEditorState
} from '../dataPermissionsModel';
import { MarkingBadge } from './MarkingsTab';
import { usePropertiesByTypeId } from './sharedHooks';

interface RuleEditorState {
  id?: string;
  name: string;
  objectTypeId: string;
  markingId: string;
  enabled: boolean;
  condition: ConditionEditorState;
}

type RuleFilterKind = 'ALL' | 'ENABLED' | 'DISABLED' | 'CONDITIONED' | 'ALWAYS_TRUE';

export function RulesTab({
  projectId,
  canManage,
  rules,
  isLoading,
  markings,
  objectTypes,
  createOpen,
  onCloseCreate
}: {
  projectId?: string;
  canManage: boolean;
  rules: MarkingRule[];
  isLoading: boolean;
  markings: SecurityMarking[];
  objectTypes: OntologyObjectType[];
  createOpen: boolean;
  onCloseCreate: () => void;
}) {
  const createRule = useCreateMarkingRule(projectId);
  const updateRule = useUpdateMarkingRule(projectId);
  const deleteRule = useDeleteMarkingRule(projectId);
  const backfill = useBackfillRule(projectId);

  const [selectedRuleId, setSelectedRuleId] = useState<string>();
  const [search, setSearch] = useState('');
  const [filterKind, setFilterKind] = useState<RuleFilterKind>('ALL');
  const [typeFilter, setTypeFilter] = useState('');
  const [editor, setEditor] = useState<RuleEditorState>();
  const [formError, setFormError] = useState<string>();
  const [deleting, setDeleting] = useState<MarkingRule>();
  const [backfilling, setBackfilling] = useState<MarkingRule>();
  const [backfillResult, setBackfillResult] = useState<BackfillResult>();
  const [confirmAlwaysTrue, setConfirmAlwaysTrue] = useState(false);
  const [objectTotals, setObjectTotals] = useState<Record<string, number | undefined>>({});

  useEffect(() => {
    if (createOpen) {
      setEditor({
        name: '',
        objectTypeId: objectTypes[0]?.id ?? '',
        markingId: markings[0]?.id ?? '',
        enabled: true,
        condition: emptyConditionEditorState()
      });
      setFormError(undefined);
    }
  }, [createOpen, objectTypes, markings]);

  const editorProperties = useQuery({
    queryKey: ['object-properties', projectId, editor?.objectTypeId],
    queryFn: () => api.properties(projectId!, editor!.objectTypeId),
    enabled: Boolean(projectId && editor?.objectTypeId)
  });

  // 条件列可读渲染需要各规则对象类型的属性显示名；按对象类型隔离防止同名 code 串味
  const ruleTypeIds = useMemo(
    () => Array.from(new Set(rules.map((rule) => rule.objectTypeId))),
    [rules]
  );
  const conditionProperties = usePropertiesByTypeId(projectId, ruleTypeIds, ruleTypeIds.length > 0);
  const objectTotal = backfilling ? objectTotals[backfilling.objectTypeId] : undefined;

  const typeById = useMemo(
    () => Object.fromEntries(objectTypes.map((type) => [type.id, type])),
    [objectTypes]
  );
  const markingById = useMemo(
    () => Object.fromEntries(markings.map((marking) => [marking.id, marking])),
    [markings]
  );

  const typeName = (typeId: string) => typeById[typeId]?.name ?? typeId;

  const conditionText = (rule: MarkingRule): string | undefined =>
    rule.conditionSummary
    ?? describeCondition(
      rule.condition as ObjectQueryExpression | null | undefined,
      Object.fromEntries(
        (conditionProperties.byType[rule.objectTypeId] ?? []).map((property) => [property.code, property.name])
      )
    )
    ?? (rule.condition ? JSON.stringify(rule.condition) : undefined);

  const filteredRules = useMemo(() => {
    const q = search.trim().toLowerCase();
    return rules.filter((rule) => {
      if (filterKind === 'ENABLED' && !rule.enabled) return false;
      if (filterKind === 'DISABLED' && rule.enabled) return false;
      if (filterKind === 'CONDITIONED' && !rule.condition) return false;
      if (filterKind === 'ALWAYS_TRUE' && Boolean(rule.condition)) return false;
      if (typeFilter && rule.objectTypeId !== typeFilter) return false;
      if (!q) return true;
      const objName = typeName(rule.objectTypeId).toLowerCase();
      const mkName = (markingById[rule.markingId]?.name ?? '').toLowerCase();
      return rule.name.toLowerCase().includes(q)
        || objName.includes(q)
        || mkName.includes(q);
    });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [rules, search, filterKind, typeFilter, typeById, markingById]);

  const activeRule = filteredRules.find((rule) => rule.id === selectedRuleId) ?? filteredRules[0];

  // 恒真规则的回填确认需要展示该类型的存量行数
  useEffect(() => {
    if (!backfilling || backfilling.condition || !projectId) return;
    setConfirmAlwaysTrue(false);
    if (objectTotals[backfilling.objectTypeId] !== undefined) return;
    let cancelled = false;
    api.objects(projectId, backfilling.objectTypeId, 0, 1).then((page) => {
      if (!cancelled) {
        setObjectTotals((prev) => ({ ...prev, [backfilling.objectTypeId]: page.totalElements }));
      }
    }).catch(() => {
      // 计数仅用于警示文案，失败时静默降级为不带数字的警告
    });
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [backfilling, projectId]);

  function closeEditor() {
    setEditor(undefined);
    setFormError(undefined);
    if (createOpen) onCloseCreate();
  }

  function openEdit(rule: MarkingRule) {
    setEditor({
      id: rule.id,
      name: rule.name,
      objectTypeId: rule.objectTypeId,
      markingId: rule.markingId,
      enabled: rule.enabled,
      condition: conditionFromExpression(rule.condition)
    });
    setFormError(undefined);
  }

  function submit() {
    if (!editor) return;
    setFormError(undefined);
    if (!editor.name.trim()) {
      setFormError('规则名称必填');
      return;
    }
    if (!editor.objectTypeId || !editor.markingId) {
      setFormError('对象类型与标记必选');
      return;
    }
    const condition = buildCondition(editor.condition, editorProperties.data ?? []);
    const revokeHint = '规则已保存。注意：存量对象的已有标记不会自动撤销，如需撤销请到对象浏览器手动撤标。';
    if (editor.id) {
      updateRule.mutate(
        {
          ruleId: editor.id,
          name: editor.name.trim(),
          objectTypeId: editor.objectTypeId,
          markingId: editor.markingId,
          condition,
          enabled: editor.enabled
        },
        {
          onSuccess: () => {
            closeEditor();
            showSuccessToast(revokeHint);
          }
        }
      );
    } else {
      createRule.mutate(
        {
          name: editor.name.trim(),
          objectTypeId: editor.objectTypeId,
          markingId: editor.markingId,
          condition,
          enabled: editor.enabled
        },
        { onSuccess: () => closeEditor() }
      );
    }
  }

  const enabledCount = rules.filter((item) => item.enabled).length;
  const activeObjectType = activeRule ? typeById[activeRule.objectTypeId] : undefined;
  const activeMarking = activeRule ? markingById[activeRule.markingId] : undefined;
  const activePropCount = activeRule ? (conditionProperties.byType[activeRule.objectTypeId] ?? []).length : 0;

  return (
    <div className="dp-rules-grid">
      <aside className="surface-card action-master-panel" aria-label="打标规则清单">
        <div className="action-master-head">
          <div>
            <h3>自动打标规则清单</h3>
            <span className="muted small">点击左侧规则查看右侧三段式评估流水线</span>
          </div>
          <span className="action-enabled-counter mono">{enabledCount} / {rules.length} 已启用</span>
        </div>

        <div className="action-master-filters">
          <div className="query-search-input action-list-search">
            <Search size={15} aria-hidden="true" />
            <input
              className="input"
              aria-label="搜索打标规则"
              placeholder="搜索规则名称 / 对象类型 / 标记"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
            />
          </div>
          <div className="admin-filter-pills" role="group" aria-label="按状态与条件筛选">
            {([
              ['ALL', '全部'],
              ['ENABLED', '已启用'],
              ['DISABLED', '已停用'],
              ['CONDITIONED', '带条件'],
              ['ALWAYS_TRUE', '恒真']
            ] as Array<[RuleFilterKind, string]>).map(([key, label]) => (
              <button
                key={key}
                type="button"
                aria-pressed={filterKind === key}
                className={`action-filter-pill${filterKind === key ? ' is-active' : ''}`}
                onClick={() => setFilterKind(key)}
              >
                {label}
              </button>
            ))}
          </div>
          {objectTypes.length > 0 && (
            <Select
              className="select filter-select"
              aria-label="按对象类型筛选规则"
              value={typeFilter}
              onChange={(event) => setTypeFilter(event.target.value)}
            >
              <option value="">全部对象类型</option>
              {objectTypes.map((type) => (
                <option key={type.id} value={type.id}>{type.name}</option>
              ))}
            </Select>
          )}
        </div>

        <div className="action-master-list">
          {isLoading ? (
            <p className="muted action-list-status">正在加载打标规则…</p>
          ) : rules.length === 0 ? (
            <EmptyState
              compact
              title="还没有打标规则"
              description="配置规则后，新写入的对象会按条件自动打标。"
            />
          ) : filteredRules.length === 0 ? (
            <EmptyState
              compact
              title="没有匹配的打标规则"
              description="请调整搜索词或筛选条件。"
              action={
                <Button
                  variant="ghost"
                  size="sm"
                  onClick={() => {
                    setSearch('');
                    setFilterKind('ALL');
                    setTypeFilter('');
                  }}
                >
                  重置筛选
                </Button>
              }
            />
          ) : (
            filteredRules.map((rule) => {
              const isSelected = activeRule?.id === rule.id;
              return (
                <div
                  key={rule.id}
                  className={`action-master-card${isSelected ? ' is-selected' : ''}${rule.enabled ? '' : ' is-disabled'}`}
                >
                  <div className="action-master-card-top">
                    <button
                      type="button"
                      className="action-master-select"
                      aria-pressed={isSelected}
                      onClick={() => setSelectedRuleId(rule.id)}
                    >
                      <span className={`action-row-icon${rule.enabled ? '' : ' is-off'}`} aria-hidden="true">
                        <SlidersHorizontal size={14} />
                      </span>
                      <span className="action-name-cell">
                        <strong>{rule.name}</strong>
                        <span className={`dp-rule-kind-tag ${rule.condition ? 'is-conditioned' : 'is-always'}`}>
                          {rule.condition ? '条件过滤打标' : '全量行恒真'}
                        </span>
                      </span>
                    </button>

                    {canManage ? (
                      <button
                        type="button"
                        role="switch"
                        aria-checked={rule.enabled}
                        aria-label={`${rule.enabled ? '停用' : '启用'} ${rule.name}`}
                        title={rule.enabled ? '点击停用规则' : '点击启用规则'}
                        className="switch-control action-card-switch"
                        disabled={updateRule.isPending}
                        onClick={() =>
                          updateRule.mutate({
                            ruleId: rule.id,
                            name: rule.name,
                            objectTypeId: rule.objectTypeId,
                            markingId: rule.markingId,
                            condition: rule.condition ?? undefined,
                            enabled: !rule.enabled
                          })
                        }
                      >
                        <span className="switch-thumb" />
                      </button>
                    ) : (
                      <span className={`status-pill ${rule.enabled ? 'status-ok' : 'status-off'}`}>
                        <span className="dot" aria-hidden="true" />
                        {rule.enabled ? '启用' : '停用'}
                      </span>
                    )}
                  </div>

                  <div className="dp-rule-card-flow" onClick={() => setSelectedRuleId(rule.id)}>
                    <span className="type-icon-cell">
                      <span className="dp-object-dot" aria-hidden="true" />
                      <span>{typeName(rule.objectTypeId)}</span>
                    </span>
                    <ArrowRight size={13} className="dp-flow-arrow" aria-hidden="true" />
                    <MarkingBadge markingId={rule.markingId} markings={markings} />
                  </div>

                  <div className="dp-rule-card-actions">
                    <span className="muted small mono">#{rule.id.slice(0, 8)}</span>
                    {canManage && (
                      <span className="row-actions">
                        <Button
                          variant="ghost"
                          size="sm"
                          title="回填（对存量对象评估本规则）"
                          onClick={() => {
                            setBackfillResult(undefined);
                            setBackfilling(rule);
                          }}
                        >
                          ↻
                        </Button>
                        <Button variant="ghost" size="sm" title="编辑" onClick={() => openEdit(rule)}>
                          ✎
                        </Button>
                        <Button variant="ghost" size="sm" title="删除" onClick={() => setDeleting(rule)}>
                          🗑
                        </Button>
                      </span>
                    )}
                  </div>
                </div>
              );
            })
          )}
        </div>
      </aside>

      <div className="surface-card action-detail-panel" aria-label="规则评估流水线详情">
        {activeRule ? (
          <>
            <div className="action-detail-head">
              <div className="action-detail-title-block">
                <div className="action-detail-badges">
                  <span className="admin-hero-badge mono">
                    <SlidersHorizontal size={12} aria-hidden="true" />
                    MARKING RULE PIPELINE
                  </span>
                  <span className={`status-pill ${activeRule.enabled ? 'status-ok' : 'status-off'}`}>
                    <span className="dot" aria-hidden="true" />
                    {activeRule.enabled ? '启用' : '停用'}
                  </span>
                </div>
                <h3>{activeRule.name}</h3>
                <p className="action-detail-desc">
                  当目标对象写入或执行存量回填时，按下方流水线评估匹配条件并附加安全标记。
                </p>
              </div>
              {canManage && (
                <div className="row-actions">
                  <Button
                    variant="secondary"
                    size="sm"
                    onClick={() => {
                      setBackfillResult(undefined);
                      setBackfilling(activeRule);
                    }}
                  >
                    <RotateCcw size={13} aria-hidden="true" />
                    回填存量
                  </Button>
                  <Button variant="secondary" size="sm" onClick={() => openEdit(activeRule)}>
                    <Pencil size={13} aria-hidden="true" />
                    编辑规则
                  </Button>
                  <Button variant="danger" size="sm" onClick={() => setDeleting(activeRule)}>
                    <Trash2 size={13} aria-hidden="true" />
                    删除
                  </Button>
                </div>
              )}
            </div>

            <div className="action-pipeline-workbench">
              <section className="dp-pipeline-stage is-scope">
                <div className="dp-stage-head">
                  <span className="dp-stage-kicker mono">
                    <Database size={13} aria-hidden="true" />
                    STEP 1 · 监听对象范围 (TARGET SCOPE)
                  </span>
                  <span className="pill pill-info mono">{activePropCount} 个属性可用于条件</span>
                </div>
                <div className="dp-stage-meta-grid">
                  <div className="dp-stage-meta-item">
                    <span>目标对象类型</span>
                    <strong>{typeName(activeRule.objectTypeId)}</strong>
                  </div>
                  <div className="dp-stage-meta-item">
                    <span>类型编码</span>
                    <strong className="mono">{activeObjectType?.code ?? activeRule.objectTypeId}</strong>
                  </div>
                </div>
              </section>

              <div className="dp-stage-connector" aria-hidden="true">
                <ArrowDown size={15} />
              </div>

              <section className="dp-pipeline-stage is-condition">
                <div className="dp-stage-head">
                  <span className="dp-stage-kicker mono">
                    <ShieldCheck size={13} aria-hidden="true" />
                    STEP 2 · 匹配条件断言 (CONDITION EXPRESSION)
                  </span>
                  <span className={`dp-rule-kind-tag ${activeRule.condition ? 'is-conditioned' : 'is-always'}`}>
                    {activeRule.condition ? '条件表达式匹配' : '无条件 · 恒真匹配'}
                  </span>
                </div>
                <div className="dp-condition-box">
                  {activeRule.condition ? (
                    <span
                      className="condition-readable"
                      title={JSON.stringify(activeRule.condition)}
                    >
                      {conditionText(activeRule)}
                    </span>
                  ) : (
                    <span>恒真（匹配全部行）</span>
                  )}
                </div>
                <pre className="dp-json-pre mono">
                  {JSON.stringify(activeRule.condition ?? { mode: 'ALWAYS_TRUE', match: 'ALL_ROWS' }, null, 2)}
                </pre>
              </section>

              <div className="dp-stage-connector" aria-hidden="true">
                <ArrowDown size={15} />
              </div>

              <section className="dp-pipeline-stage is-effect">
                <div className="dp-stage-head">
                  <span className="dp-stage-kicker mono">
                    <Tag size={13} aria-hidden="true" />
                    STEP 3 · 授予安全标记 (APPLIED SECURITY MARKING)
                  </span>
                  {activeMarking && <code className="code-inline">{activeMarking.code}</code>}
                </div>
                <div className="dp-stage-meta-grid">
                  <div className="dp-stage-meta-item">
                    <span>输出安全标记</span>
                    <div>
                      <MarkingBadge markingId={activeRule.markingId} markings={markings} />
                    </div>
                  </div>
                  <div className="dp-stage-meta-item">
                    <span>生效策略</span>
                    <strong>{activeMarking?.description || '仅持有对应通行权的成员可见'}</strong>
                  </div>
                </div>
              </section>
            </div>
          </>
        ) : (
          <EmptyState
            compact
            title="未选中打标规则"
            description="在左侧选择一条规则以检视其触发对象、条件表达式与安全标记流水线。"
          />
        )}
      </div>

      {editor && (
        <Modal
          open
          size="md"
          icon={<SlidersHorizontal size={17} />}
          eyebrow="MARKING RULE · 自动打标条件"
          title={editor.id ? '编辑规则' : '新建规则'}
          subtitle="配置目标对象与前置条件表达式，命中后自动赋予对应安全标记。"
          onClose={closeEditor}
          footer={
            <>
              {formError && <span className="form-error">{formError}</span>}
              <Button variant="secondary" onClick={closeEditor}>取消</Button>
              <Button
                variant="primary"
                disabled={createRule.isPending || updateRule.isPending}
                onClick={submit}
              >
                {createRule.isPending || updateRule.isPending ? '保存中…' : '保存'}
              </Button>
            </>
          }
        >
          <RuleEditor
            editor={editor}
            objectTypes={objectTypes}
            markings={markings}
            properties={editorProperties.data ?? []}
            onChange={(patch) => setEditor((prev) => (prev ? { ...prev, ...patch } : prev))}
          />
        </Modal>
      )}

      <ConfirmModal
        open={Boolean(deleting)}
        tone="danger"
        icon={<Trash2 size={17} />}
        eyebrow="DANGER ACTION · 移除确认"
        title="删除规则"
        subtitle="删除自动打标规则后将不再对新对象生效。"
        description={deleting ? `确认删除规则「${deleting.name}」？已打标对象上的标记不会被移除。` : undefined}
        confirmLabel={deleteRule.isPending ? '删除中…' : '确认删除'}
        isPending={deleteRule.isPending}
        onConfirm={() => deleting && deleteRule.mutate(deleting.id, { onSuccess: () => setDeleting(undefined) })}
        onClose={() => setDeleting(undefined)}
      />

      <Modal
        open={Boolean(backfilling)}
        tone="info"
        icon={<RotateCcw size={17} />}
        eyebrow="BACKFILL EVALUATION · 存量回填"
        title="回填规则"
        subtitle="对历史存量对象重新评估打标规则，仅新增打标、不自动撤标。"
        onClose={() => setBackfilling(undefined)}
        footer={
          backfilling ? (
            <>
              <Button type="button" variant="secondary" onClick={() => setBackfilling(undefined)}>关闭</Button>
              <Button
                type="button"
                variant="primary"
                disabled={backfill.isPending || (!backfilling.condition && !confirmAlwaysTrue)}
                onClick={() =>
                  backfill.mutate(backfilling.id, {
                    onSuccess: (result) => {
                      showSuccessToast(
                        `回填完成：评估 ${result.evaluated}，命中 ${result.matched}，新增打标 ${result.applied}`
                      );
                      setBackfillResult(result);
                    }
                  })
                }
              >
                {backfill.isPending ? '回填中…' : '确认回填'}
              </Button>
            </>
          ) : undefined
        }
      >
        {backfilling && (
          <div className="stack-form" style={{ marginBottom: 0 }}>
            <p className="muted">
              对「{typeName(backfilling.objectTypeId)}」的全部存量对象重新评估规则「{backfilling.name}」并打标？
            </p>
            {Boolean(backfilling.condition) && (
              <p>
                <span className="muted small">命中条件：</span>
                <span
                  className="condition-readable"
                  title={JSON.stringify(backfilling.condition)}
                >
                  {conditionText(backfilling)}
                </span>
              </p>
            )}
            {!backfilling.condition && (
              <div className="backfill-warning">
                <label className="check">
                  <Switch
                    checked={confirmAlwaysTrue}
                    ariaLabel="确认对全部行打标"
                    onCheckedChange={(checked) => setConfirmAlwaysTrue(checked)}
                  />
                  <span>
                    <strong>
                      该规则无条件（恒真），回填将对「{typeName(backfilling.objectTypeId)}」的全部
                      {objectTotal !== undefined ? ` ${objectTotal} ` : ' '}
                      行数据打标，可能让大量数据对成员不可见。
                    </strong>
                    请确认这是预期操作。
                  </span>
                </label>
              </div>
            )}
            <p className="muted small">回填只会新增打标，不会撤销既有标记（含未命中行）；撤销需到对象浏览器手动撤标。</p>
            {backfillResult && (
              <p>
                <span className="pill pill-info">
                  评估 {backfillResult.evaluated} · 命中 {backfillResult.matched} · 新增打标 {backfillResult.applied}
                </span>
              </p>
            )}
          </div>
        )}
      </Modal>
    </div>
  );
}

function RuleEditor({
  editor,
  objectTypes,
  markings,
  properties,
  onChange
}: {
  editor: RuleEditorState;
  objectTypes: OntologyObjectType[];
  markings: SecurityMarking[];
  properties: OntologyProperty[];
  onChange: (patch: Partial<RuleEditorState>) => void;
}) {
  return (
    <div className="rule-editor">
      <section className="rule-section">
        <div className="rule-section-head">
          <h4>基本信息</h4>
        </div>
        <div className="rule-grid">
          <div className="rule-span">
            <TextField
              label="规则名称 *"
              value={editor.name}
              onChange={(event) => onChange({ name: event.target.value })}
              placeholder="例如：高价值客户自动打标"
            />
          </div>
          <DropdownField
            label="对象类型 *"
            value={editor.objectTypeId}
            options={[
              { value: '', label: '请选择…' },
              ...objectTypes.map((type) => ({ value: type.id, label: type.name }))
            ]}
            onChange={(value) => {
              onChange({ objectTypeId: value, condition: emptyConditionEditorState() });
            }}
          />
          <DropdownField
            label="标记 *"
            value={editor.markingId}
            options={[
              { value: '', label: '请选择…' },
              ...markings.map((marking) => ({ value: marking.id, label: marking.name }))
            ]}
            onChange={(value) => onChange({ markingId: value })}
          />
        </div>
        <label className="check rule-enabled">
          <Switch
            checked={editor.enabled}
            ariaLabel="启用规则"
            onCheckedChange={(checked) => onChange({ enabled: checked })}
          />
          启用规则
        </label>
      </section>

      <section className="rule-section">
        <div className="rule-section-head">
          <h4>匹配条件</h4>
          <span className="muted small">留空 = 恒真（命中该类型全部行）</span>
          <Button
            variant="secondary"
            size="sm"
            disabled={!editor.objectTypeId || properties.length === 0}
            onClick={() =>
              onChange({
                condition: {
                  ...editor.condition,
                  predicates: [
                    ...editor.condition.predicates,
                    { key: newPredicateKey(), property: '', operator: 'EQ', value: '' }
                  ]
                }
              })
            }
          >
            + 添加条件
          </Button>
        </div>
        {editor.condition.predicates.length === 0 && (
          <p className="rule-empty">无条件 = 恒真规则，对该类型的每一行打标。</p>
        )}
        {editor.condition.predicates.length > 1 && (
          <div className="rule-combinator">
            <DropdownField
              label="组合方式"
              value={editor.condition.combinator}
              options={[
                { value: 'AND', label: '全部满足（AND）' },
                { value: 'OR', label: '任一满足（OR）' }
              ]}
              onChange={(value) =>
                onChange({ condition: { ...editor.condition, combinator: value as 'AND' | 'OR' } })
              }
            />
          </div>
        )}
        {editor.condition.predicates.map((predicate, index) => {
          const selectedProperty = properties.find((property) => property.code === predicate.property);
          const availableOperators = filterSupportedOperators(CONDITION_OPERATORS, selectedProperty?.dataType);
          const effectiveOperator = normalizeOperatorForDataType(
            predicate.operator,
            CONDITION_OPERATORS,
            selectedProperty?.dataType
          );
          return (
            <div key={predicate.key} className="rule-predicate">
              <DropdownField
                label={`属性 ${index + 1}`}
                value={predicate.property}
                disabled={!editor.objectTypeId || properties.length === 0}
                options={[
                  { value: '', label: '选择属性…' },
                  ...properties.map((property) => ({
                    value: property.code,
                    label: `${property.name}（${property.dataType}）`
                  }))
                ]}
                onChange={(value) => {
                  const nextProperty = properties.find((property) => property.code === value);
                  onChange({
                    condition: {
                      ...editor.condition,
                      predicates: editor.condition.predicates.map((row, rowIndex) =>
                        rowIndex === index
                          ? {
                              ...row,
                              property: value,
                              operator: normalizeOperatorForDataType(
                                row.operator,
                                CONDITION_OPERATORS,
                                nextProperty?.dataType
                              )
                            }
                          : row)
                    }
                  });
                }}
              />
              <div className="rule-predicate-operator">
                <DropdownField
                  label={`操作符 ${index + 1}`}
                  value={effectiveOperator}
                  options={availableOperators.map((operator) => ({ value: operator, label: operator }))}
                  onChange={(value) =>
                    onChange({
                      condition: {
                        ...editor.condition,
                        predicates: editor.condition.predicates.map((row, rowIndex) =>
                          rowIndex === index ? { ...row, operator: value as ConditionEditorState['predicates'][number]['operator'] } : row)
                      }
                    })
                  }
                />
              </div>
              {effectiveOperator !== 'EXISTS' && (
                <div className="rule-predicate-value">
                  <TextField
                    label={`值 ${index + 1}`}
                    value={predicate.value}
                    hint={effectiveOperator === 'IN' ? '多个值用英文逗号分隔' : undefined}
                    onChange={(event) =>
                      onChange({
                        condition: {
                          ...editor.condition,
                          predicates: editor.condition.predicates.map((row, rowIndex) =>
                            rowIndex === index ? { ...row, value: event.target.value } : row)
                        }
                      })
                    }
                  />
                </div>
              )}
              <Button
                variant="ghost"
                size="sm"
                className="rule-predicate-remove"
                title="删除条件"
                onClick={() =>
                  onChange({
                    condition: {
                      ...editor.condition,
                      predicates: editor.condition.predicates.filter((_, rowIndex) => rowIndex !== index)
                    }
                  })
                }
              >
                🗑
              </Button>
            </div>
          );
        })}
        <p className="rule-hint">
          条件为空即恒真规则；后端不支持把已有条件的规则改回恒真 — 如需恒真请删除后重建。
        </p>
        <p className="rule-hint">
          修改条件只影响之后的评估：存量对象上已打的标记不会自动撤销，如需撤销请到对象浏览器手动撤标或按新条件回填前先清理旧标。
        </p>
      </section>
    </div>
  );
}

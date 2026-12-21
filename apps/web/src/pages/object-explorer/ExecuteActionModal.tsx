import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { Zap } from 'lucide-react';
import { api } from '../../api/client';
import type {
  ActionParameterDefinition,
  ActionPropertyRule,
  ActionRunSummary,
  ActionTypeSummary,
  DataPermissionMe,
  ObjectRecordSummary
} from '../../api/types';
import { Button, Modal, SelectField, TextField } from '../../components/ui';

export function resolveRuleValue(
  rule: ActionPropertyRule,
  params: Record<string, unknown>,
  currentUser = '当前用户',
  submitTime = '提交时间'
): string {
  switch (rule.valueSource) {
    case 'PARAM':
      return params[rule.paramName ?? ''] !== undefined && params[rule.paramName ?? ''] !== ''
        ? String(params[rule.paramName ?? ''])
        : `«${rule.paramName ?? ''} 待填»`;
    case 'STATIC':
      return rule.staticValue ?? '';
    case 'CURRENT_USER':
      return currentUser;
    case 'SUBMIT_TIME':
      return submitTime;
    default:
      return '';
  }
}

export function ExecuteActionModal({
  projectId,
  objectTypeId,
  detail,
  targetObjectIds,
  targetScopeLabel,
  meProfile,
  onClose
}: {
  projectId?: string;
  objectTypeId: string;
  detail?: ObjectRecordSummary;
  targetObjectIds?: string[];
  targetScopeLabel?: string;
  /** 数据权限简档(WHONTO-38):含 DENY 的动作在入口处隐藏(后端仍会 403 兜底)。 */
  meProfile?: DataPermissionMe;
  onClose: () => void;
}) {
  const actionTypes = useQuery({
    queryKey: ['actionTypes', projectId, '', objectTypeId, true, 0, 200],
    queryFn: () => api.actionTypes(projectId!, { targetObjectTypeId: objectTypeId, enabledOnly: true, size: 200 }),
    enabled: Boolean(projectId)
  });
  const [typeId, setTypeId] = useState('');
  const [params, setParams] = useState<Record<string, string>>({});
  const [result, setResult] = useState<ActionRunSummary>();
  const [error, setError] = useState<string>();
  const [executing, setExecuting] = useState(false);
  const requestId = useMemo(
    () => 'req-' + (typeof crypto !== 'undefined' && crypto.randomUUID ? crypto.randomUUID() : Math.random().toString(16).slice(2)),
    []
  );

  // Apply-DENY 动作从入口隐藏(后端执行时仍会 403);me 未加载(undefined)时不做过滤。
  const available = (actionTypes.data?.items ?? [])
    .filter((type) => !meProfile?.actionApplyDenyIds?.includes(type.id));
  const selected = available.find((type) => type.id === typeId);

  const preview = selected?.propertyRules ?? [];
  const webhookNote = selected?.webhooks?.length
    ? `执行成功后将触发 ${selected.webhooks.length} 个 Webhook（通知外部系统）`
    : '';

  const submit = async () => {
    if (!projectId || !selected) return;
    setError(undefined);
    const missing = selected.parameters
      .filter((p) => p.required && !params[p.name])
      .map((p) => p.label ?? p.name);
    if (missing.length) {
      setError(`必填参数未填：${missing.join('、')}`);
      return;
    }
    setExecuting(true);
    try {
      const run = await api.executeAction(projectId, selected.id, {
        requestId,
        params,
        objectIds: targetObjectIds ?? (detail ? [detail.id] : [])
      });
      setResult(run);
    } catch (exception) {
      setError((exception as Error).message);
    } finally {
      setExecuting(false);
    }
  };

  return (
    <Modal
      open
      icon={<Zap size={17} />}
      eyebrow="ACTION EXECUTION · 动作执行"
      title={result ? `${selected?.name ?? ''} · ${result.status}` : '执行动作'}
      subtitle={result ? '动作执行已完成，可核对逐对象生效详情。' : '选择要执行的动作并填写运行参数。'}
      onClose={onClose}
      footer={
        result ? (
          <>
            <Button variant="secondary" onClick={onClose}>关闭</Button>
            <Link className="button primary" to={`/action-runs/${result.id}`}>查看运行详情</Link>
          </>
        ) : (
          <>
            {error && <span className="form-error">{error}</span>}
            <Button variant="secondary" onClick={onClose}>取消</Button>
            <Button variant="primary" onClick={submit} disabled={executing || !selected}>
              {executing ? '执行中…' : '执行动作'}
            </Button>
          </>
        )
      }
    >
      {result ? (
        <div>
          <p>
            成功 <strong>{result.succeeded}</strong> / 失败 <strong>{result.failed}</strong> / 共 {result.targetCount} 个对象
            <span className="muted small"> · requestId: <code>{result.requestId}</code></span>
          </p>
          <table className="table">
            <thead><tr><th>对象</th><th>结果</th><th>说明</th></tr></thead>
            <tbody>
              {result.objectResults.map((objectResult) => (
                <tr key={objectResult.objectId}>
                  <td>{objectResult.primaryKey ?? objectResult.objectId.slice(0, 8)}</td>
                  <td className={objectResult.status === 'SUCCEEDED' ? 'ok' : 'fail'}>{objectResult.status}</td>
                  <td className="small">
                    {objectResult.errorCode
                      ? `${objectResult.errorCode}：${objectResult.errorMessage ?? ''}`
                      : `已应用 ${objectResult.appliedEditCount} 条属性编辑`}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <div className="execute-action-form">
          {targetScopeLabel && (
            <p className="hint">执行范围：{targetScopeLabel}</p>
          )}
          <SelectField
            label="动作类型"
            value={typeId}
            onChange={(event) => {
              setTypeId(event.target.value);
              setParams({});
            }}
          >
            <option value="">请选择…</option>
            {available.map((type) => (
              <option key={type.id} value={type.id}>{type.name}（{type.code}）</option>
            ))}
          </SelectField>
          {available.length === 0 && <p className="muted">该对象类型暂无可执行的启用动作。</p>}
          {selected && <p className="muted small">{selected.description ?? selected.name}</p>}

          {selected?.preconditions.length ? (
            <p className="hint">
              前置条件：{selected.preconditions
                .map((c) => `${c.propertyCode} ${c.operator === 'EQ' ? '=' : c.operator === 'NE' ? '≠' : '非空'}${c.operator === 'NOT_NULL' ? '' : ' ' + (c.value ?? '')}`)
                .join('；')}
              ，不满足的对象记为 ACTION_PRECONDITION_FAILED
            </p>
          ) : null}

          {(selected?.parameters ?? []).map((parameter) => (
            <ParameterInput
              key={parameter.name}
              parameter={parameter}
              value={params[parameter.name] ?? ''}
              onChange={(value) => setParams((current) => ({ ...current, [parameter.name]: value }))}
            />
          ))}

          {preview.length > 0 && (
            <div className="action-preview">
              <div className="muted small">将应用的属性修改（叠加编辑，注水不覆盖）：</div>
              {preview.map((rule) => (
                <div key={rule.propertyCode} className="preview-row">
                  <span className="muted">{rule.propertyCode}</span>
                  <span className="strikethrough muted">
                    {detail?.properties?.[rule.propertyCode] !== undefined
                      ? String(detail.properties[rule.propertyCode])
                      : '（空）'}
                  </span>
                  <span>→</span>
                  <strong>{resolveRuleValue(rule, params)}</strong>
                </div>
              ))}
              {webhookNote && <p className="muted small">🔗 {webhookNote}</p>}
            </div>
          )}

          <p className="muted small">
            幂等保护：本次执行 <code>{requestId}</code> · 提交失败重试将复用同一 requestId，不会重复执行
          </p>
        </div>
      )}
    </Modal>
  );
}

function ParameterInput({
  parameter,
  value,
  onChange
}: {
  parameter: ActionParameterDefinition;
  value: string;
  onChange: (value: string) => void;
}) {
  if (parameter.type === 'enum') {
    return (
      <SelectField
        label={`${parameter.label ?? parameter.name}${parameter.required ? ' *' : ''}`}
        value={value}
        onChange={(event) => onChange(event.target.value)}
      >
        <option value="">请选择…</option>
        {(parameter.enumValues ?? []).map((option) => (
          <option key={option} value={option}>{option}</option>
        ))}
      </SelectField>
    );
  }
  if (parameter.type === 'boolean') {
    return (
      <SelectField
        label={`${parameter.label ?? parameter.name}${parameter.required ? ' *' : ''}`}
        value={value}
        onChange={(event) => onChange(event.target.value)}
      >
        <option value="">请选择…</option>
        <option value="true">true</option>
        <option value="false">false</option>
      </SelectField>
    );
  }
  return (
    <TextField
      label={`${parameter.label ?? parameter.name}${parameter.required ? ' *' : ''}`}
      value={value}
      onChange={(event) => onChange(event.target.value)}
      type={parameter.type === 'number' ? 'number' : 'text'}
    />
  );
}

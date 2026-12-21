import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Bot, Cpu, KeyRound, Plus, Server, ShieldCheck, Sparkles, Trash2, Zap } from 'lucide-react';
import { api } from '../api/client';
import { hasPermission } from '../api/permissions';
import type { AiProviderCollection, AiProviderConfig, ProjectPermission, UpdateAiProviderConfigRequest } from '../api/types';
import { Button, EmptyState, SelectField, Switch, TextField } from '../components/ui';

type ModelDraft = {
  id?: string;
  localId: string;
  displayName: string;
  modelName: string;
  enabled: boolean;
  defaultModel: boolean;
  sortOrder: number;
};

type ProviderDraft = {
  id?: string;
  name: string;
  providerType: string;
  enabled: boolean;
  baseUrl: string;
  apiKey: string;
  clearApiKey: boolean;
  timeoutSeconds: string;
  defaultProvider: boolean;
  maskedApiKey?: string;
  apiKeyConfigured: boolean;
  models: ModelDraft[];
};

type SelectedProviderKey = string | 'new';

const providerOptions = [
  { value: 'openai-compatible', label: 'OpenAI-compatible' },
  { value: 'openai', label: 'OpenAI' },
  { value: 'azure-openai', label: 'Azure OpenAI' },
  { value: 'deepseek', label: 'DeepSeek' },
  { value: 'qwen', label: '通义千问' },
  { value: 'zhipu', label: '智谱 GLM' },
  { value: 'moonshot', label: 'Moonshot' },
  { value: 'baichuan', label: '百川智能' },
  { value: 'ollama', label: 'Ollama / 本地模型' },
  { value: 'private', label: '私有模型服务' }
];

export function AiProviderConfigPage({
  projectId,
  permissions
}: {
  projectId?: string;
  permissions?: ProjectPermission[];
}) {
  const queryClient = useQueryClient();
  const canReadProviders = hasPermission(permissions, 'AI_CONFIG_READ');
  const canManageProviders = hasPermission(permissions, 'AI_CONFIG_MANAGE');
  const providersQuery = useQuery({
    queryKey: ['ai-providers', projectId],
    queryFn: () => api.aiProviders(projectId!),
    enabled: Boolean(projectId && canReadProviders)
  });
  const [selectedProviderKey, setSelectedProviderKey] = useState<SelectedProviderKey>('new');
  const [isCreatingNew, setIsCreatingNew] = useState(false);
  const [draft, setDraft] = useState<ProviderDraft>(() => createEmptyDraft());

  const providers = providersQuery.data?.providers ?? [];
  const selectedProvider = useMemo(() => providers.find((provider) => provider.id === selectedProviderKey), [providers, selectedProviderKey]);

  useEffect(() => {
    if (providers.length === 0) {
      setIsCreatingNew(false);
      setSelectedProviderKey('new');
      if (draft.id || selectedProviderKey !== 'new') {
        setDraft(createEmptyDraft());
      }
      return;
    }
    if (isCreatingNew && !draft.id) {
      return;
    }
    if (selectedProvider) {
      setDraft(toDraft(selectedProvider));
      return;
    }
    if (!providers.some((provider) => provider.id === selectedProviderKey)) {
      setIsCreatingNew(false);
      setSelectedProviderKey(providers[0].id);
      setDraft(toDraft(providers[0]));
    }
  }, [draft.id, isCreatingNew, providersQuery.dataUpdatedAt, selectedProviderKey]);

  const invalidateProviders = () => queryClient.invalidateQueries({ queryKey: ['ai-providers', projectId] });
  const saveMutation = useMutation({
    mutationFn: async (currentDraft: ProviderDraft) => {
      const request = toRequest(currentDraft);
      if (currentDraft.id) {
        return api.updateAiProvider(projectId!, currentDraft.id, request);
      }
      return api.createAiProvider(projectId!, request);
    },
    onSuccess: async (provider) => {
      setIsCreatingNew(false);
      setSelectedProviderKey(provider.id);
      setDraft(toDraft(provider));
      queryClient.setQueryData<AiProviderCollection | undefined>(['ai-providers', projectId], (current) =>
        current
          ? {
              ...current,
              defaultProviderId: provider.defaultProvider ? provider.id : current.defaultProviderId,
              defaultModelId: provider.models.find((model) => model.defaultModel)?.id ?? current.defaultModelId,
              providers: upsertProvider(current.providers, provider)
            }
          : current
      );
      await invalidateProviders();
    }
  });
  const deleteMutation = useMutation({
    mutationFn: (providerId: string) => api.deleteAiProvider(projectId!, providerId),
    onSuccess: async (_, providerId) => {
      const remaining = providers.filter((provider) => provider.id !== providerId);
      setIsCreatingNew(false);
      setSelectedProviderKey(remaining[0]?.id ?? 'new');
      if (!remaining.length) {
        setDraft(createEmptyDraft());
      }
      queryClient.setQueryData<AiProviderCollection | undefined>(['ai-providers', projectId], (current) =>
        current
          ? {
              ...current,
              defaultProviderId: current.defaultProviderId === providerId ? remaining[0]?.id : current.defaultProviderId,
              defaultModelId:
                current.providers.find((provider) => provider.id === providerId)?.models.find((model) => model.defaultModel)?.id === current.defaultModelId
                  ? remaining[0]?.models.find((model) => model.defaultModel)?.id
                  : current.defaultModelId,
              providers: current.providers.filter((provider) => provider.id !== providerId)
            }
          : current
      );
      await invalidateProviders();
    }
  });

  const enabledProviders = providers.filter((provider) => provider.enabled).length;
  const configuredProviders = providers.filter((provider) => provider.apiKeyConfigured).length;
  const totalModels = providers.reduce((sum, provider) => sum + provider.models.length, 0);
  const enabledModels = providers.reduce((sum, provider) => sum + provider.models.filter((model) => model.enabled).length, 0);
  const defaultProviderEntry = providers.find((provider) => provider.defaultProvider);
  const defaultModelEntry = defaultProviderEntry?.models.find((model) => model.defaultModel);
  const draftDefaultModel = draft.models.find((model) => model.defaultModel);
  const selectedProviderTypeLabel = providerOptions.find((opt) => opt.value === draft.providerType)?.label ?? draft.providerType;

  const renderHeroHeader = (actionsNode?: React.ReactNode) => (
    <div className="ai-provider-hero surface-card">
      <div className="ai-provider-hero-glow" aria-hidden="true" />
      <div className="ai-provider-hero-copy">
        <span className="ai-provider-hero-badge mono">
          <Bot size={12} aria-hidden="true" />
          AI GATEWAY · 项目级配置
        </span>
        <h2>AI 模型网关与供应商调度</h2>
        <p>配置项目可用的 AI 供应商、模型与密钥。</p>
      </div>
      {actionsNode && <div className="ai-provider-hero-actions">{actionsNode}</div>}
    </div>
  );

  function patchDraft(patch: Partial<ProviderDraft>) {
    setDraft((current) => ({ ...current, ...patch }));
  }

  function patchModel(localId: string, patch: Partial<ModelDraft>) {
    setDraft((current) => ({
      ...current,
      models: current.models.map((model) => (model.localId === localId ? { ...model, ...patch } : model))
    }));
  }

  function selectProvider(provider: AiProviderConfig) {
    setIsCreatingNew(false);
    setSelectedProviderKey(provider.id);
    setDraft(toDraft(provider));
  }

  function addProvider() {
    setIsCreatingNew(true);
    setSelectedProviderKey('new');
    setDraft(createEmptyDraft());
  }

  function addModel() {
    setDraft((current) => {
      const nextModel = createEmptyModelDraft(current.models.length);
      return { ...current, models: current.models.concat(nextModel) };
    });
  }

  function removeModel(localId: string) {
    setDraft((current) => {
      const remaining = current.models.filter((model) => model.localId !== localId);
      if (!remaining.length) {
        return { ...current, models: [] };
      }
      if (!remaining.some((model) => model.defaultModel)) {
        remaining[0] = { ...remaining[0], defaultModel: true, enabled: true };
      }
      return {
        ...current,
        models: remaining.map((model, index) => ({
          ...model,
          sortOrder: Number(model.sortOrder) || (index + 1) * 10
        }))
      };
    });
  }

  function setDefaultModel(localId: string) {
    setDraft((current) => ({
      ...current,
      models: current.models.map((model) => ({
        ...model,
        defaultModel: model.localId === localId,
        enabled: model.localId === localId ? true : model.enabled
      }))
    }));
  }

  function setModelEnabled(localId: string, enabled: boolean) {
    setDraft((current) => {
      const nextModels = current.models.map((model) => {
        if (model.localId !== localId) return model;
        return {
          ...model,
          enabled,
          defaultModel: enabled ? model.defaultModel : false
        };
      });
      if (!nextModels.some((model) => model.defaultModel) && nextModels.length) {
        const firstEnabled = nextModels.find((model) => model.enabled) ?? nextModels[0];
        return {
          ...current,
          models: nextModels.map((model) => ({
            ...model,
            defaultModel: model.localId === firstEnabled.localId,
            enabled: model.localId === firstEnabled.localId ? true : model.enabled
          }))
        };
      }
      return { ...current, models: nextModels };
    });
  }

  function onSave() {
    saveMutation.mutate(draft);
  }

  function onDelete() {
    if (!draft.id) {
      addProvider();
      return;
    }
    deleteMutation.mutate(draft.id);
  }

  if (!canReadProviders) {
    return (
      <section className="page-stack ai-provider-page">
        {renderHeroHeader()}
        <div className="ai-provider-notice" role="alert">
          当前项目角色缺少 AI_CONFIG_READ，无法查看供应商配置。
        </div>
      </section>
    );
  }

  if (providersQuery.isLoading) {
    return (
      <section className="page-stack ai-provider-page">
        {renderHeroHeader(
          <>
            <Button variant="secondary" onClick={addProvider} disabled>
              <Plus size={16} />
              新增供应商
            </Button>
            <Button variant="primary" disabled>
              保存配置
            </Button>
          </>
        )}
        <div className="workflow-empty surface-card">正在加载供应商配置...</div>
      </section>
    );
  }

  if (providersQuery.isError) {
    return (
      <section className="page-stack ai-provider-page">
        {renderHeroHeader(
          <>
            <Button variant="secondary" onClick={addProvider} disabled>
              <Plus size={16} />
              新增供应商
            </Button>
            <Button variant="primary" disabled>
              保存配置
            </Button>
          </>
        )}
        <div className="workflow-empty surface-card">供应商配置加载失败，请稍后重试。</div>
      </section>
    );
  }

  return (
    <section className="page-stack ai-provider-page">
      {renderHeroHeader(
        <>
          <Button variant="secondary" onClick={addProvider} disabled={!canManageProviders}>
            <Plus size={16} />
            新增供应商
          </Button>
          <Button
            variant="primary"
            onClick={onSave}
            disabled={!canManageProviders || saveMutation.isPending || !projectId || !providersQuery.isSuccess}
          >
            {saveMutation.isPending ? '保存中…' : '保存配置'}
          </Button>
        </>
      )}

      <div className="stats-grid ai-provider-stats">
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">PROVIDERS · 供应商节点</span>
            <span className="stat-icon stat-icon-object" aria-hidden="true">
              <Server size={16} />
            </span>
          </div>
          <div className="stat-value mono">{providers.length}</div>
          <div className="stat-change">{enabledProviders} 个启用中</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">CREDENTIALS · 密钥凭证</span>
            <span className="stat-icon stat-icon-rule" aria-hidden="true">
              <KeyRound size={16} />
            </span>
          </div>
          <div className="stat-value mono">{configuredProviders}</div>
          <div className="stat-change">已配置加密密钥</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">MODELS · 接入模型</span>
            <span className="stat-icon stat-icon-event" aria-hidden="true">
              <Cpu size={16} />
            </span>
          </div>
          <div className="stat-value mono">{totalModels}</div>
          <div className="stat-change">{enabledModels} 个可用于推理</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">DEFAULT ROUTE · 默认路由</span>
            <span className="stat-icon stat-icon-action" aria-hidden="true">
              <Zap size={16} />
            </span>
          </div>
          <div className="stat-value ai-provider-route-val">
            {defaultProviderEntry?.name ?? '待指定'}
          </div>
          <div className="stat-change mono">
            {defaultModelEntry?.displayName || defaultModelEntry?.modelName || '请在右侧设为默认供应商'}
          </div>
        </article>
      </div>

      {!canManageProviders && (
        <div className="ai-provider-notice" role="status">
          当前项目角色只有查看权限，需 AI_CONFIG_MANAGE 才能保存供应商配置。
        </div>
      )}

      <div className="ai-provider-layout">
        <section className="ai-provider-sidebar surface-card" aria-label="供应商列表">
          <div className="ai-provider-section-head">
            <div>
              <h3>供应商列表</h3>
              <span className="muted small">默认供应商与模型在此项目内生效</span>
            </div>
            <span className="count-chip mono">{enabledProviders} / {providers.length} 启用</span>
          </div>
          <div className="ai-provider-list">
            {isCreatingNew && (
              <div className="ai-provider-draft-banner mono">
                <Sparkles size={13} aria-hidden="true" />
                <span>正在创建新供应商草稿…</span>
              </div>
            )}
            {providers.length ? (
              providers.map((provider) => (
                <button
                  key={provider.id}
                  type="button"
                  className={provider.id === selectedProviderKey ? 'ai-provider-list-item active' : 'ai-provider-list-item'}
                  onClick={() => selectProvider(provider)}
                >
                  <span className="ai-provider-item-top">
                    <strong>{provider.name}</strong>
                    {provider.defaultProvider && (
                      <span className="ai-provider-default-chip mono">DEFAULT</span>
                    )}
                  </span>
                  <span className="muted small mono">
                    {provider.providerType}
                    {provider.baseUrl ? ` · ${provider.baseUrl}` : ''}
                  </span>
                  <span className="ai-provider-list-meta">
                    <span>{provider.models.length} 个模型 · {provider.apiKeyConfigured ? '密钥已存' : '无密钥'}</span>
                    <span className={provider.enabled ? 'status-badge ok' : 'status-badge muted'}>
                      {provider.enabled ? '启用' : '停用'}
                    </span>
                  </span>
                </button>
              ))
            ) : (
              <EmptyState
                compact
                title="还没有供应商配置"
                description="新增供应商后，智能工作台即可选择模型。"
              />
            )}
          </div>
        </section>

        <section className="ai-provider-editor surface-card" aria-label="供应商配置表单">
          <div className="ai-provider-editor-head">
            <div className="ai-provider-editor-title">
              <div className="ai-provider-editor-badges">
                <span className={`status-pill ${draft.enabled ? 'status-ok' : 'status-off'}`}>
                  <span className="dot" aria-hidden="true" />
                  {draft.enabled ? '运行启用' : '暂未启用'}
                </span>
                <span className="count-chip mono">{selectedProviderTypeLabel}</span>
                {draft.defaultProvider && (
                  <span className="ai-provider-default-chip mono">默认主路由</span>
                )}
              </div>
              <h3>{draft.id ? '编辑供应商' : '新增供应商'}</h3>
            </div>
            <div className="actions">
              {draft.id ? (
                <Button variant="danger" size="sm" onClick={onDelete} disabled={!canManageProviders || deleteMutation.isPending}>
                  <Trash2 size={15} />
                  删除供应商
                </Button>
              ) : null}
            </div>
          </div>

          <div className="ai-provider-section-card">
            <div className="ai-provider-card-kicker mono">
              <ShieldCheck size={13} aria-hidden="true" />
              <span>1. CONNECTION &amp; CREDENTIALS · 接口接入与安全凭据</span>
            </div>
            <div className="stack-form">
              <div className="form-row">
                <TextField
                  label="供应商名称"
                  value={draft.name}
                  disabled={!canManageProviders}
                  onChange={(event) => patchDraft({ name: event.target.value })}
                />
                <SelectField
                  label="供应商类型"
                  value={draft.providerType}
                  disabled={!canManageProviders}
                  onChange={(event) => patchDraft({ providerType: event.target.value })}
                >
                  {providerOptions.map((option) => (
                    <option key={option.value} value={option.value}>
                      {option.label}
                    </option>
                  ))}
                </SelectField>
              </div>

              <div className="form-row">
                <TextField
                  label="Base URL"
                  value={draft.baseUrl}
                  disabled={!canManageProviders}
                  onChange={(event) => patchDraft({ baseUrl: event.target.value })}
                  hint="可留空以使用供应商默认地址。"
                />
                <TextField
                  label="超时时间（秒）"
                  type="number"
                  min="1"
                  value={draft.timeoutSeconds}
                  disabled={!canManageProviders}
                  onChange={(event) => patchDraft({ timeoutSeconds: event.target.value })}
                />
              </div>

              <div className="form-row">
                <TextField
                  label="API Key"
                  type="password"
                  value={draft.apiKey}
                  disabled={!canManageProviders}
                  onChange={(event) => patchDraft({ apiKey: event.target.value, clearApiKey: false })}
                  hint={draft.apiKeyConfigured ? '留空表示保留当前密钥。' : '保存后不会回显原始密钥。'}
                />
                <label className="ai-provider-key-status">
                  <span>密钥状态</span>
                  <div className="ai-provider-key-summary">
                    <span className={draft.apiKeyConfigured ? 'pill pill-success' : 'pill pill-neutral'}>
                      {draft.apiKeyConfigured ? '已配置' : '未配置'}
                    </span>
                    {draft.maskedApiKey ? <code>{draft.maskedApiKey}</code> : <span className="muted">尚未保存密钥</span>}
                  </div>
                </label>
              </div>

              <div className="ai-provider-switches">
                <label className="form-inline">
                  <span>启用供应商</span>
                  <Switch
                    checked={draft.enabled}
                    disabled={!canManageProviders}
                    ariaLabel="启用供应商"
                    onCheckedChange={(checked) => patchDraft({ enabled: checked, defaultProvider: checked ? draft.defaultProvider : false })}
                  />
                </label>
                <label className="form-inline">
                  <span>设为默认供应商</span>
                  <Switch
                    checked={draft.defaultProvider}
                    disabled={!canManageProviders}
                    ariaLabel="设为默认供应商"
                    onCheckedChange={(checked) => patchDraft({ defaultProvider: checked, enabled: checked ? true : draft.enabled })}
                  />
                </label>
                <label className="form-inline">
                  <span>清除已保存密钥</span>
                  <Switch
                    checked={draft.clearApiKey}
                    disabled={!canManageProviders || !draft.apiKeyConfigured}
                    ariaLabel="清除已保存密钥"
                    onCheckedChange={(checked) => patchDraft({ clearApiKey: checked, apiKey: checked ? '' : draft.apiKey })}
                  />
                </label>
              </div>
            </div>
          </div>

          <div className="ai-provider-section-card ai-provider-models">
            <div className="ai-provider-section-head">
              <div className="ai-provider-models-title">
                <div className="ai-provider-card-kicker mono">
                  <Cpu size={13} aria-hidden="true" />
                  <span>2. MODEL CATALOG · 模型列表与默认路由</span>
                </div>
                <span className="muted small">
                  共 {draft.models.length} 个模型
                  {draftDefaultModel ? ` · 默认模型：${draftDefaultModel.displayName || draftDefaultModel.modelName || '未命名'}` : ''}
                </span>
              </div>
              <Button variant="secondary" size="sm" onClick={addModel} disabled={!canManageProviders}>
                <Plus size={16} />
                新增模型
              </Button>
            </div>
            {draft.models.length ? (
              draft.models.map((model, index) => (
                <fieldset className={`ai-provider-model-row${model.defaultModel ? ' is-default' : ''}`} key={model.localId} aria-label={`模型 ${index + 1}`}>
                  <div className="ai-provider-model-row-head">
                    <div className="ai-provider-model-label">
                      <span className="ai-provider-model-index mono">#{index + 1}</span>
                      <strong>{`模型 ${index + 1}`}</strong>
                      {model.defaultModel && <span className="ai-provider-default-chip mono">默认推理模型</span>}
                    </div>
                    <div className="actions">
                      <label className="form-inline">
                        <span>默认</span>
                        <Switch
                          checked={model.defaultModel}
                          disabled={!canManageProviders}
                          ariaLabel={`默认模型 ${index + 1}`}
                          onCheckedChange={() => setDefaultModel(model.localId)}
                        />
                      </label>
                      <label className="form-inline">
                        <span>启用</span>
                        <Switch
                          checked={model.enabled}
                          disabled={!canManageProviders}
                          ariaLabel={`启用模型 ${index + 1}`}
                          onCheckedChange={(checked) => setModelEnabled(model.localId, checked)}
                        />
                      </label>
                      <Button
                        variant="ghost"
                        size="sm"
                        onClick={() => removeModel(model.localId)}
                        disabled={!canManageProviders}
                        aria-label={`删除模型 ${index + 1}`}
                      >
                        <Trash2 size={16} />
                      </Button>
                    </div>
                  </div>
                  <div className="ai-provider-model-grid">
                    <TextField
                      label="显示名称"
                      value={model.displayName}
                      disabled={!canManageProviders}
                      onChange={(event) => patchModel(model.localId, { displayName: event.target.value })}
                    />
                    <TextField
                      label="模型名称"
                      value={model.modelName}
                      disabled={!canManageProviders}
                      onChange={(event) => patchModel(model.localId, { modelName: event.target.value })}
                    />
                    <TextField
                      label="排序"
                      type="number"
                      min="1"
                      value={String(model.sortOrder)}
                      disabled={!canManageProviders}
                      onChange={(event) => patchModel(model.localId, { sortOrder: Number(event.target.value) || 0 })}
                    />
                  </div>
                </fieldset>
              ))
            ) : (
              <EmptyState
                compact
                title="还没有模型"
                description="停用状态下可直接保存；启用前请至少新增一个启用模型。"
              />
            )}
          </div>
        </section>
      </div>
    </section>
  );
}

function createEmptyDraft(): ProviderDraft {
  return {
    name: '',
    providerType: 'openai-compatible',
    enabled: false,
    baseUrl: '',
    apiKey: '',
    clearApiKey: false,
    timeoutSeconds: '60',
    defaultProvider: false,
    apiKeyConfigured: false,
    models: []
  };
}

function createEmptyModelDraft(index: number): ModelDraft {
  return {
    localId: nextLocalId(),
    displayName: '',
    modelName: '',
    enabled: true,
    defaultModel: index === 0,
    sortOrder: (index + 1) * 10
  };
}

function toDraft(provider: AiProviderConfig): ProviderDraft {
  return {
    id: provider.id,
    name: provider.name,
    providerType: provider.providerType,
    enabled: provider.enabled,
    baseUrl: provider.baseUrl ?? '',
    apiKey: '',
    clearApiKey: false,
    timeoutSeconds: String(provider.timeoutSeconds),
    defaultProvider: provider.defaultProvider,
    maskedApiKey: provider.maskedApiKey,
    apiKeyConfigured: provider.apiKeyConfigured,
    models: provider.models.map((model, index) => ({
      id: model.id,
      localId: model.id || `model-${index + 1}`,
      displayName: model.displayName,
      modelName: model.modelName,
      enabled: model.enabled,
      defaultModel: model.defaultModel,
      sortOrder: model.sortOrder
    }))
  };
}

function toRequest(draft: ProviderDraft): UpdateAiProviderConfigRequest {
  return {
    name: draft.name.trim(),
    providerType: draft.providerType,
    enabled: draft.enabled,
    baseUrl: draft.baseUrl.trim(),
    apiKey: draft.apiKey.trim() || undefined,
    clearApiKey: draft.clearApiKey || undefined,
    timeoutSeconds: Number(draft.timeoutSeconds) || 60,
    defaultProvider: draft.defaultProvider,
    models: draft.models
      .filter((model) => model.id || model.displayName.trim() || model.modelName.trim())
      .map((model, index) => ({
        id: model.id,
        displayName: model.displayName.trim(),
        modelName: model.modelName.trim(),
        enabled: model.enabled,
        defaultModel: model.defaultModel,
        sortOrder: Number(model.sortOrder) || (index + 1) * 10
      }))
  };
}

function nextLocalId() {
  return typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `local-${Math.random().toString(36).slice(2)}`;
}

function upsertProvider(providers: AiProviderConfig[], nextProvider: AiProviderConfig) {
  const existingIndex = providers.findIndex((provider) => provider.id === nextProvider.id);
  if (existingIndex === -1) {
    return providers.concat(nextProvider);
  }
  return providers.map((provider, index) => (index === existingIndex ? nextProvider : provider));
}

import { ArrowUp, ChevronDown, ShieldCheck, Sparkles, Square } from 'lucide-react';
import { useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  createRun,
  listModelOptions,
  listSkills,
  type SkillCatalogItem
} from '../../api/agentRuns';
import { suppressGlobalErrorToastMeta } from '../../api/queryClient';
import { Button } from '../ui';

const EXECUTION_MODES = [
  { value: 'CONFIRMATION', label: '人工确认', hint: '写入操作需人工确认' },
  { value: 'READ_ONLY', label: '只读', hint: '只允许读取,禁止写入' },
  { value: 'AUTO_IN_SCOPE', label: '自动执行', hint: '授权范围内自动执行' }
];

/** 草稿会话:新对话后的本地态,零后端调用;技能 / 手动选或 auto 自动;发送才创建 run。 */
export function AiDraftConversation({
  projectId,
  onRunCreated
}: {
  projectId: string;
  onRunCreated: (runId: string) => void;
}) {
  const queryClient = useQueryClient();
  const [draft, setDraft] = useState('');
  const [skillKey, setSkillKey] = useState('auto');
  const [executionMode, setExecutionMode] = useState('CONFIRMATION');
  const [modelMenuOpen, setModelMenuOpen] = useState(false);
  const [modeMenuOpen, setModeMenuOpen] = useState(false);
  const [slashOpen, setSlashOpen] = useState(false);
  const [slashFilter, setSlashFilter] = useState('');
  const inputRef = useRef<HTMLTextAreaElement>(null);

  const skillsQuery = useQuery({
    queryKey: ['skill-catalog', projectId],
    queryFn: () => listSkills(projectId),
    staleTime: 5 * 60 * 1000,
    retry: false,
    meta: suppressGlobalErrorToastMeta
  });

  const modelsQuery = useQuery({
    queryKey: ['agent-model-options', projectId],
    queryFn: () => listModelOptions(projectId),
    staleTime: 60 * 1000,
    retry: false,
    meta: suppressGlobalErrorToastMeta
  });

  const models = useMemo(() => modelsQuery.data?.models ?? [], [modelsQuery.data]);
  const [selectedModelId, setSelectedModelId] = useState<string>();
  const activeModelId = useMemo(() => {
    if (selectedModelId && models.some((model) => model.id === selectedModelId)) {
      return selectedModelId;
    }
    return modelsQuery.data?.defaultModelId && models.some((model) => model.id === modelsQuery.data?.defaultModelId)
      ? modelsQuery.data.defaultModelId
      : models[0]?.id;
  }, [selectedModelId, models, modelsQuery.data]);
  const activeModel = models.find((model) => model.id === activeModelId);
  const activeMode = EXECUTION_MODES.find((mode) => mode.value === executionMode) ?? EXECUTION_MODES[0];
  const skills = skillsQuery.data ?? [];

  const filteredSkills = useMemo(
    () => skills.filter((skill) =>
      skill.key.toLowerCase().includes(slashFilter.toLowerCase())
      || skill.name.toLowerCase().includes(slashFilter.toLowerCase())),
    [skills, slashFilter]
  );

  const createRunMutation = useMutation({
    mutationFn: (message: string) =>
      createRun(projectId, {
        scenario: 'GENERAL',
        skillKey: skillKey === 'auto' ? undefined : skillKey,
        executionMode,
        message,
        modelId: activeModelId
      }),
    onSuccess: (result) => {
      void queryClient.invalidateQueries({ queryKey: ['agent-runs', projectId] });
      onRunCreated(result.runId);
    },
    meta: suppressGlobalErrorToastMeta
  });

  function send() {
    const text = draft.trim();
    if (!text || createRunMutation.isPending) return;
    createRunMutation.mutate(text);
  }

  function handleKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (event.key === 'Escape') {
      setSlashOpen(false);
      setModelMenuOpen(false);
      setModeMenuOpen(false);
      return;
    }
    if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing && !slashOpen) {
      event.preventDefault();
      send();
    }
  }

  function handleChange(value: string) {
    setDraft(value);
    setModelMenuOpen(false);
    setModeMenuOpen(false);
    // "/" 开头时打开技能菜单;菜单内输入继续过滤,出现空格即视为正文
    if (value.startsWith('/') && !value.includes(' ')) {
      setSlashOpen(true);
      setSlashFilter(value.slice(1));
    } else {
      setSlashOpen(false);
      setSlashFilter('');
    }
  }

  function pickSkill(skill: SkillCatalogItem) {
    setSkillKey(skill.key);
    setSlashOpen(false);
    // 移除 "/xxx" 前缀,保留后续正文
    const rest = draft.replace(/^\/\S*/, '');
    setDraft(rest);
    inputRef.current?.focus();
  }

  const selectedSkill = skills.find((s) => s.key === skillKey);
  const skillLabel = skillKey === 'auto' ? '自动选择' : selectedSkill?.name ?? skillKey;

  return (
    <div className="ai-draft-panel" aria-label="新对话草稿">
      <div className="ai-draft-empty">
        <Sparkles aria-hidden="true" size={30} />
        <h2>开始一段新对话</h2>
        <p>输入问题开始;未选择技能时由系统按内容自动匹配。</p>
      </div>

      <div className="ai-draft-composer">
        {slashOpen && (
          <div className="ai-skill-menu" role="listbox" aria-label="技能选择">
            <button type="button" role="option" aria-selected={skillKey === 'auto'}
              className={`ai-skill-option${skillKey === 'auto' ? ' selected' : ''}`}
              onClick={() => { setSkillKey('auto'); setSlashOpen(false); }}>
              <strong>自动选择</strong>
              <span className="ai-skill-key">auto</span>
              <span className="ai-skill-desc">由系统按消息内容匹配技能</span>
            </button>
            {filteredSkills.map((skill) => (
              <button type="button" key={skill.key} role="option" aria-selected={skill.key === skillKey}
                className={`ai-skill-option${skill.key === skillKey ? ' selected' : ''}`}
                onClick={() => pickSkill(skill)}>
                <strong>{skill.name}</strong>
                <span className="ai-skill-key">/{skill.key}</span>
                <span className="ai-skill-desc">{skill.description}</span>
              </button>
            ))}
            {skillsQuery.isError && (
              <p className="ai-skill-empty">技能目录加载失败:{skillsQuery.error instanceof Error ? skillsQuery.error.message : '请稍后重试'}</p>
            )}
            {!skillsQuery.isError && !filteredSkills.length && <p className="ai-skill-empty">没有匹配的技能</p>}
          </div>
        )}

        <textarea
          ref={inputRef}
          aria-label="对话输入"
          rows={3}
          value={draft}
          placeholder="发消息或创建任务,输入 / 选择技能"
          onChange={(event) => handleChange(event.target.value)}
          onKeyDown={handleKeyDown}
          disabled={createRunMutation.isPending}
        />
        <div className="ai-draft-composer-foot">
          <div className="ai-draft-composer-tools">
            <div className="ai-draft-tool">
              <button
                type="button"
                className="ai-draft-tool-trigger"
                aria-label="选择权限模式"
                aria-expanded={modeMenuOpen}
                onClick={() => { setModeMenuOpen((open) => !open); setModelMenuOpen(false); }}
              >
                <ShieldCheck aria-hidden="true" size={14} />
                {activeMode.label}
                <ChevronDown aria-hidden="true" size={12} />
              </button>
              {modeMenuOpen && (
                <div className="ai-draft-tool-menu" role="listbox" aria-label="权限模式">
                  {EXECUTION_MODES.map((mode) => (
                    <button type="button" key={mode.value} role="option" aria-selected={mode.value === executionMode}
                      className={`ai-skill-option${mode.value === executionMode ? ' selected' : ''}`}
                      onClick={() => { setExecutionMode(mode.value); setModeMenuOpen(false); }}>
                      <strong>{mode.label}</strong>
                      <span className="ai-skill-desc">{mode.hint}</span>
                    </button>
                  ))}
                </div>
              )}
            </div>
            <div className="ai-draft-tool">
              <button
                type="button"
                className="ai-draft-tool-trigger"
                aria-label="选择模型"
                aria-expanded={modelMenuOpen}
                onClick={() => { setModelMenuOpen((open) => !open); setModeMenuOpen(false); }}
              >
                {activeModel ? `${activeModel.providerName} / ${activeModel.displayName || activeModel.modelName}` : '未配置模型'}
                <ChevronDown aria-hidden="true" size={12} />
              </button>
              {modelMenuOpen && (
                <div className="ai-draft-tool-menu ai-draft-tool-menu--right" role="listbox" aria-label="模型">
                  {models.map((model) => (
                    <button type="button" key={model.id} role="option" aria-selected={model.id === activeModelId}
                      className={`ai-skill-option${model.id === activeModelId ? ' selected' : ''}`}
                      onClick={() => { setSelectedModelId(model.id); setModelMenuOpen(false); }}>
                      <strong>{model.displayName || model.modelName}</strong>
                      <span className="ai-skill-desc">{model.providerName} · {model.modelName}</span>
                    </button>
                  ))}
                  {!models.length && <p className="ai-skill-empty">暂无已启用模型,请在「AI 供应商配置」中添加</p>}
                </div>
              )}
            </div>
          </div>
          <Button
            variant={createRunMutation.isPending ? 'secondary' : 'primary'}
            size="sm"
            className="ai-draft-send"
            disabled={!draft.trim() || createRunMutation.isPending}
            onClick={send}
            aria-label={createRunMutation.isPending ? '创建中' : '发送'}
          >
            {createRunMutation.isPending
              ? <Square aria-hidden="true" size={15} />
              : <ArrowUp aria-hidden="true" size={17} strokeWidth={2.4} />}
          </Button>
        </div>
      </div>

      {createRunMutation.isError && (
        <div className="ai-run-inline-error ai-draft-error" role="alert">
          创建运行失败:{createRunMutation.error instanceof Error ? createRunMutation.error.message : '请稍后重试'}
        </div>
      )}
    </div>
  );
}

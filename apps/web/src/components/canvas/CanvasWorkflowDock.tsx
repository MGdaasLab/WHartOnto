import { Check, GitBranch, GitCommitHorizontal, GitMerge, RotateCcw, Send, X } from 'lucide-react';
import { useMemo, useState } from 'react';
import type { OntologyBranch, OntologyCommit, OntologyDiffChange, OntologyProposal } from '../../api/types';
import { buildFieldChanges, groupChangesByKind } from '../../pages/ontologyWorkflow';
import { Button, Pill, TextAreaField, TextField } from '../ui';
import { CanvasDiffDetail } from './CanvasDiffDetail';
import { CanvasDiffMiniMap } from './CanvasDiffMiniMap';

const TABS = [
  { key: 'branch', label: '分支' },
  { key: 'workspace', label: '工作区' },
  { key: 'commit', label: '提交' },
  { key: 'proposal', label: '合并提案' }
];

type WorkflowDockProps = {
  branches: OntologyBranch[];
  currentBranch?: OntologyBranch;
  commits: OntologyCommit[];
  proposals: OntologyProposal[];
  changes: OntologyDiffChange[];
  canWriteBranch: boolean;
  canSubmitProposal: boolean;
  canReviewProposal: boolean;
  canPublishProposal: boolean;
  onCreateBranch: (body: { name: string; description?: string }) => void;
  onSelectMain: () => void;
  onSelectBranch: (branchId: string) => void;
  onDiscardChange: (changeId: string) => void;
  onDiscardAll: () => void;
  onCreateCommit: (body: { title: string; description?: string }) => void;
  onCreateProposal: (body: { title: string; description?: string }) => void;
  onSubmitProposal: (proposalId: string) => void;
  onApproveProposal: (proposalId: string) => void;
  onRejectProposal: (proposalId: string) => void;
  onPublishProposal: (proposalId: string) => void;
  onFocusChange?: (change: OntologyDiffChange) => void;
  onClose: () => void;
};

export function CanvasWorkflowDock({
  branches,
  currentBranch,
  commits,
  proposals,
  changes,
  canWriteBranch,
  canSubmitProposal,
  canReviewProposal,
  canPublishProposal,
  onCreateBranch,
  onSelectMain,
  onSelectBranch,
  onDiscardChange,
  onDiscardAll,
  onCreateCommit,
  onCreateProposal,
  onSubmitProposal,
  onApproveProposal,
  onRejectProposal,
  onPublishProposal,
  onFocusChange = () => undefined,
  onClose
}: WorkflowDockProps) {
  const [activeTab, setActiveTab] = useState('branch');
  const [branchName, setBranchName] = useState('feature/new-ontology');
  const [branchDescription, setBranchDescription] = useState('');
  const [commitTitle, setCommitTitle] = useState('');
  const [commitDescription, setCommitDescription] = useState('');
  const [proposalTitle, setProposalTitle] = useState('');
  const [proposalDescription, setProposalDescription] = useState('');
  const [selectedChangeId, setSelectedChangeId] = useState<string>();
  const groupedChanges = useMemo(() => groupChangesByKind(changes), [changes]);
  const selectedChange = changes.find((change) => change.id === selectedChangeId);
  const currentProposal = proposals.find((proposal) => proposal.branchId === currentBranch?.id && ['DRAFT', 'SUBMITTED', 'APPROVED'].includes(proposal.status));
  const canCommit = Boolean(canWriteBranch && currentBranch && changes.length && commitTitle.trim() && currentBranch.status === 'OPEN');
  const canCreateProposal = Boolean(canWriteBranch && currentBranch && commits.length && !currentProposal && proposalTitle.trim());

  function createBranch() {
    if (!canWriteBranch) return;
    const name = branchName.trim() || 'feature/new-ontology';
    onCreateBranch({ name, description: branchDescription.trim() || undefined });
  }

  function createCommit() {
    if (!canCommit) return;
    onCreateCommit({ title: commitTitle.trim(), description: commitDescription.trim() || undefined });
    setCommitTitle('');
    setCommitDescription('');
  }

  function createProposal() {
    if (!canCreateProposal) return;
    onCreateProposal({ title: proposalTitle.trim(), description: proposalDescription.trim() || undefined });
    setProposalTitle('');
    setProposalDescription('');
  }

  return (
    <aside className="canvas-workflow-dock" aria-label="画布提案工作流">
      <div className="workflow-tabs" role="tablist" aria-label="画布工作流">
        {TABS.map((tab) => (
          <button
            key={tab.key}
            type="button"
            role="tab"
            aria-selected={activeTab === tab.key}
            className={activeTab === tab.key ? 'workflow-tab active' : 'workflow-tab'}
            onClick={() => setActiveTab(tab.key)}
          >
            {tab.label}
          </button>
        ))}
        <button type="button" className="workflow-icon-button workflow-dock-close" aria-label="收起工作流" onClick={onClose}>
          <X aria-hidden="true" size={14} />
        </button>
      </div>

      {activeTab === 'branch' && (
        <section className="workflow-panel">
          <div className="workflow-panel-head">
            <GitBranch aria-hidden="true" size={15} />
            <strong>分支</strong>
            <Pill tone={currentBranch?.status === 'OPEN' ? 'success' : 'neutral'}>{currentBranch?.status ?? 'main'}</Pill>
          </div>
          <div className="stack-form workflow-compact-form">
            <TextField label="分支名称" value={branchName} onChange={(event) => setBranchName(event.target.value)} />
            <TextAreaField label="分支描述" value={branchDescription} onChange={(event) => setBranchDescription(event.target.value)} />
            <Button variant="primary" disabled={!canWriteBranch} onClick={createBranch}>新建分支</Button>
          </div>
          <div className="workflow-list">
            <button
              type="button"
              aria-label="返回 main"
              className={!currentBranch ? 'workflow-row active' : 'workflow-row'}
              onClick={onSelectMain}
            >
              <span>
                <strong>main</strong>
                <small>{currentBranch ? '返回发布基线 · 只读' : '当前发布基线 · 只读'}</small>
              </span>
              <Pill tone="neutral">main</Pill>
            </button>
            {branches.map((branch) => (
              <button
                key={branch.id}
                type="button"
                className={branch.id === currentBranch?.id ? 'workflow-row active' : 'workflow-row'}
                onClick={() => onSelectBranch(branch.id)}
              >
                <span>
                  <strong>{branch.name}</strong>
                  <small>base v{branch.baseVersionNo}</small>
                </span>
                <Pill tone={branch.status === 'OPEN' ? 'success' : branch.status === 'SUBMITTED' ? 'info' : 'neutral'}>{branch.status}</Pill>
              </button>
            ))}
          </div>
        </section>
      )}

      {activeTab === 'workspace' && (
        <section className="workflow-panel">
          <div className="workflow-panel-head">
            <GitBranch aria-hidden="true" size={15} />
            <strong>工作区</strong>
            <Pill tone={changes.length ? 'warn' : 'neutral'}>{changes.length} changes</Pill>
          </div>
          {groupedChanges.length ? (
            <div className="workflow-change-groups">
              <CanvasDiffMiniMap changes={changes} />
              {groupedChanges.map((group) => (
                <div className="workflow-change-group" key={group.key}>
                  <div className="workflow-change-title">{group.label}</div>
                  {group.changes.map((change) => {
                    const fieldChanges = buildFieldChanges(change);
                    return (
                      <div
                        role="button"
                        tabIndex={0}
                        className={selectedChangeId === change.id ? 'workflow-change active' : 'workflow-change'}
                        key={change.id}
                        onClick={() => {
                          setSelectedChangeId(change.id);
                          onFocusChange(change);
                        }}
                        onKeyDown={(event) => {
                          if (event.key === 'Enter' || event.key === ' ') {
                            event.preventDefault();
                            setSelectedChangeId(change.id);
                            onFocusChange(change);
                          }
                        }}
                      >
                        <div className="workflow-change-main">
                          <span>{change.summary}</span>
                          <button type="button" className="workflow-icon-button" aria-label={`丢弃 ${change.summary}`} onClick={(event) => {
                            event.stopPropagation();
                            if (selectedChangeId === change.id) setSelectedChangeId(undefined);
                            onDiscardChange(change.id);
                          }}>
                            <X aria-hidden="true" size={13} />
                          </button>
                        </div>
                        {fieldChanges.length ? (
                          <div className="workflow-change-field-list" aria-label={`${change.summary} 字段变更`}>
                            {fieldChanges.map((field) => (
                              <div className="canvas-diff-field" key={field.field}>
                                <span className="field-name">{field.field}</span>
                                <span className="field-before">{String(field.before ?? '')}</span>
                                <span className="field-after">{String(field.after ?? '')}</span>
                              </div>
                            ))}
                          </div>
                        ) : null}
                      </div>
                    );
                  })}
                </div>
              ))}
              {selectedChange && (
                <CanvasDiffDetail title={selectedChange.summary} fields={buildFieldChanges(selectedChange)} />
              )}
              <Button variant="ghost" size="sm" onClick={onDiscardAll}>
                <RotateCcw aria-hidden="true" size={13} /> 丢弃全部
              </Button>
            </div>
          ) : (
            <div className="workflow-empty">工作区干净</div>
          )}
        </section>
      )}

      {activeTab === 'commit' && (
        <section className="workflow-panel">
          <div className="workflow-panel-head">
            <GitCommitHorizontal aria-hidden="true" size={15} />
            <strong>提交</strong>
            <Pill tone={commits.length ? 'info' : 'neutral'}>{commits.length} commits</Pill>
          </div>
          <div className="stack-form workflow-compact-form">
            <TextField label="提交标题" value={commitTitle} onChange={(event) => setCommitTitle(event.target.value)} />
            <TextAreaField label="提交说明" value={commitDescription} onChange={(event) => setCommitDescription(event.target.value)} />
            <Button variant="primary" disabled={!canCommit} onClick={createCommit}>创建 commit</Button>
          </div>
          <div className="workflow-list">
            {commits.map((commit) => (
              <div className="workflow-row" key={commit.id}>
                <span>
                  <strong>#{commit.commitNo} {commit.title}</strong>
                  <small>{commit.createdAt}</small>
                </span>
              </div>
            ))}
          </div>
        </section>
      )}

      {activeTab === 'proposal' && (
        <section className="workflow-panel">
          <div className="workflow-panel-head">
            <GitMerge aria-hidden="true" size={15} />
            <strong>合并提案</strong>
            <Pill tone={currentProposal ? 'info' : 'neutral'}>{currentProposal?.status ?? 'none'}</Pill>
          </div>
          {!currentProposal && (
            <div className="stack-form workflow-compact-form">
              <TextField label="提案标题" value={proposalTitle} onChange={(event) => setProposalTitle(event.target.value)} />
              <TextAreaField label="提案说明" value={proposalDescription} onChange={(event) => setProposalDescription(event.target.value)} />
              <Button variant="primary" disabled={!canCreateProposal} onClick={createProposal}>创建提案</Button>
            </div>
          )}
          {currentProposal && (
            <div className="workflow-proposal-card">
              <strong>{currentProposal.title}</strong>
              <small>{currentProposal.targetBranch ?? 'main'} · base v{currentProposal.baseVersionNo ?? 0}</small>
              <div className="actions">
                <Button size="sm" variant="secondary" disabled={!canSubmitProposal || currentProposal.status !== 'DRAFT'} onClick={() => onSubmitProposal(currentProposal.id)}>
                  <Send aria-hidden="true" size={13} /> 提交评审
                </Button>
                <Button size="sm" variant="secondary" disabled={!canReviewProposal || currentProposal.status !== 'SUBMITTED'} onClick={() => onApproveProposal(currentProposal.id)}>
                  <Check aria-hidden="true" size={13} /> 批准
                </Button>
                <Button size="sm" variant="primary" disabled={!canPublishProposal || currentProposal.status !== 'APPROVED'} onClick={() => onPublishProposal(currentProposal.id)}>
                  <GitMerge aria-hidden="true" size={13} /> 发布
                </Button>
                <Button size="sm" variant="ghost" disabled={!canReviewProposal || !['DRAFT', 'SUBMITTED'].includes(currentProposal.status)} onClick={() => onRejectProposal(currentProposal.id)}>
                  <X aria-hidden="true" size={13} /> 拒绝
                </Button>
              </div>
            </div>
          )}
        </section>
      )}
    </aside>
  );
}

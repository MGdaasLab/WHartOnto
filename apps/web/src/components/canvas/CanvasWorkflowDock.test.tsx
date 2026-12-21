import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ComponentProps } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { CanvasWorkflowDock } from './CanvasWorkflowDock';
import type { OntologyBranch, OntologyCommit, OntologyDiffChange, OntologyProposal } from '../../api/types';

const branch: OntologyBranch = {
  id: 'b1',
  projectId: 'p1',
  name: 'feature/rbac',
  baseVersionNo: 0,
  status: 'OPEN',
  createdAt: '2026-07-03T00:00:00',
  updatedAt: '2026-07-03T00:00:00'
};

const commit: OntologyCommit = {
  id: 'c1',
  projectId: 'p1',
  branchId: 'b1',
  commitNo: 1,
  title: '新增资产节点',
  diffJson: '{"changes":[]}',
  createdAt: '2026-07-03T00:01:00'
};

const change: OntologyDiffChange = {
  id: 'ch1',
  type: 'object.create',
  entityId: 'asset',
  entityName: '资产',
  before: null,
  after: { id: 'asset', name: '资产' },
  summary: '新增对象：资产'
};

function renderDock(overrides: Partial<ComponentProps<typeof CanvasWorkflowDock>> = {}) {
  const props: ComponentProps<typeof CanvasWorkflowDock> = {
    branches: [branch],
    currentBranch: branch,
    commits: [commit],
    proposals: [],
    changes: [change],
    canWriteBranch: true,
    canSubmitProposal: true,
    canReviewProposal: true,
    canPublishProposal: true,
    onCreateBranch: vi.fn(),
    onSelectMain: vi.fn(),
    onSelectBranch: vi.fn(),
    onDiscardChange: vi.fn(),
    onDiscardAll: vi.fn(),
    onCreateCommit: vi.fn(),
    onCreateProposal: vi.fn(),
    onSubmitProposal: vi.fn(),
    onApproveProposal: vi.fn(),
    onRejectProposal: vi.fn(),
    onPublishProposal: vi.fn(),
    onClose: vi.fn(),
    ...overrides
  };

  render(<CanvasWorkflowDock {...props} />);
  return props;
}

describe('CanvasWorkflowDock', () => {
  afterEach(() => cleanup());

  it('disables branch writes when the project lacks branch write permission', async () => {
    const onCreateBranch = vi.fn();
    const onCreateCommit = vi.fn();
    const onCreateProposal = vi.fn();

    renderDock({ canWriteBranch: false, onCreateBranch, onCreateCommit, onCreateProposal });

    const createBranch = screen.getByRole('button', { name: '新建分支' });
    expect(createBranch).toBeDisabled();
    await userEvent.click(createBranch);
    expect(onCreateBranch).not.toHaveBeenCalled();

    await userEvent.click(screen.getByRole('tab', { name: '提交' }));
    await userEvent.type(screen.getByLabelText('提交标题'), '提交受限变更');
    const createCommit = screen.getByRole('button', { name: '创建 commit' });
    expect(createCommit).toBeDisabled();
    await userEvent.click(createCommit);
    expect(onCreateCommit).not.toHaveBeenCalled();

    await userEvent.click(screen.getByRole('tab', { name: '合并提案' }));
    await userEvent.type(screen.getByLabelText('提案标题'), '合并受限变更');
    const createProposal = screen.getByRole('button', { name: '创建提案' });
    expect(createProposal).toBeDisabled();
    await userEvent.click(createProposal);
    expect(onCreateProposal).not.toHaveBeenCalled();
  });

  it('shows object update field changes in the workspace list', async () => {
    renderDock({
      changes: [{
        id: 'ch-object-update',
        type: 'object.update',
        entityId: 'customer',
        entityName: '企业客户',
        before: { id: 'customer', code: 'customer', name: '客户', primaryKeyProperty: 'id' },
        after: { id: 'customer', code: 'customer', name: '企业客户', primaryKeyProperty: 'customer_id' },
        summary: '修改对象：企业客户'
      }]
    });

    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));

    expect(screen.getByText('修改对象：企业客户')).toBeInTheDocument();
    expect(screen.getByText('name')).toBeInTheDocument();
    expect(screen.getByText('客户')).toBeInTheDocument();
    expect(screen.getByText('企业客户')).toBeInTheDocument();
    expect(screen.getByText('primaryKeyProperty')).toBeInTheDocument();
    expect(screen.getByText('id')).toBeInTheDocument();
    expect(screen.getByText('customer_id')).toBeInTheDocument();
  });

  it('gates submit, review, and publish actions by proposal permissions', async () => {
    const onSubmitProposal = vi.fn();
    const onApproveProposal = vi.fn();
    const onRejectProposal = vi.fn();
    const onPublishProposal = vi.fn();
    const draftProposal: OntologyProposal = {
      id: 'pr1',
      projectId: 'p1',
      branchId: 'b1',
      title: '合并资产模型',
      status: 'DRAFT',
      diffJson: '{}',
      createdAt: '2026-07-03T00:02:00',
      updatedAt: '2026-07-03T00:02:00'
    };

    const { rerender } = render(
      <CanvasWorkflowDock
        branches={[branch]}
        currentBranch={branch}
        commits={[commit]}
        proposals={[draftProposal]}
        changes={[]}
        canWriteBranch
        canSubmitProposal={false}
        canReviewProposal={false}
        canPublishProposal={false}
        onCreateBranch={vi.fn()}
        onSelectMain={vi.fn()}
        onSelectBranch={vi.fn()}
        onDiscardChange={vi.fn()}
        onDiscardAll={vi.fn()}
        onCreateCommit={vi.fn()}
        onCreateProposal={vi.fn()}
        onSubmitProposal={onSubmitProposal}
        onApproveProposal={onApproveProposal}
        onRejectProposal={onRejectProposal}
        onPublishProposal={onPublishProposal}
        onClose={vi.fn()}
      />
    );

    await userEvent.click(screen.getByRole('tab', { name: '合并提案' }));
    const submit = screen.getByRole('button', { name: /提交评审/ });
    expect(submit).toBeDisabled();
    await userEvent.click(submit);
    expect(onSubmitProposal).not.toHaveBeenCalled();

    rerender(
      <CanvasWorkflowDock
        branches={[branch]}
        currentBranch={branch}
        commits={[commit]}
        proposals={[{ ...draftProposal, status: 'SUBMITTED' }]}
        changes={[]}
        canWriteBranch
        canSubmitProposal
        canReviewProposal={false}
        canPublishProposal={false}
        onCreateBranch={vi.fn()}
        onSelectMain={vi.fn()}
        onSelectBranch={vi.fn()}
        onDiscardChange={vi.fn()}
        onDiscardAll={vi.fn()}
        onCreateCommit={vi.fn()}
        onCreateProposal={vi.fn()}
        onSubmitProposal={onSubmitProposal}
        onApproveProposal={onApproveProposal}
        onRejectProposal={onRejectProposal}
        onPublishProposal={onPublishProposal}
        onClose={vi.fn()}
      />
    );

    const approve = screen.getByRole('button', { name: /批准/ });
    const reject = screen.getByRole('button', { name: /拒绝/ });
    expect(approve).toBeDisabled();
    expect(reject).toBeDisabled();
    await userEvent.click(approve);
    await userEvent.click(reject);
    expect(onApproveProposal).not.toHaveBeenCalled();
    expect(onRejectProposal).not.toHaveBeenCalled();

    rerender(
      <CanvasWorkflowDock
        branches={[branch]}
        currentBranch={branch}
        commits={[commit]}
        proposals={[{ ...draftProposal, status: 'APPROVED' }]}
        changes={[]}
        canWriteBranch
        canSubmitProposal
        canReviewProposal
        canPublishProposal={false}
        onCreateBranch={vi.fn()}
        onSelectMain={vi.fn()}
        onSelectBranch={vi.fn()}
        onDiscardChange={vi.fn()}
        onDiscardAll={vi.fn()}
        onCreateCommit={vi.fn()}
        onCreateProposal={vi.fn()}
        onSubmitProposal={onSubmitProposal}
        onApproveProposal={onApproveProposal}
        onRejectProposal={onRejectProposal}
        onPublishProposal={onPublishProposal}
        onClose={vi.fn()}
      />
    );

    const publish = screen.getByRole('button', { name: /发布/ });
    expect(publish).toBeDisabled();
    await userEvent.click(publish);
    expect(onPublishProposal).not.toHaveBeenCalled();
  });
});

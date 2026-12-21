import { useMemo, useState } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createMemoryRouter, Link, Outlet, RouterProvider } from 'react-router-dom';
import {
  UnsavedChangesProvider,
  useGuardedAction,
  useUnsavedChangesRegistration,
  type UnsavedChangesRegistration
} from './UnsavedChangesGuard';

const DEFAULT_CONTEXT_KEY = 'p1:b1';

function operationResult(remainingChanges: boolean, nextChangeRevision: number) {
  return { remainingChanges, nextChangeRevision };
}

function normalizeHarnessResult(
  result: ReturnType<typeof operationResult>,
  wasUnsafe: boolean,
  currentRevision: number
) {
  const stateChanges = wasUnsafe && !result.remainingChanges;
  return {
    ...result,
    nextChangeRevision: Math.max(
      result.nextChangeRevision,
      currentRevision + (stateChanges ? 1 : 0)
    )
  };
}

describe('UnsavedChangesProvider', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('blocks route navigation and cancels without losing state', async () => {
    renderGuardHarness({ dirty: true });

    await userEvent.click(screen.getByRole('link', { name: '离开画布' }));

    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    expect(screen.queryByText('目标页面')).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '取消' }));
    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
    expect(screen.queryByText('目标页面')).not.toBeInTheDocument();
    expect(screen.getByText('画布页面')).toBeInTheDocument();
  });

  it('blocks browser back navigation until changes are discarded', async () => {
    const discard = vi.fn(() => operationResult(false, 1));
    const router = createMemoryRouter([
      {
        path: '/',
        element: (
          <UnsavedChangesProvider>
            <Outlet />
          </UnsavedChangesProvider>
        ),
        children: [
          { index: true, element: <div>首页</div> },
          {
            path: 'ontology',
            element: (
              <GuardPage
                dirty
                running={false}
                canCommit
                changeRevision={1}
                contextKey={DEFAULT_CONTEXT_KEY}
                commit={vi.fn().mockResolvedValue(operationResult(false, 1))}
                discard={discard}
                stop={vi.fn()}
                firstAction={vi.fn()}
                secondAction={vi.fn()}
                chainSecondAction={false}
              />
            )
          }
        ]
      }
    ], {
      initialEntries: ['/', '/ontology'],
      initialIndex: 1
    });
    render(<RouterProvider router={router} />);

    await act(async () => {
      await router.navigate(-1);
    });

    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/ontology');
    expect(screen.getByText('画布页面')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    await waitFor(() => expect(router.state.location.pathname).toBe('/'));
    expect(discard).toHaveBeenCalledOnce();
    expect(await screen.findByText('首页')).toBeInTheDocument();
  });

  it('commits before proceeding with a blocked route', async () => {
    const commit = vi.fn().mockResolvedValue(operationResult(false, 0));
    const stop = vi.fn();
    renderGuardHarness({ dirty: true, commit, stop });

    await userEvent.click(screen.getByRole('link', { name: '离开画布' }));
    await userEvent.type(screen.getByLabelText('提交标题'), '保存客户模型');
    await userEvent.type(screen.getByLabelText('提交说明'), '离开页面前提交');
    await userEvent.click(screen.getByRole('button', { name: '提交并继续' }));

    await waitFor(() => expect(commit).toHaveBeenCalledWith({
      title: '保存客户模型',
      description: '离开页面前提交'
    }));
    expect(stop).toHaveBeenCalledOnce();
    expect(await screen.findByText('目标页面')).toBeInTheDocument();
  });

  it('keeps the modal open when commit fails', async () => {
    const commit = vi.fn().mockRejectedValue(new Error('commit failed'));
    renderGuardHarness({ dirty: true, commit });

    await userEvent.click(screen.getByRole('link', { name: '离开画布' }));
    await userEvent.type(screen.getByLabelText('提交标题'), '失败提交');
    await userEvent.click(screen.getByRole('button', { name: '提交并继续' }));

    await waitFor(() => expect(commit).toHaveBeenCalledOnce());
    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    expect(screen.queryByText('目标页面')).not.toBeInTheDocument();
  });

  it('allows retrying a commit after the previous attempt fails', async () => {
    const action = vi.fn();
    const commit = vi.fn()
      .mockRejectedValueOnce(new Error('commit failed'))
      .mockResolvedValueOnce(operationResult(false, 0));
    renderGuardHarness({ dirty: true, firstAction: action, commit });

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));
    await userEvent.type(screen.getByLabelText('提交标题'), '重试提交');
    await userEvent.click(screen.getByRole('button', { name: '提交并继续' }));

    await waitFor(() => expect(commit).toHaveBeenCalledOnce());
    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '提交并继续' }));

    await waitFor(() => expect(commit).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(action).toHaveBeenCalledOnce());
  });

  it('suppresses synchronous duplicate commit submissions', async () => {
    const action = vi.fn();
    const stop = vi.fn();
    let resolveCommit!: () => void;
    const commitPromise = new Promise<ReturnType<typeof operationResult>>((resolve) => {
      resolveCommit = () => resolve(operationResult(false, 0));
    });
    const commit = vi.fn(() => commitPromise);
    renderGuardHarness({ dirty: true, firstAction: action, commit, stop });

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));
    await userEvent.type(screen.getByLabelText('提交标题'), '仅提交一次');
    const form = screen.getByLabelText('提交标题').closest('form');
    if (!form) throw new Error('commit form not found');

    act(() => {
      form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
      form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    });

    expect(stop).toHaveBeenCalledOnce();
    expect(commit).toHaveBeenCalledOnce();

    await act(async () => {
      resolveCommit();
      await commitPromise;
    });
    expect(action).toHaveBeenCalledOnce();
  });

  it('discards changes before proceeding with a blocked route', async () => {
    const commit = vi.fn().mockResolvedValue(operationResult(false, 0));
    const discard = vi.fn(() => operationResult(false, 0));
    const stop = vi.fn();
    renderGuardHarness({ dirty: true, commit, discard, stop });

    await userEvent.click(screen.getByRole('link', { name: '离开画布' }));
    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    expect(stop).toHaveBeenCalledOnce();
    expect(discard).toHaveBeenCalledOnce();
    expect(commit).not.toHaveBeenCalled();
    expect(await screen.findByText('目标页面')).toBeInTheDocument();
  });

  it('suppresses synchronous duplicate discard actions', async () => {
    const action = vi.fn();
    const discard = vi.fn(() => operationResult(false, 0));
    const stop = vi.fn();
    renderGuardHarness({ dirty: true, firstAction: action, discard, stop });

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));
    const discardButton = screen.getByRole('button', { name: '丢弃并继续' });

    act(() => {
      discardButton.click();
      discardButton.click();
    });

    expect(stop).toHaveBeenCalledOnce();
    expect(discard).toHaveBeenCalledOnce();
    await waitFor(() => expect(action).toHaveBeenCalledOnce());
  });

  it('releases the transition lock when a continuation replaces the pending callback', async () => {
    const firstAction = vi.fn();
    const secondAction = vi.fn();
    const discard = vi.fn(() => operationResult(false, 0));
    renderGuardHarness({
      dirty: true,
      firstAction,
      secondAction,
      discard,
      chainSecondAction: true
    });

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));
    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    await waitFor(() => expect(firstAction).toHaveBeenCalledOnce());
    expect(discard).toHaveBeenCalledOnce();
    expect(secondAction).toHaveBeenCalledOnce();
    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
  });

  it('requires a commit title before continuing', async () => {
    const commit = vi.fn().mockResolvedValue(operationResult(false, 0));
    renderGuardHarness({ dirty: true, commit });

    await userEvent.click(screen.getByRole('link', { name: '离开画布' }));
    await userEvent.click(screen.getByRole('button', { name: '提交并继续' }));

    expect(commit).not.toHaveBeenCalled();
    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    expect(screen.queryByText('目标页面')).not.toBeInTheDocument();
  });

  it('disables commit when the registration cannot commit', async () => {
    renderGuardHarness({ dirty: true, canCommit: false });

    await userEvent.click(screen.getByRole('link', { name: '离开画布' }));

    expect(screen.getByRole('button', { name: '提交并继续' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '丢弃并继续' })).toBeEnabled();
    expect(screen.getByRole('button', { name: '取消' })).toBeEnabled();
  });

  it('guards callback actions and continues after discard', async () => {
    const action = vi.fn();
    const discard = vi.fn(() => operationResult(false, 0));
    const stop = vi.fn();
    renderGuardHarness({ dirty: true, firstAction: action, discard, stop });

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));

    expect(action).not.toHaveBeenCalled();
    const dialog = screen.getByRole('dialog', { name: '未提交的建模变更' });
    expect(within(dialog).getByText('切换分支')).toBeInTheDocument();
    expect(within(dialog).getByText('客户模型')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    expect(stop).toHaveBeenCalledOnce();
    expect(discard).toHaveBeenCalledOnce();
    expect(action).toHaveBeenCalledOnce();
  });

  it('keeps a callback transition pending when browser back is requested', async () => {
    const action = vi.fn();
    const discard = vi.fn(() => operationResult(false, 1));
    const router = createMemoryRouter([
      {
        path: '/',
        element: (
          <UnsavedChangesProvider>
            <Outlet />
          </UnsavedChangesProvider>
        ),
        children: [
          { index: true, element: <div>首页</div> },
          {
            path: 'ontology',
            element: (
              <GuardPage
                dirty
                running={false}
                canCommit
                changeRevision={1}
                contextKey={DEFAULT_CONTEXT_KEY}
                commit={vi.fn().mockResolvedValue(operationResult(false, 1))}
                discard={discard}
                stop={vi.fn()}
                firstAction={action}
                secondAction={vi.fn()}
                chainSecondAction={false}
              />
            )
          }
        ]
      }
    ], {
      initialEntries: ['/', '/ontology'],
      initialIndex: 1
    });
    render(<RouterProvider router={router} />);

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));
    await act(async () => {
      await router.navigate(-1);
    });
    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    expect(action).toHaveBeenCalledOnce();
    expect(discard).toHaveBeenCalledOnce();
    expect(router.state.location.pathname).toBe('/ontology');
    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
  });

  it('uses the pending registration snapshot and reconfirms a newer revision', async () => {
    const action = vi.fn();
    const first = {
      commit: vi.fn().mockResolvedValue(operationResult(true, 2)),
      discard: vi.fn(() => operationResult(true, 2)),
      stop: vi.fn()
    };
    const second = {
      commit: vi.fn().mockResolvedValue(operationResult(false, 2)),
      discard: vi.fn(() => operationResult(false, 2)),
      stop: vi.fn()
    };
    const router = createMemoryRouter([{
      path: '/',
      element: (
        <UnsavedChangesProvider>
          <RevisionGuardPage action={action} first={first} second={second} />
        </UnsavedChangesProvider>
      )
    }]);
    render(<RouterProvider router={router} />);

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));
    await userEvent.click(screen.getByRole('button', { name: '推进变更版本' }));
    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    expect(first.stop).toHaveBeenCalledOnce();
    expect(first.discard).toHaveBeenCalledOnce();
    expect(second.stop).not.toHaveBeenCalled();
    expect(second.discard).not.toHaveBeenCalled();
    expect(action).not.toHaveBeenCalled();
    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    expect(second.stop).toHaveBeenCalledOnce();
    expect(second.discard).toHaveBeenCalledOnce();
    expect(action).toHaveBeenCalledOnce();
    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
  });

  it('waits for the target registration before committing only the remaining snapshot', async () => {
    const action = vi.fn();
    const committedSnapshots: string[][] = [];
    const router = createMemoryRouter([{
      path: '/',
      element: (
        <UnsavedChangesProvider>
          <DelayedRegistrationGuardPage action={action} committedSnapshots={committedSnapshots} />
        </UnsavedChangesProvider>
      )
    }]);
    render(<RouterProvider router={router} />);

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));
    await userEvent.click(screen.getByRole('button', { name: '追加 B' }));
    await userEvent.type(screen.getByLabelText('提交标题'), '提交 A');
    await userEvent.click(screen.getByRole('button', { name: '提交并继续' }));

    await waitFor(() => expect(committedSnapshots).toEqual([['A']]));
    expect(action).not.toHaveBeenCalled();
    expect(screen.getByRole('button', { name: '提交并继续' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '丢弃并继续' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '取消' })).toBeDisabled();

    await userEvent.click(screen.getByRole('button', { name: '发布仅 B 的注册' }));

    await waitFor(() => expect(screen.getByRole('button', { name: '提交并继续' })).toBeEnabled());
    expect(screen.getByLabelText('提交标题')).toHaveValue('');
    await userEvent.type(screen.getByLabelText('提交标题'), '提交 B');
    await userEvent.click(screen.getByRole('button', { name: '提交并继续' }));

    await waitFor(() => expect(action).toHaveBeenCalledOnce());
    expect(committedSnapshots).toEqual([['A'], ['B']]);
    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
  });

  it('uses live commit eligibility for the frozen context', async () => {
    const commit = vi.fn().mockResolvedValue(operationResult(false, 1));
    const router = createMemoryRouter([{
      path: '/',
      element: (
        <UnsavedChangesProvider>
          <EligibilityGuardPage commit={commit} />
        </UnsavedChangesProvider>
      )
    }]);
    render(<RouterProvider router={router} />);

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));
    await userEvent.click(screen.getByRole('button', { name: '撤销提交权限' }));
    await userEvent.type(screen.getByLabelText('提交标题'), '不应提交');

    expect(screen.getByRole('button', { name: '提交并继续' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '丢弃并继续' })).toBeEnabled();
    expect(screen.getByRole('button', { name: '取消' })).toBeEnabled();
    const form = screen.getByLabelText('提交标题').closest('form');
    if (!form) throw new Error('commit form not found');
    act(() => {
      form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    });
    expect(commit).not.toHaveBeenCalled();
  });

  it('allows clean route navigation without a prompt', async () => {
    renderGuardHarness();

    await userEvent.click(screen.getByRole('link', { name: '离开画布' }));

    expect(await screen.findByText('目标页面')).toBeInTheDocument();
    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
  });

  it('blocks route navigation while running even when clean', async () => {
    renderGuardHarness({ dirty: false, running: true });

    await userEvent.click(screen.getByRole('link', { name: '离开画布' }));

    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    expect(screen.queryByText('目标页面')).not.toBeInTheDocument();
  });

  it('runs guarded callback actions immediately when clean', async () => {
    const action = vi.fn();
    renderGuardHarness({ firstAction: action });

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));

    expect(action).toHaveBeenCalledOnce();
    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
  });

  it('guards callback actions while running even when clean', async () => {
    const action = vi.fn();
    renderGuardHarness({ dirty: false, running: true, firstAction: action });

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));

    expect(action).not.toHaveBeenCalled();
    const dialog = screen.getByRole('dialog', { name: '未提交的建模变更' });
    expect(within(dialog).getByText('切换分支')).toBeInTheDocument();
  });

  it('suppresses duplicate callback actions while the modal is open', async () => {
    const firstAction = vi.fn();
    const secondAction = vi.fn();
    renderGuardHarness({ dirty: true, firstAction, secondAction });

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));
    await userEvent.click(screen.getByRole('button', { name: '打开资料' }));
    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    expect(firstAction).toHaveBeenCalledOnce();
    expect(secondAction).not.toHaveBeenCalled();
  });

  it('resets commit fields whenever a new pending action opens', async () => {
    renderGuardHarness({ dirty: true });

    await userEvent.click(screen.getByRole('button', { name: '切换分支' }));
    await userEvent.type(screen.getByLabelText('提交标题'), '临时标题');
    await userEvent.type(screen.getByLabelText('提交说明'), '临时说明');
    await userEvent.click(screen.getByRole('button', { name: '取消' }));
    await userEvent.click(screen.getByRole('button', { name: '打开资料' }));

    expect(screen.getByLabelText('提交标题')).toHaveValue('');
    expect(screen.getByLabelText('提交说明')).toHaveValue('');
  });

  it('prevents native unload only while dirty or running', () => {
    const cleanRender = renderGuardHarness();
    const cleanEvent = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(cleanEvent);
    expect(cleanEvent.defaultPrevented).toBe(false);
    cleanRender.unmount();

    const dirtyRender = renderGuardHarness({ dirty: true });
    const dirtyEvent = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(dirtyEvent);
    expect(dirtyEvent.defaultPrevented).toBe(true);
    dirtyRender.unmount();

    renderGuardHarness({ running: true });
    const runningEvent = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(runningEvent);
    expect(runningEvent.defaultPrevented).toBe(true);
  });
});

type GuardHarnessOptions = {
  dirty?: boolean;
  running?: boolean;
  canCommit?: boolean;
  changeRevision?: number;
  contextKey?: string;
  commit?: UnsavedChangesRegistration['commit'];
  discard?: UnsavedChangesRegistration['discard'];
  stop?: UnsavedChangesRegistration['stop'];
  firstAction?: () => void;
  secondAction?: () => void;
  chainSecondAction?: boolean;
};

function renderGuardHarness(options: GuardHarnessOptions = {}) {
  const props = {
    dirty: options.dirty ?? false,
    running: options.running ?? false,
    canCommit: options.canCommit ?? true,
    changeRevision: options.changeRevision ?? 0,
    contextKey: options.contextKey ?? DEFAULT_CONTEXT_KEY,
    commit: options.commit ?? vi.fn().mockResolvedValue(operationResult(false, options.changeRevision ?? 0)),
    discard: options.discard ?? vi.fn(() => operationResult(false, options.changeRevision ?? 0)),
    stop: options.stop ?? vi.fn(),
    firstAction: options.firstAction ?? vi.fn(),
    secondAction: options.secondAction ?? vi.fn(),
    chainSecondAction: options.chainSecondAction ?? false
  };
  const router = createMemoryRouter([
    {
      path: '/',
      element: (
        <UnsavedChangesProvider>
          <Outlet />
        </UnsavedChangesProvider>
      ),
      children: [
        { index: true, element: <GuardPage {...props} /> },
        { path: 'target', element: <div>目标页面</div> }
      ]
    }
  ]);

  return render(<RouterProvider router={router} />);
}

function GuardPage({
  dirty,
  running,
  canCommit,
  changeRevision,
  contextKey,
  commit,
  discard,
  stop,
  firstAction,
  secondAction,
  chainSecondAction
}: Required<GuardHarnessOptions>) {
  const [liveDirty, setLiveDirty] = useState(dirty);
  const [liveRunning, setLiveRunning] = useState(running);
  const [liveRevision, setLiveRevision] = useState(changeRevision);
  const registration = useMemo(() => ({
    dirty: liveDirty,
    running: liveRunning,
    canCommit,
    changeRevision: liveRevision,
    contextKey,
    contextLabel: '客户模型',
    commit: async (input: Parameters<typeof commit>[0]) => {
      const result = normalizeHarnessResult(
        await commit(input),
        liveDirty || liveRunning,
        liveRevision
      );
      setLiveDirty(result.remainingChanges);
      if (!result.remainingChanges) setLiveRunning(false);
      setLiveRevision((current) => Math.max(current, result.nextChangeRevision));
      return result;
    },
    discard: () => {
      const result = normalizeHarnessResult(
        discard(),
        liveDirty || liveRunning,
        liveRevision
      );
      setLiveDirty(result.remainingChanges);
      if (!result.remainingChanges) setLiveRunning(false);
      setLiveRevision((current) => Math.max(current, result.nextChangeRevision));
      return result;
    },
    stop
  }), [canCommit, commit, contextKey, discard, liveDirty, liveRevision, liveRunning, stop]);
  useUnsavedChangesRegistration(registration);
  const requestGuardedAction = useGuardedAction();

  return (
    <main>
      <p>画布页面</p>
      <Link to="/target">离开画布</Link>
      <button
        type="button"
        onClick={() => requestGuardedAction('切换分支', () => {
          firstAction();
          if (chainSecondAction) requestGuardedAction('打开资料', secondAction);
        })}
      >
        切换分支
      </button>
      <button type="button" onClick={() => requestGuardedAction('打开资料', secondAction)}>打开资料</button>
    </main>
  );
}

function RevisionGuardPage({
  action,
  first,
  second
}: {
  action: () => void;
  first: Pick<UnsavedChangesRegistration, 'commit' | 'discard' | 'stop'>;
  second: Pick<UnsavedChangesRegistration, 'commit' | 'discard' | 'stop'>;
}) {
  const [changeRevision, setChangeRevision] = useState(1);
  const [dirty, setDirty] = useState(true);
  const active = changeRevision === 1 ? first : second;
  const registration = useMemo(() => ({
    dirty,
    running: false,
    canCommit: true,
    changeRevision,
    contextKey: DEFAULT_CONTEXT_KEY,
    contextLabel: '客户模型',
    commit: async (input: Parameters<typeof active.commit>[0]) => {
      const result = normalizeHarnessResult(await active.commit(input), dirty, changeRevision);
      setDirty(result.remainingChanges);
      setChangeRevision((current) => Math.max(current, result.nextChangeRevision));
      return result;
    },
    discard: () => {
      const result = normalizeHarnessResult(active.discard(), dirty, changeRevision);
      setDirty(result.remainingChanges);
      setChangeRevision((current) => Math.max(current, result.nextChangeRevision));
      return result;
    },
    stop: active.stop
  }), [active, changeRevision, dirty]);
  useUnsavedChangesRegistration(registration);
  const requestGuardedAction = useGuardedAction();

  return (
    <main>
      <button type="button" onClick={() => requestGuardedAction('切换分支', action)}>切换分支</button>
      <button type="button" onClick={() => setChangeRevision(2)}>推进变更版本</button>
    </main>
  );
}

function DelayedRegistrationGuardPage({
  action,
  committedSnapshots
}: {
  action: () => void;
  committedSnapshots: string[][];
}) {
  const [changes, setChanges] = useState(['A']);
  const [changeRevision, setChangeRevision] = useState(1);
  const registration = useMemo(() => {
    const snapshot = [...changes];
    return {
      dirty: snapshot.length > 0,
      running: false,
      canCommit: snapshot.length > 0,
      changeRevision,
      contextKey: DEFAULT_CONTEXT_KEY,
      contextLabel: '客户模型',
      commit: async () => {
        committedSnapshots.push(snapshot);
        if (snapshot.includes('A')) return operationResult(true, 3);
        setTimeout(() => {
          setChanges([]);
          setChangeRevision(4);
        }, 0);
        return operationResult(false, 4);
      },
      discard: () => operationResult(false, changeRevision),
      stop: () => undefined
    };
  }, [changeRevision, changes, committedSnapshots]);
  useUnsavedChangesRegistration(registration);
  const requestGuardedAction = useGuardedAction();

  return (
    <main>
      <button type="button" onClick={() => requestGuardedAction('切换分支', action)}>切换分支</button>
      <button
        type="button"
        onClick={() => {
          setChanges(['A', 'B']);
          setChangeRevision(2);
        }}
      >
        追加 B
      </button>
      <button
        type="button"
        onClick={() => {
          setChanges(['B']);
          setChangeRevision(3);
        }}
      >
        发布仅 B 的注册
      </button>
    </main>
  );
}

function EligibilityGuardPage({ commit }: { commit: UnsavedChangesRegistration['commit'] }) {
  const [canCommit, setCanCommit] = useState(true);
  const registration = useMemo(() => ({
    dirty: true,
    running: false,
    canCommit,
    changeRevision: 1,
    contextKey: DEFAULT_CONTEXT_KEY,
    contextLabel: '客户模型',
    commit,
    discard: () => operationResult(false, 1),
    stop: () => undefined
  }), [canCommit, commit]);
  useUnsavedChangesRegistration(registration);
  const requestGuardedAction = useGuardedAction();

  return (
    <main>
      <button type="button" onClick={() => requestGuardedAction('切换分支', () => undefined)}>切换分支</button>
      <button type="button" onClick={() => setCanCommit(false)}>撤销提交权限</button>
    </main>
  );
}

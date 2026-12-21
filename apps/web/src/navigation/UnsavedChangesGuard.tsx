import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type FormEvent,
  type ReactNode
} from 'react';
import { useBeforeUnload, useBlocker } from 'react-router-dom';
import { ArrowRight, GitBranch } from 'lucide-react';
import { Button, Modal, TextAreaField, TextField } from '../components/ui';

export type UnsavedChangesRegistration = {
  dirty: boolean;
  running: boolean;
  canCommit: boolean;
  changeRevision: number;
  contextKey: string;
  contextLabel: string;
  commit: (input: { title: string; description?: string }) => Promise<UnsavedChangesOperationResult>;
  discard: () => UnsavedChangesOperationResult;
  stop: () => void;
};

export type UnsavedChangesOperationResult = {
  remainingChanges: boolean;
  nextChangeRevision: number;
};

type PendingState = {
  registration: UnsavedChangesRegistration;
  awaitingRegistration?: UnsavedChangesOperationResult;
};

type PendingTransition =
  | ({ type: 'route'; label: string } & PendingState)
  | ({ type: 'callback'; label: string; action: () => void } & PendingState);

type UnsavedChangesContextValue = {
  registration?: UnsavedChangesRegistration;
  setRegistration: (registration?: UnsavedChangesRegistration) => void;
  requestAction: (label: string, action: () => void) => void;
};

const UnsavedChangesContext = createContext<UnsavedChangesContextValue | undefined>(undefined);

export function UnsavedChangesProvider({ children }: { children: ReactNode }) {
  const [registration, setRegistration] = useState<UnsavedChangesRegistration>();
  const registrationRef = useRef<UnsavedChangesRegistration | undefined>(undefined);
  const [pendingTransition, setPendingTransition] = useState<PendingTransition>();
  const pendingTransitionRef = useRef<PendingTransition | undefined>(undefined);
  const [commitTitle, setCommitTitle] = useState('');
  const [commitDescription, setCommitDescription] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const transitionInFlightRef = useRef(false);
  const blocker = useBlocker(Boolean(registration?.dirty || registration?.running));

  const register = useCallback((nextRegistration?: UnsavedChangesRegistration) => {
    registrationRef.current = nextRegistration;
    setRegistration(nextRegistration);
  }, []);

  const replacePendingTransition = useCallback((transition?: PendingTransition) => {
    pendingTransitionRef.current = transition;
    setPendingTransition(transition);
  }, []);

  const requestAction = useCallback((label: string, action: () => void) => {
    const currentRegistration = registrationRef.current;
    if (!currentRegistration?.dirty && !currentRegistration?.running) {
      action();
      return;
    }
    if (pendingTransitionRef.current || blocker.state !== 'unblocked') return;
    replacePendingTransition({
      type: 'callback',
      label,
      action,
      registration: currentRegistration
    });
  }, [blocker.state, replacePendingTransition]);

  const contextValue = useMemo(() => ({
    registration,
    setRegistration: register,
    requestAction
  }), [register, registration, requestAction]);

  useEffect(() => {
    if (blocker.state !== 'blocked') return;
    const currentPending = pendingTransitionRef.current;
    if (currentPending?.type === 'callback') {
      blocker.reset();
      return;
    }
    if (currentPending) return;
    const currentRegistration = registrationRef.current;
    if (!currentRegistration) {
      blocker.reset();
      return;
    }
    replacePendingTransition({
      type: 'route',
      label: '离开当前建模页面',
      registration: currentRegistration
    });
  }, [blocker, blocker.state, replacePendingTransition]);

  useEffect(() => {
    if (!pendingTransition) return;
    if (pendingTransition.awaitingRegistration) return;
    transitionInFlightRef.current = false;
    setCommitTitle('');
    setCommitDescription('');
  }, [pendingTransition]);

  useEffect(() => {
    const result = pendingTransition?.awaitingRegistration;
    if (!pendingTransition || !result || !registration) return;
    if (registration.contextKey !== pendingTransition.registration.contextKey) {
      continuePendingTransition(pendingTransition);
      return;
    }
    if (registration.changeRevision < result.nextChangeRevision) return;
    if (registration.dirty || registration.running) {
      replacePendingTransition({
        ...pendingTransition,
        registration,
        awaitingRegistration: undefined
      });
      return;
    }
    continuePendingTransition(pendingTransition);
  }, [pendingTransition, registration, replacePendingTransition]);

  useBeforeUnload(
    useCallback((event) => {
      if (!registration?.dirty && !registration?.running) return;
      event.preventDefault();
      event.returnValue = '';
    }, [registration?.dirty, registration?.running])
  );

  function continuePendingTransition(transition: PendingTransition) {
    if (pendingTransitionRef.current !== transition) return;
    replacePendingTransition(undefined);
    if (transition.type === 'route') {
      if (blocker.state === 'blocked') blocker.proceed();
      return;
    }
    if (blocker.state === 'blocked') blocker.reset();
    transition.action();
  }

  function awaitRegistration(
    transition: PendingTransition,
    result: UnsavedChangesOperationResult
  ) {
    if (pendingTransitionRef.current !== transition) return;
    replacePendingTransition({
      ...transition,
      awaitingRegistration: result
    });
  }

  function cancelPendingTransition() {
    if (transitionInFlightRef.current || submitting || !pendingTransition || pendingTransition.awaitingRegistration) return;
    if (pendingTransition.type === 'route') {
      replacePendingTransition(undefined);
      if (blocker.state === 'blocked') blocker.reset();
      return;
    }
    replacePendingTransition(undefined);
    if (blocker.state === 'blocked') blocker.reset();
  }

  async function commitAndContinue() {
    const title = commitTitle.trim();
    if (
      transitionInFlightRef.current
      || !pendingTransition
      || pendingTransition.awaitingRegistration
      || !title
      || !canCommitPendingTransition(pendingTransition, registrationRef.current)
    ) return;
    const transition = pendingTransition;
    transitionInFlightRef.current = true;
    setSubmitting(true);
    transition.registration.stop();
    try {
      const result = await transition.registration.commit({
        title,
        description: commitDescription.trim() || undefined
      });
      awaitRegistration(transition, result);
    } catch {
      // The mutation cache reports API failures; keep this transition pending for retry or cancel.
      transitionInFlightRef.current = false;
    } finally {
      setSubmitting(false);
    }
  }

  function discardAndContinue() {
    if (transitionInFlightRef.current || submitting || !pendingTransition || pendingTransition.awaitingRegistration) return;
    const transition = pendingTransition;
    transitionInFlightRef.current = true;
    transition.registration.stop();
    const result = transition.registration.discard();
    awaitRegistration(transition, result);
  }

  function submitCommit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    void commitAndContinue();
  }

  const awaitingRegistration = Boolean(pendingTransition?.awaitingRegistration);
  const canCommitPending = Boolean(
    pendingTransition
    && canCommitPendingTransition(pendingTransition, registration)
  );

  return (
    <UnsavedChangesContext.Provider value={contextValue}>
      {children}
      <Modal
        open={Boolean(pendingTransition)}
        size="md"
        tone="warning"
        icon={<GitBranch size={17} />}
        eyebrow="ONTOLOGY WORKSPACE · 变更保护"
        title="未提交的建模变更"
        subtitle="检测到当前分支存在尚未提交的画布改动，请提交保存或确认丢弃后再继续。"
        onClose={cancelPendingTransition}
        footer={
          <>
            <Button variant="secondary" onClick={cancelPendingTransition} disabled={submitting || awaitingRegistration}>取消</Button>
            <Button variant="danger" onClick={discardAndContinue} disabled={submitting || awaitingRegistration}>丢弃并继续</Button>
            <Button
              variant="primary"
              type="submit"
              form="unsaved-changes-commit-form"
              disabled={submitting || awaitingRegistration || !canCommitPending}
            >
              {submitting ? '提交中...' : '提交并继续'}
            </Button>
          </>
        }
      >
        <div className="unsaved-guard-stack">
          <div className="unsaved-context-card">
            <div className="unsaved-context-row">
              <span className="unsaved-context-key">
                <ArrowRight size={13} aria-hidden="true" />
                即将执行
              </span>
              <strong className="unsaved-context-value">{pendingTransition?.label}</strong>
            </div>
            <div className="unsaved-context-row">
              <span className="unsaved-context-key">
                <GitBranch size={13} aria-hidden="true" />
                当前建模上下文
              </span>
              <code className="code-inline">{pendingTransition?.registration.contextLabel}</code>
            </div>
          </div>

          <form id="unsaved-changes-commit-form" className="stack-form" onSubmit={submitCommit}>
            <TextField
              label="提交标题"
              placeholder="例如：补充客户与合同关联属性"
              value={commitTitle}
              onChange={(event) => setCommitTitle(event.target.value)}
              disabled={submitting || awaitingRegistration}
              required
            />
            <TextAreaField
              label="提交说明"
              placeholder="可选，描述本次建模变更的背景与影响范围…"
              rows={3}
              value={commitDescription}
              onChange={(event) => setCommitDescription(event.target.value)}
              disabled={submitting || awaitingRegistration}
            />
          </form>
        </div>
      </Modal>
    </UnsavedChangesContext.Provider>
  );
}

function canCommitPendingTransition(
  transition: PendingTransition,
  liveRegistration?: UnsavedChangesRegistration
) {
  return Boolean(
    !transition.awaitingRegistration
    && transition.registration.canCommit
    && liveRegistration?.canCommit
    && liveRegistration.contextKey === transition.registration.contextKey
  );
}

export function useUnsavedChangesRegistration(registration: UnsavedChangesRegistration): void {
  const context = useUnsavedChangesContext();

  useEffect(() => {
    context.setRegistration(registration);
    return () => context.setRegistration(undefined);
  }, [context.setRegistration, registration]);
}

export function useGuardedAction(): (label: string, action: () => void) => void {
  return useUnsavedChangesContext().requestAction;
}

function useUnsavedChangesContext() {
  const context = useContext(UnsavedChangesContext);
  if (!context) {
    throw new Error('Unsaved changes hooks must be used inside UnsavedChangesProvider');
  }
  return context;
}

import { useCallback, useEffect, useMemo, useRef, useState, type SetStateAction } from 'react';
import { useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  applyEdgeChanges,
  applyNodeChanges,
  Background,
  ReactFlow,
  type Connection,
  type Edge,
  type EdgeChange,
  type Node,
  type NodeChange,
  type ReactFlowInstance,
  useEdgesState,
  useNodesState
} from '@xyflow/react';
import { Crosshair, GitBranch, X } from 'lucide-react';
import { api } from '../api/client';
import { hasPermission } from '../api/permissions';
import type { AiConversationSnapshot, AiConversationSummary, AiMessageSegment, AiModelingRequest, AiToolEvent, OntologyCommit, OntologyDiffChange, OntologyDiffType, OntologyLinkType, OntologyObjectType, OntologyProperty, ProjectPermission } from '../api/types';
import { CanvasAiAssistantButton, CanvasAiAssistantPanel, CanvasLinkEditor, CanvasNodeEditor, CanvasShell, CanvasSidePanel, CanvasToolbar, CanvasWorkflowDock, OntologyEdge, OntologyNode, type AiAssistantTimelineItem, type LinkEditorValue, type NodeEditorValue } from '../components/canvas';
import { Button } from '../components/ui';
import { useGuardedAction, useUnsavedChangesRegistration, type UnsavedChangesOperationResult } from '../navigation/UnsavedChangesGuard';
import { createUuid } from '../utils/id';
import { buildCanvasEdges, buildCanvasNodes, indexPropertiesByObject, type CanvasLinkData, type CanvasNodeData } from './canvasModel';
import { applyAiToolEvents } from './aiToolEvents';
import {
  autoLayoutNodes,
  buildDiffJson,
  buildLinkUpdateChange,
  buildLayoutChange,
  buildLinkCreateChange,
  buildObjectCreateChange,
  buildObjectUpdateChange,
  buildPropertyCreateChange,
  buildPropertyDeleteChange,
  buildPropertyUpdateChange,
  deriveDiffPresentation,
  mergeWorkingChange,
  serializeLayout,
  summarizeBranchStatus,
  type ObjectTypeDiffPayload
} from './ontologyWorkflow';

const nodeTypes = { ontology: OntologyNode };
const edgeTypes = { ontology: OntologyEdge };
const MODELING_ERROR_MESSAGES: Record<string, string> = {
  AI_MODEL_NOT_CONFIGURED: '尚未配置可用 AI 模型，请联系管理员完成配置。',
  AI_DISABLED: 'AI 建模功能当前未启用。',
  AI_MODEL_TIMEOUT: '模型响应超时，请稍后重试。',
  ONTOLOGY_BRANCH_NOT_OPEN: '请选择可编辑的开放分支后重试。'
};

type LayoutNode = {
  id: string;
  x?: number;
  y?: number;
  position?: { x?: number; y?: number };
};

type AiRunUndo = {
  branchId: string;
  previousChanges: OntologyDiffChange[];
};

type AiTurnInput = {
  request: AiModelingRequest;
  runToken: number;
};

type CommitInput = {
  title: string;
  description?: string;
  branchId: string;
  changes: OntologyDiffChange[];
  onChangesConsumed?: (result: UnsavedChangesOperationResult) => void;
};

type WorkingChangesState = {
  changes: OntologyDiffChange[];
  changeRevision: number;
};

type AiRunningState = {
  value: boolean;
  changeRevision: number;
};

export function OntologyPage({ projectId, permissions }: { projectId?: string; permissions?: ProjectPermission[] }) {
  const queryClient = useQueryClient();
  const requestGuardedAction = useGuardedAction();
  const [selectedObjectTypeId, setSelectedObjectTypeId] = useState<string>();
  const [selectedLinkTypeId, setSelectedLinkTypeId] = useState<string>();
  const [currentBranchId, setCurrentBranchId] = useState<string>();
  const [workingChangesState, setWorkingChangesState] = useState<WorkingChangesState>({
    changes: [],
    changeRevision: 0
  });
  const workingChangesStateRef = useRef(workingChangesState);
  const workingChanges = workingChangesState.changes;
  const setWorkingChanges = useCallback((update: SetStateAction<OntologyDiffChange[]>) => {
    const current = workingChangesStateRef.current;
    const nextChanges = typeof update === 'function' ? update(current.changes) : update;
    if (nextChanges === current.changes) return;
    const nextState = {
      changes: nextChanges,
      changeRevision: current.changeRevision + 1
    };
    workingChangesStateRef.current = nextState;
    setWorkingChangesState(nextState);
  }, []);
  const [linkMode, setLinkMode] = useState(false);
  const [zoomPercent, setZoomPercent] = useState(100);
  const [workflowDockOpen, setWorkflowDockOpen] = useState(false);
  const [aiAssistantOpen, setAiAssistantOpen] = useState(false);
  const [aiTimelineItems, setAiTimelineItems] = useState<AiAssistantTimelineItem[]>([]);
  const [aiRunningState, setAiRunningState] = useState<AiRunningState>({
    value: false,
    changeRevision: 0
  });
  const aiRunningStateRef = useRef(aiRunningState);
  const aiRunning = aiRunningState.value;
  const setAiRunning = useCallback((update: SetStateAction<boolean>) => {
    const current = aiRunningStateRef.current;
    const nextValue = typeof update === 'function' ? update(current.value) : update;
    if (nextValue === current.value) return;
    const nextState = {
      value: nextValue,
      changeRevision: current.changeRevision + 1
    };
    aiRunningStateRef.current = nextState;
    setAiRunningState(nextState);
  }, []);
  const [latestAiRun, setLatestAiRun] = useState<AiRunUndo>();
  const [selectedAiModelId, setSelectedAiModelId] = useState<string>();
  const [selectedAiConversationId, setSelectedAiConversationId] = useState<string>();
  const [aiConversationSelectionBranchId, setAiConversationSelectionBranchId] = useState<string>();
  const [aiConversationHydratedId, setAiConversationHydratedId] = useState<string>();
  const [flowInstance, setFlowInstance] = useState<ReactFlowInstance<Node<CanvasNodeData>, Edge<CanvasLinkData>>>();
  const currentBranchIdRef = useRef<string | undefined>(undefined);
  const canEditRef = useRef(false);
  const aiRunTokenRef = useRef(0);
  const aiAbortRef = useRef<AbortController | undefined>(undefined);
  workingChangesStateRef.current = workingChangesState;
  aiRunningStateRef.current = aiRunningState;
  const consumeWorkingChangesSnapshot = useCallback((snapshot: OntologyDiffChange[]) => {
    const current = workingChangesStateRef.current;
    const remainingChanges = removeWorkingChangesSnapshot(current.changes, snapshot);
    const stateChanges = remainingChanges !== current.changes;
    if (stateChanges) setWorkingChanges(remainingChanges);
    return {
      remainingChanges: remainingChanges.length > 0,
      nextChangeRevision: workingChangesStateRef.current.changeRevision
        + aiRunningStateRef.current.changeRevision
    };
  }, [setWorkingChanges]);
  const canEditOntology = hasPermission(permissions, 'ONTOLOGY_EDIT');
  const canWriteBranch = hasPermission(permissions, 'ONTOLOGY_BRANCH_WRITE');
  const canSubmitProposal = hasPermission(permissions, 'ONTOLOGY_PROPOSAL_SUBMIT');
  const canReviewProposal = hasPermission(permissions, 'ONTOLOGY_PROPOSAL_REVIEW');
  const canPublishProposal = hasPermission(permissions, 'ONTOLOGY_PUBLISH');

  const objectTypes = useQuery({ queryKey: ['object-types', projectId], queryFn: () => api.objectTypes(projectId!), enabled: Boolean(projectId) });
  const propertyQueries = useQueries({
    queries: (objectTypes.data ?? []).map((objectType) => ({
      queryKey: ['properties', projectId, objectType.id],
      queryFn: () => api.properties(projectId!, objectType.id),
      enabled: Boolean(projectId)
    }))
  });
  const linkTypes = useQuery({ queryKey: ['link-types', projectId], queryFn: () => api.linkTypes(projectId!), enabled: Boolean(projectId) });
  const canvasLayout = useQuery({ queryKey: ['canvas-layout', projectId], queryFn: () => api.canvasLayout(projectId!), enabled: Boolean(projectId) });
  const aiModelOptions = useQuery({ queryKey: ['ai-model-options', projectId], queryFn: () => api.aiModelOptions(projectId!), enabled: Boolean(projectId) && canEditOntology });
  const aiConversations = useQuery({
    queryKey: ['ai-conversations', projectId, currentBranchId],
    queryFn: () => api.aiConversations(projectId!, currentBranchId!),
    enabled: Boolean(aiAssistantOpen && projectId && currentBranchId && canEditOntology)
  });
  const aiConversation = useQuery({
    queryKey: ['ai-conversation', projectId, currentBranchId, selectedAiConversationId],
    queryFn: () => api.aiConversation(projectId!, currentBranchId!, selectedAiConversationId!),
    enabled: Boolean(
      aiAssistantOpen
      && projectId
      && currentBranchId
      && selectedAiConversationId
      && aiConversationSelectionBranchId === currentBranchId
      && canEditOntology
    )
  });
  const branches = useQuery({ queryKey: ['ontology-branches', projectId], queryFn: () => api.branches(projectId!), enabled: Boolean(projectId) });
  const latestVersion = useQuery({ queryKey: ['ontology-latest-version', projectId], queryFn: () => api.latestVersion(projectId!), enabled: Boolean(projectId) });
  const proposals = useQuery({ queryKey: ['ontology-proposals', projectId], queryFn: () => api.proposals(projectId!), enabled: Boolean(projectId) });
  const currentBranch = useMemo(() => branches.data?.find((branch) => branch.id === currentBranchId), [branches.data, currentBranchId]);
  const commits = useQuery({
    queryKey: ['ontology-commits', projectId, currentBranchId],
    queryFn: () => api.commits(projectId!, currentBranchId!),
    enabled: Boolean(projectId && currentBranchId)
  });
  const currentProposal = useMemo(
    () => proposals.data?.find((proposal) => proposal.branchId === currentBranchId && ['DRAFT', 'SUBMITTED', 'APPROVED'].includes(proposal.status)),
    [currentBranchId, proposals.data]
  );
  const canEdit = canEditOntology && currentBranch?.status === 'OPEN';
  const selectedAiConversation = useMemo(
    () => aiConversations.data?.find((conversation) => conversation.id === selectedAiConversationId),
    [aiConversations.data, selectedAiConversationId]
  );
  const savedPositions = useMemo(() => readLayoutPositions(canvasLayout.data?.layoutJson), [canvasLayout.data?.layoutJson]);
  const propertyDataKey = propertyQueries.map((query) => query.dataUpdatedAt).join(':');
  const allProperties = useMemo(
    () => propertyQueries.flatMap((query) => query.data ?? []),
    // propertyQueries is an array of query result objects; dataUpdatedAt gives us a stable recompute key.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [propertyDataKey]
  );
  const propertiesByObject = useMemo(() => indexPropertiesByObject(allProperties), [allProperties]);

  const [nodes, setNodes] = useNodesState<Node<CanvasNodeData>>([]);
  const [edges, setEdges] = useEdgesState<Edge<CanvasLinkData>>([]);

  const committedChanges = useMemo(() => readCommittedChanges(commits.data ?? []), [commits.data]);
  const selectedObjectType = useMemo(
    () => objectTypes.data?.find((item) => item.id === selectedObjectTypeId),
    [objectTypes.data, selectedObjectTypeId]
  );
  const selectedNode = useMemo(
    () => nodes.find((node) => node.id === selectedObjectTypeId),
    [nodes, selectedObjectTypeId]
  );
  const selectedObjectTypeHasWorkingCreate = useMemo(
    () => Boolean(selectedObjectTypeId && workingChanges.some((change) => change.type === 'object.create' && change.entityId === selectedObjectTypeId)),
    [selectedObjectTypeId, workingChanges]
  );
  const selectedObjectTypeHasCommittedCreate = useMemo(
    () => Boolean(selectedObjectTypeId && committedChanges.some((change) => change.type === 'object.create' && change.entityId === selectedObjectTypeId)),
    [committedChanges, selectedObjectTypeId]
  );
  const selectedObjectTypeIsUnsavedDraft = Boolean(
    selectedObjectTypeId && selectedNode && !selectedObjectType && !selectedObjectTypeHasWorkingCreate && !selectedObjectTypeHasCommittedCreate
  );
  const selectedLink = useMemo(() => edges.find((edge) => edge.id === selectedLinkTypeId), [edges, selectedLinkTypeId]);
  const canvasChanges = useMemo(() => committedChanges.concat(workingChanges), [committedChanges, workingChanges]);
  const diffPresentation = useMemo(() => deriveDiffPresentation(canvasChanges), [canvasChanges]);
  const statusBadgeText = currentBranch
    ? `${workingChanges.length} 个未提交变更 · ${currentBranch.status}${currentProposal ? ` · ${currentProposal.status}` : ''}`
    : summarizeBranchStatus(undefined, latestVersion.data?.versionNo ?? 0, workingChanges.length, currentProposal?.status);

  useEffect(() => {
    currentBranchIdRef.current = currentBranchId;
    canEditRef.current = canEdit;
  }, [canEdit, currentBranchId]);

  useEffect(() => {
    const options = aiModelOptions.data?.models ?? [];
    if (!options.length) {
      setSelectedAiModelId(undefined);
      return;
    }
    const fallbackModelId = options.find((option) => option.id === aiModelOptions.data?.defaultModelId)?.id ?? options[0].id;
    setSelectedAiModelId((current) => (
      current && options.some((option) => option.id === current)
        ? current
        : fallbackModelId
    ));
  }, [aiModelOptions.data]);

  useEffect(() => {
    setNodes(buildCanvasNodes(objectTypes.data ?? [], propertiesByObject, savedPositions, canvasChanges, diffPresentation));
  }, [canvasChanges, diffPresentation, objectTypes.data, propertiesByObject, savedPositions, setNodes]);

  useEffect(() => {
    setEdges(
      buildCanvasEdges(linkTypes.data ?? [], canvasChanges, diffPresentation).map((edge) => {
        const isSelected = edge.id === selectedLinkTypeId;
        const isConnectedToSelectedNode = Boolean(
          selectedObjectTypeId && (edge.source === selectedObjectTypeId || edge.target === selectedObjectTypeId)
        );
        const isDimmed = Boolean(selectedObjectTypeId && !isConnectedToSelectedNode);
        const className = [
          edge.className,
          isConnectedToSelectedNode ? 'edge-connected' : '',
          isDimmed ? 'edge-dimmed' : ''
        ].filter(Boolean).join(' ');
        return {
          ...edge,
          selected: isSelected,
          animated: isConnectedToSelectedNode,
          className: className || undefined
        };
      })
    );
  }, [canvasChanges, diffPresentation, linkTypes.data, selectedLinkTypeId, selectedObjectTypeId, setEdges]);


  useEffect(() => {
    if (!currentBranchId || !aiConversations.isSuccess || aiConversationSelectionBranchId === currentBranchId) return;
    setAiConversationSelectionBranchId(currentBranchId);
    setSelectedAiConversationId(aiConversations.data[0]?.id);
    setAiConversationHydratedId(undefined);
    setAiTimelineItems([]);
  }, [aiConversationSelectionBranchId, aiConversations.data, aiConversations.isSuccess, currentBranchId]);

  useEffect(() => {
    if (!currentBranchId || !selectedAiConversationId || !aiConversation.isSuccess
      || aiConversationSelectionBranchId !== currentBranchId
      || aiConversationHydratedId === selectedAiConversationId) return;
    setAiTimelineItems(conversationTimeline(aiConversation.data));
    setAiConversationHydratedId(selectedAiConversationId);
  }, [
    aiConversation.data,
    aiConversation.isSuccess,
    aiConversationHydratedId,
    aiConversationSelectionBranchId,
    currentBranchId,
    selectedAiConversationId
  ]);

  const createBranch = useMutation({
    mutationFn: (body: { name: string; description?: string }) => api.createBranch(projectId!, body),
    onSuccess: (branch) => {
      resetCanvasBranchState();
      currentBranchIdRef.current = branch.id;
      canEditRef.current = canEditOntology && branch.status === 'OPEN';
      setCurrentBranchId(branch.id);
      queryClient.invalidateQueries({ queryKey: ['ontology-branches', projectId] });
    }
  });

  const createCommit = useMutation({
    mutationFn: ({ title, description, branchId, changes }: CommitInput) => api.createCommit(projectId!, branchId, {
      title,
      description,
      diffJson: buildDiffJson(changes)
    }),
    onSuccess: (commit, { changes, onChangesConsumed }) => {
      queryClient.setQueryData<OntologyCommit[]>(['ontology-commits', projectId, commit.branchId], (current) => (
        current?.some((item) => item.id === commit.id)
          ? current
          : [...(current ?? []), commit].sort((left, right) => left.commitNo - right.commitNo)
      ));
      onChangesConsumed?.(consumeWorkingChangesSnapshot(changes));
      if (!onChangesConsumed) consumeWorkingChangesSnapshot(changes);
      setLatestAiRun(undefined);
      queryClient.invalidateQueries({ queryKey: ['ontology-commits', projectId, commit.branchId] });
    }
  });
  const createCommitAsync = createCommit.mutateAsync;

  const createProposal = useMutation({
    mutationFn: (body: { title: string; description?: string }) => api.createBranchProposal(projectId!, currentBranchId!, body),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['ontology-proposals', projectId] });
      queryClient.invalidateQueries({ queryKey: ['ontology-branches', projectId] });
    }
  });

  const submitProposal = useMutation({
    mutationFn: (proposalId: string) => api.submitProposal(projectId!, proposalId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['ontology-proposals', projectId] });
      queryClient.invalidateQueries({ queryKey: ['ontology-branches', projectId] });
    }
  });

  const approveProposal = useMutation({
    mutationFn: (proposalId: string) => api.approveProposal(projectId!, proposalId),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['ontology-proposals', projectId] })
  });

  const rejectProposal = useMutation({
    mutationFn: (proposalId: string) => api.rejectProposal(projectId!, proposalId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['ontology-proposals', projectId] });
      queryClient.invalidateQueries({ queryKey: ['ontology-branches', projectId] });
    }
  });

  const publishProposal = useMutation({
    mutationFn: (proposalId: string) => api.publishProposal(projectId!, proposalId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['ontology-proposals', projectId] });
      queryClient.invalidateQueries({ queryKey: ['ontology-branches', projectId] });
      queryClient.invalidateQueries({ queryKey: ['ontology-latest-version', projectId] });
      queryClient.invalidateQueries({ queryKey: ['object-types', projectId] });
      queryClient.invalidateQueries({ queryKey: ['link-types', projectId] });
      queryClient.invalidateQueries({ queryKey: ['canvas-layout', projectId] });
    }
  });

  const renameAiConversation = useMutation({
    mutationFn: ({ conversationId, title }: { branchId: string; conversationId: string; title: string }) => (
      api.renameAiConversation(projectId!, conversationId, { title })
    ),
    onSuccess: (renamed, { branchId }) => {
      queryClient.setQueryData<AiConversationSummary[]>(
        ['ai-conversations', projectId, branchId],
        (current) => current?.map((conversation) => (
          conversation.id === renamed.id ? { ...conversation, ...renamed } : conversation
        ))
      );
      queryClient.setQueryData<AiConversationSnapshot>(
        ['ai-conversation', projectId, branchId, renamed.id],
        (current) => current ? { ...current, title: renamed.title, updatedAt: renamed.updatedAt } : current
      );
      void queryClient.invalidateQueries({ queryKey: ['ai-conversations', projectId, branchId], exact: true });
    }
  });

  const deleteAiConversation = useMutation({
    mutationFn: ({ conversationId }: { branchId: string; conversationId: string; remaining: AiConversationSummary[]; nextId?: string; selected: boolean }) => (
      api.deleteAiConversation(projectId!, conversationId)
    ),
    onSuccess: (_result, { branchId, conversationId, remaining, nextId, selected }) => {
      queryClient.setQueryData(['ai-conversations', projectId, branchId], remaining);
      queryClient.removeQueries({ queryKey: ['ai-conversation', projectId, branchId, conversationId], exact: true });
      if (selected && branchId === currentBranchIdRef.current) {
        setSelectedAiConversationId(nextId);
        setAiConversationHydratedId(undefined);
        setAiTimelineItems([]);
      }
      void queryClient.invalidateQueries({ queryKey: ['ai-conversations', projectId, branchId], exact: true });
    }
  });

  const vibeModelingTurn = useMutation({
    mutationFn: ({ request }: AiTurnInput) => api.vibeModelingTurn(projectId!, request),
    onSuccess: (response, { request, runToken }) => {
      if (runToken !== aiRunTokenRef.current) return;
      if (request.branchId !== currentBranchIdRef.current || !canEditRef.current) return;

      setAiTimelineItems((current) => current.concat(
        messageTimelineItem(`turn-${runToken}-user`, 'user', request.message),
        ...toolTimelineItems(`turn-${runToken}`, response.toolEvents),
        messageTimelineItem(`turn-${runToken}-assistant`, 'assistant', response.assistantMessage)
      ));
      if (response.conversationId) {
        setSelectedAiConversationId(response.conversationId);
        setAiConversationSelectionBranchId(request.branchId);
      }
      void queryClient.invalidateQueries({ queryKey: ['ai-conversations', projectId, request.branchId], exact: true });
      setWorkingChanges((current) => {
        const result = applyAiToolEvents(current, response.toolEvents);
        setLatestAiRun(result.appliedChangeIds.length ? { branchId: request.branchId, previousChanges: current } : undefined);
        return result.changes;
      });
    }
  });

  const appendChange = useCallback((change: OntologyDiffChange) => {
    setLatestAiRun(undefined);
    setWorkingChanges((current) => mergeWorkingChange(current, change));
  }, []);

  function buildAiContext() {
    return {
      projectId,
      objectTypes: objectTypes.data ?? [],
      properties: allProperties,
      linkTypes: linkTypes.data ?? [],
      workingChanges,
      layoutJson: serializeLayout(nodes, edges)
    };
  }

  function startNewAiConversation() {
    if (!currentBranchId || aiRunning || vibeModelingTurn.isPending) return;
    setAiConversationSelectionBranchId(currentBranchId);
    setSelectedAiConversationId(undefined);
    setAiConversationHydratedId(undefined);
    setAiTimelineItems([]);
  }

  function selectAiConversation(conversationId: string) {
    if (!currentBranchId || aiRunning || vibeModelingTurn.isPending || conversationId === selectedAiConversationId) return;
    setAiConversationSelectionBranchId(currentBranchId);
    setSelectedAiConversationId(conversationId);
    setAiConversationHydratedId(undefined);
    setAiTimelineItems([]);
  }

  async function renameConversation(conversationId: string, title: string) {
    if (!currentBranchId || aiRunning || vibeModelingTurn.isPending) return;
    await renameAiConversation.mutateAsync({ branchId: currentBranchId, conversationId, title });
  }

  async function deleteConversation(conversationId: string) {
    if (!currentBranchId || aiRunning || vibeModelingTurn.isPending) return;
    const conversations = aiConversations.data ?? [];
    const remaining = conversations.filter((conversation) => conversation.id !== conversationId);
    const deletedIndex = conversations.findIndex((conversation) => conversation.id === conversationId);
    const nextId = remaining[deletedIndex]?.id ?? remaining[deletedIndex - 1]?.id;
    await deleteAiConversation.mutateAsync({
      branchId: currentBranchId,
      conversationId,
      remaining,
      nextId,
      selected: conversationId === selectedAiConversationId
    });
  }

  async function sendAiMessage(message: string) {
    if (!projectId || !currentBranchId || !canEdit || !selectedAiModelId
      || aiConversationSelectionBranchId !== currentBranchId
      || !aiConversations.isSuccess
      || (selectedAiConversationId && (!aiConversation.isSuccess || aiConversationHydratedId !== selectedAiConversationId))) return;
    const runToken = aiRunTokenRef.current + 1;
    aiRunTokenRef.current = runToken;
    const conversationId = selectedAiConversationId;
    const request: AiModelingRequest = {
      branchId: currentBranchId,
      modelId: selectedAiModelId,
      conversationId,
      message,
      messages: [],
      context: buildAiContext()
    };
    const previousChanges = workingChanges;
    let streamedChanges = workingChanges;
    let undoCheckpointCreated = false;
    let assistantDeltaIndex = 0;
    let streamedAssistantText = '';
    let streamedToolEventCount = 0;
    let toolItemIndex = 0;
    const controller = new AbortController();
    aiAbortRef.current = controller;
    setAiRunning(true);
    setLatestAiRun(undefined);
    setAiTimelineItems((current) => current.concat(
      messageTimelineItem(`turn-${runToken}-user`, 'user', message)
    ));

    function applyStreamToolEvents(events: AiToolEvent[]) {
      if (!events.length) return;
      const preview = applyAiToolEvents(streamedChanges, events);
      const workingDiffChanged = preview.changes !== streamedChanges;
      streamedChanges = preview.changes;
      if (workingDiffChanged && !undoCheckpointCreated) {
        undoCheckpointCreated = true;
        setLatestAiRun({ branchId: request.branchId, previousChanges });
      }
      const timelineItems = events.map((event) => ({
        id: `turn-${runToken}-tool-${toolItemIndex++}-${event.toolCallId}`,
        kind: 'tool' as const,
        event
      }));
      setAiTimelineItems((current) => current.concat(timelineItems));
      setWorkingChanges((current) => applyAiToolEvents(current, events).changes);
    }

    try {
      await api.vibeModelingTurnStream(projectId, request, (event) => {
        if (runToken !== aiRunTokenRef.current) return;
        if (request.branchId !== currentBranchIdRef.current || !canEditRef.current) return;

        if (event.type === 'assistant_delta') {
          streamedAssistantText += event.delta;
          const newItemId = `turn-${runToken}-assistant-${assistantDeltaIndex++}`;
          setAiTimelineItems((current) => {
            const lastItem = current.at(-1);
            if (lastItem?.kind === 'message' && lastItem.role === 'assistant' && lastItem.streaming) {
              return current.slice(0, -1).concat({ ...lastItem, content: lastItem.content + event.delta });
            }
            return current.concat(messageTimelineItem(newItemId, 'assistant', event.delta, true));
          });
          return;
        }
        if (event.type === 'tool_result') {
          streamedToolEventCount += 1;
          applyStreamToolEvents([event.toolEvent]);
          return;
        }
        if (event.type === 'turn_completed') {
          applyStreamToolEvents(event.toolEvents.slice(streamedToolEventCount));
          const completedConversationId = event.conversationId ?? conversationId;
          if (completedConversationId) {
            setSelectedAiConversationId(completedConversationId);
            setAiConversationSelectionBranchId(request.branchId);
            setAiConversationHydratedId(completedConversationId);
          }
          setAiTimelineItems((current) => {
            const completedItems = finishStreamingTimeline(current);
            const finalItems = streamedAssistantText || !event.assistantMessage
              ? completedItems
              : completedItems.concat(
                messageTimelineItem(`turn-${runToken}-assistant-completed`, 'assistant', event.assistantMessage)
              );
            if (completedConversationId) {
              const cached = queryClient.getQueryData<AiConversationSnapshot>([
                'ai-conversation', projectId, request.branchId, completedConversationId
              ]);
              queryClient.setQueryData<AiConversationSnapshot>(
                ['ai-conversation', projectId, request.branchId, completedConversationId],
                timelineSnapshot(
                  completedConversationId,
                  cached?.title ?? selectedAiConversation?.title ?? message,
                  finalItems
                )
              );
            }
            return finalItems;
          });
          void queryClient.invalidateQueries({ queryKey: ['ai-conversations', projectId, request.branchId], exact: true });
          return;
        }
        if (event.type === 'error') {
          applyStreamToolEvents((event.toolEvents ?? []).slice(streamedToolEventCount));
          const failedConversationId = event.conversationId ?? conversationId;
          if (failedConversationId) {
            setSelectedAiConversationId(failedConversationId);
            setAiConversationSelectionBranchId(request.branchId);
            setAiConversationHydratedId(failedConversationId);
          }
          setAiTimelineItems((current) => {
            const completedItems = finishStreamingTimeline(current);
            const partialItems = streamedAssistantText || !event.assistantMessage
              ? completedItems
              : completedItems.concat(
                messageTimelineItem(`turn-${runToken}-assistant-error`, 'assistant', event.assistantMessage)
              );
            const failedItems = partialItems.concat(
              errorTimelineItem(`turn-${runToken}-error`, event.errorCode, event.message)
            );
            if (failedConversationId) {
              const cached = queryClient.getQueryData<AiConversationSnapshot>([
                'ai-conversation', projectId, request.branchId, failedConversationId
              ]);
              queryClient.setQueryData<AiConversationSnapshot>(
                ['ai-conversation', projectId, request.branchId, failedConversationId],
                timelineSnapshot(
                  failedConversationId,
                  cached?.title ?? selectedAiConversation?.title ?? message,
                  failedItems
                )
              );
            }
            return failedItems;
          });
          void queryClient.invalidateQueries({
            queryKey: ['ai-conversations', projectId, request.branchId],
            exact: true
          });
        }
      }, controller.signal);
    } catch (error) {
      if (!controller.signal.aborted && runToken === aiRunTokenRef.current) {
        const details = modelingErrorDetails(error);
        setAiTimelineItems((current) => finishStreamingTimeline(current).concat({
          id: `turn-${runToken}-error`,
          kind: 'error',
          ...details
        }));
      }
    } finally {
      if (aiAbortRef.current === controller) {
        aiAbortRef.current = undefined;
      }
      if (runToken === aiRunTokenRef.current) {
        setAiTimelineItems(finishStreamingTimeline);
        setAiRunning(false);
      }
    }
  }

  function undoLatestAiRun() {
    if (!latestAiRun || latestAiRun.branchId !== currentBranchId) return;
    setWorkingChanges(latestAiRun.previousChanges);
    setLatestAiRun(undefined);
  }

  function clearAiBranchSession(branchId?: string) {
    aiRunTokenRef.current += 1;
    aiAbortRef.current?.abort();
    aiAbortRef.current = undefined;
    if (projectId && branchId) {
      void queryClient.cancelQueries({ queryKey: ['ai-conversations', projectId, branchId], exact: true });
      void queryClient.cancelQueries({ queryKey: ['ai-conversation', projectId, branchId] });
      queryClient.removeQueries({ queryKey: ['ai-conversations', projectId, branchId], exact: true });
      queryClient.removeQueries({ queryKey: ['ai-conversation', projectId, branchId] });
    }
    setAiRunning(false);
    setAiTimelineItems([]);
    setSelectedAiConversationId(undefined);
    setAiConversationSelectionBranchId(undefined);
    setAiConversationHydratedId(undefined);
    setLatestAiRun(undefined);
    vibeModelingTurn.reset();
  }

  function stopAiModelingTurn() {
    aiRunTokenRef.current += 1;
    aiAbortRef.current?.abort();
    aiAbortRef.current = undefined;
    setAiRunning(false);
    setAiTimelineItems(finishStreamingTimeline);
    vibeModelingTurn.reset();
  }

  const unsavedChangesRegistration = useMemo(() => ({
    dirty: workingChanges.length > 0,
    running: aiRunning || vibeModelingTurn.isPending,
    canCommit: Boolean(canWriteBranch && canEdit && currentBranchId && workingChanges.length),
    changeRevision: workingChangesState.changeRevision + aiRunningState.changeRevision,
    contextKey: `${projectId ?? 'no-project'}:${currentBranchId ?? 'main'}`,
    contextLabel: currentBranch?.name ?? '当前本体分支',
    commit: async ({ title, description }: { title: string; description?: string }) => {
      if (!currentBranchId) throw new Error('No active branch');
      let operationResult: UnsavedChangesOperationResult | undefined;
      await createCommitAsync({
        title,
        description,
        branchId: currentBranchId,
        changes: [...workingChanges],
        onChangesConsumed: (result) => {
          operationResult = result;
        }
      });
      if (!operationResult) throw new Error('Commit completed without consuming its change snapshot');
      return operationResult;
    },
    discard: () => {
      const result = consumeWorkingChangesSnapshot(workingChanges);
      setLatestAiRun(undefined);
      setSelectedObjectTypeId(undefined);
      setSelectedLinkTypeId(undefined);
      return result;
    },
    stop: stopAiModelingTurn
  }), [
    aiRunning,
    aiRunningState.changeRevision,
    canEdit,
    canWriteBranch,
    consumeWorkingChangesSnapshot,
    createCommitAsync,
    currentBranch?.name,
    currentBranchId,
    projectId,
    vibeModelingTurn.isPending,
    workingChanges,
    workingChangesState.changeRevision
  ]);

  useUnsavedChangesRegistration(unsavedChangesRegistration);

  function resetCanvasBranchState() {
    setWorkingChanges([]);
    setSelectedObjectTypeId(undefined);
    setSelectedLinkTypeId(undefined);
    setLinkMode(false);
    setLatestAiRun(undefined);
    clearAiBranchSession(currentBranchId);
  }

  function applyMainBranchSelection() {
    currentBranchIdRef.current = undefined;
    canEditRef.current = false;
    setCurrentBranchId(undefined);
    resetCanvasBranchState();
  }

  function applyBranchSelection(branchId: string) {
    const nextBranch = branches.data?.find((branch) => branch.id === branchId);
    currentBranchIdRef.current = branchId;
    canEditRef.current = canEditOntology && nextBranch?.status === 'OPEN';
    setCurrentBranchId(branchId);
    resetCanvasBranchState();
  }

  function selectMainBranch() {
    requestGuardedAction('返回 main', applyMainBranchSelection);
  }

  function selectBranch(branchId: string) {
    if (branchId === currentBranchId) return;
    const branchName = branches.data?.find((branch) => branch.id === branchId)?.name ?? '目标分支';
    requestGuardedAction(`切换到 ${branchName}`, () => applyBranchSelection(branchId));
  }

  function onAutoLayout() {
    if (!canEdit) return;
    const nextNodes = autoLayoutNodes(nodes, edges);
    setNodes(nextNodes);
    appendChange(buildLayoutChange(serializeLayout(nextNodes, edges)));
    const fitToLayout = () => flowInstance?.fitView({ padding: 0.2, duration: 200 });
    if (typeof window === 'undefined' || !window.requestAnimationFrame) {
      fitToLayout();
      return;
    }
    window.requestAnimationFrame(fitToLayout);
  }

  function onAddObjectType() {
    if (!canEdit) return;
    const id = createUuid();
    const ordinal = nodes.length + 1;
    const node: Node<CanvasNodeData> = {
      id,
      type: 'ontology',
      position: { x: 120 + nodes.length * 40, y: 120 + nodes.length * 32 },
      data: {
        label: '新对象类型',
        code: `object_type_${ordinal}`,
        primaryKeyProperty: 'id',
        status: 'DRAFT',
        properties: [],
        diffState: 'created'
      }
    };
    setNodes((current) => current.concat(node));
    setSelectedObjectTypeId(id);
    setSelectedLinkTypeId(undefined);
    setLinkMode(false);
  }

  function onConnect(connection: Connection) {
    if (!canEdit || !connection.source || !connection.target) return;
    const id = createUuid();
    const sourceNode = nodes.find((node) => node.id === connection.source);
    const targetNode = nodes.find((node) => node.id === connection.target);
    const label = `${readNodeLabel(sourceNode)}关联${readNodeLabel(targetNode)}`;
    const edge: Edge<CanvasLinkData> = {
      id,
      type: 'ontology',
      source: connection.source,
      target: connection.target,
      label,
      data: {
        code: `link_${id.replaceAll('-', '_')}`,
        name: label,
        cardinality: 'MANY_TO_MANY',
        ruleJson: '{}',
        diffState: 'created'
      }
    };
    setEdges((current) => current.concat(edge));
    appendChange(buildLinkCreateChange({
      id,
      code: `link_${id.replaceAll('-', '_')}`,
      name: label,
      sourceObjectTypeId: connection.source,
      targetObjectTypeId: connection.target,
      cardinality: 'MANY_TO_MANY',
      ruleJson: '{}'
    }));
  }

  function onSaveNodeEditor(value: NodeEditorValue) {
    if (!canEdit || !projectId) return;
    const beforeObject = selectedNode && (selectedObjectType || selectedObjectTypeHasWorkingCreate || selectedObjectTypeHasCommittedCreate)
      ? {
        id: selectedNode.id,
        projectId,
        code: selectedNode.data.code,
        name: selectedNode.data.label,
        description: selectedNode.data.description,
        primaryKeyProperty: selectedNode.data.primaryKeyProperty,
        status: selectedNode.data.status ?? 'DRAFT'
      } satisfies ObjectTypeDiffPayload
      : selectedObjectType;
    const primaryKeyProperty = value.primaryKeyProperty?.trim();
    const preservePrimaryKeyClear = !primaryKeyProperty && (
      Boolean(beforeObject?.primaryKeyProperty)
      || hasExplicitPrimaryKeyClear(canvasChanges, value.id)
    );
    const afterObject = {
      id: value.id,
      projectId,
      code: value.code.trim(),
      name: value.name.trim(),
      description: value.description?.trim() || undefined,
      primaryKeyProperty: primaryKeyProperty || (preservePrimaryKeyClear ? null : undefined),
      status: beforeObject?.status ?? 'DRAFT'
    } satisfies ObjectTypeDiffPayload;

    if (beforeObject && hasObjectTypeChanged(beforeObject, afterObject)) {
      appendChange(buildObjectUpdateChange(beforeObject, afterObject));
    } else if (!beforeObject) {
      const existingCreate = workingChanges.find((change) => change.type === 'object.create' && change.entityId === value.id);
      appendChange(existingCreate ? buildObjectUpdateChange(existingCreate.after as Partial<typeof afterObject>, afterObject) : buildObjectCreateChange(afterObject));
    }

    const baseProperties = propertiesByObject.get(value.id) ?? [];
    const baseById = new Map(baseProperties.map((property) => [property.id, property]));
    const currentProperties = nodes.find((node) => node.id === value.id)?.data.properties ?? baseProperties;
    const nextById = new Map(value.properties.map((property) => [property.id, property]));

    value.properties.forEach((property, index) => {
      const normalized: OntologyProperty = {
        id: property.id,
        projectId,
        objectTypeId: value.id,
        code: property.code.trim(),
        name: property.name.trim(),
        dataType: property.dataType || 'string',
        required: property.required,
        ruleJson: property.ruleJson?.trim() || '{}',
        sourceRef: property.sourceRef?.trim() || undefined,
        sortOrder: Number(property.sortOrder) || (index + 1) * 10
      };
      const previous = baseById.get(property.id);
      if (!previous) {
        appendChange(buildPropertyCreateChange(normalized));
      } else if (hasPropertyChanged(previous, normalized)) {
        appendChange(buildPropertyUpdateChange(previous, normalized));
      }
    });

    currentProperties
      .filter((property) => !nextById.has(property.id))
      .forEach((property) => appendChange(buildPropertyDeleteChange(baseById.get(property.id) ?? toOntologyProperty(projectId, value.id, property))));

    if (selectedObjectTypeIsUnsavedDraft) {
      setSelectedObjectTypeId(undefined);
    }
  }

  function onSaveLinkEditor(value: LinkEditorValue) {
    if (!canEdit || !projectId) return;
    const beforeLink = linkTypes.data?.find((link) => link.id === value.id);
    const afterLink: OntologyLinkType = {
      id: value.id,
      projectId,
      code: value.code.trim(),
      name: value.name.trim(),
      description: value.description?.trim() || undefined,
      sourceObjectTypeId: value.sourceObjectTypeId,
      targetObjectTypeId: value.targetObjectTypeId,
      cardinality: value.cardinality,
      ruleJson: value.ruleJson?.trim() || '{}'
    };
    appendChange(beforeLink ? buildLinkUpdateChange(beforeLink, afterLink) : buildLinkCreateChange(afterLink));
  }

  const buildLinkDeleteChange = useCallback((linkTypeId: string, edge?: Edge<CanvasLinkData>): OntologyDiffChange => {
    const linkType = linkTypes.data?.find((link) => link.id === linkTypeId);
    return {
      id: `change-link-delete-${linkTypeId}`,
      type: 'link.delete',
      entityId: linkTypeId,
      entityName: linkType?.name ?? edge?.data?.name ?? String(edge?.label ?? linkTypeId),
      before: linkType ?? edge?.data ?? null,
      after: null,
      summary: `删除链接：${linkType?.name ?? edge?.data?.name ?? linkTypeId}`
    };
  }, [linkTypes.data]);

  const buildObjectDeleteChange = useCallback((objectTypeId: string, node?: Node<CanvasNodeData>): OntologyDiffChange => {
    const objectType = objectTypes.data?.find((item) => item.id === objectTypeId);
    return {
      id: `change-delete-${objectTypeId}`,
      type: 'object.delete',
      entityId: objectTypeId,
      entityName: objectType?.name ?? readNodeLabel(node),
      before: objectType ?? node?.data ?? null,
      after: null,
      summary: `删除对象：${objectType?.name ?? readNodeLabel(node)}`
    };
  }, [objectTypes.data]);

  function discardObjectTypeDraft(objectTypeId: string) {
    setLatestAiRun(undefined);
    setWorkingChanges((current) => current.filter((change) => {
      if (change.type === 'object.create' && change.entityId === objectTypeId) return false;
      if (change.type.startsWith('property.')) {
        const beforeProperty = change.before as OntologyProperty | null;
        const afterProperty = change.after as OntologyProperty | null;
        return (afterProperty?.objectTypeId ?? beforeProperty?.objectTypeId) !== objectTypeId;
      }
      return true;
    }));
    setNodes((current) => current.filter((node) => node.id !== objectTypeId));
  }

  const onTrackedNodesChange = useCallback((changes: NodeChange<Node<CanvasNodeData>>[]) => {
    const nextNodes = applyNodeChanges(changes, nodes);
    setNodes(nextNodes);
    if (canEdit) {
      changes
        .filter((change) => change.type === 'remove')
        .forEach((change) => {
          const removedNode = nodes.find((node) => node.id === change.id);
          edges
            .filter((edge) => edge.source === change.id || edge.target === change.id)
            .forEach((edge) => appendChange(buildLinkDeleteChange(edge.id, edge)));
          appendChange(buildObjectDeleteChange(change.id, removedNode));
        });
    }
    if (canEdit && changes.some((change) => change.type === 'position' && !change.dragging)) {
      appendChange(buildLayoutChange(serializeLayout(nextNodes, edges)));
    }
  }, [appendChange, buildLinkDeleteChange, buildObjectDeleteChange, canEdit, edges, nodes, setNodes]);

  const onTrackedEdgesChange = useCallback((changes: EdgeChange<Edge<CanvasLinkData>>[]) => {
    const nextEdges = applyEdgeChanges(changes, edges);
    setEdges(nextEdges);
    if (canEdit) {
      changes
        .filter((change) => change.type === 'remove')
        .forEach((change) => appendChange(buildLinkDeleteChange(change.id, edges.find((edge) => edge.id === change.id))));
    }
  }, [appendChange, buildLinkDeleteChange, canEdit, edges, setEdges]);

  function onDeleteSelected() {
    if (!canEdit) return;
    if (selectedLinkTypeId) {
      const selectedEdge = edges.find((edge) => edge.id === selectedLinkTypeId);
      appendChange(buildLinkDeleteChange(selectedLinkTypeId, selectedEdge));
      setSelectedLinkTypeId(undefined);
      return;
    }
    if (!selectedObjectTypeId) return;
    const selectedNode = nodes.find((node) => node.id === selectedObjectTypeId);
    if (selectedNode && !selectedObjectType && !selectedObjectTypeHasCommittedCreate) {
      discardObjectTypeDraft(selectedObjectTypeId);
      setSelectedObjectTypeId(undefined);
      return;
    }
    edges
      .filter((edge) => edge.source === selectedObjectTypeId || edge.target === selectedObjectTypeId)
      .forEach((edge) => appendChange(buildLinkDeleteChange(edge.id, edge)));
    setNodes((current) => current.filter((node) => node.id !== selectedObjectTypeId));
    appendChange(buildObjectDeleteChange(selectedObjectTypeId, selectedNode));
    setSelectedObjectTypeId(undefined);
  }

  function jumpToNode(nodeId: string) {
    const targetNode = nodes.find((node) => node.id === nodeId);
    setSelectedObjectTypeId(nodeId);
    setSelectedLinkTypeId(undefined);
    if (targetNode && typeof flowInstance?.setCenter === 'function') {
      const currentZoom = typeof flowInstance.getZoom === 'function' ? flowInstance.getZoom() : 1;
      const nextZoom = Math.max(currentZoom, 0.92);
      flowInstance.setCenter(targetNode.position.x + 115, targetNode.position.y + 88, { zoom: nextZoom, duration: 260 });
      setZoomPercent(Math.round(nextZoom * 100));
    }
  }

  return (
    <section className="canvas-page" aria-label="画布建模工作区">
      <CanvasShell
        statusBadge={(
          <div className="canvas-hud">
            <div
              className="canvas-status-badge"
              aria-label={summarizeBranchStatus(currentBranch, latestVersion.data?.versionNo ?? 0, workingChanges.length, currentProposal?.status)}
            >
              <span
                className={`canvas-status-dot ${!canEdit ? 'readonly' : workingChanges.length > 0 ? 'dirty' : 'ready'}`}
                aria-hidden="true"
              />
              <span className="canvas-status-text">{statusBadgeText}</span>
            </div>
            {nodes.length > 0 && (
              <div className="canvas-hud-meta">
                <span className="canvas-count-pill mono" title="当前画布规模">
                  {nodes.length} 对象 · {edges.length} 关系
                </span>
                <label className="canvas-node-jump-wrap">
                  <Crosshair aria-hidden="true" size={13} />
                  <select
                    className="canvas-node-jump"
                    aria-label="定位对象类型"
                    value={selectedObjectTypeId ?? ''}
                    onChange={(event) => {
                      if (event.target.value) jumpToNode(event.target.value);
                    }}
                  >
                    <option value="">定位节点...</option>
                    {nodes.map((node) => (
                      <option key={node.id} value={node.id}>
                        {node.data.label} ({node.data.code})
                      </option>
                    ))}
                  </select>
                </label>
              </div>
            )}
          </div>
        )}
        banner={canEdit && linkMode ? (
          <div className="canvas-link-mode-banner" role="status">
            <span className="canvas-link-mode-dot" aria-hidden="true" />
            <span>连线模式：从源节点右侧端口拖拽至目标节点左侧端口建立关系</span>
            <button type="button" className="canvas-link-mode-exit" onClick={() => setLinkMode(false)}>
              <X aria-hidden="true" size={13} /> 退出
            </button>
          </div>
        ) : undefined}
        legend={(
          <div className="canvas-legend" aria-hidden="true">
            <span>拖拽节点调整位置 · 点击节点高亮关联边 · 滚轮缩放画布</span>
          </div>
        )}
        toolbar={
          <CanvasToolbar
            canEdit={canEdit}
            linkMode={linkMode}
            zoomPercent={zoomPercent}
            onZoomIn={() => flowInstance?.zoomIn()}
            onZoomOut={() => flowInstance?.zoomOut()}
            onFitView={() => flowInstance?.fitView({ padding: 0.22 })}
            onAutoLayout={onAutoLayout}
            onAddObjectType={onAddObjectType}
            onToggleLinkMode={() => setLinkMode((value) => !value)}
            onDeleteSelected={onDeleteSelected}
          />
        }
        actionButton={
          <Button className="canvas-workflow-cta" variant="secondary" aria-label="打开变更工作流" onClick={() => setWorkflowDockOpen(true)}>
            <GitBranch aria-hidden="true" size={16} /> 变更工作流
          </Button>
        }
        sidePanel={
          <CanvasSidePanel
            open={Boolean(selectedObjectTypeId || selectedLinkTypeId)}
            title={selectedLinkTypeId ? '关系属性' : selectedObjectTypeIsUnsavedDraft ? '新建对象类型' : '对象类型属性'}
            kindLabel={selectedLinkTypeId ? 'LINK TYPE' : 'OBJECT TYPE'}
            kindTone={selectedLinkTypeId ? 'link' : 'object'}
            onClose={() => {
              setSelectedObjectTypeId(undefined);
              setSelectedLinkTypeId(undefined);
            }}
          >
            {selectedObjectTypeId ? (
              <CanvasNodeEditor
                canEdit={canEdit}
                value={{
                  id: selectedObjectTypeId,
                  code: selectedNode?.data.code ?? '',
                  name: selectedNode?.data.label ?? '',
                  description: selectedNode?.data.description,
                  primaryKeyProperty: selectedNode?.data.primaryKeyProperty,
                  properties: selectedNode?.data.properties ?? []
                }}
                onSave={onSaveNodeEditor}
                onDelete={onDeleteSelected}
              />
            ) : selectedLink && selectedLink.data ? (
              <CanvasLinkEditor
                canEdit={canEdit}
                value={{
                  id: selectedLink.id,
                  code: selectedLink.data.code,
                  name: selectedLink.data.name,
                  description: selectedLink.data.description,
                  sourceObjectTypeId: selectedLink.source,
                  targetObjectTypeId: selectedLink.target,
                  sourceName: readNodeLabel(nodes.find((node) => node.id === selectedLink.source)),
                  targetName: readNodeLabel(nodes.find((node) => node.id === selectedLink.target)),
                  cardinality: selectedLink.data.cardinality,
                  ruleJson: selectedLink.data.ruleJson
                }}
                onSave={onSaveLinkEditor}
                onDelete={onDeleteSelected}
              />
            ) : (
              <p className="muted">选择一个节点或关系查看信息。</p>
            )}
          </CanvasSidePanel>
        }
        workflowDock={workflowDockOpen ? (
          <CanvasWorkflowDock
            branches={branches.data ?? []}
            currentBranch={currentBranch}
            commits={commits.data ?? []}
            proposals={proposals.data ?? []}
            changes={workingChanges}
            canWriteBranch={canWriteBranch}
            canSubmitProposal={canSubmitProposal}
            canReviewProposal={canReviewProposal}
            canPublishProposal={canPublishProposal}
            onCreateBranch={(body) => {
              if (canWriteBranch) {
                requestGuardedAction(`创建并切换到 ${body.name}`, () => createBranch.mutate(body));
              }
            }}
            onSelectMain={selectMainBranch}
            onSelectBranch={selectBranch}
            onDiscardChange={(changeId) => {
              setLatestAiRun(undefined);
              setWorkingChanges((current) => current.filter((change) => change.id !== changeId));
            }}
            onDiscardAll={() => {
              setLatestAiRun(undefined);
              setWorkingChanges([]);
            }}
            onCreateCommit={(body) => {
              if (canWriteBranch && currentBranchId) {
                createCommit.mutate({
                  ...body,
                  branchId: currentBranchId,
                  changes: [...workingChanges]
                });
              }
            }}
            onCreateProposal={(body) => {
              if (canWriteBranch) createProposal.mutate(body);
            }}
            onSubmitProposal={(proposalId) => {
              if (canSubmitProposal) submitProposal.mutate(proposalId);
            }}
            onApproveProposal={(proposalId) => {
              if (canReviewProposal) approveProposal.mutate(proposalId);
            }}
            onRejectProposal={(proposalId) => {
              if (canReviewProposal) rejectProposal.mutate(proposalId);
            }}
            onPublishProposal={(proposalId) => {
              if (canPublishProposal) publishProposal.mutate(proposalId);
            }}
            onFocusChange={(change) => {
              if (change.type.startsWith('object.') || change.type.startsWith('property.')) {
                const objectId = change.type.startsWith('property.')
                  ? String((change.after as OntologyProperty | null)?.objectTypeId ?? (change.before as OntologyProperty | null)?.objectTypeId ?? '')
                  : change.entityId;
                setSelectedObjectTypeId(objectId);
                setSelectedLinkTypeId(undefined);
                flowInstance?.fitView({ nodes: [{ id: objectId }], padding: 0.35, duration: 200 });
              }
              if (change.type.startsWith('link.')) {
                setSelectedLinkTypeId(change.entityId);
                setSelectedObjectTypeId(undefined);
              }
            }}
            onClose={() => setWorkflowDockOpen(false)}
          />
        ) : undefined}
      >
        {!nodes.length && (
          <div className="canvas-empty-tip">
            <div className="canvas-empty-tip-inner">
              <div className="empty-icon">□</div>
              <div className="empty-title">画布为空</div>
              <div className="empty-copy">当前项目暂无对象节点。</div>
            </div>
          </div>
        )}
        <ReactFlow
          className="canvas-flow"
          nodeTypes={nodeTypes}
          edgeTypes={edgeTypes}
          elevateEdgesOnSelect
          nodes={nodes}
          edges={edges}
          onNodesChange={onTrackedNodesChange}
          onEdgesChange={onTrackedEdgesChange}
          onConnect={onConnect}
          onNodeClick={(_, node) => {
            setSelectedObjectTypeId(node.id);
            setSelectedLinkTypeId(undefined);
          }}
          onEdgeClick={(_, edge) => {
            setSelectedLinkTypeId(edge.id);
            setSelectedObjectTypeId(undefined);
          }}
          onPaneClick={() => {
            setSelectedObjectTypeId(undefined);
            setSelectedLinkTypeId(undefined);
          }}
          nodesConnectable={canEdit && linkMode}
          nodesDraggable={canEdit}
          panOnDrag
          elementsSelectable
          fitView
          fitViewOptions={{ padding: 0.22 }}
          onInit={(instance) => {
            setFlowInstance(instance);
            if (typeof instance.getZoom === 'function') {
              setZoomPercent(Math.round(instance.getZoom() * 100));
            }
          }}
          onMoveEnd={(_, viewport) => setZoomPercent(Math.round(viewport.zoom * 100))}
        >
          <Background />
        </ReactFlow>
        <CanvasAiAssistantButton onClick={() => setAiAssistantOpen(true)} />
        <CanvasAiAssistantPanel
          open={aiAssistantOpen}
          running={aiRunning || vibeModelingTurn.isPending}
          canRun={Boolean(
            canEdit
            && currentBranchId
            && selectedAiModelId
            && aiConversationSelectionBranchId === currentBranchId
            && aiConversations.isSuccess
            && (!selectedAiConversationId || (
              aiConversation.isSuccess && aiConversationHydratedId === selectedAiConversationId
            ))
          )}
          modelOptions={aiModelOptions.data?.models ?? []}
          selectedModelId={selectedAiModelId}
          canUndoLatestRun={Boolean(latestAiRun && latestAiRun.branchId === currentBranchId)}
          timelineItems={aiTimelineItems}
          conversations={aiConversations.data ?? []}
          selectedConversationId={selectedAiConversationId}
          selectedConversationTitle={aiConversation.data?.title ?? selectedAiConversation?.title}
          conversationsLoading={aiConversations.isLoading}
          onSelectedModelChange={setSelectedAiModelId}
          onSend={sendAiMessage}
          onClose={() => setAiAssistantOpen(false)}
          onStop={stopAiModelingTurn}
          onUndoLatestRun={undoLatestAiRun}
          onNewConversation={startNewAiConversation}
          onSelectConversation={selectAiConversation}
          onRenameConversation={renameConversation}
          onDeleteConversation={deleteConversation}
        />
      </CanvasShell>
    </section>
  );
}

function removeWorkingChangesSnapshot(
  current: OntologyDiffChange[],
  snapshot: OntologyDiffChange[]
) {
  const committedChanges = new Set(snapshot);
  const remainingChanges = current.filter((change) => !committedChanges.has(change));
  return remainingChanges.length === current.length ? current : remainingChanges;
}

function readLayoutPositions(layoutJson?: string) {
  const positions = new Map<string, { x: number; y: number }>();
  if (!layoutJson) return positions;

  try {
    const parsed = JSON.parse(layoutJson) as { nodes?: LayoutNode[] };
    parsed.nodes?.forEach((node) => {
      const x = node.position?.x ?? node.x;
      const y = node.position?.y ?? node.y;
      if (typeof x === 'number' && typeof y === 'number') {
        positions.set(node.id, { x, y });
      }
    });
  } catch {
    return positions;
  }

  return positions;
}

function readCommittedChanges(commits: OntologyCommit[]) {
  return [...commits]
    .sort((left, right) => left.commitNo - right.commitNo)
    .flatMap((commit) => readDiffChanges(commit.diffJson, commit.id));
}

function readDiffChanges(diffJson: string, commitId: string) {
  try {
    const parsed = JSON.parse(diffJson) as unknown;
    const root = typeof parsed === 'string' ? JSON.parse(parsed) as unknown : parsed;
    const changes = root && typeof root === 'object' && Array.isArray((root as { changes?: unknown }).changes)
      ? (root as { changes: unknown[] }).changes
      : [];
    return changes.flatMap((change, index) => normalizeDiffChange(change, commitId, index));
  } catch {
    return [];
  }
}

function normalizeDiffChange(change: unknown, commitId: string, index: number): OntologyDiffChange[] {
  if (!change || typeof change !== 'object') return [];
  const record = change as Partial<OntologyDiffChange>;
  if (!isDiffType(record.type) || typeof record.entityId !== 'string') return [];
  return [{
    id: typeof record.id === 'string' ? record.id : `commit-${commitId}-change-${index}`,
    type: record.type,
    entityId: record.entityId,
    entityName: typeof record.entityName === 'string' ? record.entityName : record.entityId,
    before: record.before ?? null,
    after: record.after ?? null,
    summary: typeof record.summary === 'string' ? record.summary : record.entityName ?? record.entityId
  }];
}

function isDiffType(value: unknown): value is OntologyDiffType {
  return typeof value === 'string' && [
    'object.create',
    'object.update',
    'object.delete',
    'property.create',
    'property.update',
    'property.delete',
    'link.create',
    'link.update',
    'link.delete',
    'layout.update'
  ].includes(value);
}

const OBJECT_TYPE_DIFF_FIELDS = ['code', 'name', 'description', 'primaryKeyProperty'] as const;
const PROPERTY_DIFF_FIELDS = ['code', 'name', 'dataType', 'required', 'ruleJson', 'sourceRef', 'sortOrder'] as const;

function hasObjectTypeChanged(before: ObjectTypeDiffPayload, after: ObjectTypeDiffPayload) {
  return OBJECT_TYPE_DIFF_FIELDS.some((field) => normalizeComparableValue(before[field]) !== normalizeComparableValue(after[field]));
}

function hasExplicitPrimaryKeyClear(changes: OntologyDiffChange[], objectTypeId: string) {
  for (let index = changes.length - 1; index >= 0; index -= 1) {
    const change = changes[index];
    if (!change.type.startsWith('object.') || change.entityId !== objectTypeId || !change.after) continue;
    const after = change.after as ObjectTypeDiffPayload;
    if (!Object.prototype.hasOwnProperty.call(after, 'primaryKeyProperty') || after.primaryKeyProperty === undefined) continue;
    return after.primaryKeyProperty === null;
  }
  return false;
}

function hasPropertyChanged(before: OntologyProperty, after: OntologyProperty) {
  return PROPERTY_DIFF_FIELDS.some((field) => normalizeComparableValue(before[field]) !== normalizeComparableValue(after[field]));
}

function normalizeComparableValue(value: unknown) {
  return value ?? undefined;
}

function readNodeLabel(node?: Node<CanvasNodeData>) {
  return node && typeof node.data.label === 'string' ? node.data.label : '目标';
}

function toOntologyProperty(projectId: string, objectTypeId: string, property: Partial<OntologyProperty>): OntologyProperty {
  return {
    id: String(property.id),
    projectId,
    objectTypeId,
    code: String(property.code ?? ''),
    name: String(property.name ?? ''),
    dataType: String(property.dataType ?? 'string'),
    required: Boolean(property.required),
    ruleJson: typeof property.ruleJson === 'string' ? property.ruleJson : '{}',
    sourceRef: typeof property.sourceRef === 'string' ? property.sourceRef : undefined,
    sortOrder: typeof property.sortOrder === 'number' ? property.sortOrder : 0
  };
}

function conversationTimeline(snapshot: AiConversationSnapshot): AiAssistantTimelineItem[] {
  return snapshot.messages.flatMap((message, messageIndex) => {
    const prefix = `conversation-${snapshot.conversationId}-message-${messageIndex}`;
    if (message.role === 'user') {
      return [messageTimelineItem(`${prefix}-user`, 'user', message.content)];
    }
    if (message.segments?.length) {
      return message.segments.flatMap((segment, segmentIndex): AiAssistantTimelineItem[] => {
        if (segment.type === 'text') {
          return segment.text
            ? [messageTimelineItem(`${prefix}-segment-${segmentIndex}`, 'assistant', segment.text)]
            : [];
        }
        if (segment.type === 'error') {
          return [errorTimelineItem(
            `${prefix}-segment-${segmentIndex}-error`,
            segment.errorCode,
            segment.message
          )];
        }
        return segment.toolEvent
          ? [{ id: `${prefix}-segment-${segmentIndex}-${segment.toolEvent.toolCallId}`, kind: 'tool', event: segment.toolEvent }]
          : [];
      });
    }
    // 旧数据没有分段信息，保持原有顺序：工具事件在前、文本在后。
    return toolTimelineItems(prefix, message.toolEvents)
      .concat(messageTimelineItem(`${prefix}-assistant`, 'assistant', message.content));
  });
}

function timelineSnapshot(
  conversationId: string,
  title: string,
  timelineItems: AiAssistantTimelineItem[]
): AiConversationSnapshot {
  const messages: AiConversationSnapshot['messages'] = [];
  let pendingSegments: AiMessageSegment[] = [];

  const flushAssistant = () => {
    if (!pendingSegments.length) return;
    messages.push({
      role: 'assistant',
      content: pendingSegments
        .filter((segment) => segment.type === 'text')
        .map((segment) => segment.text ?? '')
        .join(''),
      toolEvents: pendingSegments
        .filter((segment) => segment.type === 'tool')
        .map((segment) => segment.toolEvent)
        .filter((event): event is AiToolEvent => Boolean(event)),
      segments: pendingSegments
    });
    pendingSegments = [];
  };

  timelineItems.forEach((item) => {
    if (item.kind === 'tool') {
      pendingSegments.push({ type: 'tool', toolEvent: item.event });
      return;
    }
    if (item.kind === 'error') {
      pendingSegments.push({
        type: 'error',
        errorCode: item.errorCode,
        message: item.message
      });
      flushAssistant();
      return;
    }
    if (item.role === 'assistant') {
      pendingSegments.push({ type: 'text', text: item.content });
      return;
    }
    flushAssistant();
    messages.push({ role: 'user', content: item.content, toolEvents: [] });
  });
  flushAssistant();

  return {
    conversationId,
    title,
    updatedAt: new Date().toISOString(),
    messages
  };
}

function messageTimelineItem(
  id: string,
  role: 'user' | 'assistant',
  content: string,
  streaming = false
): AiAssistantTimelineItem {
  return { id, kind: 'message', role, content, streaming };
}

function toolTimelineItems(prefix: string, events: AiToolEvent[]): AiAssistantTimelineItem[] {
  return events.map((event, index) => ({
    id: `${prefix}-tool-${index}-${event.toolCallId}`,
    kind: 'tool',
    event
  }));
}

function modelingErrorMessage(errorCode?: string, rawMessage?: string) {
  return (errorCode && MODELING_ERROR_MESSAGES[errorCode])
    || rawMessage
    || '建模请求失败，请稍后重试。';
}

function modelingErrorDetails(error: unknown): { message: string; errorCode?: string } {
  const errorCode = typeof error === 'object'
    && error !== null
    && 'errorCode' in error
    && typeof error.errorCode === 'string'
    ? error.errorCode
    : undefined;
  const rawMessage = error instanceof Error
    ? error.message
    : typeof error === 'string'
      ? error
      : typeof error === 'object'
        && error !== null
        && 'message' in error
        && typeof error.message === 'string'
        ? error.message
        : undefined;
  return { message: modelingErrorMessage(errorCode, rawMessage), errorCode };
}

function errorTimelineItem(id: string, errorCode?: string, rawMessage?: string): AiAssistantTimelineItem {
  return {
    id,
    kind: 'error',
    message: modelingErrorMessage(errorCode, rawMessage),
    errorCode
  };
}

function finishStreamingTimeline(items: AiAssistantTimelineItem[]): AiAssistantTimelineItem[] {
  return items.map((item) => (
    item.kind === 'message' && item.streaming
      ? { ...item, streaming: false }
      : item
  ));
}





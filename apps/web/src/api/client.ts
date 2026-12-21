import type {
  ApiResponse,
  ActionRevertSummary,
  ActionRunPage,
  ActionRunSummary,
  ActionSideEffectSummary,
  ActionTypeListParams,
  ActionTypePage,
  ActionTypeSummary,
  AggregationRequest,
  AggregationResult,
  AnalysisContextSummary,
  ApiTokenSummary,
  AuthConfig,
  BackfillResult,
  CreatedApiToken,
  DataPermissionMe,
  MarkingRequest,
  MarkingRule,
  MarkingRuleRequest,
  MarkingRuleUpdateRequest,
  MarkingUpdateRequest,
  SecurityMarking,
  MemberGrantDetail,
  MemberGrantPutRequest,
  MemberGrantSummary,
  ObjectMarkingRemovalResult,
  ObjectMarkingRequest,
  ObjectMarkingResult,
  AuditEvent,
  AiModelOptions,
  AiConversationSnapshot,
  AiConversationSummary,
  AiProviderCollection,
  AiProviderConfig,
  AiModelingRequest,
  AiModelingResponse,
  AiTurnStreamEvent,
  CanvasLayout,
  ChangePasswordRequest,
  ConnectionTestResponse,
  CreateAnalysisContextRequest,
  CreateDataSourceRequest,
  CreateMappingRequest,
  DataSourceDetail,
  DataSourceSummary,
  DatasetSummary,
  DatasetVersionSummary,
  FieldSummary,
  FunnelRunSummary,
  LoginRequest,
  MappingHydrationRunSummary,
  MappingDraftPreparationResponse,
  MappingDraftSummary,
  MappingSummary,
  MappingValidationResponse,
  MenuItem,
  MeResponse,
  OntologyBranch,
  OntologyCommit,
  OntologyLinkType,
  OntologyObjectType,
  OntologyProperty,
  OntologyProposal,
  OntologyVersion,
  ExecuteActionRequest,
  ObjectPage,
  ObjectLinkPage,
  ObjectPropertyLineageSummary,
  ObjectRecordSummary,
  ObjectQueryRequest,
  ObjectSetSummary,
  CreateObjectSetRequest,
  ObjectTraversalRequest,
  ObjectTraversalResult,
  SaveActionTypeRequest,
  QuiverDashboardSummary,
  Project,
  ProjectAccess,
  ProjectMember,
  SaveQuiverDashboardRequest,
  SchemaDiscoveryResponse,
  SystemUser,
  OAuthClientSummary,
  SaveOAuthClientRequest,
  OAuthConsentInfo,
  OAuthConsentDecision,
  OAuthAuthorizationSummary,
  TestDataSourceConnectionRequest,
  UpdateAiProviderConfigRequest,
  UpdateDataSourceRequest,
  UpdateMappingDraftRequest,
  UpdateProjectRequest,
  UpdateProfileRequest,
  UserSummary
} from './types';

const API_BASE = import.meta.env.VITE_API_BASE ?? '/api/v1';

const mappingHydrationPath = (projectId: string, mappingId: string) =>
  '/projects/' + encodeURIComponent(projectId)
  + '/ontology-mappings/' + encodeURIComponent(mappingId)
  + '/hydration-runs';

const mappingPath = (projectId: string, mappingId: string) =>
  '/projects/' + encodeURIComponent(projectId)
  + '/ontology-mappings/' + encodeURIComponent(mappingId);

const MUTATING_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);

export const AUTH_SESSION_INVALID_EVENT = 'whartonto:auth-session-invalid';

function isLocalPasswordLogin(path: string, init?: RequestInit) {
  return path === '/auth/session'
    && (init?.method ?? 'GET').toUpperCase() === 'POST';
}

function notifyUnauthorized(
  path: string,
  init: RequestInit | undefined,
  status: number
) {
  if (
    status === 401
    && !isLocalPasswordLogin(path, init)
    && typeof window !== 'undefined'
  ) {
    window.dispatchEvent(new Event(AUTH_SESSION_INVALID_EVENT));
  }
}

function readCookie(name: string) {
  if (typeof document === 'undefined') return undefined;
  return document.cookie
    .split('; ')
    .find((part) => part.startsWith(`${name}=`))
    ?.slice(name.length + 1);
}

function buildHeaders(init?: RequestInit): Record<string, string> {
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    ...(init?.headers as Record<string, string> | undefined)
  };
  const method = (init?.method ?? 'GET').toUpperCase();
  if (MUTATING_METHODS.has(method)) {
    const csrfToken = readCookie('XSRF-TOKEN');
    if (csrfToken) {
      headers['X-XSRF-TOKEN'] = decodeURIComponent(csrfToken);
    }
  }
  return headers;
}

/**
 * 判断请求错误是否是「资源不存在」。共享 helper：页面（详情 404 回退）与
 * hooks（404 不重试）都依赖它，避免各处重复实现判断逻辑。
 */
export function isNotFoundError(error: unknown): boolean {
  if (!error || typeof error !== 'object') return false;
  const candidate = error as { status?: number; errorCode?: string; message?: string };
  return candidate.status === 404
    || Boolean(candidate.errorCode?.endsWith('NOT_FOUND'))
    || Boolean(candidate.message?.includes('NOT_FOUND'));
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`${API_BASE}${path}`, {
    ...init,
    credentials: 'include',
    headers: buildHeaders(init)
  });
  notifyUnauthorized(path, init, response.status);
  const payload = (await response.json()) as ApiResponse<T>;
  if (!response.ok || !payload.success) {
    // 保留 HTTP 状态与业务错误码，页面可据此区分 404 回退等场景（提示文案保持不变）。
    throw Object.assign(
      new Error(payload.message || payload.errorCode || `Request failed: ${response.status}`),
      { status: response.status, errorCode: payload.errorCode }
    );
  }
  return payload.data as T;
}

async function requestStream(
  path: string,
  body: unknown,
  onEvent: (event: AiTurnStreamEvent) => void,
  signal?: AbortSignal
): Promise<void> {
  const serializedBody = JSON.stringify(body);
  const baseInit: RequestInit = {
    method: 'POST',
    body: serializedBody,
    headers: { Accept: 'text/event-stream' },
    signal
  };
  const init: RequestInit = {
    ...baseInit,
    credentials: 'include',
    headers: buildHeaders(baseInit)
  };
  const response = await fetch(`${API_BASE}${path}`, init);
  notifyUnauthorized(path, init, response.status);
  if (!response.ok || !response.body) {
    const payload = await response.json().catch(() => undefined) as ApiResponse<unknown> | undefined;
    throw Object.assign(new Error(payload?.message || payload?.errorCode || `Request failed: ${response.status}`), {
      errorCode: payload?.errorCode
    });
  }

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  let terminalEventReceived = false;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    let separator = buffer.indexOf('\n\n');
    while (separator >= 0) {
      const frame = buffer.slice(0, separator);
      buffer = buffer.slice(separator + 2);
      const dataLine = frame
        .split('\n')
        .find((line) => line.startsWith('data:'));
      if (dataLine) {
        const event = JSON.parse(dataLine.slice(5).trim()) as AiTurnStreamEvent;
        const terminal = event.type === 'turn_completed' || event.type === 'error';
        if (terminal) {
          terminalEventReceived = true;
        }
        onEvent(event);
        if (terminal) {
          await reader.cancel().catch(() => undefined);
          return;
        }
      }
      separator = buffer.indexOf('\n\n');
    }
  }
  if (!terminalEventReceived && !signal?.aborted) {
    throw Object.assign(new Error('AI stream ended before a terminal event'), {
      errorCode: 'AI_STREAM_INCOMPLETE'
    });
  }
}

export const api = {
  authConfig: () => request<AuthConfig>('/auth/config'),
  loginSession: (body: LoginRequest) =>
    request<MeResponse>('/auth/session', { method: 'POST', body: JSON.stringify(body) }),
  logoutSession: () => request<void>('/auth/session', { method: 'DELETE' }),
  me: () => request<MeResponse>('/auth/me'),
  profile: () => request<UserSummary>('/auth/profile'),
  updateProfile: (body: UpdateProfileRequest) =>
    request<UserSummary>('/auth/profile', { method: 'PATCH', body: JSON.stringify(body) }),
  changePassword: (body: ChangePasswordRequest) =>
    request<void>('/auth/profile/password', { method: 'POST', body: JSON.stringify(body) }),
  apiTokens: () => request<ApiTokenSummary[]>('/me/tokens'),
  createApiToken: (body: { name: string; scopes: string[] }) =>
    request<CreatedApiToken>('/me/tokens', { method: 'POST', body: JSON.stringify(body) }),
  revokeApiToken: (tokenId: string) =>
    request<void>(`/me/tokens/${tokenId}`, { method: 'DELETE' }),
  projects: () => request<ProjectAccess[]>('/projects'),
  createProject: (body: { code: string; name: string; description?: string }) =>
    request<Project>('/projects', { method: 'POST', body: JSON.stringify(body) }),
  updateProject: (projectId: string, body: UpdateProjectRequest) =>
    request<Project>(`/projects/${projectId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  deleteProject: (projectId: string) =>
    request<void>(`/projects/${projectId}`, { method: 'DELETE' }),
  project: (projectId: string) => request<Project>(`/projects/${projectId}`),
  switchProject: (projectId: string) => request<void>(`/projects/${projectId}/switch`, { method: 'POST' }),
  members: (projectId: string) => request<ProjectMember[]>(`/projects/${projectId}/members`),
  addMember: (projectId: string, body: { username: string; role: string }) =>
    request<ProjectMember[]>(`/projects/${projectId}/members`, { method: 'POST', body: JSON.stringify(body) }),
  updateMemberRole: (projectId: string, memberId: string, role: string) =>
    request<ProjectMember[]>(`/projects/${projectId}/members/${memberId}`, { method: 'PATCH', body: JSON.stringify({ role }) }),
  removeMember: (projectId: string, memberId: string) =>
    request<void>(`/projects/${projectId}/members/${memberId}`, { method: 'DELETE' }),
  systemMenuItems: () => request<MenuItem[]>('/system/menu-items'),
  saveSystemMenuItems: (items: MenuItem[]) =>
    request<MenuItem[]>('/system/menu-items', { method: 'PUT', body: JSON.stringify({ items }) }),
  auditEvents: (projectId: string) => request<AuditEvent[]>(`/projects/${projectId}/audit-events`),
  dataSources: (projectId: string) => request<DataSourceSummary[]>(`/projects/${projectId}/data-sources`),
  dataSource: (projectId: string, sourceId: string) =>
    request<DataSourceDetail>(`/projects/${projectId}/data-sources/${sourceId}`),
  createDataSource: (projectId: string, body: CreateDataSourceRequest) =>
    request<DataSourceSummary>(`/projects/${projectId}/data-sources`, { method: 'POST', body: JSON.stringify(body) }),
  testDataSourceConfig: (projectId: string, body: TestDataSourceConnectionRequest) =>
    request<ConnectionTestResponse>(`/projects/${projectId}/data-sources/test-connection`, { method: 'POST', body: JSON.stringify(body) }),
  updateDataSource: (projectId: string, sourceId: string, body: UpdateDataSourceRequest) =>
    request<DataSourceSummary>(`/projects/${projectId}/data-sources/${sourceId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  deleteDataSource: (projectId: string, sourceId: string) =>
    request<void>(`/projects/${projectId}/data-sources/${sourceId}`, { method: 'DELETE' }),
  testDataSource: (projectId: string, sourceId: string) =>
    request<ConnectionTestResponse>(`/projects/${projectId}/data-sources/${sourceId}/test-connection`, { method: 'POST' }),
  discoverSchema: (projectId: string, sourceId: string) =>
    request<SchemaDiscoveryResponse>(`/projects/${projectId}/data-sources/${sourceId}/discover-schema`, { method: 'POST' }),
  datasets: (projectId: string) => request<DatasetSummary[]>(`/projects/${projectId}/datasets`),
  datasetVersions: (projectId: string, datasetId: string) =>
    request<DatasetVersionSummary[]>(`/projects/${projectId}/datasets/${datasetId}/versions`),
  createDatasetVersion: (projectId: string, datasetId: string, body: { schemaSnapshotId: string }) =>
    request<DatasetVersionSummary>(`/projects/${projectId}/datasets/${datasetId}/versions`, { method: 'POST', body: JSON.stringify(body) }),
  commitDatasetVersion: (projectId: string, versionId: string, body: { reportedRowCount?: number; checksum?: string } = {}) =>
    request<DatasetVersionSummary>(`/projects/${projectId}/dataset-versions/${versionId}/commit`, { method: 'POST', body: JSON.stringify(body) }),
  abortDatasetVersion: (projectId: string, versionId: string) =>
    request<DatasetVersionSummary>(`/projects/${projectId}/dataset-versions/${versionId}/abort`, { method: 'POST' }),
  fields: (projectId: string, datasetId: string, schemaSnapshotId?: string) =>
    request<FieldSummary[]>(
      `/projects/${projectId}/datasets/${datasetId}/fields`
      + (schemaSnapshotId ? `?schemaSnapshotId=${encodeURIComponent(schemaSnapshotId)}` : '')
    ),
  mappings: (projectId: string) => request<MappingSummary[]>(`/projects/${encodeURIComponent(projectId)}/ontology-mappings`),
  createMapping: (projectId: string, body: CreateMappingRequest) =>
    request<MappingSummary>(`/projects/${encodeURIComponent(projectId)}/ontology-mappings`, { method: 'POST', body: JSON.stringify(body) }),
  updateMapping: (projectId: string, mappingId: string, body: CreateMappingRequest) =>
    request<MappingSummary>(mappingPath(projectId, mappingId), { method: 'PUT', body: JSON.stringify(body) }),
  mapping: (projectId: string, mappingId: string) =>
    request<MappingSummary>(mappingPath(projectId, mappingId)),
  prepareMappingDraft: (projectId: string, mappingId: string) =>
    request<MappingDraftPreparationResponse>(mappingPath(projectId, mappingId) + '/draft', { method: 'POST' }),
  mappingDraft: (projectId: string, mappingId: string) =>
    request<MappingDraftSummary>(mappingPath(projectId, mappingId) + '/draft'),
  updateMappingDraft: (projectId: string, mappingId: string, body: UpdateMappingDraftRequest) =>
    request<MappingDraftSummary>(mappingPath(projectId, mappingId) + '/draft', {
      method: 'PUT', body: JSON.stringify(body)
    }),
  validateMappingDraft: (projectId: string, mappingId: string) =>
    request<MappingValidationResponse>(mappingPath(projectId, mappingId) + '/draft/validate', { method: 'POST' }),
  applyMappingDraft: (projectId: string, mappingId: string) =>
    request<MappingSummary>(mappingPath(projectId, mappingId) + '/draft/apply', { method: 'POST' }),
  validateMapping: (projectId: string, mappingId: string) =>
    request<MappingValidationResponse>(mappingPath(projectId, mappingId) + '/validate', { method: 'POST' }),
  activateMapping: (projectId: string, mappingId: string) =>
    request<MappingSummary>(mappingPath(projectId, mappingId) + '/activate', { method: 'POST' }),
  archiveMapping: (projectId: string, mappingId: string) =>
    request<MappingSummary>(mappingPath(projectId, mappingId) + '/archive', { method: 'POST' }),
  createMappingHydration: (projectId: string, mappingId: string) =>
    request<MappingHydrationRunSummary>(
      mappingHydrationPath(projectId, mappingId), { method: 'POST' }
    ),
  mappingHydrationRuns: (projectId: string, mappingId: string, limit = 20) =>
    request<MappingHydrationRunSummary[]>(
      mappingHydrationPath(projectId, mappingId) + '?limit=' + limit
    ),
  retryMappingHydration: (projectId: string, mappingId: string, versionId: string) =>
    request<MappingHydrationRunSummary>(
      mappingHydrationPath(projectId, mappingId) + '/' + encodeURIComponent(versionId) + '/retry',
      { method: 'POST' }
    ),
  restartMappingHydration: (projectId: string, mappingId: string, versionId: string) =>
    request<MappingHydrationRunSummary>(
      mappingHydrationPath(projectId, mappingId) + '/' + encodeURIComponent(versionId) + '/restart',
      { method: 'POST' }
    ),
  funnelRuns: (projectId: string, datasetVersionId: string) =>
    request<FunnelRunSummary[]>(`/projects/${projectId}/funnel-runs?datasetVersionId=${encodeURIComponent(datasetVersionId)}`),
  funnelRun: (projectId: string, runId: string) =>
    request<FunnelRunSummary>(`/projects/${projectId}/funnel-runs/${encodeURIComponent(runId)}`),
  createFunnelRun: (projectId: string, body: { datasetVersionId: string; mappingId: string }) =>
    request<FunnelRunSummary>(`/projects/${projectId}/funnel-runs`, { method: 'POST', body: JSON.stringify(body) }),
  objectTypes: (projectId: string) => request<OntologyObjectType[]>(`/projects/${projectId}/ontology/object-types`),
  objects: (projectId: string, objectTypeId: string, page = 0, size = 50) =>
    request<ObjectPage>(`/projects/${projectId}/object-types/${objectTypeId}/objects?page=${page}&size=${size}`),
  searchObjects: (projectId: string, body: ObjectQueryRequest) =>
    request<ObjectPage>(`/projects/${encodeURIComponent(projectId)}/object-query/search`, {
      method: 'POST', body: JSON.stringify(body)
    }),
  objectSets: (projectId: string) =>
    request<ObjectSetSummary[]>(`/projects/${encodeURIComponent(projectId)}/object-sets`),
  objectSet: (projectId: string, objectSetId: string) =>
    request<ObjectSetSummary>(`/projects/${encodeURIComponent(projectId)}/object-sets/${encodeURIComponent(objectSetId)}`),
  createObjectSet: (projectId: string, body: CreateObjectSetRequest) =>
    request<ObjectSetSummary>(`/projects/${encodeURIComponent(projectId)}/object-sets`, {
      method: 'POST', body: JSON.stringify(body)
    }),
  resolveObjectSet: (projectId: string, objectSetId: string, page = 0, size = 50) =>
    request<ObjectPage>(
      `/projects/${encodeURIComponent(projectId)}/object-sets/${encodeURIComponent(objectSetId)}/resolve?page=${page}&size=${size}`,
      { method: 'POST' }
    ),
  deleteObjectSet: (projectId: string, objectSetId: string) =>
    request<void>(`/projects/${encodeURIComponent(projectId)}/object-sets/${encodeURIComponent(objectSetId)}`, { method: 'DELETE' }),
  traverseObjects: (projectId: string, body: ObjectTraversalRequest) =>
    request<ObjectTraversalResult>(`/projects/${encodeURIComponent(projectId)}/object-query/traverse`, {
      method: 'POST', body: JSON.stringify(body)
    }),
  object: (projectId: string, objectTypeId: string, objectKey: string) =>
    request<ObjectRecordSummary>(`/projects/${projectId}/object-types/${objectTypeId}/objects/${encodeURIComponent(objectKey)}`),
  objectLineage: (projectId: string, objectTypeId: string, objectKey: string) =>
    request<ObjectPropertyLineageSummary[]>(
      `/projects/${encodeURIComponent(projectId)}/object-types/${encodeURIComponent(objectTypeId)}/objects/${encodeURIComponent(objectKey)}/lineage`
    ),
  objectLinks: (
    projectId: string,
    objectTypeId: string,
    objectKey: string,
    direction: 'BOTH' | 'OUTGOING' | 'INCOMING' = 'BOTH',
    linkTypeId?: string,
    page = 0,
    size = 50
  ) => {
    const params = new URLSearchParams({ direction, page: String(page), size: String(size) });
    if (linkTypeId) params.set('linkTypeId', linkTypeId);
    return request<ObjectLinkPage>(
      `/projects/${encodeURIComponent(projectId)}/object-types/${encodeURIComponent(objectTypeId)}/objects/${encodeURIComponent(objectKey)}/links?${params.toString()}`
    );
  },
  createObjectType: (projectId: string, body: Partial<OntologyObjectType>) =>
    request<OntologyObjectType>(`/projects/${projectId}/ontology/object-types`, { method: 'POST', body: JSON.stringify(body) }),
  updateObjectType: (projectId: string, objectTypeId: string, body: Partial<OntologyObjectType>) =>
    request<OntologyObjectType>(`/projects/${projectId}/ontology/object-types/${objectTypeId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  deleteObjectType: (projectId: string, objectTypeId: string) =>
    request<void>(`/projects/${projectId}/ontology/object-types/${objectTypeId}`, { method: 'DELETE' }),
  properties: (projectId: string, objectTypeId: string) =>
    request<OntologyProperty[]>(`/projects/${projectId}/ontology/object-types/${objectTypeId}/properties`),
  createProperty: (projectId: string, objectTypeId: string, body: Partial<OntologyProperty>) =>
    request<OntologyProperty>(`/projects/${projectId}/ontology/object-types/${objectTypeId}/properties`, { method: 'POST', body: JSON.stringify(body) }),
  updateProperty: (projectId: string, propertyId: string, body: Partial<OntologyProperty>) =>
    request<OntologyProperty>(`/projects/${projectId}/ontology/properties/${propertyId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  deleteProperty: (projectId: string, propertyId: string) =>
    request<void>(`/projects/${projectId}/ontology/properties/${propertyId}`, { method: 'DELETE' }),
  linkTypes: (projectId: string) => request<OntologyLinkType[]>(`/projects/${projectId}/ontology/link-types`),
  createLinkType: (projectId: string, body: Partial<OntologyLinkType>) =>
    request<OntologyLinkType>(`/projects/${projectId}/ontology/link-types`, { method: 'POST', body: JSON.stringify(body) }),
  updateLinkType: (projectId: string, linkTypeId: string, body: Partial<OntologyLinkType>) =>
    request<OntologyLinkType>(`/projects/${projectId}/ontology/link-types/${linkTypeId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  deleteLinkType: (projectId: string, linkTypeId: string) =>
    request<void>(`/projects/${projectId}/ontology/link-types/${linkTypeId}`, { method: 'DELETE' }),
  canvasLayout: (projectId: string) => request<CanvasLayout>(`/projects/${projectId}/ontology/canvas-layout`),
  saveCanvasLayout: (projectId: string, layoutJson: string) =>
    request<CanvasLayout>(`/projects/${projectId}/ontology/canvas-layout`, { method: 'PUT', body: JSON.stringify({ layoutJson }) }),
  aiProviders: (projectId: string) => request<AiProviderCollection>(`/projects/${projectId}/ai/providers`),
  createAiProvider: (projectId: string, body: UpdateAiProviderConfigRequest) =>
    request<AiProviderConfig>(`/projects/${projectId}/ai/providers`, { method: 'POST', body: JSON.stringify(body) }),
  updateAiProvider: (projectId: string, providerId: string, body: UpdateAiProviderConfigRequest) =>
    request<AiProviderConfig>(`/projects/${projectId}/ai/providers/${providerId}`, { method: 'PUT', body: JSON.stringify(body) }),
  deleteAiProvider: (projectId: string, providerId: string) =>
    request<void>(`/projects/${projectId}/ai/providers/${providerId}`, { method: 'DELETE' }),
  aiModelOptions: (projectId: string) => request<AiModelOptions>(`/projects/${projectId}/ai/model-options`),
  aiConversationLatest: (projectId: string, branchId: string) =>
    request<AiConversationSnapshot | null>(`/projects/${projectId}/ai/modeling/conversations/latest?branchId=${branchId}`),
  aiConversations: (projectId: string, branchId: string) =>
    request<AiConversationSummary[]>(
      `/projects/${projectId}/ai/modeling/conversations?branchId=${encodeURIComponent(branchId)}`,
      { method: 'GET' }
    ),
  aiConversation: (projectId: string, branchId: string, conversationId: string) =>
    request<AiConversationSnapshot>(
      `/projects/${projectId}/ai/modeling/conversations/${conversationId}?branchId=${encodeURIComponent(branchId)}`,
      { method: 'GET' }
    ),
  renameAiConversation: (projectId: string, conversationId: string, body: { title: string }) =>
    request<AiConversationSummary>(`/projects/${projectId}/ai/modeling/conversations/${conversationId}`, {
      method: 'PATCH',
      body: JSON.stringify(body)
    }),
  deleteAiConversation: (projectId: string, conversationId: string) =>
    request<void>(`/projects/${projectId}/ai/modeling/conversations/${conversationId}`, { method: 'DELETE' }),
  vibeModelingTurn: (projectId: string, body: AiModelingRequest) =>
    request<AiModelingResponse>(`/projects/${projectId}/ai/modeling/agent-turn`, { method: 'POST', body: JSON.stringify(body) }),
  vibeModelingTurnStream: (
    projectId: string,
    body: AiModelingRequest,
    onEvent: (event: AiTurnStreamEvent) => void,
    signal?: AbortSignal
  ) => requestStream(`/projects/${projectId}/ai/modeling/agent-turn/stream`, body, onEvent, signal),
  branches: (projectId: string) => request<OntologyBranch[]>(`/projects/${projectId}/ontology/branches`),
  createBranch: (projectId: string, body: { name: string; description?: string }) =>
    request<OntologyBranch>(`/projects/${projectId}/ontology/branches`, { method: 'POST', body: JSON.stringify(body) }),
  branch: (projectId: string, branchId: string) =>
    request<OntologyBranch>(`/projects/${projectId}/ontology/branches/${branchId}`),
  commits: (projectId: string, branchId: string) =>
    request<OntologyCommit[]>(`/projects/${projectId}/ontology/branches/${branchId}/commits`),
  createCommit: (projectId: string, branchId: string, body: { title: string; description?: string; diffJson: string }) =>
    request<OntologyCommit>(`/projects/${projectId}/ontology/branches/${branchId}/commits`, { method: 'POST', body: JSON.stringify(body) }),
  createBranchProposal: (projectId: string, branchId: string, body: { title: string; description?: string }) =>
    request<OntologyProposal>(`/projects/${projectId}/ontology/branches/${branchId}/proposal`, { method: 'POST', body: JSON.stringify(body) }),
  proposals: (projectId: string) => request<OntologyProposal[]>(`/projects/${projectId}/ontology/proposals`),
  createProposal: (projectId: string, body: { title: string; description?: string; diffJson?: string }) =>
    request<OntologyProposal>(`/projects/${projectId}/ontology/proposals`, { method: 'POST', body: JSON.stringify(body) }),
  submitProposal: (projectId: string, proposalId: string) =>
    request<OntologyProposal>(`/projects/${projectId}/ontology/proposals/${proposalId}/submit`, { method: 'POST' }),
  approveProposal: (projectId: string, proposalId: string) =>
    request<OntologyProposal>(`/projects/${projectId}/ontology/proposals/${proposalId}/approve`, { method: 'POST' }),
  rejectProposal: (projectId: string, proposalId: string) =>
    request<OntologyProposal>(`/projects/${projectId}/ontology/proposals/${proposalId}/reject`, { method: 'POST' }),
  publishProposal: (projectId: string, proposalId: string) =>
    request<OntologyVersion>(`/projects/${projectId}/ontology/proposals/${proposalId}/publish`, { method: 'POST' }),
  latestVersion: (projectId: string) => request<OntologyVersion>(`/projects/${projectId}/ontology/versions/latest`),
  systemUsers: () => request<SystemUser[]>('/system/users'),
  createSystemUser: (body: { username: string; displayName: string; email?: string; password: string; systemRole: string }) =>
    request<SystemUser>('/system/users', { method: 'POST', body: JSON.stringify(body) }),
  updateSystemUser: (userId: string, body: { displayName: string; email?: string; status: string; systemRole: string }) =>
    request<SystemUser>(`/system/users/${userId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  resetSystemUserPassword: (userId: string, newPassword: string) =>
    request<void>(`/system/users/${userId}/password-reset`, { method: 'POST', body: JSON.stringify({ newPassword }) }),
  systemOauthClients: () => request<OAuthClientSummary[]>('/system/oauth-clients'),
  createOauthClient: (body: SaveOAuthClientRequest) =>
    request<{ id: string; clientId: string; clientName: string; clientSecret?: string }>('/system/oauth-clients', {
      method: 'POST', body: JSON.stringify(body)
    }),
  updateOauthClient: (clientId: string, body: SaveOAuthClientRequest) =>
    request<OAuthClientSummary>(`/system/oauth-clients/${clientId}`, {
      method: 'PATCH', body: JSON.stringify(body)
    }),
  rotateOauthClientSecret: (clientId: string) =>
    request<{ clientId: string; clientSecret: string }>(`/system/oauth-clients/${clientId}/secret`, { method: 'POST' }),
  updateOauthClientStatus: (clientId: string, status: 'ENABLED' | 'DISABLED') =>
    request<OAuthClientSummary>(`/system/oauth-clients/${clientId}/status`, {
      method: 'POST', body: JSON.stringify({ status })
    }),
  myOauthAuthorizations: () => request<OAuthAuthorizationSummary[]>('/me/oauth/authorizations'),
  revokeOauthAuthorization: (clientId: string) =>
    request<void>(`/me/oauth/authorizations/${encodeURIComponent(clientId)}`, { method: 'DELETE' }),
  oauthConsentInfo: (clientId: string, scope: string, query: string) =>
    request<OAuthConsentInfo>(`/oauth/consent?client_id=${encodeURIComponent(clientId)}&scope=${encodeURIComponent(scope)}&query=${encodeURIComponent(query)}`),
  oauthConsentDecide: (body: { clientId: string; approve: boolean; scopes?: string[]; query: string }) =>
    request<OAuthConsentDecision>('/oauth/consent/decide', { method: 'POST', body: JSON.stringify(body) }),
  actionTypes: (projectId: string, params?: ActionTypeListParams) => {
    const query = new URLSearchParams();
    if (params?.q) query.set('q', params.q);
    if (params?.targetObjectTypeId) query.set('targetObjectTypeId', params.targetObjectTypeId);
    if (params?.enabledOnly) query.set('enabledOnly', 'true');
    if (params?.page) query.set('page', String(params.page));
    if (params?.size) query.set('size', String(params.size));
    const suffix = query.toString();
    return request<ActionTypePage>(
      `/projects/${encodeURIComponent(projectId)}/action-types${suffix ? `?${suffix}` : ''}`
    );
  },
  actionType: (projectId: string, typeId: string) =>
    request<ActionTypeSummary>(`/projects/${encodeURIComponent(projectId)}/action-types/${encodeURIComponent(typeId)}`),
  createActionType: (projectId: string, body: SaveActionTypeRequest) =>
    request<ActionTypeSummary>(`/projects/${encodeURIComponent(projectId)}/action-types`, {
      method: 'POST', body: JSON.stringify(body)
    }),
  updateActionType: (projectId: string, typeId: string, body: SaveActionTypeRequest) =>
    request<ActionTypeSummary>(`/projects/${encodeURIComponent(projectId)}/action-types/${encodeURIComponent(typeId)}`, {
      method: 'PUT', body: JSON.stringify(body)
    }),
  setActionTypeStatus: (projectId: string, typeId: string, status: 'ENABLED' | 'DISABLED') =>
    request<ActionTypeSummary>(`/projects/${encodeURIComponent(projectId)}/action-types/${encodeURIComponent(typeId)}/status`, {
      method: 'POST', body: JSON.stringify({ status })
    }),
  executeAction: (projectId: string, typeId: string, body: ExecuteActionRequest) =>
    request<ActionRunSummary>(`/projects/${encodeURIComponent(projectId)}/action-types/${encodeURIComponent(typeId)}/execute`, {
      method: 'POST', body: JSON.stringify(body)
    }),
  actionRuns: (projectId: string, params?: { q?: string; page?: number; size?: number }) => {
    const query = new URLSearchParams();
    if (params?.q) query.set('q', params.q);
    if (params?.page) query.set('page', String(params.page));
    if (params?.size) query.set('size', String(params.size));
    const suffix = query.toString();
    return request<ActionRunPage>(
      `/projects/${encodeURIComponent(projectId)}/action-runs${suffix ? `?${suffix}` : ''}`
    );
  },
  actionRun: (projectId: string, runId: string) =>
    request<ActionRunSummary>(`/projects/${encodeURIComponent(projectId)}/action-runs/${encodeURIComponent(runId)}`),
  revertActionRun: (projectId: string, runId: string) =>
    request<ActionRevertSummary>(`/projects/${encodeURIComponent(projectId)}/action-runs/${encodeURIComponent(runId)}/revert`, {
      method: 'POST'
    }),
  actionSideEffects: (projectId: string, runId: string) =>
    request<ActionSideEffectSummary[]>(`/projects/${encodeURIComponent(projectId)}/action-runs/${encodeURIComponent(runId)}/side-effects`),
  retryActionSideEffect: (projectId: string, runId: string, effectId: string) =>
    request<ActionSideEffectSummary>(`/projects/${encodeURIComponent(projectId)}/action-runs/${encodeURIComponent(runId)}/side-effects/${encodeURIComponent(effectId)}/retry`, {
      method: 'POST'
    }),
  aggregateObjects: (projectId: string, body: AggregationRequest) =>
    request<AggregationResult>(`/projects/${encodeURIComponent(projectId)}/object-query/aggregate`, {
      method: 'POST', body: JSON.stringify(body)
    }),
  analysisContexts: (projectId: string) =>
    request<AnalysisContextSummary[]>(`/projects/${encodeURIComponent(projectId)}/analysis-contexts`),
  analysisContext: (projectId: string, contextId: string) =>
    request<AnalysisContextSummary>(`/projects/${encodeURIComponent(projectId)}/analysis-contexts/${encodeURIComponent(contextId)}`),
  createAnalysisContext: (projectId: string, body: CreateAnalysisContextRequest) =>
    request<AnalysisContextSummary>(`/projects/${encodeURIComponent(projectId)}/analysis-contexts`, {
      method: 'POST', body: JSON.stringify(body)
    }),
  deleteAnalysisContext: (projectId: string, contextId: string) =>
    request<void>(`/projects/${encodeURIComponent(projectId)}/analysis-contexts/${encodeURIComponent(contextId)}`, { method: 'DELETE' }),
  quiverDashboards: (projectId: string) =>
    request<QuiverDashboardSummary[]>(`/projects/${encodeURIComponent(projectId)}/quiver-dashboards`),
  quiverDashboard: (projectId: string, dashboardId: string) =>
    request<QuiverDashboardSummary>(`/projects/${encodeURIComponent(projectId)}/quiver-dashboards/${encodeURIComponent(dashboardId)}`),
  saveQuiverDashboard: (projectId: string, body: SaveQuiverDashboardRequest) =>
    request<QuiverDashboardSummary>(`/projects/${encodeURIComponent(projectId)}/quiver-dashboards`, {
      method: 'POST', body: JSON.stringify(body)
    }),
  updateQuiverDashboard: (projectId: string, dashboardId: string, body: SaveQuiverDashboardRequest) =>
    request<QuiverDashboardSummary>(`/projects/${encodeURIComponent(projectId)}/quiver-dashboards/${encodeURIComponent(dashboardId)}`, {
      method: 'PUT', body: JSON.stringify(body)
    }),
  deleteQuiverDashboard: (projectId: string, dashboardId: string) =>
    request<void>(`/projects/${encodeURIComponent(projectId)}/quiver-dashboards/${encodeURIComponent(dashboardId)}`, { method: 'DELETE' }),
  /* ===== WHONTO-38 data permissions ===== */
  dataPermissionMe: (projectId: string) =>
    request<DataPermissionMe>(`/projects/${encodeURIComponent(projectId)}/data-permissions/me`),
  markings: (projectId: string) =>
    request<SecurityMarking[]>(`/projects/${encodeURIComponent(projectId)}/data-permissions/markings`),
  createMarking: (projectId: string, body: MarkingRequest) =>
    request<SecurityMarking>(`/projects/${encodeURIComponent(projectId)}/data-permissions/markings`, {
      method: 'POST', body: JSON.stringify(body)
    }),
  updateMarking: (projectId: string, markingId: string, body: MarkingUpdateRequest) =>
    request<SecurityMarking>(
      `/projects/${encodeURIComponent(projectId)}/data-permissions/markings/${encodeURIComponent(markingId)}`,
      { method: 'PATCH', body: JSON.stringify(body) }
    ),
  deleteMarking: (projectId: string, markingId: string) =>
    request<void>(
      `/projects/${encodeURIComponent(projectId)}/data-permissions/markings/${encodeURIComponent(markingId)}`,
      { method: 'DELETE' }
    ),
  markingRules: (projectId: string) =>
    request<MarkingRule[]>(`/projects/${encodeURIComponent(projectId)}/data-permissions/marking-rules`),
  createMarkingRule: (projectId: string, body: MarkingRuleRequest) =>
    request<MarkingRule>(`/projects/${encodeURIComponent(projectId)}/data-permissions/marking-rules`, {
      method: 'POST', body: JSON.stringify(body)
    }),
  updateMarkingRule: (projectId: string, ruleId: string, body: MarkingRuleUpdateRequest) =>
    request<MarkingRule>(
      `/projects/${encodeURIComponent(projectId)}/data-permissions/marking-rules/${encodeURIComponent(ruleId)}`,
      { method: 'PATCH', body: JSON.stringify(body) }
    ),
  deleteMarkingRule: (projectId: string, ruleId: string) =>
    request<void>(
      `/projects/${encodeURIComponent(projectId)}/data-permissions/marking-rules/${encodeURIComponent(ruleId)}`,
      { method: 'DELETE' }
    ),
  backfillMarkingRule: (projectId: string, ruleId: string) =>
    request<BackfillResult>(
      `/projects/${encodeURIComponent(projectId)}/data-permissions/marking-rules/${encodeURIComponent(ruleId)}/backfill`,
      { method: 'POST' }
    ),
  memberGrants: (projectId: string) =>
    request<MemberGrantSummary[]>(`/projects/${encodeURIComponent(projectId)}/data-permissions/members`),
  memberGrantDetail: (projectId: string, userId: string) =>
    request<MemberGrantDetail>(
      `/projects/${encodeURIComponent(projectId)}/data-permissions/members/${encodeURIComponent(userId)}`
    ),
  saveMemberGrants: (projectId: string, userId: string, body: MemberGrantPutRequest) =>
    request<MemberGrantDetail>(
      `/projects/${encodeURIComponent(projectId)}/data-permissions/members/${encodeURIComponent(userId)}`,
      { method: 'PUT', body: JSON.stringify(body) }
    ),
  applyObjectMarkings: (projectId: string, body: ObjectMarkingRequest) =>
    request<ObjectMarkingResult>(`/projects/${encodeURIComponent(projectId)}/data-permissions/object-markings`, {
      method: 'POST', body: JSON.stringify(body)
    }),
  removeObjectMarkings: (projectId: string, body: ObjectMarkingRequest) =>
    request<ObjectMarkingRemovalResult>(`/projects/${encodeURIComponent(projectId)}/data-permissions/object-markings`, {
      method: 'DELETE', body: JSON.stringify(body)
    })
};

export interface ApiResponse<T> {
  success: boolean;
  data?: T;
  errorCode?: string;
  message?: string;
  timestamp: string;
}

export interface Project {
  id: string;
  code: string;
  name: string;
  description?: string;
  status: string;
}

export type ProjectRole = 'PROJECT_ADMIN' | 'ONTOLOGY_EDITOR' | 'ANALYST' | 'VIEWER';

export type ProjectPermission =
  | 'PROJECT_READ'
  | 'MEMBER_READ'
  | 'MEMBER_MANAGE'
  | 'AUDIT_READ'
  | 'ONTOLOGY_READ'
  | 'ONTOLOGY_EDIT'
  | 'ONTOLOGY_BRANCH_WRITE'
  | 'ONTOLOGY_PROPOSAL_SUBMIT'
  | 'ONTOLOGY_PROPOSAL_REVIEW'
  | 'ONTOLOGY_PUBLISH'
  | 'OBJECT_EXPLORE'
  | 'ANALYTICS_READ'
  | 'INTEGRATION_READ'
  | 'INTEGRATION_MANAGE'
  | 'MAPPING_EDIT'
  | 'HYDRATION_RUN'
  | 'AI_CONFIG_READ'
  | 'AI_CONFIG_MANAGE'
  | 'ACTION_DEFINE'
  | 'ACTION_EXECUTE';

export type SystemRole = 'SYSTEM_ADMIN' | 'SYSTEM_AUDITOR' | 'USER';

export type SystemPermission =
  | 'SYSTEM_USER_READ'
  | 'SYSTEM_USER_MANAGE'
  | 'SYSTEM_AUDIT_READ'
  | 'SYSTEM_MENU_READ'
  | 'SYSTEM_MENU_MANAGE'
  | 'SYSTEM_OAUTH_CLIENT_READ'
  | 'SYSTEM_OAUTH_CLIENT_MANAGE';

export interface OAuthClientSummary {
  id: string;
  clientId: string;
  clientName: string;
  confidential: boolean;
  redirectUris: string[];
  scopes: string[];
  grantTypes: string[];
  requireProofKey: boolean;
  requireConsent: boolean;
  accessTokenTtlSeconds: number;
  refreshTokenTtlSeconds: number;
  status: 'ENABLED' | 'DISABLED';
}

export interface SaveOAuthClientRequest {
  clientName: string;
  confidential: boolean;
  redirectUris: string[];
  scopes: string[];
  grantTypes: string[];
  requireProofKey: boolean;
  requireConsent: boolean;
  accessTokenTtlSeconds: number;
  refreshTokenTtlSeconds: number;
}

export interface OAuthConsentInfo {
  clientId: string;
  clientName: string;
  redirectHost: string;
  scopes: Array<{ name: string; label: string; requested: boolean }>;
  alreadyConsented: boolean;
  continueUri: string;
}

export interface OAuthConsentDecision {
  continueUri: string;
}

export interface OAuthAuthorizationSummary {
  clientId: string;
  clientName: string;
  scopes: string[];
  authorizedAt: string;
  lastTokenIssuedAt?: string;
}

export interface ProjectAccess extends Project {
  role: ProjectRole;
  permissions: ProjectPermission[];
}

export interface UserSummary {
  id: string;
  username: string;
  displayName: string;
  email?: string;
  avatarUrl?: string;
  /** 系统角色；由会话 (MeResponse) 透传，供外壳展示角色名。旧调用方可不传 */
  systemRole?: SystemRole;
}

export interface SystemUser {
  id: string;
  username: string;
  displayName: string;
  email?: string;
  status: 'ACTIVE' | 'DISABLED';
  systemRole: SystemRole;
  /** 是否持有本地密码凭据；LDAP 目录账号为 false，重置密码不适用 */
  hasLocalCredential?: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface AuthConfig {
  strategy: 'LOCAL';
  loginPath: string;
  logoutPath: string;
  loginMethod?: 'PASSWORD';
}

export interface MeResponse {
  user: UserSummary;
  systemRole: SystemRole;
  systemPermissions: SystemPermission[];
  projects: ProjectAccess[];
}

export interface LoginRequest {
  username: string;
  password: string;
}

export interface UpdateProjectRequest {
  code: string;
  name: string;
  description?: string;
}

export interface UpdateProfileRequest {
  displayName: string;
  email?: string;
  avatarUrl?: string;
}

export interface ApiTokenSummary {
  id: string;
  name: string;
  scopes: string[];
  createdAt: string;
  lastUsedAt?: string;
  revokedAt?: string;
}

export interface CreatedApiToken {
  id: string;
  name: string;
  token: string;
  scopes: string[];
  createdAt: string;
}

export interface ChangePasswordRequest {
  currentPassword: string;
  newPassword: string;
}

export interface ProjectMember {
  id: string;
  projectId: string;
  userId: string;
  username: string;
  displayName: string;
  email?: string;
  role: string;
}

export interface MenuItem {
  id?: string;
  projectId?: string;
  itemKey: string;
  label: string;
  path: string;
  icon?: string;
  iconKey?: string;
  groupKey?: string;
  groupLabel?: string;
  groupSortOrder?: number;
  enabled: boolean;
  fixed: boolean;
  sortOrder: number;
}

export interface AuditEvent {
  id: string;
  projectId: string;
  actorId?: string;
  actorDisplayName?: string;
  eventType: string;
  resourceType: string;
  resourceId?: string;
  payloadJson: string;
  createdAt: string;
}

export interface OntologyObjectType {
  id: string;
  projectId: string;
  code: string;
  name: string;
  description?: string;
  primaryKeyProperty?: string;
  status: string;
}

export interface OntologyProperty {
  id: string;
  projectId: string;
  objectTypeId: string;
  code: string;
  name: string;
  dataType: string;
  required: boolean;
  ruleJson?: string;
  sourceRef?: string;
  sortOrder: number;
}

export interface OntologyLinkType {
  id: string;
  projectId: string;
  code: string;
  name: string;
  description?: string;
  sourceObjectTypeId: string;
  targetObjectTypeId: string;
  cardinality: string;
  ruleJson?: string;
}

export interface CanvasLayout {
  id?: string;
  projectId: string;
  layoutJson: string;
}

export type OntologyBranchStatus = 'OPEN' | 'SUBMITTED' | 'MERGED' | 'ABANDONED';
export type OntologyProposalStatus = 'DRAFT' | 'SUBMITTED' | 'APPROVED' | 'REJECTED' | 'PUBLISHED';

export interface OntologyBranch {
  id: string;
  projectId: string;
  name: string;
  description?: string;
  baseVersionId?: string;
  baseVersionNo: number;
  status: OntologyBranchStatus;
  createdBy?: string;
  createdAt: string;
  updatedAt: string;
}

export interface OntologyCommit {
  id: string;
  projectId: string;
  branchId: string;
  commitNo: number;
  title: string;
  description?: string;
  diffJson: string;
  createdBy?: string;
  createdAt: string;
}

export type OntologyDiffType =
  | 'object.create'
  | 'object.update'
  | 'object.delete'
  | 'property.create'
  | 'property.update'
  | 'property.delete'
  | 'link.create'
  | 'link.update'
  | 'link.delete'
  | 'layout.update';

export interface OntologyDiffChange {
  id: string;
  type: OntologyDiffType;
  entityId: string;
  entityName: string;
  before: unknown;
  after: unknown;
  summary: string;
}

export interface OntologyDiffDocument {
  changes: OntologyDiffChange[];
}

export interface AiProviderModel {
  id: string;
  providerId: string;
  displayName: string;
  modelName: string;
  enabled: boolean;
  defaultModel: boolean;
  sortOrder: number;
}

export interface AiProviderConfig {
  id: string;
  projectId: string;
  name: string;
  providerType: string;
  enabled: boolean;
  baseUrl?: string;
  timeoutSeconds: number;
  defaultProvider: boolean;
  apiKeyConfigured: boolean;
  maskedApiKey?: string;
  models: AiProviderModel[];
  updatedAt?: string;
}

export interface AiProviderCollection {
  projectId: string;
  defaultProviderId?: string;
  defaultModelId?: string;
  providers: AiProviderConfig[];
}

export interface UpdateAiProviderModelRequest {
  id?: string;
  displayName: string;
  modelName: string;
  enabled: boolean;
  defaultModel: boolean;
  sortOrder: number;
}

export interface UpdateAiProviderConfigRequest {
  name: string;
  providerType: string;
  enabled: boolean;
  baseUrl: string;
  apiKey?: string;
  clearApiKey?: boolean;
  timeoutSeconds: number;
  defaultProvider: boolean;
  models: UpdateAiProviderModelRequest[];
}

export interface AiModelOption {
  id: string;
  providerId: string;
  providerName: string;
  providerType: string;
  displayName: string;
  modelName: string;
  defaultModel: boolean;
}

export interface AiModelOptions {
  projectId: string;
  defaultModelId?: string;
  models: AiModelOption[];
}

export interface AiChatMessage {
  role: 'user' | 'assistant' | 'tool';
  content: string;
}

export interface AiModelingContext {
  projectId?: string;
  objectTypes: OntologyObjectType[];
  properties: OntologyProperty[];
  linkTypes: OntologyLinkType[];
  workingChanges: OntologyDiffChange[];
  layoutJson?: string;
}

export interface AiModelingRequest {
  branchId: string;
  modelId: string;
  conversationId?: string;
  message: string;
  messages: AiChatMessage[];
  context: AiModelingContext;
}

export type AiToolEventStatus = 'APPLIED' | 'SKIPPED' | 'FAILED';

export interface AiToolEvent {
  toolCallId: string;
  type: OntologyDiffType | 'unknown';
  status: AiToolEventStatus;
  message: string;
  change?: OntologyDiffChange;
  targetRef?: string;
  errorCode?: string;
}

export interface AiModelingResponse {
  runId: string;
  conversationId?: string;
  assistantMessage: string;
  toolEvents: AiToolEvent[];
  warnings: string[];
  usage: Record<string, unknown>;
}

export interface AiConversationSummary {
  id: string;
  branchId: string;
  title: string;
  createdAt: string;
  updatedAt: string;
}

export interface AiMessageSegment {
  type: 'text' | 'tool' | 'error';
  text?: string;
  toolEvent?: AiToolEvent;
  errorCode?: string;
  message?: string;
}

export interface AiConversationMessage {
  role: 'user' | 'assistant';
  content: string;
  toolEvents: AiToolEvent[];
  segments?: AiMessageSegment[];
}

export interface AiConversationSnapshot {
  conversationId: string;
  title: string;
  updatedAt: string;
  messages: AiConversationMessage[];
}

export type AiTurnStreamEvent =
  | { type: 'assistant_delta'; delta: string }
  | { type: 'tool_call'; toolName: string }
  | { type: 'tool_result'; toolEvent: AiToolEvent }
  | {
      type: 'turn_completed';
      runId: string;
      conversationId?: string;
      assistantMessage: string;
      toolEvents: AiToolEvent[];
      warnings: string[];
      usage: Record<string, unknown>;
    }
  | {
      type: 'error';
      runId?: string;
      conversationId?: string;
      assistantMessage?: string;
      toolEvents?: AiToolEvent[];
      errorCode: string;
      message?: string;
    };

export type DiffVisualState = 'created' | 'updated' | 'deleted' | 'unchanged';

export interface FieldDiff {
  field: string;
  before: unknown;
  after: unknown;
}

export interface OntologyProposal {
  id: string;
  projectId: string;
  title: string;
  description?: string;
  status: OntologyProposalStatus;
  diffJson: string;
  branchId?: string;
  targetBranch?: string;
  baseVersionNo?: number;
  createdAt: string;
  updatedAt: string;
}

export interface OntologyVersion {
  id: string;
  projectId: string;
  versionNo: number;
  schemaSnapshot: string;
  publishedAt: string;
}

export type DataSourceType = 'POSTGRES' | 'MYSQL' | 'ORACLE' | 'SQLSERVER' | 'REST_API' | 'CSV' | 'S3' | 'CUSTOM';
export type SyncMode = 'FULL_REFRESH' | 'INCREMENTAL' | 'CDC';
export type MappingStatus = 'DRAFT' | 'ACTIVE' | 'ARCHIVED';
export type MappingFieldRole = 'PRIMARY_KEY' | 'PROPERTY' | 'REFERENCE_KEY' | 'EVENT_TIMESTAMP';
export type MappingMissingRowPolicy = 'RETAIN' | 'DELETE_CONTRIBUTION';
export type MappingConflictPolicy = 'PRIORITY' | 'REJECT';

export interface DataSourceSummary {
  id: string;
  projectId: string;
  name: string;
  code: string;
  type: DataSourceType;
  status: string;
  createdAt: string;
  updatedAt: string;
}

export interface DataSourceDetail {
  id: string;
  projectId: string;
  name: string;
  code: string;
  type: DataSourceType;
  status: string;
  configVersion: number;
  config: Record<string, unknown>;
  createdAt: string;
  updatedAt: string;
}

export interface CreateDataSourceRequest {
  name: string;
  code: string;
  type: DataSourceType;
  configJson?: string;
}

export interface TestDataSourceConnectionRequest {
  type: DataSourceType;
  configJson?: string;
}

export interface UpdateDataSourceRequest {
  name?: string;
  status?: string;
  configJson?: string;
}

export interface ConnectionTestResponse {
  success: boolean;
  message: string;
}

export interface SchemaDiscoveryResponse {
  /** 本次发现无结构变化时为 null（未产生新快照版本） */
  snapshotId: string | null;
  datasets: DatasetSummary[];
}

export interface DatasetSummary {
  id: string;
  projectId: string;
  dataSourceId: string;
  schemaSnapshotId: string;
  code: string;
  name: string;
  datasetType: string;
  externalName: string;
  syncMode: SyncMode;
}

export interface FieldSummary {
  id: string;
  projectId: string;
  datasetId: string;
  schemaSnapshotId: string;
  code: string;
  name: string;
  dataType: string;
  nullable: boolean;
  ordinal: number;
  rawType?: string;
}

export interface MappingFieldSummary {
  id: string;
  sourceFieldId: string;
  targetPropertyId: string;
  fieldRole: MappingFieldRole;
  transformExpression?: string;
}

export type LinkMappingDirection = 'OUTGOING' | 'INCOMING';

export interface LinkMappingRequest {
  linkTypeId: string;
  sourceFieldId: string;
  direction: LinkMappingDirection;
  orphanPolicy: 'DEFER';
}

export interface LinkMappingSummary extends LinkMappingRequest {
  id: string;
  referencedObjectTypeId: string;
  referencedIdentityPropertyId: string;
}

export interface MappingSummary {
  id: string;
  projectId: string;
  datasetId: string;
  objectTypeId: string;
  name: string;
  status: MappingStatus;
  schemaSnapshotId: string | null;
  operationFieldId: string | null;
  missingRowPolicy: MappingMissingRowPolicy;
  sourcePriority: number;
  conflictPolicy: MappingConflictPolicy;
  fieldCount: number;
  fields: MappingFieldSummary[];
  linkMappings?: LinkMappingSummary[];
  draftExists: boolean;
}

export interface MappingFieldRequest {
  sourceFieldId: string;
  targetPropertyId: string;
  fieldRole: MappingFieldRole;
  transformExpression?: string;
}

export interface CreateMappingRequest {
  name: string;
  datasetId: string;
  objectTypeId: string;
  schemaSnapshotId?: string;
  fields: MappingFieldRequest[];
  linkMappings?: LinkMappingRequest[];
  operationFieldId?: string;
  missingRowPolicy?: MappingMissingRowPolicy;
  sourcePriority?: number;
  conflictPolicy?: MappingConflictPolicy;
}

export type MappingDraftWarningCode =
  | 'FIELD_NOT_FOUND'
  | 'FIELD_TYPE_INCOMPATIBLE'
  | 'OPERATION_FIELD_NOT_FOUND'
  | 'LINK_FIELD_NOT_FOUND'
  | 'LINK_FIELD_TYPE_INCOMPATIBLE';

export interface MappingDraftWarning {
  code: MappingDraftWarningCode;
  sourceFieldCode?: string | null;
  targetPropertyId?: string | null;
  linkTypeId?: string | null;
  message: string;
}

export interface MappingDraftSummary {
  id: string;
  mappingId: string;
  schemaSnapshotId: string;
  name: string;
  operationFieldId?: string | null;
  missingRowPolicy: MappingMissingRowPolicy;
  sourcePriority: number;
  conflictPolicy: MappingConflictPolicy;
  rebasedFromSchemaSnapshotId?: string | null;
  baseMappingUpdatedAt: string;
  updatedAt: string;
  fields: MappingFieldSummary[];
  linkMappings: LinkMappingSummary[];
  warnings: MappingDraftWarning[];
}

export interface MappingDraftPreparationResponse {
  mappingId: string;
  draft: MappingDraftSummary;
  created: boolean;
  rebased: boolean;
  sourceSchemaSnapshotId?: string | null;
  targetSchemaSnapshotId: string;
  matchedFieldCount: number;
  matchedLinkCount: number;
  warnings: MappingDraftWarning[];
}

export interface UpdateMappingDraftRequest {
  name: string;
  schemaSnapshotId: string;
  fields: MappingFieldRequest[];
  linkMappings: LinkMappingRequest[];
  operationFieldId?: string;
  missingRowPolicy?: MappingMissingRowPolicy;
  sourcePriority?: number;
  conflictPolicy?: MappingConflictPolicy;
  baseMappingUpdatedAt: string;
}

export interface MappingValidationResponse {
  valid: boolean;
  errors: string[];
}

export type DatasetVersionStatus = 'WRITING' | 'COMMITTED' | 'HYDRATING' | 'CONSUMED' | 'ABORTED';
export type FunnelRunStatus = 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED';
export type DatasetBatchMode = 'FULL_SNAPSHOT' | 'UPSERT_DELTA';

export interface DatasetVersionSummary {
  id: string;
  projectId: string;
  datasetId: string;
  versionNo: number;
  schemaSnapshotId: string;
  status: DatasetVersionStatus;
  reportedRowCount?: number;
  checksum?: string;
  errorSummary?: string;
  createdBy?: string;
  createdAt: string;
  committedAt?: string;
  consumedAt?: string;
  updatedAt: string;
  batchMode?: DatasetBatchMode;
  predecessorVersionId?: string | null;
  watermark?: Record<string, unknown>;
}

export interface FunnelRunSummary {
  id: string;
  projectId: string;
  datasetVersionId: string;
  mappingId: string;
  objectTypeId: string;
  ontologyVersionId: string;
  status: FunnelRunStatus;
  attemptNo: number;
  readCount: number;
  validCount: number;
  rejectedCount: number;
  createdCount: number;
  updatedCount: number;
  deletedCount: number;
  unchangedCount: number;
  linkCandidateCount: number;
  linkCreatedCount: number;
  linkDeletedCount: number;
  linkPendingCount: number;
  errorCode?: string;
  errorSummary?: string;
  createdBy?: string;
  createdAt: string;
  startedAt?: string;
  finishedAt?: string;
}

export interface MappingHydrationRunSummary {
  id: string;
  mappingId: string;
  objectTypeId: string;
  datasetVersion: DatasetVersionSummary;
  latestFunnelRun: FunnelRunSummary | null;
  createdBy?: string | null;
  createdByDisplayName?: string | null;
}

export interface ObjectRecordSummary {
  id: string;
  objectTypeId: string;
  primaryKey: string;
  objectKey: string;
  properties: Record<string, unknown>;
  objectVersion: number;
  ontologyVersionId: string;
  sourceVersion: string;
  createdAt: string;
  updatedAt: string;
}

export interface ObjectPage {
  items: ObjectRecordSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export type ObjectQueryGroupOperator = 'AND' | 'OR' | 'NOT';
export type ObjectQueryPredicateOperator = 'EQ' | 'NE' | 'GT' | 'GTE' | 'LT' | 'LTE' | 'CONTAINS' | 'IN' | 'EXISTS';

export interface ObjectQueryExpression {
  kind: 'GROUP' | 'PREDICATE';
  operator: ObjectQueryGroupOperator | ObjectQueryPredicateOperator;
  property?: string;
  value?: unknown;
  children?: ObjectQueryExpression[];
}

export interface ObjectQuerySort {
  field: string;
  direction: 'ASC' | 'DESC';
}

export interface ObjectQueryRequest {
  objectTypeId: string;
  text?: string;
  where?: ObjectQueryExpression;
  sort: ObjectQuerySort[];
  page: number;
  size: number;
}

export interface ObjectSetSummary {
  id: string;
  projectId: string;
  objectTypeId: string;
  name: string;
  description?: string;
  mode: 'DYNAMIC' | 'STATIC';
  visibility: 'PRIVATE' | 'PROJECT';
  ownerId: string;
  query: ObjectQueryRequest;
  memberCount: number;
  createdAt: string;
  updatedAt: string;
}

export interface CreateObjectSetRequest {
  name: string;
  description?: string;
  mode: 'DYNAMIC' | 'STATIC';
  visibility: 'PRIVATE' | 'PROJECT';
  query: ObjectQueryRequest;
}

export interface ObjectTraversalRequest {
  objectTypeId: string;
  objectKey: string;
  direction: 'BOTH' | 'OUTGOING' | 'INCOMING';
  linkTypeIds: string[];
  maxDepth: number;
  maxNodes: number;
}

export interface ObjectTraversalGroup {
  linkTypeId: string;
  neighborObjectTypeId: string;
  direction: 'OUTGOING' | 'INCOMING';
  count: number;
}

export interface ObjectTraversalResult {
  nodes: Array<{ depth: number; object: ObjectRecordSummary }>;
  edges: Array<{ linkId: string; linkTypeId: string; sourceObjectId: string; targetObjectId: string }>;
  /** 截断前的关系分组计数；P0 前端可缺省。 */
  groups?: ObjectTraversalGroup[];
  reachedDepth: number;
  truncated: boolean;
}

export interface ObjectLinkSummary {
  id: string;
  linkTypeId: string;
  direction: LinkMappingDirection;
  neighbor: ObjectRecordSummary;
}

export interface ObjectLinkPage {
  items: ObjectLinkSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface ObjectPropertyLineageSummary {
  propertyCode: string;
  value: unknown;
  mappingId: string;
  sourceVersion: string;
  sourceRunId: string;
  sourcePriority: number;
  conflictPolicy: MappingConflictPolicy;
  winner: boolean;
}

/* ===== M4 Action ===== */

export type ActionValueSource = 'PARAM' | 'STATIC' | 'CURRENT_USER' | 'SUBMIT_TIME';

export interface ActionParameterDefinition {
  name: string;
  label?: string;
  type: 'string' | 'number' | 'boolean' | 'enum';
  required: boolean;
  enumValues?: string[];
}

export interface ActionPropertyRule {
  propertyId: string | null;
  propertyCode: string;
  valueSource: ActionValueSource;
  paramName?: string;
  staticValue?: string;
}

export interface ActionPrecondition {
  propertyId: string | null;
  propertyCode: string;
  operator: 'EQ' | 'NE' | 'NOT_NULL';
  value?: string;
}

export interface ActionWebhookSideEffect {
  method: 'POST' | 'PUT' | 'PATCH' | 'DELETE' | 'GET';
  url: string;
  event?: string;
  headersJson?: string;
  hmacSecret?: string;
  payloadTemplate?: string;
}

export interface SaveActionTypeRequest {
  code: string;
  name: string;
  description?: string;
  targetObjectTypeId: string;
  status: 'ENABLED' | 'DISABLED';
  parameters: ActionParameterDefinition[];
  propertyRules: ActionPropertyRule[];
  preconditions: ActionPrecondition[];
  webhooks: ActionWebhookSideEffect[];
}

export interface ActionTypeSummary {
  id: string;
  code: string;
  name: string;
  description?: string;
  targetObjectTypeId: string;
  targetObjectTypeName?: string;
  status: 'ENABLED' | 'DISABLED';
  parameters: ActionParameterDefinition[];
  propertyRules: ActionPropertyRule[];
  preconditions: ActionPrecondition[];
  webhooks: ActionWebhookSideEffect[];
  version: number;
  updatedAt?: string;
}

export interface ExecuteActionRequest {
  requestId: string;
  params: Record<string, unknown>;
  objectIds?: string[];
  objectSetId?: string;
}

export interface ActionObjectResultSummary {
  objectId: string;
  primaryKey?: string;
  status: 'SUCCEEDED' | 'FAILED' | 'SKIPPED';
  errorCode?: string;
  errorMessage?: string;
  appliedEditCount: number;
}

export interface ActionSideEffectSummary {
  id: string;
  deliveryType: 'WEBHOOK';
  method?: string;
  status: 'PENDING' | 'DISPATCHED' | 'FAILED' | 'REJECTED' | 'DEAD';
  attempts: number;
  maxAttempts: number;
  nextAttemptAt?: string;
  lastError?: string;
  dispatchedAt?: string;
  payloadPreview?: string;
}

export interface ActionRunSummary {
  id: string;
  actionTypeId: string;
  actionTypeName?: string;
  requestId: string;
  status: 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'PARTIAL' | 'FAILED';
  targetSource: string;
  targetCount: number;
  succeeded: number;
  failed: number;
  requestedBy?: string;
  errorCode?: string;
  errorMessage?: string;
  startedAt?: string;
  finishedAt?: string;
  reverted: boolean;
  objectResults: ActionObjectResultSummary[];
  sideEffects: ActionSideEffectSummary[];
}

export interface ActionRevertSummary {
  runId: string;
  status: string;
  revertedEditCount: number;
  affectedObjectIds: string[];
}

export interface ActionTypePage {
  items: ActionTypeSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface ActionRunPage {
  items: ActionRunSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface ActionTypeListParams {
  q?: string;
  targetObjectTypeId?: string;
  enabledOnly?: boolean;
  page?: number;
  size?: number;
}

// ---- Quiver analysis dashboard (WHONTO-79) ----

export interface AggregationMetricRequest {
  type: 'COUNT' | 'SUM' | 'AVG' | 'CONDITIONAL_COUNT';
  property?: string;
  operator?: 'EQ' | 'NE' | 'GT' | 'GTE' | 'LT' | 'LTE';
  value?: unknown;
}

export interface AggregationGroupByRequest {
  type: 'PROPERTY' | 'DATE_BUCKET';
  property: string;
  interval?: 'DAY' | 'WEEK' | 'MONTH';
}

/**
 * 时间窗口(执行器层候选集过滤,不进 Query DSL)。
 * 后端 ObjectAggregationService 在拉取候选集时按它过滤 `property` 早于窗口起点的对象。
 */
export interface AggregationTimeWindow {
  property: string;
  interval: 'DAY' | 'WEEK' | 'MONTH';
  range: '7d' | '30d' | '90d' | 'qtd';
}

export interface AggregationRequest {
  objectTypeId: string;
  where?: ObjectQueryRequest;
  aggregations: AggregationMetricRequest[];
  groupBy?: AggregationGroupByRequest;
  maxBuckets?: number;
  timeWindow?: AggregationTimeWindow;
}

export interface AggregationBucket {
  key: string;
  values: Record<string, number | null>;
}

export interface AggregationResult {
  buckets: AggregationBucket[];
  objectCount: number;
  truncated: boolean;
  /**
   * 桶被截断时保留的是哪一端:LATEST=日期桶保留最近的一段(升序返回),
   * TOP=属性桶按 COUNT 降序保留计数最高的前缀;未截断时为 null。
   */
  truncatedEnd: 'LATEST' | 'TOP' | null;
  skippedValues: Record<string, number>;
}

export interface QuiverCardMetric {
  agg: 'COUNT' | 'SUM' | 'AVG' | 'CONDITIONAL_COUNT';
  property?: string;
  operator?: 'EQ' | 'NE' | 'GT' | 'GTE' | 'LT' | 'LTE';
  value?: unknown;
}

export type QuiverCard =
  | { id: string; type: 'KPI'; position: number; metrics: QuiverCardMetric[] }
  | { id: string; type: 'TREND'; position: number; wide?: boolean; dateProperty: string; interval: 'DAY' | 'WEEK' | 'MONTH'; metric: QuiverCardMetric }
  | { id: string; type: 'BREAKDOWN'; position: number; dimension: string; metric: QuiverCardMetric }
  | { id: string; type: 'SOURCE_MATRIX'; position: number };

export interface QuiverFilter {
  property: string;
  operator: 'EQ' | 'NE' | 'GT' | 'GTE' | 'LT' | 'LTE' | 'CONTAINS';
  value: unknown;
}

export interface QuiverParams {
  objectTypeId: string;
  timeWindow?: AggregationTimeWindow;
  filters: QuiverFilter[];
  threshold?: { property: string; operator: 'GTE' | 'GT' | 'LTE' | 'LT'; value: number };
}

export interface AnalysisContextSummary {
  id: string;
  projectId: string;
  sourceType: 'OBJECT_SET' | 'QUERY';
  objectSetId?: string;
  objectSetName?: string;
  query?: ObjectQueryRequest;
  objectTypeId: string;
  summary: { hitCount?: number; description?: string };
  createdAt: string;
}

export interface CreateAnalysisContextRequest {
  sourceType: 'OBJECT_SET' | 'QUERY';
  objectSetId?: string;
  query?: ObjectQueryRequest;
}

export interface QuiverDashboardSummary {
  id: string;
  projectId: string;
  name: string;
  description?: string;
  objectTypeId: string;
  params: QuiverParams;
  cards: QuiverCard[];
  ownerId: string;
  visibility: 'PRIVATE' | 'PROJECT';
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface SaveQuiverDashboardRequest {
  name: string;
  description?: string;
  objectTypeId: string;
  visibility: 'PRIVATE' | 'PROJECT';
  params: QuiverParams;
  cards: QuiverCard[];
  version?: number;
}

/* ===== WHONTO-38 data permissions ===== */

export interface SecurityMarking {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  color?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface MarkingRule {
  id: string;
  name: string;
  objectTypeId: string;
  markingId: string;
  /** QueryExpression 结构；null = 恒真规则（匹配该类型全部行）。 */
  condition: unknown;
  /** 条件可读摘要（属性显示名 + 中文/符号操作符），由后端渲染；旧接口可能缺失，前端有本地回退。 */
  conditionSummary?: string;
  enabled: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface GrantEntry {
  grantType: 'OBJECT_TYPE_DENY' | 'PROPERTY_VIEW_DENY' | 'PROPERTY_EDIT_DENY' | 'ACTION_APPLY_DENY';
  objectTypeId?: string | null;
  propertyId?: string | null;
  actionTypeId?: string | null;
}

export interface MemberGrantSummary {
  userId: string;
  username: string;
  displayName: string;
  role: string;
  grantCount: number;
  clearanceCount: number;
}

export interface MemberGrantDetail {
  userId: string;
  grants: GrantEntry[];
  clearanceMarkingIds: string[];
}

export interface DataPermissionMe {
  unrestricted: boolean;
  objectTypeDenyIds: string[];
  propertyViewDenyCodes: string[];
  propertyEditDenyIds: string[];
  actionApplyDenyIds: string[];
  clearanceMarkingIds: string[];
  allMarkingIds: string[];
}

export interface MarkingRequest {
  code: string;
  name: string;
  description?: string | null;
  color?: string | null;
}

export interface MarkingUpdateRequest {
  name: string;
  description?: string | null;
  color?: string | null;
}

export interface MarkingRuleRequest {
  name: string;
  objectTypeId: string;
  markingId: string;
  condition?: unknown;
  enabled?: boolean;
}

export interface MarkingRuleUpdateRequest {
  name?: string;
  objectTypeId?: string;
  markingId?: string;
  condition?: unknown;
  enabled?: boolean;
}

export interface MemberGrantPutRequest {
  grants: GrantEntry[];
  clearanceMarkingIds: string[];
  reason?: string;
}

export interface ObjectMarkingRequest {
  objectIds: string[];
  markingId: string;
  reason?: string;
}

export interface ObjectMarkingResult {
  applied: number;
}

export interface ObjectMarkingRemovalResult {
  removed: number;
}

export interface BackfillResult {
  ruleId: string;
  evaluated: number;
  /** 规则条件命中行数（含已有标记的行——二次回填不恒为 0） */
  matched: number;
  /** 实际新增打标行数（既有 MANUAL/RULE 行不重复计数） */
  applied: number;
}

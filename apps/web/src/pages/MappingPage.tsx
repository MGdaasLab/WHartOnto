import { useEffect, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  AlertTriangle,
  ArrowRight,
  ArrowRightLeft,
  Box,
  CheckCheck,
  CheckCircle2,
  Database,
  Edit3,
  GitMerge,
  KeyRound,
  Link2,
  Plus,
  Save,
  SlidersHorizontal,
  Sparkles,
  Trash2,
  X,
  XCircle,
  Zap
} from 'lucide-react';
import { api } from '../api/client';
import { hasPermission } from '../api/permissions';
import { useDataSources, useDatasets, useFields, useMappings } from '../api/hooks';
import type {
  LinkMappingDirection,
  LinkMappingRequest,
  CreateMappingRequest,
  MappingConflictPolicy,
  MappingDraftSummary,
  MappingFieldRequest,
  MappingFieldRole,
  MappingMissingRowPolicy,
  MappingSummary,
  MappingValidationResponse,
  UpdateMappingDraftRequest,
  OntologyObjectType,
  OntologyProperty,
  ProjectPermission
} from '../api/types';
import { MappingHydrationPanel } from '../components/integration/MappingHydrationPanel';
import { Button, ConfirmModal, EmptyState, Pill, Select, SelectField, Table, TextField, showErrorToast, showSuccessToast } from '../components/ui';
import { MappingHero } from './mapping/MappingHero';
import { MappingObjectBar } from './mapping/MappingObjectBar';
import {
  isMappingTypeCompatible,
  mappingHasSchemaDrift,
  mappingsForObject,
  preferredMappingForObject,
  safeMappingFieldBindings,
  safeMappingLinkBindings
} from './mappingWorkspace';

function typeMatchLabel(propertyType: string, fieldType?: string): { label: string; tone: 'success' | 'danger' | 'neutral' } {
  if (!fieldType) return { label: '未绑定', tone: 'neutral' };
  return isMappingTypeCompatible(fieldType, propertyType)
    ? { label: '匹配', tone: 'success' }
    : { label: '不匹配', tone: 'danger' };
}

function deriveFieldRole(property: OntologyProperty, objectType: OntologyObjectType): MappingFieldRole {
  return property.code === objectType.primaryKeyProperty ? 'PRIMARY_KEY' : 'PROPERTY';
}

function isPrimaryKeyProperty(property: OntologyProperty, objectType: OntologyObjectType): boolean {
  return Boolean(objectType.primaryKeyProperty) && property.code === objectType.primaryKeyProperty;
}

function hydrateSourcesFromFields(fields: MappingSummary['fields']): Record<string, string> {
  return fields.reduce<Record<string, string>>((acc, field) => {
    if (field.targetPropertyId && field.sourceFieldId) {
      acc[field.targetPropertyId] = field.sourceFieldId;
    }
    return acc;
  }, {});
}

type FieldSemanticDraft = {
  fieldRole: MappingFieldRole;
  transformExpression?: string;
};

function hydrateSemanticsFromFields(fields: MappingSummary['fields']): Record<string, FieldSemanticDraft> {
  return fields.reduce<Record<string, FieldSemanticDraft>>((acc, field) => {
    acc[field.targetPropertyId] = {
      fieldRole: field.fieldRole,
      transformExpression: field.transformExpression
    };
    return acc;
  }, {});
}

type RelationDraft = {
  sourceFieldId: string;
  direction: LinkMappingDirection;
};

function hydrateRelationsFromLinks(linkMappings: NonNullable<MappingSummary['linkMappings']>): Record<string, RelationDraft> {
  return linkMappings.reduce<Record<string, RelationDraft>>((acc, link) => {
    acc[link.linkTypeId] = { sourceFieldId: link.sourceFieldId, direction: link.direction };
    return acc;
  }, {});
}

const DEFAULT_MISSING_ROW_POLICY: MappingMissingRowPolicy = 'RETAIN';
const DEFAULT_CONFLICT_POLICY: MappingConflictPolicy = 'PRIORITY';
type MappingEditorMode = 'CREATE' | 'INITIAL_DRAFT' | 'ACTIVE_VIEW' | 'SHADOW_DRAFT';

type MappingFormSnapshot = {
  name: string;
  dataSourceId: string;
  datasetId: string;
  sources: Record<string, string>;
  fieldSemantics: Record<string, FieldSemanticDraft>;
  relations: Record<string, RelationDraft>;
  operationFieldId: string;
  missingRowPolicy: MappingMissingRowPolicy;
  sourcePriority: number;
  conflictPolicy: MappingConflictPolicy;
};

function editorModeForMapping(mapping: MappingSummary | undefined): MappingEditorMode {
  if (!mapping) return 'CREATE';
  if (mapping.status === 'ACTIVE') return 'ACTIVE_VIEW';
  return 'INITIAL_DRAFT';
}

function serializeForm(form: MappingFormSnapshot): string {
  return JSON.stringify({
    ...form,
    sources: Object.fromEntries(Object.entries(form.sources).sort(([a], [b]) => a.localeCompare(b))),
    fieldSemantics: Object.fromEntries(Object.entries(form.fieldSemantics).sort(([a], [b]) => a.localeCompare(b))),
    relations: Object.fromEntries(Object.entries(form.relations).sort(([a], [b]) => a.localeCompare(b)))
  });
}

export function MappingPage({ projectId, permissions }: { projectId?: string; permissions?: ProjectPermission[] }) {
  const queryClient = useQueryClient();
  const dataSources = useDataSources(projectId);
  const datasets = useDatasets(projectId);
  const mappings = useMappings(projectId);
  const objectTypes = useQuery({
    queryKey: ['object-types', projectId],
    queryFn: () => api.objectTypes(projectId!),
    enabled: Boolean(projectId)
  });
  const linkTypes = useQuery({
    queryKey: ['link-types', projectId],
    queryFn: () => api.linkTypes(projectId!),
    enabled: Boolean(projectId)
  });

  const [selectedObjectTypeId, setSelectedObjectTypeId] = useState('');
  const [dataSourceId, setDataSourceId] = useState('');
  const [datasetId, setDatasetId] = useState('');
  const [mappingName, setMappingName] = useState('');
  const [sourcesByPropertyId, setSourcesByPropertyId] = useState<Record<string, string>>({});
  const [fieldSemanticsByPropertyId, setFieldSemanticsByPropertyId] = useState<Record<string, FieldSemanticDraft>>({});
  const [relationsByLinkTypeId, setRelationsByLinkTypeId] = useState<Record<string, RelationDraft>>({});
  const [operationFieldId, setOperationFieldId] = useState('');
  const [missingRowPolicy, setMissingRowPolicy] = useState<MappingMissingRowPolicy>(DEFAULT_MISSING_ROW_POLICY);
  const [sourcePriority, setSourcePriority] = useState(0);
  const [conflictPolicy, setConflictPolicy] = useState<MappingConflictPolicy>(DEFAULT_CONFLICT_POLICY);
  const [selectedMappingId, setSelectedMappingId] = useState('');
  const [editorMode, setEditorMode] = useState<MappingEditorMode>('CREATE');
  const [draftWarnings, setDraftWarnings] = useState<MappingDraftSummary['warnings']>([]);
  const [draftBaseUpdatedAt, setDraftBaseUpdatedAt] = useState('');
  /** 影子草稿重基后的快照:草稿的字段绑定属于这个快照,而不是 ACTIVE 映射的旧快照。 */
  const [draftSnapshotId, setDraftSnapshotId] = useState('');
  const [savedForm, setSavedForm] = useState('');
  const [validationResult, setValidationResult] = useState<MappingValidationResponse | null>(null);
  const [creatingNew, setCreatingNew] = useState(false);
  const [pendingCreateConfirm, setPendingCreateConfirm] = useState(false);
  const [pendingArchive, setPendingArchive] = useState<MappingSummary | undefined>(undefined);
  const hydratingRef = useRef(false);
  /** Tracks last successful mapping-scope hydrate so late dataset loads only apply once. */
  const lastHydratedKeyRef = useRef('');

  const objectTypeRows = objectTypes.data ?? [];
  const mappingRows = mappings.data ?? [];
  const dataSourceRows = dataSources.data ?? [];
  const datasetRows = datasets.data ?? [];

  const selectedObjectType = objectTypeRows.find((item) => item.id === selectedObjectTypeId);
  const mappingsForSelectedObject = selectedObjectTypeId
    ? mappingsForObject(mappingRows, selectedObjectTypeId)
    : [];
  const preferredMapping = selectedObjectTypeId
    ? preferredMappingForObject(mappingRows, selectedObjectTypeId)
    : undefined;
  const selectedMapping = creatingNew
    ? undefined
    : (mappingsForSelectedObject.find((mapping) => mapping.id === selectedMappingId) ?? preferredMapping);
  const eligibleLinkTypes = useMemo(
    () => (linkTypes.data ?? []).filter((linkType) => (
      linkType.sourceObjectTypeId === selectedObjectTypeId || linkType.targetObjectTypeId === selectedObjectTypeId
    )),
    [linkTypes.data, selectedObjectTypeId]
  );
  const properties = useQuery({
    queryKey: ['properties', projectId, selectedObjectTypeId],
    queryFn: () => api.properties(projectId!, selectedObjectTypeId),
    enabled: Boolean(projectId && selectedObjectTypeId)
  });
  const propertyRows = useMemo(
    () => [...(properties.data ?? [])].sort((a, b) => a.sortOrder - b.sortOrder),
    [properties.data]
  );

  const selectedDataSourceId = dataSourceId || dataSourceRows[0]?.id || '';
  const datasetsForSource = useMemo(
    () => datasetRows.filter((dataset) => !selectedDataSourceId || dataset.dataSourceId === selectedDataSourceId),
    [datasetRows, selectedDataSourceId]
  );
  const selectedDatasetId = datasetId || datasetsForSource[0]?.id || '';
  const selectedDataset = datasetRows.find((dataset) => dataset.id === selectedDatasetId)
    ?? datasetsForSource[0];
  // WHONTO-94: 选中映射挂在这个数据集上但快照已过期时,按映射自身快照解析字段,
  // 让既有绑定可见(而不是按当前快照解析出一排"不映射");过期状态用横幅明示。
  const viewMapping = selectedMapping;
  const mappingOwnsSelectedDataset = Boolean(
    viewMapping && viewMapping.datasetId === selectedDatasetId && viewMapping.schemaSnapshotId
  );
  // 影子草稿已被后端重基到当前快照:字段必须按草稿快照解析,否则用户只能从旧快照里挑字段,
  // 保存时会被 DATA_FIELD_NOT_FOUND 拒绝(草稿字段必须属于草稿快照)。
  const effectiveSnapshotId = editorMode === 'SHADOW_DRAFT' && draftSnapshotId
    ? draftSnapshotId
    : (mappingOwnsSelectedDataset ? viewMapping!.schemaSnapshotId! : undefined);
  const fields = useFields(projectId, selectedDatasetId || undefined, effectiveSnapshotId || undefined);
  const sourceFields = fields.data ?? [];
  const mappedSourceFieldIds = new Set([
    ...Object.values(sourcesByPropertyId),
    ...Object.values(relationsByLinkTypeId).map((relation) => relation.sourceFieldId)
  ].filter(Boolean));

  const activeMappingId = selectedMapping?.id || '';
  const mappedDataset = selectedMapping?.datasetId
    ? datasetRows.find((candidate) => candidate.id === selectedMapping.datasetId)
    : undefined;
  const mappedDataSource = mappedDataset
    ? dataSourceRows.find((candidate) => candidate.id === mappedDataset.dataSourceId)
    : undefined;
  const canRunHydration = hasPermission(permissions, 'HYDRATION_RUN');
  const canReadHydration = canRunHydration || hasPermission(permissions, 'ANALYTICS_READ');

  const canEdit = hasPermission(permissions, 'MAPPING_EDIT');
  const isEditable = canEdit && (editorMode === 'CREATE' || editorMode === 'INITIAL_DRAFT' || editorMode === 'SHADOW_DRAFT');
  // 漂移以映射自身挂的数据集为基准(而非当前选中的数据集)
  const isSchemaDrifted = mappingHasSchemaDrift(selectedMapping, mappedDataset);
  const formSnapshot = serializeForm({
    name: mappingName,
    dataSourceId: selectedDataSourceId,
    datasetId: selectedDatasetId,
    sources: sourcesByPropertyId,
    fieldSemantics: fieldSemanticsByPropertyId,
    relations: relationsByLinkTypeId,
    operationFieldId,
    missingRowPolicy,
    sourcePriority,
    conflictPolicy
  });
  const isDirty = editorMode === 'SHADOW_DRAFT' && formSnapshot !== savedForm;
  const boundCount = propertyRows.filter((property) => Boolean(sourcesByPropertyId[property.id])).length;
  const coverageLabel = selectedObjectType
    ? `已映射 ${boundCount}/${propertyRows.length || 0}`
    : `已映射 ${mappingRows.reduce((sum, mapping) => sum + (mapping.fieldCount || 0), 0)}`;
  const coveragePercent = selectedObjectType && propertyRows.length
    ? Math.round((boundCount / propertyRows.length) * 100)
    : 0;
  const selectedDataSource = dataSourceRows.find((source) => source.id === selectedDataSourceId);
  const boundLinkCount = eligibleLinkTypes.filter((linkType) => Boolean(relationsByLinkTypeId[linkType.id]?.sourceFieldId)).length;

  function hydratePublicationPolicy(mapping: MappingSummary | undefined) {
    setOperationFieldId(mapping?.operationFieldId ?? '');
    setMissingRowPolicy(mapping?.missingRowPolicy ?? DEFAULT_MISSING_ROW_POLICY);
    setSourcePriority(mapping?.sourcePriority ?? 0);
    setConflictPolicy(mapping?.conflictPolicy ?? DEFAULT_CONFLICT_POLICY);
  }

  function hydrateSummaryBindings(mapping: MappingSummary, dataset: typeof selectedDataset | undefined) {
    setSourcesByPropertyId(safeMappingFieldBindings(mapping, dataset));
    setFieldSemanticsByPropertyId(hydrateSemanticsFromFields(mapping.fields));
    setRelationsByLinkTypeId(safeMappingLinkBindings(mapping, dataset, (link) => ({
      sourceFieldId: link.sourceFieldId,
      direction: link.direction
    })));
  }

  useEffect(() => {
    if (!dataSourceId && dataSourceRows[0]?.id) {
      setDataSourceId(dataSourceRows[0].id);
    }
  }, [dataSourceId, dataSourceRows]);

  useEffect(() => {
    if (!selectedDataSourceId) return;
    const stillValid = datasetsForSource.some((dataset) => dataset.id === datasetId);
    if (!datasetId || !stillValid) {
      const nextDatasetId = datasetsForSource[0]?.id ?? '';
      if (nextDatasetId !== datasetId) {
        setDatasetId(nextDatasetId);
        // Mirror handleDatasetChange: clear or rehydrate field bindings when the
        // auto-selected dataset changes (unless a controlled hydrate is in flight).
        if (!hydratingRef.current) {
          const mapping = selectedObjectTypeId
            ? preferredMappingForObject(mappingRows, selectedObjectTypeId)
            : undefined;
          if (mapping?.datasetId === nextDatasetId) {
            hydrateSummaryBindings(mapping, datasetRows.find((dataset) => dataset.id === nextDatasetId));
          } else {
            setSourcesByPropertyId({});
            setFieldSemanticsByPropertyId({});
            setRelationsByLinkTypeId({});
          }
        }
      }
    }
  }, [datasetId, datasetsForSource, selectedDataSourceId, selectedObjectTypeId, mappingRows]);

  // When an object type was selected before datasets finished loading, adopt the
  // mapping's dataset scope and field bindings as soon as the dataset row exists.
  useEffect(() => {
    if (!selectedObjectTypeId) return;
    const mapping = selectedMapping;
    if (!mapping?.datasetId) return;

    const hydrateKey = `${selectedObjectTypeId}:${mapping.id}:${mapping.datasetId}`;
    if (lastHydratedKeyRef.current === hydrateKey) return;

    const mappedDataset = datasetRows.find((dataset) => dataset.id === mapping.datasetId);
    if (!mappedDataset) return;

    hydratingRef.current = true;
    setDataSourceId(mappedDataset.dataSourceId);
    setDatasetId(mappedDataset.id);
    setMappingName(mapping.name);
    if (!creatingNew && editorMode !== 'SHADOW_DRAFT') {
      setEditorMode(editorModeForMapping(mapping));
    }
    hydrateSummaryBindings(mapping, mappedDataset);
    hydratePublicationPolicy(mapping);
    lastHydratedKeyRef.current = hydrateKey;
    queueMicrotask(() => {
      hydratingRef.current = false;
    });
  }, [selectedObjectTypeId, selectedMapping, datasetRows, creatingNew, editorMode]);

  useEffect(() => {
    if (!selectedObjectTypeId || creatingNew || editorMode === 'SHADOW_DRAFT') return;
    if (selectedMappingId && selectedMapping?.id !== selectedMappingId) return;
    const nextMode = editorModeForMapping(selectedMapping);
    if (editorMode !== nextMode) {
      setEditorMode(nextMode);
    }
  }, [selectedObjectTypeId, creatingNew, editorMode, selectedMappingId, selectedMapping]);

  function handleDatasetChange(nextDatasetId: string) {
    setDatasetId(nextDatasetId);
    if (hydratingRef.current) return;
    const mapping = selectedMapping;
    if (mapping?.datasetId === nextDatasetId) {
      hydrateSummaryBindings(mapping, datasetRows.find((dataset) => dataset.id === nextDatasetId));
      hydratePublicationPolicy(mapping);
    } else {
      setSourcesByPropertyId({});
      setFieldSemanticsByPropertyId({});
      setRelationsByLinkTypeId({});
      hydratePublicationPolicy(undefined);
    }
  }

  function handleDataSourceChange(nextDataSourceId: string) {
    setDataSourceId(nextDataSourceId);
    if (hydratingRef.current) return;
    const nextDatasets = datasetRows.filter((dataset) => dataset.dataSourceId === nextDataSourceId);
    const nextDatasetId = nextDatasets[0]?.id ?? '';
    setDatasetId(nextDatasetId);
    setSourcesByPropertyId({});
    setFieldSemanticsByPropertyId({});
    setRelationsByLinkTypeId({});
    hydratePublicationPolicy(undefined);
  }

  function selectObjectType(objectType: OntologyObjectType) {
    const mapping = preferredMappingForObject(mappingRows, objectType.id);
    hydratingRef.current = true;
    setCreatingNew(false);
    setSelectedObjectTypeId(objectType.id);
    setValidationResult(null);
    setSelectedMappingId(mapping?.id ?? '');
    setMappingName(mapping?.name ?? `${objectType.name}映射`);
    setEditorMode(editorModeForMapping(mapping));
    setDraftWarnings([]);
    setDraftBaseUpdatedAt('');
    setDraftSnapshotId('');
    setSavedForm('');
    hydratePublicationPolicy(mapping);

    if (mapping?.datasetId) {
      const mappedDataset = datasetRows.find((dataset) => dataset.id === mapping.datasetId);
      if (mappedDataset) {
        setDataSourceId(mappedDataset.dataSourceId);
        setDatasetId(mappedDataset.id);
        hydrateSummaryBindings(mapping, mappedDataset);
        lastHydratedKeyRef.current = `${objectType.id}:${mapping.id}:${mapping.datasetId}`;
      } else {
        // Datasets not loaded yet — do not hydrate field bindings until the
        // dataset row is available (see useEffect above).
        setSourcesByPropertyId({});
        setFieldSemanticsByPropertyId({});
        setRelationsByLinkTypeId({});
        lastHydratedKeyRef.current = '';
      }
    } else {
      setSourcesByPropertyId({});
      setFieldSemanticsByPropertyId({});
      setRelationsByLinkTypeId({});
      lastHydratedKeyRef.current = `${objectType.id}:none`;
    }

    queueMicrotask(() => {
      hydratingRef.current = false;
    });
  }

  function applyMappingSelection(mapping: MappingSummary) {
    const mappingDataset = mapping.datasetId
      ? datasetRows.find((dataset) => dataset.id === mapping.datasetId)
      : undefined;
    hydratingRef.current = true;
    setCreatingNew(false);
    setSelectedMappingId(mapping.id);
    setMappingName(mapping.name);
    setEditorMode(editorModeForMapping(mapping));
    setDraftWarnings([]);
    setDraftBaseUpdatedAt('');
    setDraftSnapshotId('');
    setSavedForm('');
    hydratePublicationPolicy(mapping);
    if (mappingDataset) {
      setDataSourceId(mappingDataset.dataSourceId);
      setDatasetId(mappingDataset.id);
      hydrateSummaryBindings(mapping, mappingDataset);
      lastHydratedKeyRef.current = `${mapping.objectTypeId}:${mapping.id}:${mappingDataset.id}`;
    }
    queueMicrotask(() => {
      hydratingRef.current = false;
    });
  }

  function selectMapping(mappingId: string) {
    const mapping = mappingsForSelectedObject.find((candidate) => candidate.id === mappingId);
    if (!mapping) return;
    applyMappingSelection(mapping);
  }

  function startNewMapping() {
    setCreatingNew(true);
    setPendingCreateConfirm(false);
    setSelectedMappingId('');
    setEditorMode('CREATE');
    setMappingName(`${selectedObjectType?.name ?? ''}映射`);
    setSourcesByPropertyId({});
    setFieldSemanticsByPropertyId({});
    setRelationsByLinkTypeId({});
    setOperationFieldId('');
    setMissingRowPolicy(DEFAULT_MISSING_ROW_POLICY);
    setSourcePriority(0);
    setConflictPolicy(DEFAULT_CONFLICT_POLICY);
    setValidationResult(null);
    setDraftWarnings([]);
    setDraftBaseUpdatedAt('');
    setDraftSnapshotId('');
    setSavedForm('');
    lastHydratedKeyRef.current = selectedObjectTypeId ? `${selectedObjectTypeId}:none` : '';
  }

  function requestNewMapping() {
    const hasBindings = Object.keys(sourcesByPropertyId).length > 0
      || Object.values(relationsByLinkTypeId).some((relation) => relation.sourceFieldId);
    if (hasBindings) {
      setPendingCreateConfirm(true);
      return;
    }
    startNewMapping();
  }

  const invalidateMappings = () => void queryClient.invalidateQueries({ queryKey: ['ontology-mappings', projectId] });

  function mappingRequest(fieldMappings: MappingFieldRequest[], linkMappings: LinkMappingRequest[]): CreateMappingRequest {
    return {
      name: mappingName.trim() || `${selectedObjectType?.name ?? ''}映射`,
      datasetId: selectedDatasetId,
      schemaSnapshotId: selectedDataset?.schemaSnapshotId,
      objectTypeId: selectedObjectTypeId,
      fields: fieldMappings,
      linkMappings,
      operationFieldId: operationFieldId || undefined,
      missingRowPolicy,
      sourcePriority,
      conflictPolicy
    };
  }

  const createMapping = useMutation({
    mutationFn: (body: CreateMappingRequest) => api.createMapping(projectId!, body),
    onSuccess: (mapping) => {
      setSelectedMappingId(mapping.id);
      setCreatingNew(false);
      setEditorMode('INITIAL_DRAFT');
      setValidationResult(null);
      // Mark this mapping+dataset as already hydrated so the late-hydrate effect
      // does not reset in-progress field edits when mappings refetch.
      if (selectedObjectTypeId && mapping.datasetId) {
        lastHydratedKeyRef.current = `${selectedObjectTypeId}:${mapping.id}:${mapping.datasetId}`;
      }
      invalidateMappings();
    }
  });

  const archiveMapping = useMutation({
    mutationFn: (id: string) => api.archiveMapping(projectId!, id),
    onSuccess: (_result, archivedId) => {
      setPendingArchive(undefined);
      showSuccessToast('映射已作废');
      invalidateMappings();
      const remaining = preferredMappingForObject(
        mappingRows.filter((mapping) => mapping.id !== archivedId),
        selectedObjectTypeId
      );
      if (remaining) {
        applyMappingSelection(remaining);
      } else {
        startNewMapping();
      }
    }
  });

  const updateInitialDraft = useMutation({
    mutationFn: ({ id, body }: { id: string; body: CreateMappingRequest }) => api.updateMapping(projectId!, id, body),
    onSuccess: (mapping) => {
      setSelectedMappingId(mapping.id);
      setEditorMode('INITIAL_DRAFT');
      setValidationResult(null);
      invalidateMappings();
    }
  });

  function hydrateDraft(draft: MappingDraftSummary) {
    const nextSources = hydrateSourcesFromFields(draft.fields);
    const nextFieldSemantics = hydrateSemanticsFromFields(draft.fields);
    const nextRelations = hydrateRelationsFromLinks(draft.linkMappings);
    setMappingName(draft.name);
    setDraftSnapshotId(draft.schemaSnapshotId ?? '');
    setSourcesByPropertyId(nextSources);
    setFieldSemanticsByPropertyId(nextFieldSemantics);
    setRelationsByLinkTypeId(nextRelations);
    setOperationFieldId(draft.operationFieldId ?? '');
    setMissingRowPolicy(draft.missingRowPolicy);
    setSourcePriority(draft.sourcePriority);
    setConflictPolicy(draft.conflictPolicy);
    setDraftWarnings(draft.warnings);
    setDraftBaseUpdatedAt(draft.baseMappingUpdatedAt);
    setSavedForm(serializeForm({
      name: draft.name,
      dataSourceId: selectedDataSourceId,
      datasetId: selectedDatasetId,
      sources: nextSources,
      fieldSemantics: nextFieldSemantics,
      relations: nextRelations,
      operationFieldId: draft.operationFieldId ?? '',
      missingRowPolicy: draft.missingRowPolicy,
      sourcePriority: draft.sourcePriority,
      conflictPolicy: draft.conflictPolicy
    }));
  }

  const prepareShadowDraft = useMutation({
    mutationFn: (id: string) => api.prepareMappingDraft(projectId!, id),
    onSuccess: (preparation) => {
      hydrateDraft(preparation.draft);
      setEditorMode('SHADOW_DRAFT');
      setValidationResult(null);
    }
  });

  const saveShadowDraft = useMutation({
    mutationFn: ({ id, body }: { id: string; body: UpdateMappingDraftRequest }) => api.updateMappingDraft(projectId!, id, body),
    onSuccess: (draft) => {
      hydrateDraft(draft);
      setValidationResult(null);
      invalidateMappings();
    }
  });

  const validateMapping = useMutation({
    mutationFn: (id: string) => api.validateMapping(projectId!, id),
    onSuccess: (result) => setValidationResult(result)
  });

  const validateShadowDraft = useMutation({
    mutationFn: (id: string) => api.validateMappingDraft(projectId!, id),
    onSuccess: (result) => setValidationResult(result)
  });

  const activateMapping = useMutation({
    mutationFn: (id: string) => api.activateMapping(projectId!, id),
    onSuccess: (mapping) => {
      setSelectedMappingId(mapping.id);
      setEditorMode(editorModeForMapping(mapping));
      setValidationResult(null);
      invalidateMappings();
    }
  });

  const applyShadowDraft = useMutation({
    mutationFn: (id: string) => api.applyMappingDraft(projectId!, id),
    onSuccess: (mapping) => {
      setSelectedMappingId(mapping.id);
      setEditorMode('ACTIVE_VIEW');
      setDraftWarnings([]);
      setDraftBaseUpdatedAt('');
      setDraftSnapshotId('');
      setSavedForm('');
      setValidationResult(null);
      invalidateMappings();
    }
  });

  function submitMapping() {
    if (!selectedObjectType || !selectedObjectTypeId) {
      showErrorToast('请先选择对象类型');
      return;
    }
    if (!selectedDatasetId || !selectedDataset?.schemaSnapshotId) {
      showErrorToast('请选择数据源和数据集');
      return;
    }
    if (editorMode !== 'SHADOW_DRAFT') {
      if (!selectedObjectType.primaryKeyProperty) {
        showErrorToast('对象类型未配置身份键属性，无法创建映射');
        return;
      }
      const primaryKeyProperty = propertyRows.find((property) => property.code === selectedObjectType.primaryKeyProperty);
      if (!primaryKeyProperty) {
        showErrorToast('未找到身份键属性，无法创建映射');
        return;
      }
      if (!sourcesByPropertyId[primaryKeyProperty.id]) {
        showErrorToast('请先绑定身份键属性的表字段');
        return;
      }
    }

    const fieldMappings: MappingFieldRequest[] = propertyRows
      .filter((property) => Boolean(sourcesByPropertyId[property.id]))
      .map((property) => {
        const semantics = fieldSemanticsByPropertyId[property.id];
        return {
          sourceFieldId: sourcesByPropertyId[property.id],
          targetPropertyId: property.id,
          fieldRole: semantics?.fieldRole ?? deriveFieldRole(property, selectedObjectType),
          transformExpression: semantics?.transformExpression
        };
      });

    if (editorMode !== 'SHADOW_DRAFT' && !fieldMappings.length) {
      showErrorToast('请至少绑定一个本体属性到表字段');
      return;
    }

    const linkMappings: LinkMappingRequest[] = eligibleLinkTypes.flatMap((linkType) => {
      const relation = relationsByLinkTypeId[linkType.id];
      if (!relation?.sourceFieldId) return [];
      return [{
        linkTypeId: linkType.id,
        sourceFieldId: relation.sourceFieldId,
        direction: relation.direction,
        orphanPolicy: 'DEFER' as const
      }];
    });

    const body = mappingRequest(fieldMappings, linkMappings);
    if (editorMode === 'CREATE') {
      createMapping.mutate(body);
      return;
    }
    if (editorMode === 'INITIAL_DRAFT' && selectedMapping) {
      updateInitialDraft.mutate({ id: selectedMapping.id, body });
      return;
    }
    if (editorMode === 'SHADOW_DRAFT' && selectedMapping && draftBaseUpdatedAt) {
      const { datasetId: _datasetId, objectTypeId: _objectTypeId, ...draftBody } = body;
      saveShadowDraft.mutate({
        id: selectedMapping.id,
        body: {
          ...draftBody,
          schemaSnapshotId: selectedDataset?.schemaSnapshotId ?? '',
          linkMappings,
          baseMappingUpdatedAt: draftBaseUpdatedAt
        }
      });
    }
  }

  const objectTypesLoading = objectTypes.isPending || objectTypes.isFetching;
  const propertiesLoading = Boolean(selectedObjectTypeId) && (properties.isPending || properties.isFetching);
  const fieldsLoading = Boolean(selectedDatasetId) && (fields.isPending || fields.isFetching);

  function coverageForObject(objectType: OntologyObjectType): string {
    if (objectType.id === selectedObjectTypeId && propertyRows.length) {
      return `已映射 ${boundCount}/${propertyRows.length}`;
    }
    const mapping = preferredMappingForObject(mappingRows, objectType.id);
    if (mapping) return `已映射 ${mapping.fieldCount}`;
    return '已映射 0';
  }

  if (objectTypesLoading && !objectTypes.data) {
    return (
      <section className="page-stack mapping-page">
        <MappingHero coverageLabel={coverageLabel} />
        <div className="workflow-empty">正在加载对象类型...</div>
      </section>
    );
  }

  const editorModeStatus = !selectedObjectType
    ? null
    : editorMode === 'SHADOW_DRAFT'
      ? <Pill tone="warn">修改草稿中</Pill>
      : editorMode === 'ACTIVE_VIEW'
        ? <Pill tone="success">已激活 · 只读视图</Pill>
        : editorMode === 'INITIAL_DRAFT'
          ? <Pill tone="info">草稿编辑中</Pill>
          : <Pill tone="neutral">新建映射中</Pill>;

  const editorActions = (
    <>
      {editorMode === 'SHADOW_DRAFT' ? (
        <>
          <Button
            size="sm"
            onClick={() => activeMappingId && validateShadowDraft.mutate(activeMappingId)}
            disabled={!activeMappingId || validateShadowDraft.isPending}
          >
            <CheckCheck aria-hidden="true" size={14} />
            校验修改
          </Button>
          <Button
            size="sm"
            variant="primary"
            onClick={submitMapping}
            disabled={!isEditable || saveShadowDraft.isPending}
          >
            <Save aria-hidden="true" size={14} />
            保存修改
          </Button>
          <Button
            size="sm"
            onClick={() => activeMappingId && applyShadowDraft.mutate(activeMappingId)}
            disabled={!activeMappingId || isDirty || applyShadowDraft.isPending}
          >
            <Sparkles aria-hidden="true" size={14} />
            应用修改
          </Button>
        </>
      ) : editorMode === 'ACTIVE_VIEW' ? (
        canEdit ? (
          <Button
            size="sm"
            variant="primary"
            onClick={() => activeMappingId && prepareShadowDraft.mutate(activeMappingId)}
            disabled={!activeMappingId || prepareShadowDraft.isPending}
          >
            <Edit3 aria-hidden="true" size={14} />
            {selectedMapping?.draftExists ? '继续编辑' : '修改映射'}
          </Button>
        ) : null
      ) : (
        <>
          {editorMode === 'INITIAL_DRAFT' ? (
            <>
              <Button
                size="sm"
                onClick={() => activeMappingId && validateMapping.mutate(activeMappingId)}
                disabled={!activeMappingId || validateMapping.isPending}
              >
                <CheckCheck aria-hidden="true" size={14} />
                校验
              </Button>
              <Button
                size="sm"
                onClick={() => activeMappingId && activateMapping.mutate(activeMappingId)}
                disabled={!activeMappingId || !canEdit || activateMapping.isPending}
              >
                <Zap aria-hidden="true" size={14} />
                激活
              </Button>
            </>
          ) : null}
          <Button
            size="sm"
            variant="primary"
            onClick={submitMapping}
            disabled={!isEditable || !selectedObjectTypeId || createMapping.isPending || updateInitialDraft.isPending}
          >
            <Save aria-hidden="true" size={14} />
            {editorMode === 'CREATE' ? '创建映射' : '保存映射'}
          </Button>
        </>
      )}
    </>
  );

  return (
    <section className="page-stack mapping-page">
      <MappingHero
        coverageLabel={coverageLabel}
        actions={editorModeStatus}
      />

      <MappingObjectBar
        objectTypes={objectTypeRows}
        mappings={mappingRows}
        selectedObjectTypeId={selectedObjectTypeId}
        coverageForObject={coverageForObject}
        onSelectObjectType={selectObjectType}
      />

      {!selectedObjectType ? (
        <div className="mapping-empty-card surface-card">
          <EmptyState title="选择对象类型" description="从上方选择对象类型后，配置数据源范围并绑定本体属性到表字段。" />
        </div>
      ) : (
        <>
          <section className="mapping-scope-bar surface-card" aria-label="映射范围与关联配置">
            <div className="mapping-scope-bar-head">
              <div className="mapping-association-flow">
                <div className="mapping-flow-entity is-target">
                  <span className="mapping-obj-icon" aria-hidden="true">
                    <Box size={15} />
                  </span>
                  <div className="mapping-flow-entity-copy">
                    <div className="mapping-editor-title-line">
                      <strong>{selectedObjectType.name}</strong>
                      <span className="mapping-code-badge mono">{selectedObjectType.code}</span>
                    </div>
                    <span className="muted mapping-flow-sub">
                      <KeyRound aria-hidden="true" size={11} />
                      <span>
                        身份键：{selectedObjectType.primaryKeyProperty ?? '未配置'}
                        {selectedMapping ? ` · 当前映射 ${selectedMapping.name}` : ' · 新建映射'}
                      </span>
                    </span>
                  </div>
                </div>

                <ArrowRightLeft aria-hidden="true" size={16} className="mapping-flow-arrow" />

                <div className="mapping-flow-entity is-source">
                  <span className="mapping-badge-icon is-object" aria-hidden="true">
                    <Database size={15} />
                  </span>
                  <div className="mapping-flow-entity-copy">
                    <strong>{selectedDataset?.name ?? '未选择数据集'}</strong>
                    <span className="muted mono mapping-flow-sub">
                      {selectedDataset
                        ? `${selectedDataset.externalName} · ${sourceFields.length} 个表字段`
                        : '暂无可用数据集'}
                    </span>
                  </div>
                </div>
              </div>

              <div className="mapping-scope-bar-right">
                <div className="mapping-coverage-meter">
                  <div className="mapping-coverage-bar" aria-hidden="true">
                    <div className="mapping-coverage-fill" style={{ width: `${coveragePercent}%` }} />
                  </div>
                  <span className="mapping-coverage-pill mono">
                    属性覆盖率 {coveragePercent}% ({boundCount}/{propertyRows.length || 0})
                  </span>
                </div>
                <div className="actions">
                  {editorActions}
                  {canEdit && selectedMapping ? (
                    <>
                      <Button type="button" size="sm" onClick={requestNewMapping}>
                        <Plus aria-hidden="true" size={14} />
                        新建映射
                      </Button>
                      <Button
                        type="button"
                        size="sm"
                        variant="danger"
                        onClick={() => setPendingArchive(selectedMapping)}
                      >
                        <Trash2 aria-hidden="true" size={14} />
                        作废映射
                      </Button>
                    </>
                  ) : null}
                  <Pill tone={selectedMapping?.status === 'ACTIVE' ? 'success' : 'info'}>
                    {selectedMapping?.status ?? '未映射'}
                  </Pill>
                </div>
              </div>
            </div>

            <div className="mapping-scope">
              {mappingsForSelectedObject.length > 1 ? (
                <SelectField
                  label="映射来源"
                  value={selectedMapping?.id ?? ''}
                  onChange={(event) => selectMapping(event.target.value)}
                >
                  {mappingsForSelectedObject.map((mapping) => {
                    const mappingDataset = mapping.datasetId
                      ? datasetRows.find((dataset) => dataset.id === mapping.datasetId)
                      : undefined;
                    return (
                      <option key={mapping.id} value={mapping.id}>
                        {mapping.name} · {mappingDataset?.name ?? '未知数据集'}
                      </option>
                    );
                  })}
                </SelectField>
              ) : null}
              <TextField
                label="映射名称"
                value={mappingName}
                onChange={(event) => setMappingName(event.target.value)}
                disabled={!isEditable}
              />
              <SelectField
                label="数据源"
                value={selectedDataSourceId}
                onChange={(event) => handleDataSourceChange(event.target.value)}
                disabled={!isEditable || editorMode === 'SHADOW_DRAFT'}
              >
                {dataSourceRows.map((source) => (
                  <option key={source.id} value={source.id}>
                    {source.name}
                  </option>
                ))}
              </SelectField>
              <SelectField
                label="数据集"
                value={selectedDatasetId}
                onChange={(event) => handleDatasetChange(event.target.value)}
                disabled={!isEditable || editorMode === 'SHADOW_DRAFT'}
              >
                {datasetsForSource.map((dataset) => (
                  <option key={dataset.id} value={dataset.id}>
                    {dataset.name} · {dataset.externalName}
                  </option>
                ))}
              </SelectField>
              <TextField
                label="Schema Snapshot"
                value={selectedDataset?.schemaSnapshotId ?? ''}
                readOnly
              />
            </div>
          </section>

          {validationResult ? (
            <div
              className={`mapping-validation mapping-validation-result${validationResult.valid ? ' is-valid' : ''}`}
              role={validationResult.valid ? 'status' : 'alert'}
              data-testid="mapping-validation-result"
            >
              <div className="mapping-validation-head">
                <strong className="mapping-alert-title">
                  {validationResult.valid ? (
                    <CheckCircle2 aria-hidden="true" size={15} />
                  ) : (
                    <XCircle aria-hidden="true" size={15} />
                  )}
                  {validationResult.valid ? '校验通过' : '校验未通过'}
                </strong>
                <Button type="button" size="sm" variant="ghost" onClick={() => setValidationResult(null)}>
                  <X aria-hidden="true" size={13} />
                  关闭
                </Button>
              </div>
              {validationResult.valid ? (
                <div className="muted">映射配置通过校验，可以激活或应用。</div>
              ) : (
                <ul>
                  {validationResult.errors.map((error) => (
                    <li key={error}>{error}</li>
                  ))}
                </ul>
              )}
            </div>
          ) : null}

          {isSchemaDrifted ? (
            <div className="mapping-validation is-warning" role="alert" data-testid="mapping-schema-drift">
              <strong className="mapping-alert-title">
                <AlertTriangle aria-hidden="true" size={15} />
                快照已过期
              </strong>
              <div>
                {editorMode === 'SHADOW_DRAFT'
                  ? '数据集 schema 已更新；已把草稿重基到当前快照，下方按当前快照的字段展示，未能按字段名迁移的绑定请重新选择。'
                  : `数据集 schema 已更新，${selectedMapping!.status === 'ACTIVE' ? '当前 ACTIVE 映射' : '该草稿'}仍指向旧快照（保留 ${selectedMapping!.fieldCount} 条字段映射，下方按旧快照展示）。`}
                {editorMode === 'SHADOW_DRAFT'
                  ? ''
                  : selectedMapping!.status === 'ACTIVE'
                    ? '如需修改，请通过「修改映射」重基到当前 schema；旧快照字段用于水合时会被 FUNNEL_SCHEMA_MISMATCH 拦截。'
                    : '请作废该草稿并基于当前 schema 重新创建，激活旧快照草稿会被拒绝。'}
              </div>
            </div>
          ) : null}

          {editorMode === 'SHADOW_DRAFT' && draftWarnings.length > 0 ? (
            <div className="mapping-validation is-warning" role="status">
              <strong className="mapping-alert-title">
                <AlertTriangle aria-hidden="true" size={15} />
                草稿重基警告
              </strong>
              <ul>{draftWarnings.map((warning, index) => <li key={`${warning.code}-${index}`}>{warning.message}</li>)}</ul>
            </div>
          ) : null}

          {editorMode === 'SHADOW_DRAFT' && isDirty ? (
            <div className="mapping-dirty-banner">
              <AlertTriangle aria-hidden="true" size={14} />
              <span>请先保存修改</span>
            </div>
          ) : null}

          <div className="mapping-studio-grid">
            {/* Column 1: 物理源表字段 */}
            <section className="mapping-studio-col surface-card" aria-label="物理源表字段">
              <header className="mapping-studio-col-head">
                <div>
                  <div className="mapping-studio-col-title">
                    <Database aria-hidden="true" size={14} className="is-source-icon" />
                    <h3>物理源表字段</h3>
                  </div>
                  <div className="mapping-studio-col-sub mono">
                    {selectedDataset
                      ? `${selectedDataset.externalName} · ${sourceFields.length} 字段采集`
                      : '未选择数据集'}
                  </div>
                </div>
                <span className="mapping-studio-driver-badge mono">
                  {selectedDataSource?.type ?? 'DATASET'}
                </span>
              </header>

              <div className="mapping-studio-list">
                {fieldsLoading ? (
                  <div className="workflow-empty">正在加载表字段...</div>
                ) : sourceFields.length === 0 ? (
                  <EmptyState title="暂无表字段" description="请先在数据源中完成 Schema 发现。" />
                ) : (
                  sourceFields.map((field) => {
                    const isBound = mappedSourceFieldIds.has(field.id);
                    const isOp = field.id === operationFieldId;
                    return (
                      <div
                        key={field.id}
                        className={`mapping-studio-item${isBound ? ' is-bound' : ''}${isOp ? ' is-op' : ''}`}
                      >
                        <div className="mapping-studio-item-main">
                          <div className="mapping-studio-item-name">
                            {isOp ? <span className="mapping-op-tag mono">OP</span> : null}
                            <strong className="mono">{field.code}</strong>
                          </div>
                          <div className="mapping-studio-item-sub">
                            <span className="mono">{field.dataType}</span>
                            <span> · {field.name}</span>
                          </div>
                        </div>
                        {isBound ? (
                          <span className="mapping-chip-bound">已映射</span>
                        ) : isOp ? (
                          <span className="mapping-chip-op">操作字段</span>
                        ) : (
                          <span className="mapping-chip-idle">未映射</span>
                        )}
                      </div>
                    );
                  })
                )}
              </div>

              <footer className="mapping-studio-col-foot">
                <span>从中栏选择源字段建立对齐</span>
                <span className="mono mapping-foot-ok">
                  {selectedDataset?.schemaSnapshotId ? `Snapshot · ${selectedDataset.schemaSnapshotId}` : '未就绪'}
                </span>
              </footer>
            </section>

            {/* Column 2: 映射关联管道与转换规则 */}
            <section className="mapping-studio-col mapping-field-bindings surface-card" aria-label="字段映射">
              <header className="mapping-studio-col-head">
                <div>
                  <div className="mapping-studio-col-title">
                    <GitMerge aria-hidden="true" size={14} className="is-link-icon" />
                    <h3>映射关联管道与转换规则</h3>
                  </div>
                  <div className="mapping-studio-col-sub">
                    {editorMode === 'ACTIVE_VIEW' && canEdit
                      ? '当前映射已生效为只读状态，点击上方「修改映射」解锁编辑'
                      : '语义连线 · 类型兼容校验 · 增量与多源策略'}
                  </div>
                </div>
                <span className="mapping-studio-soft-pill">
                  {editorMode === 'ACTIVE_VIEW' ? '只读预览' : '1:1 对齐'}
                </span>
              </header>

              <div className="mapping-studio-list">
                {propertiesLoading ? (
                  <div className="workflow-empty">正在加载对象属性...</div>
                ) : propertyRows.length === 0 ? (
                  <EmptyState title="暂无本体属性" description="先为该对象类型定义属性，再配置映射。" />
                ) : fieldsLoading ? (
                  <div className="workflow-empty">正在加载表字段...</div>
                ) : (
                  propertyRows.map((property) => {
                    const boundFieldId = sourcesByPropertyId[property.id] ?? '';
                    const boundField = sourceFields.find((field) => field.id === boundFieldId);
                    const match = typeMatchLabel(property.dataType, boundField?.dataType);
                    const isIdentity = selectedObjectType ? isPrimaryKeyProperty(property, selectedObjectType) : false;
                    const transformExpr = fieldSemanticsByPropertyId[property.id]?.transformExpression;
                    return (
                      <div
                        key={property.id}
                        className={`mapping-pipeline-item${boundFieldId ? ' is-bound' : ''}`}
                      >
                        <div className="mapping-pipeline-pair">
                          <Select
                            aria-label={`${property.name} 表字段`}
                            value={boundFieldId}
                            onChange={(event) => {
                              const value = event.target.value;
                              setSourcesByPropertyId((current) => ({ ...current, [property.id]: value }));
                            }}
                            disabled={!isEditable}
                          >
                            <option value="">{isIdentity ? '请选择身份键字段' : '不映射'}</option>
                            {sourceFields.map((field) => (
                              <option key={field.id} value={field.id} disabled={field.id === operationFieldId}>
                                {field.name} · {field.code} · {field.dataType}
                              </option>
                            ))}
                          </Select>
                          <ArrowRight
                            aria-hidden="true"
                            size={14}
                            className={`mapping-pipeline-arrow${boundFieldId ? ' is-bound' : ''}`}
                          />
                          <span className="mapping-pipeline-target" title={`${property.name} (${property.code})`}>
                            {property.name}
                          </span>
                        </div>

                        <div className="mapping-pipeline-meta">
                          <div className="mapping-pipeline-badges">
                            <Pill tone={match.tone}>{match.label}</Pill>
                            {transformExpr ? (
                              <span className="mapping-transform-tag mono" title={transformExpr}>
                                fn
                              </span>
                            ) : null}
                          </div>
                          <span className={`mapping-bind-status${boundFieldId ? ' is-bound' : ''}`}>
                            <span className="mapping-bind-dot" aria-hidden="true" />
                            {boundFieldId ? '已绑定' : '未绑定'}
                          </span>
                        </div>
                      </div>
                    );
                  })
                )}
              </div>

              <section className="mapping-publication-policy" aria-label="增量与多源策略">
                <div className="mapping-policy-head">
                  <span className="mapping-policy-title">
                    <SlidersHorizontal aria-hidden="true" size={13} />
                    <span>增量与多源策略</span>
                  </span>
                  <Pill tone={operationFieldId ? 'info' : 'neutral'}>
                    {operationFieldId ? '增量事件模式' : '全量快照模式'}
                  </Pill>
                </div>
                <div className="mapping-policy-grid">
                  <SelectField
                    label="操作字段"
                    value={operationFieldId}
                    onChange={(event) => setOperationFieldId(event.target.value)}
                    disabled={!isEditable}
                  >
                    <option value="">不使用（全量快照）</option>
                    {sourceFields.map((field) => (
                      <option key={field.id} value={field.id} disabled={mappedSourceFieldIds.has(field.id)}>
                        {field.name} · {field.code}
                      </option>
                    ))}
                  </SelectField>
                  <SelectField
                    label="缺失行策略"
                    value={missingRowPolicy}
                    onChange={(event) => setMissingRowPolicy(event.target.value as MappingMissingRowPolicy)}
                    disabled={!isEditable}
                  >
                    <option value="RETAIN">保留现有贡献</option>
                    <option value="DELETE_CONTRIBUTION">删除本映射贡献</option>
                  </SelectField>
                  <TextField
                    label="来源优先级"
                    type="number"
                    min={-100000}
                    max={100000}
                    value={sourcePriority}
                    onChange={(event) => setSourcePriority(Number(event.target.value || 0))}
                    disabled={!isEditable}
                  />
                  <SelectField
                    label="属性冲突策略"
                    value={conflictPolicy}
                    onChange={(event) => setConflictPolicy(event.target.value as MappingConflictPolicy)}
                    disabled={!isEditable}
                  >
                    <option value="PRIORITY">按来源优先级覆盖</option>
                    <option value="REJECT">同优先级冲突时拒绝</option>
                  </SelectField>
                </div>
              </section>
            </section>

            {/* Column 3: 目标本体概念 */}
            <section className="mapping-studio-col surface-card" aria-label="目标本体概念">
              <header className="mapping-studio-col-head">
                <div>
                  <div className="mapping-studio-col-title">
                    <Box aria-hidden="true" size={14} className="is-target-icon" />
                    <h3>目标本体概念</h3>
                  </div>
                  <div className="mapping-studio-col-sub mono">
                    {selectedObjectType.name} · {selectedObjectType.code}
                  </div>
                </div>
                <span className="mapping-studio-emerald-pill mono">
                  {boundCount}/{propertyRows.length} 已对齐
                </span>
              </header>

              <div className="mapping-studio-list">
                {propertiesLoading ? (
                  <div className="workflow-empty">正在加载对象属性...</div>
                ) : propertyRows.length === 0 ? (
                  <EmptyState title="暂无本体属性" description="先为该对象类型定义属性。" />
                ) : (
                  propertyRows.map((property) => {
                    const boundFieldId = sourcesByPropertyId[property.id] ?? '';
                    const isIdentity = selectedObjectType ? isPrimaryKeyProperty(property, selectedObjectType) : false;
                    return (
                      <div
                        key={property.id}
                        className={`mapping-studio-item${boundFieldId ? ' is-bound' : ''}`}
                      >
                        <div className="mapping-studio-item-main">
                          <div className="mapping-property-cell">
                            {isIdentity ? <span className="pill pill-info">身份键</span> : null}
                            <strong>{property.name}</strong>
                            {property.required ? <span className="mapping-required-tag">必填</span> : null}
                          </div>
                          <div className="mapping-studio-item-sub mono">
                            {[property.code, property.dataType].filter(Boolean).join(' · ')}
                          </div>
                        </div>
                        {boundFieldId ? (
                          <span className="mapping-chip-aligned">已对齐</span>
                        ) : (
                          <span className="mapping-chip-idle">待绑定</span>
                        )}
                      </div>
                    );
                  })
                )}
              </div>

              <footer className="mapping-studio-col-foot">
                <span>
                  PK 身份键: <strong className="mono">{selectedObjectType.primaryKeyProperty ?? '未配置'}</strong>
                </span>
                <span>已关联 {boundLinkCount}/{eligibleLinkTypes.length} 个 Link 拓扑</span>
              </footer>
            </section>
          </div>

          {!fieldsLoading && eligibleLinkTypes.length > 0 ? (
            <section className="mapping-relations surface-card" aria-label="关系映射">
              <div className="mapping-section-head">
                <div className="mapping-section-title-group">
                  <span className="mapping-badge-icon is-link" aria-hidden="true">
                    <Link2 size={15} />
                  </span>
                  <div>
                    <h3>关系映射</h3>
                    <span className="muted">通过引用字段建立一跳对象关系</span>
                  </div>
                </div>
                <Pill tone="neutral">DEFER</Pill>
              </div>
              <Table aria-label="关系映射表">
                <thead>
                  <tr>
                    <th>关系类型</th>
                    <th>方向</th>
                    <th>引用字段</th>
                    <th>状态</th>
                  </tr>
                </thead>
                <tbody>
                  {eligibleLinkTypes.map((linkType) => {
                    const selfLink = linkType.sourceObjectTypeId === linkType.targetObjectTypeId;
                    const automaticDirection: LinkMappingDirection = linkType.sourceObjectTypeId === selectedObjectTypeId
                      ? 'OUTGOING'
                      : 'INCOMING';
                    const relation = relationsByLinkTypeId[linkType.id] ?? {
                      sourceFieldId: '',
                      direction: automaticDirection
                    };
                    const direction = selfLink ? relation.direction : automaticDirection;
                    return (
                      <tr key={linkType.id}>
                        <td>
                          <strong>{linkType.name}</strong>
                          <div className="muted mono">{linkType.code} · {linkType.cardinality}</div>
                        </td>
                        <td>
                          {selfLink ? (
                            <Select
                              aria-label={`${linkType.name} 方向`}
                              value={direction}
                              disabled={!isEditable}
                              onChange={(event) => setRelationsByLinkTypeId((current) => ({
                                ...current,
                                [linkType.id]: {
                                  ...relation,
                                  direction: event.target.value as LinkMappingDirection
                                }
                              }))}
                            >
                              <option value="OUTGOING">出向</option>
                              <option value="INCOMING">入向</option>
                            </Select>
                          ) : (
                            <Pill tone="info">{direction === 'OUTGOING' ? '出向' : '入向'}</Pill>
                          )}
                        </td>
                        <td>
                          <div className="mapping-connector-cell">
                            <span
                              className={`mapping-connector-arrow${relation.sourceFieldId ? ' is-bound' : ''}`}
                              aria-hidden="true"
                            >
                              <ArrowRight size={13} />
                            </span>
                            <Select
                              aria-label={`${linkType.name} 引用字段`}
                              value={relation.sourceFieldId}
                              disabled={!isEditable}
                              onChange={(event) => setRelationsByLinkTypeId((current) => ({
                                ...current,
                                [linkType.id]: {
                                  sourceFieldId: event.target.value,
                                  direction
                                }
                              }))}
                            >
                              <option value="">不建立关系</option>
                              {sourceFields.map((field) => (
                                <option key={field.id} value={field.id} disabled={field.id === operationFieldId}>
                                  {field.name} · {field.code} · {field.dataType}
                                </option>
                              ))}
                            </Select>
                          </div>
                        </td>
                        <td>
                          <span className={`mapping-bind-status${relation.sourceFieldId ? ' is-bound' : ''}`}>
                            <span className="mapping-bind-dot" aria-hidden="true" />
                            {relation.sourceFieldId ? '已绑定' : '未绑定'}
                          </span>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </Table>
            </section>
          ) : null}

          {selectedMapping && mappedDataset && (
            <div className="mapping-hydration-card surface-card">
              <MappingHydrationPanel
                projectId={projectId!}
                mapping={selectedMapping}
                dataset={mappedDataset}
                dataSource={mappedDataSource}
                canRead={canReadHydration}
                canRun={canRunHydration}
              />
            </div>
          )}
        </>
      )}

      <ConfirmModal
        open={Boolean(pendingArchive)}
        tone="danger"
        icon={<AlertTriangle size={17} />}
        eyebrow="DANGER ACTION · 映射作废"
        title="作废映射"
        subtitle="作废操作不可恢复，停止注水但保留既有对象实例。"
        description={
          pendingArchive
            ? `确认作废「${pendingArchive.name}」？作废后该映射不再参与注水，已注水的对象不会被删除；当前没有恢复入口，恢复只能重新创建。`
            : undefined
        }
        warning={
          pendingArchive?.status === 'ACTIVE'
            ? '该映射当前为 ACTIVE，作废后请激活替代映射，否则该对象类型将处于未映射状态。'
            : undefined
        }
        confirmLabel="确认作废"
        isPending={archiveMapping.isPending}
        confirmDisabled={!canEdit}
        onConfirm={() => pendingArchive && archiveMapping.mutate(pendingArchive.id)}
        onClose={() => {
          if (!archiveMapping.isPending) setPendingArchive(undefined);
        }}
      />

      <ConfirmModal
        open={pendingCreateConfirm}
        tone="warning"
        icon={<GitMerge size={17} />}
        eyebrow="SEMANTIC MAPPING · 新建确认"
        title="新建映射"
        subtitle="重新开始配置会重置当前草稿工作区。"
        description="新建映射会清空当前编辑的字段与关系绑定，未保存的修改将丢失。"
        confirmLabel="继续新建"
        confirmVariant="primary"
        onConfirm={startNewMapping}
        onClose={() => setPendingCreateConfirm(false)}
      />
    </section>
  );
}

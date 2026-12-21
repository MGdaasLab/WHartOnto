import { expect, it } from 'vitest';
import type {
  CreateMappingRequest,
  DataSourceDetail,
  DataSourceSummary,
  MappingFieldRole,
  MappingHydrationRunSummary,
  MappingSummary
} from './types';

it('models data source summaries and details without engine bindings', () => {
  const source: DataSourceSummary = {
    id: 'source-1',
    projectId: 'project-1',
    name: 'DRP ERP',
    code: 'drp_erp',
    type: 'POSTGRES',
    status: 'ACTIVE',
    createdAt: '2026-07-06T00:00:00',
    updatedAt: '2026-07-06T00:00:00'
  };
  const detail: DataSourceDetail = {
    ...source,
    configVersion: 1,
    config: { host: 'db.internal', port: 5432 }
  };
  const role: MappingFieldRole = 'REFERENCE_KEY';

  expect(source.code).toBe('drp_erp');
  expect(detail.configVersion).toBe(1);
  expect(role).toBe('REFERENCE_KEY');
});

it('models direct dataset-to-ontology mapping contracts', () => {
  const mappingRequest: CreateMappingRequest = {
    name: '合同映射',
    datasetId: 'dataset-1',
    objectTypeId: 'object-2',
    schemaSnapshotId: 'snapshot-1',
    fields: [
      {
        sourceFieldId: 'dataset-field-1',
        targetPropertyId: 'property-2',
        fieldRole: 'PRIMARY_KEY'
      }
    ]
  };
  const mapping: MappingSummary = {
    id: 'mapping-2',
    projectId: 'project-1',
    datasetId: 'dataset-1',
    objectTypeId: 'object-2',
    name: '合同映射',
    status: 'ACTIVE',
    schemaSnapshotId: 'snapshot-1',
    operationFieldId: null,
    missingRowPolicy: 'RETAIN',
    sourcePriority: 0,
    conflictPolicy: 'PRIORITY',
    fieldCount: 1,
    draftExists: false,
    fields: [
      {
        id: 'field-map-2',
        sourceFieldId: 'dataset-field-1',
        targetPropertyId: 'property-2',
        fieldRole: 'PRIMARY_KEY'
      }
    ]
  };

  expect(mappingRequest.datasetId).toBe('dataset-1');
  expect(mapping.datasetId).toBe('dataset-1');
  expect(mapping.fields[0]?.sourceFieldId).toBe('dataset-field-1');
  expect(mapping.schemaSnapshotId).toBe('snapshot-1');
});

it('models direct mapping hydration runs', () => {
  const hydrationRun: MappingHydrationRunSummary = {
    id: 'hydration-1',
    mappingId: 'mapping-1',
    objectTypeId: 'object-type-1',
    datasetVersion: {
      id: 'version-1',
      projectId: 'project-1',
      datasetId: 'dataset-1',
      versionNo: 1,
      schemaSnapshotId: 'schema-1',
      status: 'HYDRATING',
      batchMode: 'FULL_SNAPSHOT',
      predecessorVersionId: null,
      watermark: { updatedAt: '2026-08-10T00:00:00Z' },
      createdAt: '2026-08-10T00:00:00Z',
      updatedAt: '2026-08-10T00:00:00Z'
    },
    latestFunnelRun: {
      id: 'funnel-1',
      projectId: 'project-1',
      datasetVersionId: 'version-1',
      mappingId: 'mapping-1',
      objectTypeId: 'object-type-1',
      ontologyVersionId: 'ontology-version-1',
      status: 'RUNNING',
      attemptNo: 2,
      readCount: 1,
      validCount: 1,
      rejectedCount: 0,
      createdCount: 0,
      updatedCount: 0,
      deletedCount: 0,
      unchangedCount: 0,
      linkCandidateCount: 0,
      linkCreatedCount: 0,
      linkDeletedCount: 0,
      linkPendingCount: 0,
      createdAt: '2026-08-10T00:00:00Z'
    }
  };

  expect(hydrationRun.datasetVersion.batchMode).toBe('FULL_SNAPSHOT');
  expect(hydrationRun.latestFunnelRun?.attemptNo).toBe(2);
});

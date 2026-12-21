import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient, keepPreviousData } from '@tanstack/react-query';
import { api, isNotFoundError } from './client';
import { suppressGlobalErrorToastMeta } from './queryClient';
import type {
  ActionTypeListParams,
  CreateAnalysisContextRequest,
  DatasetVersionSummary,
  ExecuteActionRequest,
  MappingHydrationRunSummary,
  MarkingRequest,
  MarkingRuleRequest,
  MarkingRuleUpdateRequest,
  MarkingUpdateRequest,
  MemberGrantPutRequest,
  ObjectMarkingRequest,
  SaveActionTypeRequest,
  SaveQuiverDashboardRequest
} from './types';

export function useProjects() {
  const projectsQuery = useQuery({ queryKey: ['projects'], queryFn: api.projects });
  const [selectedProjectId, setSelectedProjectId] = useState<string | undefined>();
  const projectId = selectedProjectId ?? projectsQuery.data?.[0]?.id;
  const selectedProject = useMemo(
    () => projectsQuery.data?.find((project) => project.id === projectId),
    [projectId, projectsQuery.data]
  );
  return { ...projectsQuery, projectId, selectedProject, setSelectedProjectId };
}

export function useDataSources(projectId?: string) {
  return useQuery({
    queryKey: ['data-sources', projectId],
    queryFn: () => api.dataSources(projectId!),
    enabled: Boolean(projectId)
  });
}

export function useDataSource(projectId?: string, sourceId?: string) {
  return useQuery({
    queryKey: ['data-source', projectId, sourceId],
    queryFn: () => api.dataSource(projectId!, sourceId!),
    enabled: Boolean(projectId && sourceId),
    // 详情 404 说明数据源已被删除，重试无意义；页面会静默回退空态并刷新列表。
    // 全局 toast 交给页面按 404/非 404 分流处理，避免重复提示。
    retry: (failureCount, error) => !isNotFoundError(error) && failureCount < 3,
    meta: suppressGlobalErrorToastMeta
  });
}

export function useDatasets(projectId?: string) {
  return useQuery({
    queryKey: ['datasets', projectId],
    queryFn: () => api.datasets(projectId!),
    enabled: Boolean(projectId)
  });
}

export function useFields(projectId?: string, datasetId?: string, schemaSnapshotId?: string) {
  return useQuery({
    queryKey: ['fields', projectId, datasetId, schemaSnapshotId ?? null],
    queryFn: () => api.fields(projectId!, datasetId!, schemaSnapshotId),
    enabled: Boolean(projectId && datasetId),
    // 数据集已被删除时 404 重试没有意义，其余错误保持默认重试次数。
    retry: (failureCount, error) => !isNotFoundError(error) && failureCount < 3
  });
}

export function useMappings(projectId?: string) {
  return useQuery({
    queryKey: ['ontology-mappings', projectId],
    queryFn: () => api.mappings(projectId!),
    enabled: Boolean(projectId)
  });
}

export function useMappingHydrationRuns(projectId?: string, mappingId?: string, enabled = true) {
  return useQuery({
    queryKey: ['mapping-hydration-runs', projectId, mappingId],
    queryFn: () => api.mappingHydrationRuns(projectId!, mappingId!, 20),
    enabled: Boolean(projectId && mappingId && enabled),
    refetchInterval: (query) => {
      const runs = query.state.data as MappingHydrationRunSummary[] | undefined;
      const status = runs?.[0]?.latestFunnelRun?.status;
      return status === 'PENDING' || status === 'RUNNING' ? 3000 : false;
    }
  });
}

export function useDatasetVersions(projectId?: string, datasetId?: string, enabled = true) {
  return useQuery({
    queryKey: ['dataset-versions', projectId, datasetId],
    queryFn: () => api.datasetVersions(projectId!, datasetId!),
    enabled: Boolean(projectId && datasetId && enabled),
    refetchInterval: (query) => {
      const versions = query.state.data as DatasetVersionSummary[] | undefined;
      const active = versions?.some((version) =>
        version.status === 'WRITING'
        || version.status === 'COMMITTED'
        || version.status === 'HYDRATING'
      );
      return active ? 3000 : false;
    }
  });
}

/* ===== M4 Action ===== */

export function useActionTypes(projectId?: string, params?: ActionTypeListParams) {
  return useQuery({
    queryKey: ['actionTypes', projectId, params?.q ?? '', params?.targetObjectTypeId ?? '',
      params?.enabledOnly ?? false, params?.page ?? 0, params?.size ?? 20],
    queryFn: () => api.actionTypes(projectId!, params),
    enabled: Boolean(projectId),
    placeholderData: keepPreviousData
  });
}

export function useActionRuns(projectId?: string, params?: { q?: string; page?: number; size?: number }) {
  return useQuery({
    queryKey: ['actionRuns', projectId, params?.q ?? '', params?.page ?? 0, params?.size ?? 20],
    queryFn: () => api.actionRuns(projectId!, params),
    enabled: Boolean(projectId),
    placeholderData: keepPreviousData
  });
}

export function useActionRun(projectId?: string, runId?: string) {
  return useQuery({
    queryKey: ['actionRun', projectId, runId],
    queryFn: () => api.actionRun(projectId!, runId!),
    enabled: Boolean(projectId && runId)
  });
}

export function useSaveActionType(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: SaveActionTypeRequest & { id?: string }) =>
      body.id
        ? api.updateActionType(projectId!, body.id, body)
        : api.createActionType(projectId!, body),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['actionTypes', projectId] });
    }
  });
}

export function useSetActionTypeStatus(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ typeId, status }: { typeId: string; status: 'ENABLED' | 'DISABLED' }) =>
      api.setActionTypeStatus(projectId!, typeId, status),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['actionTypes', projectId] });
    }
  });
}

export function useExecuteAction(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ typeId, ...body }: ExecuteActionRequest & { typeId: string }) =>
      api.executeAction(projectId!, typeId, body),
    onSuccess: (_data, variables) => {
      queryClient.invalidateQueries({ queryKey: ['actionRuns', projectId] });
      queryClient.invalidateQueries({ queryKey: ['actionTypes', projectId] });
      // object data may have been modified by the overlay edits
      queryClient.invalidateQueries({ queryKey: ['objects'] });
      queryClient.invalidateQueries({ queryKey: ['object'] });
      queryClient.invalidateQueries({ queryKey: ['objectSets', projectId] });
      void variables;
    }
  });
}

export function useRevertActionRun(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (runId: string) => api.revertActionRun(projectId!, runId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['actionRuns', projectId] });
      queryClient.invalidateQueries({ queryKey: ['actionRun', projectId] });
      queryClient.invalidateQueries({ queryKey: ['objects'] });
      queryClient.invalidateQueries({ queryKey: ['object'] });
    }
  });
}

export function useRetryActionSideEffect(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ runId, effectId }: { runId: string; effectId: string }) =>
      api.retryActionSideEffect(projectId!, runId, effectId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['actionRuns', projectId] });
      queryClient.invalidateQueries({ queryKey: ['actionRun', projectId] });
    }
  });
}

// ---- Quiver analysis dashboard (WHONTO-79) ----

export function useQuiverDashboards(projectId?: string) {
  return useQuery({
    queryKey: ['quiver-dashboards', projectId],
    queryFn: () => api.quiverDashboards(projectId!),
    enabled: Boolean(projectId)
  });
}

export function useSaveQuiverDashboard(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, ...body }: SaveQuiverDashboardRequest & { id?: string }) =>
      id ? api.updateQuiverDashboard(projectId!, id, body) : api.saveQuiverDashboard(projectId!, body),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['quiver-dashboards', projectId] });
    }
  });
}

export function useDeleteQuiverDashboard(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (dashboardId: string) => api.deleteQuiverDashboard(projectId!, dashboardId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['quiver-dashboards', projectId] });
    }
  });
}

export function useSendToAnalysis(projectId?: string) {
  return useMutation({
    mutationFn: (body: CreateAnalysisContextRequest) => api.createAnalysisContext(projectId!, body)
  });
}

// ---- Data permissions (WHONTO-38) ----

/** 当前用户的数据权限简档；仅要求项目成员（任意角色），供普通成员门控 UI 使用。 */
export function useDataPermissionMe(projectId?: string) {
  return useQuery({
    queryKey: ['data-permission-me', projectId],
    queryFn: () => api.dataPermissionMe(projectId!),
    enabled: Boolean(projectId)
  });
}

export function useMarkings(projectId?: string) {
  return useQuery({
    queryKey: ['data-permission-markings', projectId],
    queryFn: () => api.markings(projectId!),
    enabled: Boolean(projectId)
  });
}

export function useMarkingRules(projectId?: string) {
  return useQuery({
    queryKey: ['data-permission-marking-rules', projectId],
    queryFn: () => api.markingRules(projectId!),
    enabled: Boolean(projectId)
  });
}

export function useMemberGrants(projectId?: string) {
  return useQuery({
    queryKey: ['data-permission-members', projectId],
    queryFn: () => api.memberGrants(projectId!),
    enabled: Boolean(projectId)
  });
}

export function useMemberGrantDetail(projectId?: string, userId?: string) {
  return useQuery({
    queryKey: ['data-permission-member', projectId, userId],
    queryFn: () => api.memberGrantDetail(projectId!, userId!),
    enabled: Boolean(projectId && userId)
  });
}

export function useSaveMemberGrants(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ userId, ...body }: MemberGrantPutRequest & { userId: string }) =>
      api.saveMemberGrants(projectId!, userId, body),
    onSuccess: (_data, variables) => {
      queryClient.invalidateQueries({ queryKey: ['data-permission-members', projectId] });
      queryClient.invalidateQueries({ queryKey: ['data-permission-member', projectId, variables.userId] });
      // 授权变更会改变调用者可见的 deny 集（他人授权不影响自身，但保持写后失效一致性）
      queryClient.invalidateQueries({ queryKey: ['data-permission-me', projectId] });
    }
  });
}

export function useCreateMarking(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: MarkingRequest) => api.createMarking(projectId!, body),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['data-permission-markings', projectId] });
      // 新标记进入 me.allMarkingIds
      queryClient.invalidateQueries({ queryKey: ['data-permission-me', projectId] });
    }
  });
}

export function useUpdateMarking(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ markingId, ...body }: MarkingUpdateRequest & { markingId: string }) =>
      api.updateMarking(projectId!, markingId, body),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['data-permission-markings', projectId] });
    }
  });
}

export function useDeleteMarking(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (markingId: string) => api.deleteMarking(projectId!, markingId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['data-permission-markings', projectId] });
      // 删除会级联 clearance（若被规则/打标引用则后端 409 拒绝，不会走到这里）
      queryClient.invalidateQueries({ queryKey: ['data-permission-members', projectId] });
      queryClient.invalidateQueries({ queryKey: ['data-permission-member', projectId] });
      queryClient.invalidateQueries({ queryKey: ['data-permission-me', projectId] });
    }
  });
}

export function useCreateMarkingRule(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: MarkingRuleRequest) => api.createMarkingRule(projectId!, body),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['data-permission-marking-rules', projectId] });
    }
  });
}

export function useUpdateMarkingRule(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ ruleId, ...body }: MarkingRuleUpdateRequest & { ruleId: string }) =>
      api.updateMarkingRule(projectId!, ruleId, body),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['data-permission-marking-rules', projectId] });
    }
  });
}

export function useDeleteMarkingRule(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (ruleId: string) => api.deleteMarkingRule(projectId!, ruleId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['data-permission-marking-rules', projectId] });
    }
  });
}

export function useBackfillRule(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (ruleId: string) => api.backfillMarkingRule(projectId!, ruleId),
    onSuccess: () => {
      // 回填会改变对象行的标记归属，可能影响行可见性与列表结果
      queryClient.invalidateQueries({ queryKey: ['objects'] });
      queryClient.invalidateQueries({ queryKey: ['object'] });
    }
  });
}

export function useApplyMarkings(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: ObjectMarkingRequest) => api.applyObjectMarkings(projectId!, body),
    onSuccess: () => {
      // 手动打标改变对象行的标记归属，可能影响行可见性与列表结果
      queryClient.invalidateQueries({ queryKey: ['objects'] });
      queryClient.invalidateQueries({ queryKey: ['object'] });
    }
  });
}

export function useRemoveMarkings(projectId?: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: ObjectMarkingRequest) => api.removeObjectMarkings(projectId!, body),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['objects'] });
      queryClient.invalidateQueries({ queryKey: ['object'] });
    }
  });
}

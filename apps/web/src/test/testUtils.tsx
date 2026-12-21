import { QueryClientProvider } from '@tanstack/react-query';
import { ReactElement } from 'react';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { render } from '@testing-library/react';
import { createAppQueryClient } from '../api/queryClient';
import { ToastProvider } from '../components/ui';
import type { ProjectAccess, ProjectPermission } from '../api/types';

export const adminPermissions: ProjectPermission[] = [
  'PROJECT_READ',
  'AI_CONFIG_READ',
  'AI_CONFIG_MANAGE',
  'MEMBER_READ',
  'MEMBER_MANAGE',
  'AUDIT_READ',
  'ONTOLOGY_READ',
  'ONTOLOGY_EDIT',
  'ONTOLOGY_BRANCH_WRITE',
  'ONTOLOGY_PROPOSAL_SUBMIT',
  'ONTOLOGY_PROPOSAL_REVIEW',
  'ONTOLOGY_PUBLISH',
  'OBJECT_EXPLORE',
  'ANALYTICS_READ',
  'INTEGRATION_READ',
  'INTEGRATION_MANAGE',
  'MAPPING_EDIT',
  'HYDRATION_RUN'
];

export const readOnlyPermissions: ProjectPermission[] = [
  'PROJECT_READ',
  'AI_CONFIG_READ',
  'MEMBER_READ',
  'ONTOLOGY_READ',
  'AI_CONFIG_READ'
];

export function projectAccess(overrides: Partial<ProjectAccess> = {}): ProjectAccess {
  return {
    id: 'p1',
    code: 'general-ops',
    name: '通用经营项目',
    status: 'ACTIVE',
    role: 'PROJECT_ADMIN',
    permissions: adminPermissions,
    ...overrides
  };
}

export function renderWithProviders(
  element: ReactElement,
  options: { initialEntries?: string[] } = {}
) {
  const queryClient = createAppQueryClient({
    // retry: false 覆盖默认重试；retryDelay: 0 让显式配置了 retry 谓词的 query（如详情/字段查询）
    // 在测试中按谓词快速重试，不等待生产用的指数退避。
    queries: { retry: false, retryDelay: 0 },
    mutations: { retry: false }
  });
  const router = createMemoryRouter(
    [{ path: '*', element }],
    { initialEntries: options.initialEntries ?? ['/'] }
  );

  return render(
    <ToastProvider>
      <QueryClientProvider client={queryClient}>
        <RouterProvider router={router} />
      </QueryClientProvider>
    </ToastProvider>
  );
}

export function apiResponse<T>(data: T) {
  return new Response(JSON.stringify({ success: true, data, timestamp: '2026-07-02T00:00:00' }), {
    status: 200,
    headers: { 'Content-Type': 'application/json' }
  });
}

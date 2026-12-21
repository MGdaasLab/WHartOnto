import { useState } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ProjectSettingsPage } from './ProjectSettingsPage';
import { apiResponse, projectAccess, readOnlyPermissions, renderWithProviders } from '../test/testUtils';

describe('ProjectSettingsPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('updates project details for project admins', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/projects/p1') && init?.method === 'PATCH') {
        return apiResponse({ id: 'p1', code: 'general-next', name: '经营项目设置', description: '更新后的描述', status: 'ACTIVE' });
      }
      if (url.endsWith('/projects') && !init?.method) {
        return apiResponse([projectAccess({ code: 'general-next', name: '经营项目设置', description: '更新后的描述' })]);
      }
      return apiResponse(null);
    }));

    const onProjectsChanged = vi.fn();
    renderWithProviders(
      <ProjectSettingsPage
        project={projectAccess()}
        projectId="p1"
        permissions={projectAccess().permissions}
        onProjectsChanged={onProjectsChanged}
        onProjectDeleted={vi.fn()}
      />
    );

    await userEvent.clear(screen.getByLabelText('项目名称'));
    await userEvent.type(screen.getByLabelText('项目名称'), '经营项目设置');
    await userEvent.clear(screen.getByLabelText('项目编码'));
    await userEvent.type(screen.getByLabelText('项目编码'), 'general-next');
    await userEvent.clear(screen.getByLabelText('项目描述'));
    await userEvent.type(screen.getByLabelText('项目描述'), '更新后的描述');
    await userEvent.click(screen.getByRole('button', { name: '保存设置' }));

    await waitFor(() => {
      expect(calls.some((call) => call.url.endsWith('/projects/p1') && call.init?.method === 'PATCH')).toBe(true);
    });
    expect(JSON.parse(String(calls.find((call) => call.init?.method === 'PATCH')?.init?.body))).toMatchObject({
      code: 'general-next',
      name: '经营项目设置',
      description: '更新后的描述'
    });
    await waitFor(() => {
      expect(onProjectsChanged).toHaveBeenCalledWith(
        [expect.objectContaining({ id: 'p1', name: '经营项目设置' })],
        'p1'
      );
    });
  });

  it('requires confirmation before soft delete', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/projects/p1') && init?.method === 'DELETE') {
        return apiResponse(null);
      }
      if (url.endsWith('/projects') && !init?.method) {
        return apiResponse([projectAccess({ id: 'p2', code: 'next', name: '备用项目' })]);
      }
      return apiResponse(null);
    }));

    const onProjectDeleted = vi.fn();
    renderWithProviders(
      <ProjectSettingsPage
        project={projectAccess()}
        projectId="p1"
        permissions={projectAccess().permissions}
        onProjectsChanged={vi.fn()}
        onProjectDeleted={onProjectDeleted}
      />
    );

    await userEvent.click(screen.getByRole('button', { name: '删除项目' }));
    expect(screen.getByRole('dialog', { name: '删除项目' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '确认删除' })).toBeDisabled();

    await userEvent.type(screen.getByLabelText('输入项目名称确认'), '通用经营项目');
    await userEvent.click(screen.getByRole('button', { name: '确认删除' }));

    await waitFor(() => {
      expect(calls.some((call) => call.url.endsWith('/projects/p1') && call.init?.method === 'DELETE')).toBe(true);
    });
    await waitFor(() => {
      expect(onProjectDeleted).toHaveBeenCalledWith([expect.objectContaining({ id: 'p2' })]);
    });
  });

  it('disables edit and delete controls for non-admin project users', () => {
    renderWithProviders(
      <ProjectSettingsPage
        project={projectAccess({ role: 'VIEWER', permissions: readOnlyPermissions })}
        projectId="p1"
        permissions={readOnlyPermissions}
        onProjectsChanged={vi.fn()}
        onProjectDeleted={vi.fn()}
      />
    );

    expect(screen.getByRole('button', { name: '保存设置' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '删除项目' })).toBeDisabled();
    expect(screen.getByText(/仅支持查看基础设置/)).toBeInTheDocument();
  });

  it('shows unsaved badge and allows resetting edits before saving', async () => {
    renderWithProviders(
      <ProjectSettingsPage
        project={projectAccess()}
        projectId="p1"
        permissions={projectAccess().permissions}
        onProjectsChanged={vi.fn()}
        onProjectDeleted={vi.fn()}
      />
    );

    await userEvent.type(screen.getByLabelText('项目名称'), '变更');
    expect(screen.getByText('有未保存修改')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '还原修改' }));
    expect(screen.queryByText('有未保存修改')).not.toBeInTheDocument();
    expect(screen.getByLabelText('项目名称')).toHaveValue('通用经营项目');
  });

  it('blocks delete confirmation when project management permission is revoked while the dialog is open', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      return apiResponse(null);
    }));

    let revokePermission = () => {};
    function RevokableProjectSettingsPage() {
      const [permissions, setPermissions] = useState(projectAccess().permissions);
      revokePermission = () => setPermissions(readOnlyPermissions);

      return (
        <ProjectSettingsPage
          project={projectAccess()}
          projectId="p1"
          permissions={permissions}
          onProjectsChanged={vi.fn()}
          onProjectDeleted={vi.fn()}
        />
      );
    }

    renderWithProviders(<RevokableProjectSettingsPage />);

    await userEvent.click(screen.getByRole('button', { name: '删除项目' }));
    await userEvent.type(screen.getByLabelText('输入项目名称确认'), '通用经营项目');
    expect(screen.getByRole('button', { name: '确认删除' })).toBeEnabled();

    act(() => {
      revokePermission();
    });

    const confirmButton = screen.getByRole('button', { name: '确认删除' });
    expect(confirmButton).toBeDisabled();
    confirmButton.removeAttribute('disabled');
    await userEvent.click(confirmButton);

    expect(calls.some((call) => call.url.endsWith('/projects/p1') && call.init?.method === 'DELETE')).toBe(false);
  });
});

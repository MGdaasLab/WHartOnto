import { FormEvent, useEffect, useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { Activity, AlertTriangle, Code2, RotateCcw, Save, Settings, ShieldCheck } from 'lucide-react';
import { api } from '../api/client';
import { hasPermission } from '../api/permissions';
import type { ProjectAccess, ProjectPermission, UpdateProjectRequest } from '../api/types';
import { Button, ConfirmModal, EmptyState, TextAreaField, TextField, showErrorToast } from '../components/ui';

export function ProjectSettingsPage({
  project,
  projectId,
  permissions,
  onProjectsChanged,
  onProjectDeleted
}: {
  project?: ProjectAccess;
  projectId?: string;
  permissions?: ProjectPermission[];
  onProjectsChanged: (projects: ProjectAccess[], preferredProjectId?: string) => void;
  onProjectDeleted: (projects: ProjectAccess[]) => void;
}) {
  const canManageProject = hasPermission(permissions, 'MEMBER_MANAGE');
  const [name, setName] = useState('');
  const [code, setCode] = useState('');
  const [description, setDescription] = useState('');
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [deleteConfirm, setDeleteConfirm] = useState('');

  useEffect(() => {
    setName(project?.name ?? '');
    setCode(project?.code ?? '');
    setDescription(project?.description ?? '');
    setDeleteConfirm('');
  }, [project?.id, project?.name, project?.code, project?.description]);

  const updateProject = useMutation({
    mutationFn: async (body: UpdateProjectRequest) => {
      const updated = await api.updateProject(projectId!, body);
      const projects = await api.projects();
      return { updated, projects };
    },
    onSuccess: ({ updated, projects }) => {
      onProjectsChanged(projects, updated.id);
    }
  });

  const deleteProject = useMutation({
    mutationFn: async () => {
      await api.deleteProject(projectId!);
      return api.projects();
    },
    onSuccess: (projects) => {
      setDeleteOpen(false);
      setDeleteConfirm('');
      onProjectDeleted(projects);
    }
  });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const body: UpdateProjectRequest = {
      code: code.trim(),
      name: name.trim(),
      description: description.trim() || undefined
    };
    if (!body.name || !body.code) {
      showErrorToast('项目名称和项目编码不能为空');
      return;
    }
    updateProject.mutate(body);
  }

  function confirmDeleteProject() {
    if (!canManageProject || deleteConfirm !== project?.name || deleteProject.isPending) {
      return;
    }
    deleteProject.mutate();
  }

  if (!project || !projectId) {
    return (
      <section className="page-stack">
        <EmptyState title="暂无项目" description="请先创建或选择一个项目。" />
      </section>
    );
  }

  const deleteConfirmDisabled = !canManageProject || deleteConfirm !== project.name || deleteProject.isPending;
  const isDirty = (
    name !== (project.name ?? '')
    || code !== (project.code ?? '')
    || description !== (project.description ?? '')
  );

  function resetDraft() {
    setName(project?.name ?? '');
    setCode(project?.code ?? '');
    setDescription(project?.description ?? '');
  }

  return (
    <section className="project-settings-page page-stack admin-studio-page">
      <div className="admin-hero surface-card">
        <div className="admin-hero-glow" aria-hidden="true" />
        <div className="admin-hero-copy">
          <span className="admin-hero-badge mono">
            <Settings size={12} aria-hidden="true" />
            PROJECT WORKSPACE · 基础设置与生命周期
          </span>
          <h2>项目基础信息与安全边界</h2>
          <p>维护项目名称、编码与描述，统一同步顶部项目切换器与全局审计归属。</p>
          <div className="project-hero-meta mono">
            <span className="project-meta-pill">
              <Code2 size={12} aria-hidden="true" />
              编码：{project.code}
            </span>
            <span className="project-meta-pill">
              <ShieldCheck size={12} aria-hidden="true" />
              角色：{project.role}
            </span>
            <span className="project-meta-pill is-status">
              <Activity size={12} aria-hidden="true" />
              状态：{project.status}
            </span>
          </div>
        </div>
        {isDirty && (
          <div className="admin-hero-actions">
            <span className="pill pill-warn mono">有未保存修改</span>
          </div>
        )}
      </div>

      {!canManageProject && (
        <div className="ai-provider-notice" role="status">
          当前项目角色仅支持查看基础设置，需 MEMBER_MANAGE 权限才能修改项目配置或执行删除。
        </div>
      )}

      <div className="project-settings-flow">
        <section className="surface-card project-settings-panel">
          <div className="project-panel-head">
            <div>
              <span className="ai-provider-card-kicker mono">GENERAL METADATA · 项目标识与元数据</span>
              <h3>基础信息</h3>
              <span className="muted small">影响顶部项目选择器、面包屑导航与审计记录归属</span>
            </div>
          </div>

          <form id="project-settings-form" className="project-settings-form form-grid" onSubmit={submit}>
            <TextField
              label="项目名称"
              value={name}
              onChange={(event) => setName(event.target.value)}
              disabled={!canManageProject}
              required
            />
            <TextField
              label="项目编码"
              value={code}
              onChange={(event) => setCode(event.target.value)}
              disabled={!canManageProject}
              required
            />
            <TextAreaField
              label="项目描述"
              value={description}
              onChange={(event) => setDescription(event.target.value)}
              disabled={!canManageProject}
            />
          </form>

          <div className="project-panel-footer">
            <span className="muted small">
              {isDirty ? '存在未保存修改，点击右侧「保存设置」立即生效。' : '修改项目名称或编码将实时同步项目切换器。'}
            </span>
            <div className="project-panel-actions">
              {isDirty && canManageProject && (
                <Button variant="ghost" type="button" onClick={resetDraft}>
                  <RotateCcw size={13} aria-hidden="true" />
                  还原修改
                </Button>
              )}
              <Button
                variant="primary"
                type="submit"
                form="project-settings-form"
                disabled={!canManageProject || updateProject.isPending}
              >
                <Save size={14} aria-hidden="true" />
                {updateProject.isPending ? '保存中...' : '保存设置'}
              </Button>
            </div>
          </div>
        </section>

        <section className="surface-card project-danger-strip">
          <div className="project-danger-info">
            <span className="project-danger-kicker mono">
              <AlertTriangle size={12} aria-hidden="true" />
              DANGER ZONE · 生命周期管理
            </span>
            <h3>删除当前项目</h3>
            <p className="muted">
              软删除后，项目本体、成员、审计与数据源配置将保留在底层存储中，但常规工作区入口与切换列表不再展示该项目。
            </p>
          </div>
          <div className="project-danger-actions">
            <Button
              variant="danger"
              type="button"
              onClick={() => setDeleteOpen(true)}
              disabled={!canManageProject || deleteProject.isPending}
            >
              删除项目
            </Button>
          </div>
        </section>
      </div>

      <ConfirmModal
        open={deleteOpen}
        tone="danger"
        icon={<AlertTriangle size={17} />}
        eyebrow="DANGER ZONE · 生命周期管理"
        title="删除项目"
        subtitle="软删除后，项目本体、成员、审计与数据源将保留在底层存储，但从工作区隐藏。"
        description={`请输入项目名称「${project.name}」确认删除。`}
        confirmLabel={deleteProject.isPending ? '删除中...' : '确认删除'}
        isPending={deleteProject.isPending}
        confirmDisabled={deleteConfirmDisabled}
        onConfirm={confirmDeleteProject}
        onClose={() => setDeleteOpen(false)}
      >
        <TextField label="输入项目名称确认" value={deleteConfirm} onChange={(event) => setDeleteConfirm(event.target.value)} />
      </ConfirmModal>
    </section>
  );
}

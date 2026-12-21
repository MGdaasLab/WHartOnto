import { Navigate, Route, Routes, useNavigate } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, AUTH_SESSION_INVALID_EVENT } from './api/client';
import { AppShell } from './components/shell';
import { FolderPlus } from 'lucide-react';
import { Button, Modal, TextAreaField, TextField } from './components/ui';
import { HomePage } from './pages/HomePage';
import { OntologyPage } from './pages/OntologyPage';
import { MembersPage } from './pages/MembersPage';
import { MenuPage } from './pages/MenuPage';
import { AuditPage } from './pages/AuditPage';
import { DataSourcesPage } from './pages/DataSourcesPage';
import { MappingPage } from './pages/MappingPage';
import { LoginPage } from './pages/LoginPage';
import { OAuthConsentPage } from './pages/OAuthConsentPage';
import { SystemUsersPage } from './pages/SystemUsersPage';
import { OAuthClientsPage } from './pages/OAuthClientsPage';
import { AiProviderConfigPage } from './pages/AiProviderConfigPage';
import { AiWorkbenchPage } from './pages/AiWorkbenchPage';
import { ProfilePage } from './pages/ProfilePage';
import { ProjectSettingsPage } from './pages/ProjectSettingsPage';
import { ObjectExplorerPage } from './pages/ObjectExplorerPage';
import { QuiverPage } from './pages/quiver/QuiverPage';
import { ActionTypesPage } from './pages/ActionTypesPage';
import { ActionRunDetailPage } from './pages/ActionRunDetailPage';
import { DataPermissionsPage } from './pages/DataPermissionsPage';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { hasPermission } from './api/permissions';
import type { MeResponse, ProjectAccess, UserSummary } from './api/types';
import { suppressGlobalErrorToastMeta } from './api/queryClient';
import { UnsavedChangesProvider, useGuardedAction } from './navigation/UnsavedChangesGuard';

const SELECTED_PROJECT_KEY = 'whartonto.selectedProjectId';

function getStoredSelectedProjectId() {
  if (typeof localStorage === 'undefined') return undefined;
  return localStorage.getItem(SELECTED_PROJECT_KEY) ?? undefined;
}

function setStoredSelectedProjectId(projectId?: string) {
  if (typeof localStorage === 'undefined') return;
  if (projectId) {
    localStorage.setItem(SELECTED_PROJECT_KEY, projectId);
  } else {
    localStorage.removeItem(SELECTED_PROJECT_KEY);
  }
}

export function App() {
  return (
    <UnsavedChangesProvider>
      <AppContent />
    </UnsavedChangesProvider>
  );
}

function AppContent() {
  const navigate = useNavigate();
  const requestGuardedAction = useGuardedAction();
  const queryClient = useQueryClient();
  const [session, setSession] = useState<MeResponse>();
  const [sessionInvalidated, setSessionInvalidated] = useState(false);
  const [selectedProjectId, setSelectedProjectId] = useState<string | undefined>(getStoredSelectedProjectId);
  const [isCreateProjectOpen, setCreateProjectOpen] = useState(false);

  function clearLocalSession() {
    setSessionInvalidated(true);
    setSession(undefined);
    setSelectedProjectId(undefined);
    setStoredSelectedProjectId(undefined);
    queryClient.clear();
  }

  useEffect(() => {
    const handleInvalidSession = () => clearLocalSession();
    window.addEventListener(AUTH_SESSION_INVALID_EVENT, handleInvalidSession);
    return () =>
      window.removeEventListener(AUTH_SESSION_INVALID_EVENT, handleInvalidSession);
  }, [queryClient]);

  const meQuery = useQuery({
    queryKey: ['me'],
    queryFn: api.me,
    enabled: !session && !sessionInvalidated,
    retry: false,
    meta: suppressGlobalErrorToastMeta
  });
  const activeSession = sessionInvalidated
    ? undefined
    : session ?? (meQuery.isSuccess ? meQuery.data : undefined);
  const projects = activeSession?.projects ?? [];
  // 把会话里的系统角色透传给外壳，用于顶栏用户卡展示角色名
  const currentUser = activeSession ? { ...activeSession.user, systemRole: activeSession.systemRole } : undefined;
  const systemPermissions = activeSession?.systemPermissions ?? [];
  const projectId = selectedProjectId && projects.some((project) => project.id === selectedProjectId)
    ? selectedProjectId
    : projects[0]?.id;
  const selectedProject = useMemo(
    () => projects.find((project) => project.id === projectId),
    [projectId, projects]
  );
  const canReadAiProviderConfig = hasPermission(selectedProject?.permissions, 'AI_CONFIG_READ');
  const menuQuery = useQuery({
    queryKey: ['system-menu-items'],
    queryFn: api.systemMenuItems,
    enabled: Boolean(activeSession)
  });
  const createProject = useMutation({
    mutationFn: async (body: { code: string; name: string; description?: string }) => {
      const project = await api.createProject(body);
      const refreshedProjects = await api.projects();
      return { project, projects: refreshedProjects };
    },
    onSuccess: ({ project, projects }) => {
      setSession((current) => (current ? { ...current, projects } : current));
      queryClient.setQueryData<MeResponse>(['me'], (current) => (current ? { ...current, projects } : current));
      setSelectedProjectId(project.id);
      setStoredSelectedProjectId(project.id);
      setCreateProjectOpen(false);
      void api.switchProject(project.id).catch(() => undefined);
    }
  });

  useEffect(() => {
    if (!projects.length || !projectId) return;
    if (selectedProjectId !== projectId) {
      setSelectedProjectId(projectId);
    }
    setStoredSelectedProjectId(projectId);
  }, [projectId, projects.length, selectedProjectId]);

  useEffect(() => {
    if (!session && meQuery.isError) {
      setStoredSelectedProjectId(undefined);
    }
  }, [session, meQuery.isError]);

  if (!activeSession) {
    if (!sessionInvalidated && meQuery.isPending) {
      return <div className="boot">正在加载登录态...</div>;
    }
    // OAuth 授权同意页:登录后停留在同一路径继续授权
    const isOAuthConsent = window.location.pathname.startsWith('/oauth/consent');
    return (
      <LoginPage
        onAuthenticated={(nextSession) => {
          setSessionInvalidated(false);
          setSession(nextSession);
          queryClient.setQueryData(['me'], nextSession);
        }}
        variant={isOAuthConsent ? 'oauth-consent' : undefined}
      />
    );
  }

  // OAuth consent 页面不需要项目上下文,登录后在此渲染
  if (window.location.pathname.startsWith('/oauth/consent')) {
    return <OAuthConsentPage />;
  }

  function syncProjects(nextProjects: ProjectAccess[], preferredProjectId?: string) {
    const nextProjectId = preferredProjectId && nextProjects.some((project) => project.id === preferredProjectId)
      ? preferredProjectId
      : nextProjects[0]?.id;
    setSession((current) => (current ? { ...current, projects: nextProjects } : current));
    queryClient.setQueryData<MeResponse>(['me'], (current) => (current ? { ...current, projects: nextProjects } : current));
    setSelectedProjectId(nextProjectId);
    setStoredSelectedProjectId(nextProjectId);
    if (nextProjectId) {
      void api.switchProject(nextProjectId).catch(() => undefined);
    }
  }

  function handleProjectDeleted(nextProjects: ProjectAccess[]) {
    syncProjects(nextProjects);
    navigate('/');
  }

  function handleProjectChange(projectId: string) {
    requestGuardedAction('切换项目', () => {
      setSelectedProjectId(projectId);
      setStoredSelectedProjectId(projectId);
      void api.switchProject(projectId).catch(() => undefined);
    });
  }

  async function logout() {
    try {
      await api.logoutSession();
    } catch {
      // The server session may already be invalid; the local state is cleared regardless.
    } finally {
      clearLocalSession();
    }
  }

  function requestLogout() {
    requestGuardedAction('退出登录', () => {
      void logout();
    });
  }

  function openProfile() {
    navigate('/profile');
  }

  function updateCurrentUser(user: UserSummary) {
    setSession((current) => (current ? { ...current, user } : current));
    queryClient.setQueryData<MeResponse>(['me'], (current) => (current ? { ...current, user } : current));
  }

  function handlePasswordChanged() {
    void logout();
  }

  return (
    <>
      <Routes>
        <Route
          element={
            <AppShell
              projects={projects}
              selectedProjectId={projectId}
              selectedProject={selectedProject}
              currentUser={currentUser}
              systemPermissions={systemPermissions}
              menuItems={menuQuery.data ?? []}
              onProjectChange={handleProjectChange}
              onCreateProject={() => setCreateProjectOpen(true)}
              onOpenProfile={openProfile}
              onLogout={requestLogout}
            />
          }
        >
          <Route index element={<HomePage projectId={projectId} />} />
          <Route path="ontology" element={<OntologyPage projectId={projectId} permissions={selectedProject?.permissions} />} />
          <Route path="members" element={<MembersPage projectId={projectId} permissions={selectedProject?.permissions} />} />
          <Route path="menu" element={<Navigate to="/system/menu" replace />} />
          <Route path="audit" element={<AuditPage projectId={projectId} />} />
          <Route path="data-sources" element={<DataSourcesPage projectId={projectId} permissions={selectedProject?.permissions} />} />
          <Route path="mapping" element={<MappingPage projectId={projectId} permissions={selectedProject?.permissions} />} />
          <Route
            path="project-settings"
            element={
              <ProjectSettingsPage
                projectId={projectId}
                project={selectedProject}
                permissions={selectedProject?.permissions}
                onProjectsChanged={syncProjects}
                onProjectDeleted={handleProjectDeleted}
              />
            }
          />
          <Route path="object-sets" element={<ObjectExplorerPage projectId={projectId} permissions={selectedProject?.permissions} />} />
          <Route path="quiver" element={<QuiverPage projectId={projectId} permissions={selectedProject?.permissions} />} />
          <Route path="action-types" element={<ActionTypesPage projectId={projectId} permissions={selectedProject?.permissions} />} />
          <Route path="data-permissions" element={<DataPermissionsPage projectId={projectId} permissions={selectedProject?.permissions} />} />
          <Route path="action-runs/:runId" element={<ActionRunDetailPage projectId={projectId} permissions={selectedProject?.permissions} />} />
          <Route path="ai" element={<Navigate to={canReadAiProviderConfig ? '/ai/providers' : '/'} replace />} />
          <Route path="ai/workbench" element={<AiWorkbenchPage projectId={projectId} permissions={selectedProject?.permissions} />} />
          <Route
            path="ai/providers"
            element={
              canReadAiProviderConfig
                ? <AiProviderConfigPage projectId={projectId} permissions={selectedProject?.permissions} />
                : <Navigate to="/" replace />
            }
          />
          <Route
            path="profile"
            element={
              <ProfilePage
                currentUser={currentUser}
                onProfileUpdated={updateCurrentUser}
                onPasswordChanged={handlePasswordChanged}
              />
            }
          />
          <Route
            path="profile/security"
            element={
              <ProfilePage
                currentUser={currentUser}
                onProfileUpdated={updateCurrentUser}
                onPasswordChanged={handlePasswordChanged}
              />
            }
          />
          <Route
            path="profile/tokens"
            element={
              <ProfilePage
                currentUser={currentUser}
                onProfileUpdated={updateCurrentUser}
                onPasswordChanged={handlePasswordChanged}
              />
            }
          />
          <Route path="system/users" element={<SystemUsersPage />} />
          <Route path="system/menu" element={<MenuPage systemPermissions={systemPermissions} />} />
          <Route
            path="system/oauth-clients"
            element={
              systemPermissions.includes('SYSTEM_OAUTH_CLIENT_READ')
                ? <OAuthClientsPage />
                : <Navigate to="/" replace />
            }
          />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Route>
      </Routes>
      <CreateProjectModal
        open={isCreateProjectOpen}
        isSubmitting={createProject.isPending}
        onClose={() => setCreateProjectOpen(false)}
        onSubmit={(body) => createProject.mutate(body)}
      />
    </>
  );
}

function CreateProjectModal({
  open,
  isSubmitting,
  onClose,
  onSubmit
}: {
  open: boolean;
  isSubmitting: boolean;
  onClose: () => void;
  onSubmit: (body: { code: string; name: string; description?: string }) => void;
}) {
  const [name, setName] = useState('');
  const [code, setCode] = useState('');
  const [description, setDescription] = useState('');

  useEffect(() => {
    if (!open) return;
    setName('');
    setCode('');
    setDescription('');
  }, [open]);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    onSubmit({
      name: name.trim(),
      code: code.trim(),
      description: description.trim() || undefined
    });
  }

  return (
    <Modal
      open={open}
      size="sm"
      icon={<FolderPlus size={17} />}
      eyebrow="WORKSPACE · 项目创建"
      title="新建项目"
      subtitle="创建独立的本体研发与数据接入隔离工作区。"
      onClose={onClose}
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={isSubmitting}>取消</Button>
          <Button variant="primary" type="submit" form="create-project-form" disabled={isSubmitting}>
            {isSubmitting ? '创建中...' : '创建项目'}
          </Button>
        </>
      }
    >
      <form id="create-project-form" className="form-grid" onSubmit={submit}>
        <TextField label="项目名称" value={name} onChange={(event) => setName(event.target.value)} required />
        <TextField label="项目编码" value={code} onChange={(event) => setCode(event.target.value)} required />
        <TextAreaField label="项目描述" value={description} onChange={(event) => setDescription(event.target.value)} />
      </form>
    </Modal>
  );
}

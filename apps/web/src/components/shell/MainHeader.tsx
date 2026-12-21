import { Sparkles } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import type { ProjectAccess, SystemRole, UserSummary } from '../../api/types';
import { BrandMark } from '../BrandMark';
import { ProjectPicker } from './ProjectPicker';
import { ThemeToggle } from './ThemeToggle';
import { UserMenu } from './UserMenu';

export const SYSTEM_ROLE_LABELS: Record<SystemRole, string> = {
  SYSTEM_ADMIN: '平台管理员',
  SYSTEM_AUDITOR: '系统审计员',
  USER: '普通用户'
};

export function MainHeader({
  title,
  projects,
  selectedProjectId,
  currentUser,
  onProjectChange,
  onCreateProject,
  onOpenProfile,
  onLogout
}: {
  /** 路由对应的页面名；仅作屏幕阅读器的页面标题，顶栏不再视觉展示 */
  title: string;
  projects: ProjectAccess[];
  selectedProjectId?: string;
  currentUser?: UserSummary;
  onProjectChange: (projectId: string) => void;
  onCreateProject: () => void;
  onOpenProfile: () => void;
  onLogout: () => void;
}) {
  const navigate = useNavigate();

  return (
    <header className="main-header">
      <h1 className="sr-only">{title}</h1>
      <div className="header-left">
        <div className="header-brand">
          <span className="header-brand-mark"><BrandMark title="WHartOnto" /></span>
          <div className="header-brand-copy">
            <div className="header-brand-name">
              WHartOnto
              <span className="version-badge">v0.1.0</span>
            </div>
            <p>企业级智能业务本体平台</p>
          </div>
        </div>
        <span className="header-divider" aria-hidden="true" />
        <div className="header-title">
          <ProjectPicker
            projects={projects}
            selectedProjectId={selectedProjectId}
            onProjectChange={onProjectChange}
            onCreateProject={onCreateProject}
          />
        </div>
      </div>

      <button type="button" className="header-search" onClick={() => navigate('/ontology')} title="全局搜索（即将上线，先前往本体建模）">
        <Sparkles aria-hidden="true" size={14} className="header-search-icon" />
        <span className="header-search-text">搜索实体、关系、Action 或规则...</span>
        <kbd className="header-search-kbd">⌘K</kbd>
      </button>

      <div className="main-header-actions">
        <ThemeToggle />
        <UserMenu user={currentUser} onOpenProfile={onOpenProfile} onLogout={onLogout} />
      </div>
    </header>
  );
}

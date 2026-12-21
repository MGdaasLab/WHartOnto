import { useQuery } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import { ArrowRight, Boxes, FileUp, GitPullRequest, Users } from 'lucide-react';
import { api } from '../api/client';
import { Button, EmptyState } from '../components/ui';

export function HomePage({ projectId }: { projectId?: string }) {
  const navigate = useNavigate();
  const objectTypes = useQuery({ queryKey: ['object-types', projectId], queryFn: () => api.objectTypes(projectId!), enabled: Boolean(projectId) });
  const members = useQuery({ queryKey: ['members', projectId], queryFn: () => api.members(projectId!), enabled: Boolean(projectId) });
  const proposals = useQuery({ queryKey: ['proposals', projectId], queryFn: () => api.proposals(projectId!), enabled: Boolean(projectId) });
  const submittedCount = (proposals.data ?? []).filter((proposal) => proposal.status === 'SUBMITTED').length;

  return (
    <section className="page-stack home-page">
      <div className="home-hero">
        <div className="home-hero-copy">
          <span className="home-hero-badge">
            <span className="status-dot" aria-hidden="true" />
            当前项目工作区
          </span>
          <h1>企业级业务语义中枢与建模底座</h1>
          <p>统一管理对象类型、语义关联与属性约束，通过分支 / 提交 / 提案流程安全发布本体版本。</p>
        </div>
        <div className="home-hero-actions">
          <Button variant="secondary" onClick={() => navigate('/ontology')}>
            <Boxes aria-hidden="true" size={16} /> 进入画布建模
          </Button>
          <Button variant="primary" onClick={() => navigate('/ontology')}>
            新建本体实体 <ArrowRight aria-hidden="true" size={16} />
          </Button>
        </div>
      </div>

      <div className="stats-grid">
        <StatCard icon={<Boxes aria-hidden="true" size={16} />} tone="object" label="对象类型" value={objectTypes.data?.length ?? 0} change="当前项目" />
        <StatCard icon={<Users aria-hidden="true" size={16} />} tone="action" label="项目成员" value={members.data?.length ?? 0} change="已授权成员" />
        <StatCard icon={<FileUp aria-hidden="true" size={16} />} tone="event" label="提案数量" value={proposals.data?.length ?? 0} change="草稿与审批" />
        <StatCard icon={<GitPullRequest aria-hidden="true" size={16} />} tone="rule" label="待审批提案" value={submittedCount} change={submittedCount ? '需要处理' : '暂无待办'} toneClass={submittedCount ? 'negative' : undefined} />
      </div>

      <div className="dashboard-grid">
        <section className="dashboard-panel">
          <div className="section-title">
            <h2>最近提案</h2>
          </div>
          <div className="list">
            {(proposals.data ?? []).slice(0, 5).map((proposal) => (
              <div className="list-row" key={proposal.id}>
                <span>{proposal.title}</span>
                <strong>{proposal.status}</strong>
              </div>
            ))}
            {!proposals.data?.length && <EmptyState title="暂无提案" description="创建后会显示在这里。" />}
          </div>
        </section>
        <section className="dashboard-panel">
          <div className="section-title">
            <h2>快捷操作</h2>
          </div>
          <div className="list">
            <div className="list-row"><span>本体建模</span><strong>Canvas</strong></div>
            <div className="list-row"><span>成员管理</span><strong>RBAC</strong></div>
            <div className="list-row"><span>菜单设置</span><strong>Project</strong></div>
          </div>
        </section>
      </div>
    </section>
  );
}

type StatTone = 'object' | 'action' | 'event' | 'rule';

function StatCard({
  icon,
  label,
  value,
  change,
  tone,
  toneClass
}: {
  icon: React.ReactNode;
  label: string;
  value: number;
  change: string;
  tone: StatTone;
  toneClass?: 'negative';
}) {
  return (
    <article className="stat-card">
      <div className="stat-head">
        <span className="stat-label">{label}</span>
        <span className={`stat-icon stat-icon-${tone}`} aria-hidden="true">{icon}</span>
      </div>
      <div className="stat-value">{value}</div>
      <div className={toneClass === 'negative' ? 'stat-change negative' : 'stat-change'}>{change}</div>
    </article>
  );
}

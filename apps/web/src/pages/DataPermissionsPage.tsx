import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { KeyRound, ShieldAlert, ShieldCheck, SlidersHorizontal, Tag, Users } from 'lucide-react';
import { api } from '../api/client';
import { hasPermission } from '../api/permissions';
import { useMarkingRules, useMarkings, useMemberGrants } from '../api/hooks';
import type { ProjectPermission } from '../api/types';
import { Button } from '../components/ui';
import { MarkingsTab } from './data-permissions/MarkingsTab';
import { MembersTab } from './data-permissions/MembersTab';
import { RulesTab } from './data-permissions/RulesTab';

type PageTab = 'markings' | 'rules' | 'members';

const PAGE_TABS: Array<{ key: PageTab; label: string; icon: typeof Tag }> = [
  { key: 'markings', label: '标记目录', icon: Tag },
  { key: 'rules', label: '打标规则', icon: SlidersHorizontal },
  { key: 'members', label: '成员授权', icon: Users }
];

export function DataPermissionsPage({ projectId, permissions }: { projectId?: string; permissions?: ProjectPermission[] }) {
  const [pageTab, setPageTab] = useState<PageTab>('markings');
  const [createMarkingOpen, setCreateMarkingOpen] = useState(false);
  const [createRuleOpen, setCreateRuleOpen] = useState(false);

  const canManage = hasPermission(permissions, 'MEMBER_MANAGE');
  const markings = useMarkings(projectId);
  const rules = useMarkingRules(projectId);
  const members = useMemberGrants(projectId);
  const objectTypes = useQuery({
    queryKey: ['object-types', projectId],
    queryFn: () => api.objectTypes(projectId!),
    enabled: Boolean(projectId)
  });

  const markingItems = markings.data ?? [];
  const ruleItems = rules.data ?? [];
  const memberItems = members.data ?? [];
  const objectTypeItems = objectTypes.data ?? [];

  const enabledRuleCount = ruleItems.filter((rule) => rule.enabled).length;
  const conditionedRuleCount = ruleItems.filter((rule) => Boolean(rule.condition)).length;
  const alwaysTrueRuleCount = ruleItems.length - conditionedRuleCount;
  const membersWithClearance = memberItems.filter((member) => member.clearanceCount > 0).length;
  const totalClearanceCount = memberItems.reduce((sum, member) => sum + member.clearanceCount, 0);
  const membersWithDeny = memberItems.filter((member) => member.grantCount > 0).length;
  const totalDenyCount = memberItems.reduce((sum, member) => sum + member.grantCount, 0);

  const tabCounts: Record<PageTab, number> = {
    markings: markingItems.length,
    rules: ruleItems.length,
    members: memberItems.length
  };

  function switchTab(next: PageTab) {
    setPageTab(next);
    setCreateMarkingOpen(false);
    setCreateRuleOpen(false);
  }

  return (
    <section className="page-stack dp-studio-page">
      <div className="action-hero surface-card">
        <div className="action-hero-glow" aria-hidden="true" />
        <div className="action-hero-top">
          <div className="action-hero-copy">
            <span className="admin-hero-badge mono">
              <span className="dp-hero-dot" aria-hidden="true" />
              <ShieldCheck size={12} aria-hidden="true" />
              DATA GOVERNANCE · 安全标记与细粒度访问控制
            </span>
            <h2>安全标记与细粒度数据权限</h2>
            <p>用安全标记、打标规则和成员通行权限控制对象数据的可见范围。</p>
          </div>
          <div className="action-hero-actions">
            {canManage && pageTab === 'markings' && (
              <Button variant="primary" onClick={() => setCreateMarkingOpen(true)}>
                + 新建标记
              </Button>
            )}
            {canManage && pageTab === 'rules' && (
              <Button variant="primary" onClick={() => setCreateRuleOpen(true)}>
                + 新建规则
              </Button>
            )}
          </div>
        </div>

        <div className="action-hero-footer">
          <div className="action-segmented-tabs" role="tablist" aria-label="数据权限视图">
            {PAGE_TABS.map((tab) => {
              const Icon = tab.icon;
              const isActive = pageTab === tab.key;
              return (
                <button
                  key={tab.key}
                  type="button"
                  role="tab"
                  aria-label={tab.label}
                  aria-selected={isActive}
                  className={`action-seg-tab${isActive ? ' active' : ''}`}
                  onClick={() => switchTab(tab.key)}
                >
                  <Icon size={13} aria-hidden="true" />
                  <span>{tab.label}</span>
                  <span className="count-chip mono" aria-hidden="true">{tabCounts[tab.key]}</span>
                </button>
              );
            })}
          </div>

          <div className="action-hero-telemetry mono">
            <span className="action-telemetry-pill is-ok">规则启用 {enabledRuleCount} / {ruleItems.length}</span>
            <span className="action-telemetry-pill">通行授予 {totalClearanceCount}</span>
            {totalDenyCount > 0 && (
              <span className="action-telemetry-pill is-warn">显式 Deny {totalDenyCount}</span>
            )}
          </div>
        </div>
      </div>

      {!canManage && (
        <div className="ai-provider-notice dp-readonly-banner" role="status">
          <ShieldAlert size={15} aria-hidden="true" />
          <span>只读：维护标记、规则与成员授权需要「成员管理」权限</span>
        </div>
      )}

      <div className="stats-grid dp-stats" aria-label="数据权限态势指标">
        <button
          type="button"
          className={`stat-card dp-stat-card${pageTab === 'markings' ? ' is-active' : ''}`}
          onClick={() => switchTab('markings')}
        >
          <div className="stat-head">
            <span className="stat-label">MARKINGS · 安全标记目录</span>
            <span className="stat-icon stat-icon-object" aria-hidden="true">
              <Tag size={16} />
            </span>
          </div>
          <div className="stat-value mono">{markingItems.length}</div>
          <div className="stat-change">行级与分类隔离安全标签</div>
        </button>

        <button
          type="button"
          className={`stat-card dp-stat-card${pageTab === 'rules' ? ' is-active' : ''}`}
          onClick={() => switchTab('rules')}
        >
          <div className="stat-head">
            <span className="stat-label">RULES · 自动打标规则</span>
            <span className="stat-icon stat-icon-rule" aria-hidden="true">
              <SlidersHorizontal size={16} />
            </span>
          </div>
          <div className="stat-value mono">{ruleItems.length}</div>
          <div className="stat-change">
            {enabledRuleCount} 启用 · {conditionedRuleCount} 条件 / {alwaysTrueRuleCount} 恒真
          </div>
        </button>

        <button
          type="button"
          className={`stat-card dp-stat-card${pageTab === 'members' ? ' is-active' : ''}`}
          onClick={() => switchTab('members')}
        >
          <div className="stat-head">
            <span className="stat-label">CLEARANCE · 通行权限覆盖</span>
            <span className="stat-icon stat-icon-event" aria-hidden="true">
              <KeyRound size={16} />
            </span>
          </div>
          <div className="stat-value mono">
            {membersWithClearance} / {memberItems.length}
          </div>
          <div className="stat-change">累计授予 {totalClearanceCount} 项标记通行权</div>
        </button>

        <button
          type="button"
          className={`stat-card dp-stat-card${pageTab === 'members' ? ' is-active' : ''}`}
          onClick={() => switchTab('members')}
        >
          <div className="stat-head">
            <span className="stat-label">DENY POLICIES · 显式限制</span>
            <span className="stat-icon stat-icon-action" aria-hidden="true">
              <ShieldAlert size={16} />
            </span>
          </div>
          <div className="stat-value mono">{totalDenyCount}</div>
          <div className="stat-change">涉及 {membersWithDeny} 位成员（类型 / 字段 / 动作）</div>
        </button>
      </div>

      {pageTab === 'markings' && (
        <MarkingsTab
          projectId={projectId}
          canManage={canManage}
          markings={markingItems}
          isLoading={markings.isLoading}
          rules={ruleItems}
          members={memberItems}
          createOpen={createMarkingOpen}
          onCloseCreate={() => setCreateMarkingOpen(false)}
        />
      )}

      {pageTab === 'rules' && (
        <RulesTab
          projectId={projectId}
          canManage={canManage}
          rules={ruleItems}
          isLoading={rules.isLoading}
          markings={markingItems}
          objectTypes={objectTypeItems}
          createOpen={createRuleOpen}
          onCloseCreate={() => setCreateRuleOpen(false)}
        />
      )}

      {pageTab === 'members' && (
        <MembersTab
          projectId={projectId}
          canManage={canManage}
          members={memberItems}
          isLoading={members.isLoading}
          markings={markingItems}
          objectTypes={objectTypeItems}
        />
      )}
    </section>
  );
}

import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Activity, Boxes, Copy, FileCode2, RefreshCw, Shield, Users } from 'lucide-react';
import { api } from '../api/client';
import type { AuditEvent } from '../api/types';
import { Button, EmptyState, Select, Table } from '../components/ui';

function actorDisplayName(event: AuditEvent) {
  return event.actorDisplayName?.trim() || '-';
}

function formatPayload(raw: string): string {
  try {
    return JSON.stringify(JSON.parse(raw), null, 2);
  } catch {
    return raw || '{}';
  }
}

export function AuditPage({ projectId }: { projectId?: string }) {
  const events = useQuery({ queryKey: ['audit-events', projectId], queryFn: () => api.auditEvents(projectId!), enabled: Boolean(projectId) });
  const [eventType, setEventType] = useState('');
  const [actor, setActor] = useState('');
  const [selectedEventId, setSelectedEventId] = useState<string>();
  const [copiedId, setCopiedId] = useState<string>();

  const allEvents = events.data ?? [];
  const eventTypes = useMemo(
    () => Array.from(new Set(allEvents.map((event) => event.eventType))).sort(),
    [allEvents]
  );
  const distinctActors = useMemo(
    () => new Set(allEvents.map((event) => actorDisplayName(event)).filter((name) => name !== '-')).size,
    [allEvents]
  );
  const distinctResources = useMemo(
    () => new Set(allEvents.map((event) => event.resourceType).filter(Boolean)).size,
    [allEvents]
  );

  const filteredEvents = useMemo(
    () => allEvents.filter((event) => {
      const matchesType = !eventType || event.eventType === eventType;
      const matchesActor = !actor || actorDisplayName(event).toLowerCase().includes(actor.toLowerCase());
      return matchesType && matchesActor;
    }),
    [actor, allEvents, eventType]
  );

  const activeEvent = filteredEvents.find((item) => item.id === selectedEventId) ?? filteredEvents[0];
  const hasFilters = Boolean(eventType || actor);

  function copyPayload(item: AuditEvent) {
    if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
      void navigator.clipboard.writeText(formatPayload(item.payloadJson));
      setCopiedId(item.id);
      window.setTimeout(() => setCopiedId((prev) => (prev === item.id ? undefined : prev)), 1500);
    }
  }

  return (
    <section className="page-stack admin-studio-page">
      <div className="admin-hero surface-card">
        <div className="admin-hero-glow" aria-hidden="true" />
        <div className="admin-hero-copy">
          <span className="admin-hero-badge mono">
            <Shield size={12} aria-hidden="true" />
            AUDIT TRAIL · 合规留痕与事件溯源
          </span>
          <h2>项目审计事件与变更轨迹</h2>
          <p>记录项目内的关键操作，可按事件类型与操作者筛选。</p>
        </div>
        <div className="admin-hero-actions">
          <span className="pill pill-neutral mono">{filteredEvents.length} 条事件</span>
          <Button variant="secondary" onClick={() => void events.refetch()} disabled={events.isFetching}>
            <RefreshCw size={14} aria-hidden="true" />
            {events.isFetching ? '刷新中…' : '刷新日志'}
          </Button>
        </div>
      </div>

      <div className="stats-grid audit-stats">
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">TOTAL EVENTS · 审计事件</span>
            <span className="stat-icon stat-icon-object" aria-hidden="true">
              <Activity size={16} />
            </span>
          </div>
          <div className="stat-value mono">{allEvents.length}</div>
          <div className="stat-change">当前筛选命中 {filteredEvents.length} 条</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">ACTORS · 活跃操作人</span>
            <span className="stat-icon stat-icon-event" aria-hidden="true">
              <Users size={16} />
            </span>
          </div>
          <div className="stat-value mono">{distinctActors}</div>
          <div className="stat-change">实名操作主体</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">EVENT TYPES · 事件分类</span>
            <span className="stat-icon stat-icon-rule" aria-hidden="true">
              <Shield size={16} />
            </span>
          </div>
          <div className="stat-value mono">{eventTypes.length}</div>
          <div className="stat-change">动作与配置事件种数</div>
        </article>
        <article className="stat-card">
          <div className="stat-head">
            <span className="stat-label">RESOURCES · 涉及资源</span>
            <span className="stat-icon stat-icon-action" aria-hidden="true">
              <Boxes size={16} />
            </span>
          </div>
          <div className="stat-value mono">{distinctResources}</div>
          <div className="stat-change">本体 / 权限 / 菜单对象</div>
        </article>
      </div>

      <div className="audit-workspace-grid">
        <div className="surface-card admin-table-card audit-table-panel">
          <div className="audit-filter-bar">
            <div className="audit-filter-field">
              <span>事件类型</span>
              <Select className="select" aria-label="事件类型" value={eventType} onChange={(event) => setEventType(event.target.value)}>
                <option value="">全部</option>
                {eventTypes.map((type) => <option key={type} value={type}>{type}</option>)}
              </Select>
            </div>
            <label className="audit-filter-field">
              <span>操作者</span>
              <input className="input" value={actor} onChange={(event) => setActor(event.target.value)} placeholder="显示名称" />
            </label>
            {hasFilters && (
              <Button
                variant="ghost"
                size="sm"
                onClick={() => {
                  setEventType('');
                  setActor('');
                }}
              >
                重置筛选
              </Button>
            )}
          </div>

          <Table aria-label="审计事件列表">
            <thead>
              <tr>
                <th>事件类型</th>
                <th>操作者</th>
                <th>资源</th>
                <th>时间</th>
              </tr>
            </thead>
            <tbody>
              {events.isLoading ? (
                <tr>
                  <td colSpan={4}>
                    <p className="muted admin-empty-inline">正在加载审计事件…</p>
                  </td>
                </tr>
              ) : filteredEvents.length === 0 ? (
                <tr>
                  <td colSpan={4}>
                    <EmptyState compact title="暂无匹配审计事件" description="请调整筛选条件或执行项目操作后刷新查看。" />
                  </td>
                </tr>
              ) : (
                filteredEvents.map((event) => {
                  const isSelected = activeEvent?.id === event.id;
                  return (
                    <tr
                      key={event.id}
                      className={isSelected ? 'audit-row-selected' : undefined}
                      onClick={() => setSelectedEventId(event.id)}
                    >
                      <td>
                        <code className="code-inline audit-event-chip">{event.eventType}</code>
                      </td>
                      <td>{actorDisplayName(event)}</td>
                      <td>
                        <span className="count-chip mono">{event.resourceType}</span>
                      </td>
                      <td className="mono small muted">{event.createdAt}</td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </Table>
        </div>

        <aside className="surface-card audit-inspector-panel" aria-label="审计事件详情">
          {activeEvent ? (
            <>
              <div className="audit-inspector-head">
                <div>
                  <span className="admin-hero-badge mono">
                    <FileCode2 size={12} aria-hidden="true" />
                    EVENT PAYLOAD INSPECTOR
                  </span>
                  <h3>{activeEvent.eventType}</h3>
                </div>
                <Button variant="ghost" size="sm" onClick={() => copyPayload(activeEvent)}>
                  <Copy size={13} aria-hidden="true" />
                  {copiedId === activeEvent.id ? '已复制' : '复制 JSON'}
                </Button>
              </div>

              <dl className="audit-inspector-meta">
                <div>
                  <dt>操作者</dt>
                  <dd>{actorDisplayName(activeEvent)}</dd>
                </div>
                <div>
                  <dt>目标资源</dt>
                  <dd className="mono">{activeEvent.resourceType}</dd>
                </div>
                <div>
                  <dt>资源 ID</dt>
                  <dd className="mono">{activeEvent.resourceId ?? '—'}</dd>
                </div>
                <div>
                  <dt>发生时间</dt>
                  <dd className="mono">{activeEvent.createdAt}</dd>
                </div>
              </dl>

              <div className="audit-payload-wrap">
                <div className="audit-payload-head mono">
                  <span>事件载荷（Payload JSON）</span>
                  <span>#{activeEvent.id.slice(0, 8)}</span>
                </div>
                <pre className="audit-payload-pre mono">{formatPayload(activeEvent.payloadJson)}</pre>
              </div>
            </>
          ) : (
            <EmptyState compact title="暂无选中事件" description="点击左侧审计记录查看操作者与载荷 JSON 详情。" />
          )}
        </aside>
      </div>
    </section>
  );
}

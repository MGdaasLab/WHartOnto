import { ArrowDown, ArrowUp, Plus, Save, Trash2, X } from 'lucide-react';
import type { AnalysisContextSummary, QuiverCard, QuiverDashboardSummary } from '../../api/types';
import { Button, IconButton } from '../../components/ui';

export const CARD_LIBRARY: Array<{ type: QuiverCard['type']; title: string; description: string }> = [
  { type: 'KPI', title: 'KPI 指标', description: '对象数量与数值属性聚合。' },
  { type: 'TREND', title: '时间序列趋势', description: '按日/周/月聚合对象数量波动。' },
  { type: 'BREAKDOWN', title: '维度拆分', description: '按状态、区域等属性分组占比。' },
  { type: 'SOURCE_MATRIX', title: '多数据源矩阵', description: '对象属性来自哪些源表与管道。' }
];

/** 卡片的中文名与卡片库共用同一份来源,避免两处名称漂移。 */
export function cardTypeLabel(type: QuiverCard['type']): string {
  return CARD_LIBRARY.find((entry) => entry.type === type)?.title ?? type;
}

export function QuiverContextSidebar({
  context,
  dashboards,
  selectedDashboardId,
  cards,
  savePending,
  deletePending,
  onDashboardSelect,
  onDashboardDelete,
  onSaveDashboard,
  onAddCard,
  onRemoveCard,
  onMoveCard,
  onClearContext
}: {
  context?: AnalysisContextSummary;
  dashboards: QuiverDashboardSummary[];
  selectedDashboardId: string;
  cards: QuiverCard[];
  savePending: boolean;
  deletePending: boolean;
  onDashboardSelect: (dashboard: QuiverDashboardSummary) => void;
  onDashboardDelete: (dashboard: QuiverDashboardSummary) => void;
  onSaveDashboard: () => void;
  onAddCard: (type: QuiverCard['type']) => void;
  onRemoveCard: (cardId: string) => void;
  onMoveCard: (cardId: string, delta: number) => void;
  onClearContext: () => void;
}) {
  return (
    <aside className="quiver-left" aria-label="分析上下文导航">
      <div className="quiver-panel">
        <span className="quiver-section-title">当前上下文</span>
        {context ? (
          <div className="quiver-handoff-card">
            <strong>来自对象探索器</strong>
            <p>{context.summary.hitCount ?? 0} 个对象已进入分析上下文。{context.summary.description ?? ''}</p>
            <Button size="sm" variant="secondary" onClick={onClearContext}>清除上下文</Button>
          </div>
        ) : (
          <div className="quiver-handoff-card">
            <strong>全局分析空间</strong>
            <p>未接收对象集合上下文，可直接选择对象类型和参数开始分析。</p>
          </div>
        )}
      </div>

      <div className="quiver-panel">
        <span className="quiver-section-title">
          <span>看板模板</span>
          <span className="count-chip mono">{dashboards.length}</span>
        </span>
        {dashboards.map((dashboard) => (
          <div
            key={dashboard.id}
            className={`quiver-template-card${dashboard.id === selectedDashboardId ? ' active' : ''}`}
            role="button"
            tabIndex={0}
            aria-pressed={dashboard.id === selectedDashboardId}
            aria-label={dashboard.name}
            onClick={() => onDashboardSelect(dashboard)}
            onKeyDown={(event) => { if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); onDashboardSelect(dashboard); } }}
          >
            <div className="quiver-template-title">
              <span>{dashboard.name}</span>
              <IconButton
                type="button"
                title={`删除 ${dashboard.name}`}
                aria-label={`删除 ${dashboard.name}`}
                onClick={(event) => { event.stopPropagation(); onDashboardDelete(dashboard); }}
              >
                <Trash2 size={14} />
              </IconButton>
            </div>
            <span className="quiver-template-meta">{dashboard.cards.length} 张卡片 · {dashboard.visibility === 'PRIVATE' ? '仅自己' : '项目成员'}</span>
          </div>
        ))}
        <Button size="sm" variant="secondary" disabled={savePending} onClick={onSaveDashboard} style={{ width: '100%' }}>
          <Save size={14} aria-hidden="true" />保存当前看板
        </Button>
      </div>

      <div className="quiver-panel quiver-panel-scroll">
        <span className="quiver-section-title">分析卡片库</span>
        {CARD_LIBRARY.map((entry) => (
          <button type="button" className="quiver-library-card" key={entry.type} onClick={() => onAddCard(entry.type)}>
            <strong>{entry.title}</strong>
            <span>{entry.description}</span>
            <Plus size={14} aria-hidden="true" />
          </button>
        ))}
      </div>

      <div className="quiver-panel">
        <span className="quiver-section-title">
          <span>当前卡片</span>
          <span className="count-chip mono">{cards.length}</span>
        </span>
        {cards.map((card, index) => (
          <div className="quiver-current-card" key={card.id}>
            <span className="quiver-current-card-name">{cardTypeLabel(card.type)}</span>
            <div className="quiver-card-tools">
              <IconButton type="button" title="上移" aria-label={`上移 ${card.id}`} disabled={index === 0 || deletePending} onClick={() => onMoveCard(card.id, -1)}>
                <ArrowUp size={13} aria-hidden="true" />
              </IconButton>
              <IconButton type="button" title="下移" aria-label={`下移 ${card.id}`} disabled={index === cards.length - 1 || deletePending} onClick={() => onMoveCard(card.id, 1)}>
                <ArrowDown size={13} aria-hidden="true" />
              </IconButton>
              <IconButton type="button" title="移除" aria-label={`移除 ${card.id}`} onClick={() => onRemoveCard(card.id)}>
                <X size={13} aria-hidden="true" />
              </IconButton>
            </div>
          </div>
        ))}
      </div>
    </aside>
  );
}

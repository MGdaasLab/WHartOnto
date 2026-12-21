import type { AggregationResult, QuiverCard } from '../../api/types';
import { truncationNotice } from './quiverModel';

export function BreakdownCard({
  card,
  result,
  selectedBucket,
  sortBy = 'value',
  onBucketClick
}: {
  card: Extract<QuiverCard, { type: 'BREAKDOWN' }>;
  result?: AggregationResult;
  selectedBucket?: string;
  sortBy?: 'value' | 'label';
  onBucketClick: (bucketKey: string) => void;
}) {
  const rawBuckets = result?.buckets ?? [];
  const valueKey = card.metric.agg === 'COUNT' ? 'COUNT' : `${card.metric.agg}_${card.metric.property}`;
  const valueOf = (bucket: (typeof rawBuckets)[number]) => Number(bucket.values[valueKey] ?? bucket.values.COUNT ?? 0);

  const buckets = sortBy === 'label'
    ? [...rawBuckets].sort((a, b) => a.key.localeCompare(b.key))
    : [...rawBuckets];

  const max = Math.max(...buckets.map(valueOf), 1);
  const total = buckets.reduce((sum, bucket) => sum + valueOf(bucket), 0);
  // 与趋势卡共用同一入口:属性桶保留计数最高的前缀,文案由 truncatedEnd 决定
  const notice = truncationNotice(result, '分组');
  if (!buckets.length) {
    return <div className="quiver-empty">当前参数没有可拆分的数据。</div>;
  }

  return (
    <>
      <div className="quiver-bar-list">
        {buckets.map((bucket) => {
          const val = valueOf(bucket);
          const pct = total > 0 ? Math.round((val / total) * 100) : 0;
          const isSelected = selectedBucket === bucket.key;
          return (
            <button
              type="button"
              className={`quiver-bar-row${isSelected ? ' is-selected' : ''}`}
              key={bucket.key}
              aria-label={`钻取 ${bucket.key}`}
              onClick={() => onBucketClick(bucket.key)}
            >
              <span className="quiver-bar-label" title={bucket.key}>{bucket.key}</span>
              <span className="quiver-bar-track">
                <span className="quiver-bar-fill" style={{ width: `${Math.max(8, (val / max) * 100)}%` }} />
              </span>
              <strong className="quiver-bar-value">{val}</strong>
              <span className="quiver-bar-share">{pct}%</span>
            </button>
          );
        })}
      </div>
      {notice && (
        <p className="quiver-truncated">{notice}</p>
      )}
    </>
  );
}

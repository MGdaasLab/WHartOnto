import { useId, useState } from 'react';
import type { AggregationResult, QuiverCard } from '../../api/types';
import { formatAmount, trendPoints, truncationNotice } from './quiverModel';

export function TrendCard({
  card,
  result,
  selectedBucket,
  onBucketClick
}: {
  card: Extract<QuiverCard, { type: 'TREND' }>;
  result?: AggregationResult;
  selectedBucket?: string;
  onBucketClick: (bucketKey: string) => void;
}) {
  const uid = useId().replace(/:/g, '');
  const lineGradId = `quiver-line-${uid}`;
  const areaGradId = `quiver-area-${uid}`;
  const [hoveredIndex, setHoveredIndex] = useState<number | null>(null);

  const width = 640;
  const height = 184;
  const pad = 18;
  const buckets = result?.buckets ?? [];
  // 日期桶截断保留的是最近的一段,文案跟着 truncatedEnd 走(见 truncationNotice)
  const notice = truncationNotice(result, '数据点');
  if (!buckets.length) {
    return <div className="quiver-empty">当前参数没有可展示的趋势数据。</div>;
  }

  const valueKey = card.metric.agg === 'COUNT' ? 'COUNT' : `${card.metric.agg}_${card.metric.property}`;
  const values = buckets.map((bucket) => Number(bucket.values[valueKey] ?? bucket.values.COUNT ?? 0));
  const maxVal = Math.max(...values, 1);
  const points = trendPoints(buckets, valueKey in (buckets[0]?.values ?? {}) ? valueKey : 'COUNT', width, height);
  const line = points.map((point) => point.join(',')).join(' ');
  const area = `${pad},${height - pad} ${line} ${width - pad},${height - pad}`;
  const hoveredBucket = hoveredIndex !== null ? buckets[hoveredIndex] : undefined;
  const hoveredVal = hoveredIndex !== null ? values[hoveredIndex] : undefined;
  const midBucket = buckets.length > 2 ? buckets[Math.floor(buckets.length / 2)] : undefined;

  return (
    <div className="quiver-trend-wrap">
      {hoveredBucket && (
        <div className="quiver-trend-tooltip mono" role="status">
          <span>{hoveredBucket.key}</span>
          <strong>{formatAmount(hoveredVal ?? 0)}</strong>
        </div>
      )}
      <svg className="quiver-chart-svg" viewBox={`0 0 ${width} ${height}`} preserveAspectRatio="none" role="img" aria-label="时间序列趋势">
        <defs>
          <linearGradient id={lineGradId} x1="0%" y1="0%" x2="100%" y2="0%">
            <stop offset="0%" stopColor="#0187e2" />
            <stop offset="50%" stopColor="#01a8fd" />
            <stop offset="100%" stopColor="#14d071" />
          </linearGradient>
          <linearGradient id={areaGradId} x1="0%" y1="0%" x2="0%" y2="100%">
            <stop offset="0%" stopColor="#01a8fd" stopOpacity="0.24" />
            <stop offset="100%" stopColor="#14d071" stopOpacity="0.02" />
          </linearGradient>
        </defs>
        <line className="quiver-chart-grid" x1="0" y1="36" x2={width} y2="36" />
        <line className="quiver-chart-grid" x1="0" y1="92" x2={width} y2="92" />
        <line className="quiver-chart-grid" x1="0" y1="148" x2={width} y2="148" />
        <text x="6" y="30" fontSize="10" fill="currentColor" opacity="0.45">{formatAmount(maxVal)}</text>
        <text x="6" y="86" fontSize="10" fill="currentColor" opacity="0.45">{formatAmount(Math.round(maxVal / 2))}</text>
        <polygon fill={`url(#${areaGradId})`} points={area} />
        <polyline className="quiver-chart-line" stroke={`url(#${lineGradId})`} points={line} />
        {buckets.map((bucket, index) => {
          const point = points[index];
          if (!point) return null;
          const isSelected = selectedBucket === bucket.key;
          return (
            <circle
              key={bucket.key}
              className={`quiver-chart-point${isSelected ? ' is-selected' : ''}`}
              cx={point[0]}
              cy={point[1]}
              r={isSelected || hoveredIndex === index ? 5.5 : 4}
              tabIndex={0}
              role="button"
              aria-label={`钻取 ${bucket.key}`}
              onMouseEnter={() => setHoveredIndex(index)}
              onMouseLeave={() => setHoveredIndex((prev) => (prev === index ? null : prev))}
              onFocus={() => setHoveredIndex(index)}
              onBlur={() => setHoveredIndex((prev) => (prev === index ? null : prev))}
              onClick={() => onBucketClick(bucket.key)}
              onKeyDown={(event) => { if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); onBucketClick(bucket.key); } }}
            />
          );
        })}
      </svg>
      <div className="quiver-trend-axis-x mono" aria-hidden="true">
        <span>{buckets[0]?.key}</span>
        {midBucket && <span>{midBucket.key}</span>}
        {buckets.length > 1 && <span>{buckets[buckets.length - 1]?.key}</span>}
      </div>
      {notice && (
        <p className="quiver-truncated">{notice}</p>
      )}
    </div>
  );
}

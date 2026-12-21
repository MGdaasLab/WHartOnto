import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen } from '@testing-library/react';
import { BreakdownCard } from './BreakdownCard';
import { TrendCard } from './TrendCard';
import type { AggregationResult, QuiverCard } from '../../api/types';

const trendCard: Extract<QuiverCard, { type: 'TREND' }> = {
  id: 'trend-1', type: 'TREND', position: 1, dateProperty: 'updatedAt', interval: 'DAY', metric: { agg: 'COUNT' }
};

const breakdownCard: Extract<QuiverCard, { type: 'BREAKDOWN' }> = {
  id: 'breakdown-1', type: 'BREAKDOWN', position: 2, dimension: 'status', metric: { agg: 'COUNT' }
};

function aggregation(overrides: Partial<AggregationResult> = {}): AggregationResult {
  return { buckets: [], objectCount: 0, truncated: false, truncatedEnd: null, skippedValues: {}, ...overrides };
}

const trendBuckets = [
  { key: '2026-08-17', values: { COUNT: 1 } },
  { key: '2026-08-18', values: { COUNT: 2 } }
];

describe('quiver chart cards', () => {
  afterEach(cleanup);

  it('shows an empty state for a trend card without buckets instead of bare grid lines', () => {
    render(<TrendCard card={trendCard} result={aggregation()} onBucketClick={vi.fn()} />);

    expect(screen.getByText('当前参数没有可展示的趋势数据。')).toBeInTheDocument();
    expect(screen.queryByRole('img', { name: '时间序列趋势' })).not.toBeInTheDocument();
  });

  it('renders the trend chart when buckets exist', () => {
    render(
      <TrendCard
        card={trendCard}
        result={aggregation({ buckets: [{ key: '2026-09-01', values: { COUNT: 2 } }] })}
        onBucketClick={vi.fn()}
      />
    );

    expect(screen.getByRole('img', { name: '时间序列趋势' })).toBeInTheDocument();
  });

  it('flags a truncated trend result', () => {
    render(
      <TrendCard
        card={trendCard}
        result={aggregation({ buckets: [{ key: '2026-09-01', values: { COUNT: 2 } }], truncated: true })}
        onBucketClick={vi.fn()}
      />
    );

    expect(screen.getByText(/已截断/)).toBeInTheDocument();
  });

  it('says a truncated date series kept the recent buckets, not the first ones', () => {
    render(
      <TrendCard
        card={trendCard}
        result={aggregation({ buckets: trendBuckets, truncated: true, truncatedEnd: 'LATEST' })}
        onBucketClick={vi.fn()}
      />
    );

    // 日期桶保留最近的一段:提示写“前 N 个”会让用户以为丢的是最新数据
    expect(screen.getByText('已截断:仅展示最近 2 个数据点。')).toBeInTheDocument();
  });

  it('keeps the first-N wording for a trend result truncated at the other end', () => {
    render(
      <TrendCard
        card={trendCard}
        result={aggregation({ buckets: trendBuckets, truncated: true, truncatedEnd: 'TOP' })}
        onBucketClick={vi.fn()}
      />
    );

    expect(screen.getByText('已截断:仅展示前 2 个数据点。')).toBeInTheDocument();
  });

  it('shows no truncation notice when the backend kept everything', () => {
    render(
      <TrendCard
        card={trendCard}
        result={aggregation({ buckets: trendBuckets, truncated: false, truncatedEnd: null })}
        onBucketClick={vi.fn()}
      />
    );

    expect(screen.queryByText(/已截断/)).not.toBeInTheDocument();
  });

  it('flags a truncated breakdown result', () => {
    render(
      <BreakdownCard
        card={breakdownCard}
        result={aggregation({ buckets: [{ key: 'ACTIVE', values: { COUNT: 2 } }], truncated: true })}
        onBucketClick={vi.fn()}
      />
    );

    expect(screen.getByText(/已截断/)).toBeInTheDocument();
  });

  it('words the breakdown notice by the same accessor as the trend card', () => {
    render(
      <BreakdownCard
        card={breakdownCard}
        result={aggregation({ buckets: [{ key: 'ACTIVE', values: { COUNT: 2 } }], truncated: true, truncatedEnd: 'TOP' })}
        onBucketClick={vi.fn()}
      />
    );

    expect(screen.getByText('已截断:仅展示前 1 个分组。')).toBeInTheDocument();
  });

  it('does not flag truncation when no bucket was dropped', () => {
    render(
      <BreakdownCard
        card={breakdownCard}
        result={aggregation({ buckets: [{ key: 'ACTIVE', values: { COUNT: 2 } }] })}
        onBucketClick={vi.fn()}
      />
    );

    expect(screen.getByRole('button', { name: '钻取 ACTIVE' })).toBeInTheDocument();
    expect(screen.queryByText(/已截断/)).not.toBeInTheDocument();
  });

  it('keeps the breakdown empty state', () => {
    render(<BreakdownCard card={breakdownCard} result={aggregation()} onBucketClick={vi.fn()} />);

    expect(screen.getByText('当前参数没有可拆分的数据。')).toBeInTheDocument();
  });

  it('shows percentage share and supports sorting breakdown buckets by label', () => {
    render(
      <BreakdownCard
        card={breakdownCard}
        sortBy="label"
        selectedBucket="ACTIVE"
        result={aggregation({
          buckets: [
            { key: 'PENDING', values: { COUNT: 3 } },
            { key: 'ACTIVE', values: { COUNT: 1 } }
          ]
        })}
        onBucketClick={vi.fn()}
      />
    );

    const buttons = screen.getAllByRole('button', { name: /^钻取 / });
    expect(buttons[0]).toHaveAttribute('aria-label', '钻取 ACTIVE');
    expect(buttons[0]).toHaveClass('is-selected');
    expect(buttons[0]).toHaveTextContent('25%');
    expect(buttons[1]).toHaveTextContent('75%');
  });
});

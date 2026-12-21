import type { ReactNode } from 'react';
import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { OntologyEdge } from './OntologyEdge';

vi.mock('@xyflow/react', () => ({
  BaseEdge: ({ label }: { label?: unknown }) => (label ? <span data-testid="base-edge-label">{String(label)}</span> : <span data-testid="base-edge" />),
  EdgeLabelRenderer: ({ children }: { children: ReactNode }) => <div data-testid="edge-label-renderer">{children}</div>,
  getBezierPath: () => ['M0 0 L100 0', 50, 0] as const,
  Position: { Left: 'left', Right: 'right', Top: 'top', Bottom: 'bottom' }
}));

import { Position } from '@xyflow/react';

describe('OntologyEdge', () => {
  afterEach(() => cleanup());

  const baseProps = {
    id: 'link1',
    source: 'customer',
    target: 'order',
    sourceX: 0,
    sourceY: 0,
    targetX: 100,
    targetY: 0,
    sourcePosition: Position.Right,
    targetPosition: Position.Left,
    label: '客户下单',
    data: {
      code: 'customer_order',
      name: '客户下单',
      cardinality: 'ONE_TO_MANY',
      diffState: 'unchanged' as const
    }
  };

  it('keeps the default edge label when the link is not selected', () => {
    render(<OntologyEdge {...baseProps} selected={false} />);

    expect(screen.getByTestId('base-edge-label')).toHaveTextContent('客户下单');
    expect(screen.queryByTestId('edge-label-link1')).not.toBeInTheDocument();
  });

  it('renders an elevated relation name when the link is selected', () => {
    render(<OntologyEdge {...baseProps} selected />);

    expect(screen.queryByTestId('base-edge-label')).not.toBeInTheDocument();
    expect(screen.getByTestId('edge-label-link1')).toHaveTextContent('客户下单');
    expect(screen.getByTestId('edge-label-link1')).toHaveClass('ontology-edge-label-selected');
  });
});

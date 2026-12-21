import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import type { ObjectTraversalResult, OntologyLinkType, OntologyObjectType } from '../../api/types';
import { ObjectRelationGraph, TOOLTIP_HEIGHT_ESTIMATE, TOOLTIP_WIDTH, tooltipPosition } from './ObjectRelationGraph';

const { fitViewMock } = vi.hoisted(() => ({ fitViewMock: vi.fn() }));

vi.mock('@xyflow/react', async () => {
  const React = await import('react');
  return {
    Background: () => React.createElement('div', { 'data-testid': 'flow-background' }),
    BaseEdge: () => null,
    EdgeLabelRenderer: ({ children }: { children?: React.ReactNode }) => React.createElement('div', null, children),
    Handle: () => null,
    MarkerType: { ArrowClosed: 'arrowclosed' },
    Position: { Top: 'top', Bottom: 'bottom', Left: 'left', Right: 'right' },
    ReactFlowProvider: ({ children }: { children: React.ReactNode }) => React.createElement('div', null, children),
    useReactFlow: () => ({ zoomIn: vi.fn(), zoomOut: vi.fn(), fitView: fitViewMock }),
    useNodesInitialized: () => true,
    useViewport: () => ({ x: 0, y: 0, zoom: 1 }),
    useStore: () => undefined,
    ReactFlow: ({ nodes, edges, nodeTypes, edgeTypes, onNodeDoubleClick }: {
      nodes: Array<{ id: string; type: string; data: Record<string, unknown> }>;
      edges: Array<{ id: string; type: string; data: Record<string, unknown> }>;
      nodeTypes: Record<string, React.ComponentType<Record<string, unknown>>>;
      edgeTypes?: Record<string, React.ComponentType<Record<string, unknown>>>;
      onNodeDoubleClick?: (event: unknown, node: { id: string; data: Record<string, unknown> }) => void;
    }) => React.createElement(
      'div',
      {
        'data-testid': 'flow-canvas',
        'data-node-count': String(nodes.length),
        'data-edge-count': String(edges.length)
      },
      [
        ...nodes.map((node) => {
          const Component = nodeTypes[node.type];
          return React.createElement(
            'div',
            {
              key: node.id,
              'data-testid': `graph-node-${node.id}`,
              onDoubleClick: () => onNodeDoubleClick?.({}, node)
            },
            Component ? React.createElement(Component, { id: node.id, data: node.data }) : null
          );
        }),
        ...edges.map((edge) => {
          const EdgeComponent = edgeTypes?.[edge.type];
          return EdgeComponent
            ? React.createElement(EdgeComponent, { key: edge.id, id: edge.id, data: edge.data })
            : null;
        })
      ]
    )
  };
});

const objectTypes: OntologyObjectType[] = [
  { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' },
  { id: 'order-type', projectId: 'p1', code: 'order', name: '订单', primaryKeyProperty: 'order_id', status: 'ACTIVE' }
];
const linkTypes: OntologyLinkType[] = [
  { id: 'lt-1', projectId: 'p1', code: 'order_customer', name: '订单客户', sourceObjectTypeId: 'order-type', targetObjectTypeId: 'customer-type', cardinality: 'MANY_TO_ONE' }
];

function object(id: string, objectTypeId: string, primaryKey: string) {
  return {
    id,
    objectTypeId,
    primaryKey,
    objectKey: `key-${id}`,
    properties: {},
    objectVersion: 1,
    ontologyVersionId: 'v1',
    sourceVersion: 's1',
    createdAt: '2026-01-01',
    updatedAt: '2026-01-01'
  };
}

function objectNodeCount(): number {
  return document.querySelectorAll('.object-graph-node').length;
}

function starResult(neighborCount: number, options?: { truncated?: boolean; withGroups?: boolean }): ObjectTraversalResult {
  return {
    nodes: [
      { depth: 0, object: object('center', 'customer-type', 'CUST-1') },
      ...Array.from({ length: neighborCount }, (_, index) => ({
        depth: 1,
        object: object(`order-${index}`, 'order-type', `ORDER-${index}`)
      }))
    ],
    edges: Array.from({ length: neighborCount }, (_, index) => ({
      linkId: `link-${index}`,
      linkTypeId: 'lt-1',
      sourceObjectId: 'center',
      targetObjectId: `order-${index}`
    })),
    reachedDepth: 1,
    truncated: Boolean(options?.truncated),
    groups: options?.withGroups === false
      ? []
      : [{ linkTypeId: 'lt-1', neighborObjectTypeId: 'order-type', direction: 'OUTGOING', count: neighborCount }]
  };
}

describe('ObjectRelationGraph', () => {
  afterEach(() => {
    cleanup();
    fitViewMock.mockClear();
  });

  it('renders grouped nodes and opens an object on double click', () => {
    const onNodeOpen = vi.fn();
    render(
      <ObjectRelationGraph
        result={starResult(10)}
        objectTypes={objectTypes}
        linkTypes={linkTypes}
        pending={false}
        onNodeOpen={onNodeOpen}
      />
    );

    // 中心 + 5 个可见邻居 + 1 个聚合节点（10 个邻居折叠为 5 个）
    expect(objectNodeCount()).toBe(7);
    expect(screen.getByTestId('flow-canvas')).toHaveAttribute('data-edge-count', '6');
    expect(screen.getByRole('group', { name: '关系图例' })).toHaveTextContent('订单客户');

    fireEvent.doubleClick(screen.getByTestId('graph-node-center'));
    expect(onNodeOpen).toHaveBeenCalledWith('customer-type', 'key-center');
  });

  it('expands an aggregate group in place', () => {
    render(
      <ObjectRelationGraph
        result={starResult(10)}
        objectTypes={objectTypes}
        linkTypes={linkTypes}
        pending={false}
        onNodeOpen={vi.fn()}
      />
    );

    const aggregateNode = screen.getByTestId('graph-node-agg:center:lt-1|OUTGOING|order-type');
    expect(aggregateNode).toHaveTextContent('+5');
    fireEvent.click(screen.getByRole('button', { name: '展开 +5' }));

    expect(objectNodeCount()).toBe(11);
    expect(screen.queryByRole('button', { name: '展开 +5' })).not.toBeInTheDocument();
  });

  it('filters relations from the legend', () => {
    render(
      <ObjectRelationGraph
        result={starResult(3)}
        objectTypes={objectTypes}
        linkTypes={linkTypes}
        pending={false}
        onNodeOpen={vi.fn()}
      />
    );

    expect(objectNodeCount()).toBe(4);
    const legendButton = screen.getByRole('button', { name: '切换关系 订单客户' });
    expect(legendButton).toHaveAttribute('aria-pressed', 'true');
    fireEvent.click(legendButton);

    expect(legendButton).toHaveAttribute('aria-pressed', 'false');
    expect(objectNodeCount()).toBe(1);
  });

  it('shows truncation and folding summary', () => {
    render(
      <ObjectRelationGraph
        result={starResult(3, { truncated: true })}
        objectTypes={objectTypes}
        linkTypes={linkTypes}
        pending={false}
        onNodeOpen={vi.fn()}
      />
    );
    expect(screen.getByRole('status')).toHaveTextContent('节点达上限 100（已截断）');
  });

  it('fits the view after nodes are initialized', async () => {
    render(
      <ObjectRelationGraph
        result={starResult(3)}
        objectTypes={objectTypes}
        linkTypes={linkTypes}
        pending={false}
        onNodeOpen={vi.fn()}
      />
    );
    await waitFor(() => expect(fitViewMock).toHaveBeenCalled());
  });

  it('shows pending and empty states', () => {
    const { rerender } = render(
      <ObjectRelationGraph objectTypes={objectTypes} linkTypes={linkTypes} pending onNodeOpen={vi.fn()} />
    );
    expect(screen.getByText('正在加载图谱...')).toBeInTheDocument();
    rerender(<ObjectRelationGraph objectTypes={objectTypes} linkTypes={linkTypes} pending={false} onNodeOpen={vi.fn()} />);
    expect(screen.getByText('暂无图谱数据,请调整深度后重新遍历。')).toBeInTheDocument();
  });

  it('shows zoom readout and focuses edges when clicking a node', () => {
    render(
      <ObjectRelationGraph
        result={starResult(2)}
        objectTypes={objectTypes}
        linkTypes={linkTypes}
        pending={false}
        onNodeOpen={vi.fn()}
      />
    );

    expect(screen.getByLabelText('图谱缩放 100%')).toHaveTextContent('100%');
    const neighborCard = document.querySelector('[data-testid="graph-node-order-0"] .object-graph-node') as HTMLElement;
    fireEvent.click(neighborCard);
    expect(screen.getAllByText('订单客户').length).toBeGreaterThanOrEqual(1);
  });

  it('keeps representative relation labels visible by default even with many edges', () => {
    render(
      <ObjectRelationGraph
        result={starResult(12, { withGroups: false })}
        objectTypes={objectTypes}
        linkTypes={linkTypes}
        pending={false}
        onNodeOpen={vi.fn()}
      />
    );

    // 超过 10 条边时仍默认展示代表边的关系标签（不会整图隐藏）
    expect(document.querySelectorAll('.object-graph-edge-label').length).toBeGreaterThanOrEqual(1);
  });
});

describe('tooltipPosition', () => {
  const base = {
    anchorX: 400,
    anchorY: 260,
    nodeWidth: 120,
    nodeHeight: 32,
    canvasWidth: 780,
    canvasHeight: 520
  };

  it('sits beside the node without covering it', () => {
    const position = tooltipPosition(base);
    expect(position.placement).toBe('right');
    // 左边缘在节点右边缘之外，右下角展开按钮（外溢 7px）不会被压住
    expect(position.left).toBeGreaterThanOrEqual(base.anchorX + base.nodeWidth / 2 + 7);
  });

  it('flips to the left when the node is near the right edge', () => {
    const anchorX = 720;
    const position = tooltipPosition({ ...base, anchorX });
    expect(position.placement).toBe('left');
    expect(position.left + TOOLTIP_WIDTH).toBeLessThanOrEqual(anchorX - base.nodeWidth / 2);
    expect(position.left).toBeGreaterThanOrEqual(12);
  });

  it('keeps the popup inside the canvas', () => {
    const bottom = tooltipPosition({ ...base, anchorY: 500 });
    expect(bottom.top + TOOLTIP_HEIGHT_ESTIMATE).toBeLessThanOrEqual(base.canvasHeight);
    const top = tooltipPosition({ ...base, anchorY: 0 });
    expect(top.top).toBe(12);
  });
});

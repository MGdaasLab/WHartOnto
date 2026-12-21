import { describe, expect, it } from 'vitest';
import type { ObjectTraversalResult, OntologyLinkType, OntologyObjectType } from '../../api/types';
import { buildGraphViewModel, displayNameOf, relationColors, truncateGraphLabel } from './objectGraphModel';

const objectTypes: OntologyObjectType[] = [
  { id: 'store-type', projectId: 'p1', code: 'store', name: '门店', primaryKeyProperty: 'id', status: 'ACTIVE' },
  { id: 'batch-type', projectId: 'p1', code: 'batch', name: '批次', primaryKeyProperty: 'id', status: 'ACTIVE' }
];

const linkTypes: OntologyLinkType[] = [
  { id: 'lt-batch', projectId: 'p1', code: 'store_batch', name: '批次所在门店', sourceObjectTypeId: 'batch-type', targetObjectTypeId: 'store-type', cardinality: 'MANY_TO_ONE' },
  { id: 'lt-stock', projectId: 'p1', code: 'store_stock', name: '库存快照', sourceObjectTypeId: 'store-type', targetObjectTypeId: 'store-type', cardinality: 'MANY_TO_MANY' }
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

function starResult(neighborCount: number, options?: { groups?: boolean }): ObjectTraversalResult {
  const nodes = [
    { depth: 0, object: object('center', 'store-type', 'SH-1001') },
    ...Array.from({ length: neighborCount }, (_, index) => ({
      depth: 1,
      object: object(`batch-${index}`, 'batch-type', `B-${String(index).padStart(3, '0')}`)
    }))
  ];
  const edges = Array.from({ length: neighborCount }, (_, index) => ({
    linkId: `link-${index}`,
    linkTypeId: 'lt-batch',
    sourceObjectId: 'center',
    targetObjectId: `batch-${index}`
  }));
  return {
    nodes,
    edges,
    reachedDepth: 1,
    truncated: false,
    groups: options?.groups === false
      ? []
      : [{ linkTypeId: 'lt-batch', neighborObjectTypeId: 'batch-type', direction: 'OUTGOING', count: neighborCount }]
  };
}

describe('relationColors', () => {
  it('assigns stable colors per link type regardless of input order', () => {
    const forward = relationColors(linkTypes);
    const reversed = relationColors([...linkTypes].reverse());
    expect(forward.get('lt-batch')).toBe(reversed.get('lt-batch'));
    expect(forward.get('lt-stock')).toBe(reversed.get('lt-stock'));
    expect(forward.get('lt-batch')).not.toBe(forward.get('lt-stock'));
  });

  it('falls back to a stable hash color for unknown link types', () => {
    const { edges } = buildGraphViewModel({
      result: starResult(1),
      linkTypes: [],
      objectTypes
    });
    expect(edges[0].color).toMatch(/^#[0-9a-f]{6}$/i);
  });
});

describe('truncateGraphLabel', () => {
  it('truncates long primary keys with ellipsis', () => {
    expect(truncateGraphLabel('B-0923')).toBe('B-0923');
    expect(truncateGraphLabel('B-20260930-0001')).toBe('B-202…0001');
  });
});

describe('displayNameOf', () => {
  it('prefers name, then *_name, then the primary key', () => {
    expect(displayNameOf({ ...object('o1', 'store-type', 'SH-1001'), properties: { name: '南京鼓楼店' } })).toBe('南京鼓楼店');
    expect(displayNameOf({ ...object('o2', 'store-type', 'SH-1001'), properties: { store_name: '南京鼓楼店', city: '南京' } })).toBe('南京鼓楼店');
    expect(displayNameOf({ ...object('o3', 'store-type', 'SH-1001'), properties: { city: '南京' } })).toBe('SH-1001');
  });

  it('ignores masked and blank values', () => {
    expect(displayNameOf({ ...object('o4', 'store-type', 'SH-1001'), properties: { name: '***', store_name: '  ' } })).toBe('SH-1001');
  });
});

describe('buildGraphViewModel', () => {
  it('labels neighbours with the display name instead of the primary key', () => {
    const model = buildGraphViewModel({
      result: {
        nodes: [
          { depth: 0, object: { ...object('center', 'store-type', 'SH-1001'), properties: { store_name: '南京鼓楼店' } } },
          { depth: 1, object: { ...object('batch-0', 'batch-type', 'B-000'), properties: { batch_name: '示例商品A 库存1' } } }
        ],
        edges: [{ linkId: 'link-0', linkTypeId: 'lt-batch', sourceObjectId: 'center', targetObjectId: 'batch-0' }],
        reachedDepth: 1,
        truncated: false
      },
      linkTypes,
      objectTypes
    });

    const center = model.nodes.find((node) => node.kind === 'center')!;
    const neighbor = model.nodes.find((node) => node.kind === 'neighbor')!;
    expect(center.displayName).toBe('南京鼓楼店');
    expect(neighbor.displayName).toBe('示例商品A 库存1');
    expect(neighbor.primaryKey).toBe('B-000');
    // 节点宽度随文本自适应，而不是固定圆直径
    expect(neighbor.width).toBeGreaterThan(76);
    expect(neighbor.height).toBe(32);
  });

  it('carries the neighbour type name on the legend instead of every node', () => {
    const model = buildGraphViewModel({ result: starResult(3), linkTypes, objectTypes });
    expect(model.legend[0]).toMatchObject({ label: '批次所在门店', typeName: '批次', count: 3 });
  });

  it('adapts density to the canvas instead of shrinking everything', () => {
    const narrow = buildGraphViewModel({ result: starResult(6), linkTypes, objectTypes, viewport: { width: 620, height: 180 } });
    const wide = buildGraphViewModel({ result: starResult(6), linkTypes, objectTypes, viewport: { width: 780, height: 520 } });

    const narrowNeighbors = narrow.nodes.filter((node) => node.kind === 'neighbor').length;
    const wideNeighbors = wide.nodes.filter((node) => node.kind === 'neighbor').length;
    // 矮画布：少放几个邻居、多折叠，换来仍然可读的缩放
    expect(narrowNeighbors).toBeLessThanOrEqual(wideNeighbors);
    expect(narrow.estimatedZoom).toBeGreaterThan(0.4);
    expect(wide.estimatedZoom).toBeGreaterThan(0.9);
  });

  it('collapses a large group into visible neighbours plus an aggregate node', () => {
    const model = buildGraphViewModel({ result: starResult(10), linkTypes, objectTypes });
    const neighborNodes = model.nodes.filter((node) => node.kind === 'neighbor');
    const aggregateNodes = model.nodes.filter((node) => node.kind === 'aggregate');

    expect(model.nodes[0].kind).toBe('center');
    expect(neighborNodes.length).toBeGreaterThanOrEqual(1);
    expect(aggregateNodes).toHaveLength(1);
    expect(aggregateNodes[0].aggregateCount).toBe(10 - neighborNodes.length);
    expect(aggregateNodes[0].label).toBe(`+${10 - neighborNodes.length}`);
    expect(model.foldedCount).toBe(10 - neighborNodes.length);
    expect(model.legend[0]).toMatchObject({ label: '批次所在门店', count: 10 });
  });

  it('keeps every neighbour visible when the group is small', () => {
    const model = buildGraphViewModel({ result: starResult(3), linkTypes, objectTypes });
    const neighborNodes = model.nodes.filter((node) => node.kind === 'neighbor');
    expect(neighborNodes).toHaveLength(3);
    expect(model.nodes.some((node) => node.kind === 'aggregate')).toBe(false);
    expect(model.foldedCount).toBe(0);
  });

  it('uses exact backend group counts even when nodes are truncated', () => {
    const truncated: ObjectTraversalResult = {
      ...starResult(3),
      truncated: true,
      groups: [{ linkTypeId: 'lt-batch', neighborObjectTypeId: 'batch-type', direction: 'OUTGOING', count: 23 }]
    };
    const model = buildGraphViewModel({ result: truncated, linkTypes, objectTypes });
    const aggregate = model.nodes.find((node) => node.kind === 'aggregate');
    const neighborCount = model.nodes.filter((node) => node.kind === 'neighbor').length;
    expect(aggregate).toBeDefined();
    expect(aggregate!.aggregateCount).toBe(23 - neighborCount);
    expect(model.legend[0]).toMatchObject({ linkTypeId: 'lt-batch', count: 23 });
  });

  it('adds aggregate-only groups for relations counted by the backend but not loaded', () => {
    // 截断场景：后端说「开单门店 100 个」，但 maxNodes 只装下了「门店库存」的 2 个邻居。
    const truncated: ObjectTraversalResult = {
      nodes: [
        { depth: 0, object: object('center', 'store-type', 'NJ02') },
        { depth: 1, object: object('stock-1', 'batch-type', 'STK-1') },
        { depth: 1, object: object('stock-2', 'batch-type', 'STK-2') }
      ],
      edges: [
        { linkId: 'ls1', linkTypeId: 'lt-stock', sourceObjectId: 'center', targetObjectId: 'stock-1' },
        { linkId: 'ls2', linkTypeId: 'lt-stock', sourceObjectId: 'center', targetObjectId: 'stock-2' }
      ],
      reachedDepth: 1,
      truncated: true,
      groups: [
        { linkTypeId: 'lt-stock', neighborObjectTypeId: 'batch-type', direction: 'OUTGOING', count: 5 },
        { linkTypeId: 'lt-batch', neighborObjectTypeId: 'batch-type', direction: 'INCOMING', count: 100 }
      ]
    };
    const model = buildGraphViewModel({ result: truncated, linkTypes, objectTypes });
    const aggregates = model.nodes.filter((node) => node.kind === 'aggregate');

    // 未加载的关系也要在图上出现一个聚合节点，避免图例与图不一致
    expect(aggregates).toHaveLength(2);
    expect(aggregates.map((node) => node.aggregateCount).sort((left, right) => left! - right!)).toEqual([3, 100]);
    expect(aggregates.find((node) => node.aggregateCount === 100)?.linkTypeId).toBe('lt-batch');
    // 该聚合节点带上展开所需的关系/方向/父对象信息
    const orphan = aggregates.find((node) => node.aggregateCount === 100)!;
    expect(orphan).toMatchObject({
      direction: 'INCOMING',
      parentObjectId: 'center',
      parentObjectTypeId: 'store-type',
      parentObjectKey: 'key-center'
    });
  });

  it('drops nodes and edges of hidden relation types but keeps the legend entry', () => {
    const model = buildGraphViewModel({
      result: starResult(3),
      linkTypes,
      objectTypes,
      hiddenLinkTypeIds: new Set(['lt-batch'])
    });
    expect(model.nodes).toHaveLength(1);
    expect(model.nodes[0].kind).toBe('center');
    expect(model.edges).toHaveLength(0);
    expect(model.legend).toHaveLength(1);
  });

  it('merges increment results and rebases depth on the expanded root', () => {
    const base: ObjectTraversalResult = {
      nodes: [
        { depth: 0, object: object('center', 'store-type', 'SH-1001') },
        { depth: 1, object: object('batch-0', 'batch-type', 'B-000') }
      ],
      edges: [{ linkId: 'link-0', linkTypeId: 'lt-batch', sourceObjectId: 'center', targetObjectId: 'batch-0' }],
      reachedDepth: 1,
      truncated: false,
      groups: [{ linkTypeId: 'lt-batch', neighborObjectTypeId: 'batch-type', direction: 'OUTGOING', count: 1 }]
    };
    const model = buildGraphViewModel({
      result: base,
      linkTypes,
      objectTypes,
      increments: [
        {
          rootObjectId: 'batch-0',
          nodes: [
            { depth: 0, object: object('batch-0', 'batch-type', 'B-000') },
            { depth: 1, object: object('store-2', 'store-type', 'SH-2002') }
          ],
          edges: [{ linkId: 'link-expand', linkTypeId: 'lt-batch', sourceObjectId: 'store-2', targetObjectId: 'batch-0' }]
        }
      ]
    });
    const expanded = model.nodes.find((node) => node.id === 'store-2');
    expect(expanded).toBeDefined();
    expect(expanded!.depth).toBe(2);
    expect(model.edges.some((edge) => edge.id === 'link-expand')).toBe(true);
  });

  it('assigns deterministic positions and one relation label per group', () => {
    const first = buildGraphViewModel({ result: starResult(4), linkTypes, objectTypes });
    const second = buildGraphViewModel({ result: starResult(4), linkTypes, objectTypes });
    expect(first.nodes.map((node) => [node.id, node.x, node.y])).toEqual(second.nodes.map((node) => [node.id, node.x, node.y]));
    expect(first.legend).toHaveLength(1);
  });

  it('returns an empty model when the traversal has no nodes', () => {
    const model = buildGraphViewModel({
      result: { nodes: [], edges: [], reachedDepth: 0, truncated: false, groups: [] },
      linkTypes,
      objectTypes
    });
    expect(model.nodes).toEqual([]);
    expect(model.edges).toEqual([]);
    expect(model.legend).toEqual([]);
  });
});

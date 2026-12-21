import { describe, expect, it } from 'vitest';
import type { Edge, Node } from '@xyflow/react';
import {
  autoLayoutNodes,
  buildFieldChanges,
  buildLayoutChange,
  buildObjectCreateChange,
  buildObjectUpdateChange,
  buildPropertyCreateChange,
  buildPropertyDeleteChange,
  buildPropertyUpdateChange,
  deriveDiffPresentation,
  groupChangesByKind,
  mergeWorkingChange,
  summarizeBranchStatus
} from './ontologyWorkflow';

const FALLBACK_NODE_WIDTH = 220;
const FALLBACK_NODE_HEIGHT = 200;

function readTestDimension(measured: number | undefined, declared: number | undefined, fallback: number) {
  const value = [measured, declared].find((candidate) => (
    typeof candidate === 'number' && Number.isFinite(candidate) && candidate > 0
  ));
  return value ?? fallback;
}

function expectNoNodeOverlaps(nodes: Array<Node<{ label: string }>>) {
  for (let leftIndex = 0; leftIndex < nodes.length; leftIndex += 1) {
    for (let rightIndex = leftIndex + 1; rightIndex < nodes.length; rightIndex += 1) {
      const left = nodes[leftIndex];
      const right = nodes[rightIndex];
      const leftWidth = readTestDimension(left.measured?.width, left.width, FALLBACK_NODE_WIDTH);
      const leftHeight = readTestDimension(left.measured?.height, left.height, FALLBACK_NODE_HEIGHT);
      const rightWidth = readTestDimension(right.measured?.width, right.width, FALLBACK_NODE_WIDTH);
      const rightHeight = readTestDimension(right.measured?.height, right.height, FALLBACK_NODE_HEIGHT);
      const separated = left.position.x + leftWidth <= right.position.x
        || right.position.x + rightWidth <= left.position.x
        || left.position.y + leftHeight <= right.position.y
        || right.position.y + rightHeight <= left.position.y;

      expect(separated, `${left.id} overlaps ${right.id}`).toBe(true);
    }
  }
}

describe('ontology workflow helpers', () => {
  it('builds an object.create diff with UUID entity id', () => {
    const change = buildObjectCreateChange({
      id: '00000000-0000-0000-0000-000000000501',
      code: 'contract',
      name: '合同',
      description: '合同对象',
      primaryKeyProperty: 'id'
    });

    expect(change.type).toBe('object.create');
    expect(change.entityId).toBe('00000000-0000-0000-0000-000000000501');
    expect(change.summary).toBe('新增对象：合同');
    expect(change.after).toMatchObject({ code: 'contract', name: '合同' });
  });

  it('builds a layout.update diff with serialized layout json', () => {
    const change = buildLayoutChange('{"nodes":[],"edges":[]}');
    expect(change).toMatchObject({
      type: 'layout.update',
      entityId: 'canvas',
      entityName: '画布',
      summary: '更新画布布局'
    });
    expect(change.after).toEqual({ layoutJson: '{"nodes":[],"edges":[]}' });
  });

  it('builds property diffs for create, update, and delete', () => {
    const property = {
      id: '00000000-0000-0000-0000-000000000801',
      projectId: 'p1',
      objectTypeId: '00000000-0000-0000-0000-000000000701',
      code: 'customer_name',
      name: '客户姓名',
      dataType: 'string',
      required: true,
      ruleJson: '{}',
      sourceRef: 'crm.customer.name',
      sortOrder: 10
    };

    expect(buildPropertyCreateChange(property)).toMatchObject({
      type: 'property.create',
      entityId: property.id,
      summary: '新增属性：客户姓名'
    });
    expect(buildPropertyUpdateChange(property, { ...property, name: '客户名称' })).toMatchObject({
      type: 'property.update',
      entityId: property.id,
      summary: '修改属性：客户名称'
    });
    expect(buildPropertyDeleteChange(property)).toMatchObject({
      type: 'property.delete',
      entityId: property.id,
      summary: '删除属性：客户姓名'
    });
  });

  it('merges create then update into one create diff', () => {
    const created = buildObjectCreateChange({
      id: '00000000-0000-0000-0000-000000000901',
      code: 'contract',
      name: '合同'
    });
    const updated = buildObjectUpdateChange(
      { id: created.entityId, code: 'contract', name: '合同' },
      { id: created.entityId, code: 'contract', name: '合同主档', description: '更新后' }
    );

    const merged = mergeWorkingChange([created], updated);

    expect(merged).toHaveLength(1);
    expect(merged[0]).toMatchObject({
      type: 'object.create',
      entityName: '合同主档',
      after: expect.objectContaining({ name: '合同主档', description: '更新后' })
    });
  });

  it('derives visual states and field-level changes from working changes', () => {
    const objectUpdate = buildObjectUpdateChange(
      { id: 'customer', code: 'customer', name: '客户', primaryKeyProperty: 'id' },
      { id: 'customer', code: 'customer', name: '企业客户', primaryKeyProperty: 'customer_id' }
    );
    const propertyDelete = buildPropertyDeleteChange({
      id: 'prop1',
      projectId: 'p1',
      objectTypeId: 'customer',
      code: 'name',
      name: '客户姓名',
      dataType: 'string',
      required: false,
      ruleJson: '{}',
      sortOrder: 10
    });

    const presentation = deriveDiffPresentation([objectUpdate, propertyDelete]);

    expect(presentation.objects.get('customer')).toBe('updated');
    expect(presentation.properties.get('prop1')).toBe('deleted');
    expect(buildFieldChanges(objectUpdate)).toEqual([
      { field: 'name', before: '客户', after: '企业客户' },
      { field: 'primaryKeyProperty', before: 'id', after: 'customer_id' }
    ]);
  });

  it('groups changes for the working tree list', () => {
    const groups = groupChangesByKind([
      buildObjectCreateChange({ id: '00000000-0000-0000-0000-000000000502', code: 'customer', name: '客户' }),
      buildLayoutChange('{"nodes":[]}')
    ]);

    expect(groups).toEqual([
      { key: 'object.create', label: '新增节点', changes: expect.any(Array) },
      { key: 'layout.update', label: '布局变更', changes: expect.any(Array) }
    ]);
  });

  it('summarizes branch status for the canvas status badge', () => {
    expect(summarizeBranchStatus(undefined, 2, 0, 'DRAFT')).toBe('main @ v2');
    expect(summarizeBranchStatus({ name: 'feature/a', status: 'OPEN' }, 2, 3, 'DRAFT')).toBe('feature/a · 3 个未提交变更 · OPEN');
    expect(summarizeBranchStatus({ name: 'feature/a', status: 'SUBMITTED' }, 2, 0, 'SUBMITTED')).toBe('feature/a · proposal SUBMITTED');
  });

  it('lays out connected nodes from left to right and keeps isolated nodes', () => {
    const nodes: Array<Node<{ label: string }>> = [
      { id: 'order', position: { x: 500, y: 300 }, data: { label: '订单' } },
      { id: 'customer', position: { x: 300, y: 200 }, data: { label: '客户' } },
      { id: 'invoice', position: { x: 100, y: 100 }, data: { label: '发票' } },
      { id: 'line', position: { x: 700, y: 400 }, data: { label: '明细' } }
    ];
    const edges: Edge[] = [
      { id: 'e1', source: 'customer', target: 'order' },
      { id: 'e2', source: 'order', target: 'line' }
    ];

    const layout = autoLayoutNodes(nodes, edges);
    const byId = new Map(layout.map((node) => [node.id, node]));

    expect(byId.get('customer')!.position.x).toBeLessThan(byId.get('order')!.position.x);
    expect(byId.get('order')!.position.x).toBeLessThan(byId.get('line')!.position.x);
    expect(byId.get('invoice')).toBeDefined();
    expect(byId.get('invoice')!.position.x).toBeGreaterThan(byId.get('line')!.position.x);
  });

  it('spaces nodes in the same column by their measured heights', () => {
    const nodes: Array<Node<{ label: string }>> = [
      {
        id: 'tall',
        position: { x: 0, y: 0 },
        measured: { width: 220, height: 220 },
        data: { label: '高卡片' }
      },
      {
        id: 'short',
        position: { x: 0, y: 100 },
        measured: { width: 220, height: 100 },
        data: { label: '矮卡片' }
      }
    ];

    const layout = autoLayoutNodes(nodes, []);

    expect(layout[0].position).toEqual({ x: 80, y: 80 });
    expect(layout[1].position).toEqual({ x: 80, y: 340 });
    expectNoNodeOverlaps(layout);
  });

  it('spaces columns by the widest node and falls back for invalid dimensions', () => {
    const nodes: Array<Node<{ label: string }>> = [
      {
        id: 'wide-root',
        position: { x: 0, y: 0 },
        measured: { width: 340 },
        width: 180,
        height: 100,
        data: { label: '宽根节点' }
      },
      {
        id: 'narrow-root',
        position: { x: 0, y: 100 },
        measured: { width: 180, height: 100 },
        data: { label: '窄根节点' }
      },
      {
        id: 'declared',
        position: { x: 100, y: 0 },
        width: 280,
        height: 120,
        data: { label: '声明尺寸节点' }
      },
      {
        id: 'fallback',
        position: { x: 200, y: 0 },
        measured: { width: 0, height: Number.NaN },
        width: -1,
        height: Number.POSITIVE_INFINITY,
        data: { label: '回退尺寸节点' }
      },
      {
        id: 'leaf',
        position: { x: 300, y: 0 },
        measured: { width: 180, height: 100 },
        data: { label: '叶子节点' }
      }
    ];
    const edges: Edge[] = [
      { id: 'e1', source: 'wide-root', target: 'declared' },
      { id: 'e2', source: 'narrow-root', target: 'declared' },
      { id: 'e3', source: 'declared', target: 'fallback' },
      { id: 'e4', source: 'fallback', target: 'leaf' }
    ];

    const layout = autoLayoutNodes(nodes, edges);
    const byId = new Map(layout.map((node) => [node.id, node]));

    expect(byId.get('wide-root')!.position.x).toBe(80);
    expect(byId.get('declared')!.position.x).toBe(500);
    expect(byId.get('fallback')!.position.x).toBe(860);
    expect(byId.get('leaf')!.position.x).toBe(1160);
    expectNoNodeOverlaps(layout);
  });
});

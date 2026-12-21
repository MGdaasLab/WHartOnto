import { describe, expect, it } from 'vitest';
import type { OntologyDiffChange, OntologyLinkType, OntologyObjectType, OntologyProperty } from '../api/types';
import { buildCanvasEdges, buildCanvasNodes, indexPropertiesByObject } from './canvasModel';
import { buildObjectUpdateChange, buildPropertyCreateChange, deriveDiffPresentation } from './ontologyWorkflow';

describe('canvas model projection', () => {
  const objectTypes: OntologyObjectType[] = [
    { id: 'customer', projectId: 'p1', code: 'customer', name: '客户', status: 'DRAFT', primaryKeyProperty: 'id' }
  ];
  const properties: OntologyProperty[] = [
    { id: 'prop1', projectId: 'p1', objectTypeId: 'customer', code: 'name', name: '客户姓名', dataType: 'string', required: false, ruleJson: '{}', sortOrder: 10 }
  ];
  const links: OntologyLinkType[] = [
    { id: 'link1', projectId: 'p1', code: 'customer_order', name: '客户下单', sourceObjectTypeId: 'customer', targetObjectTypeId: 'order', cardinality: 'ONE_TO_MANY', ruleJson: '{}' }
  ];

  it('indexes properties by object id', () => {
    expect(indexPropertiesByObject(properties).get('customer')).toEqual(properties);
  });

  it('builds nodes with properties and visual state', () => {
    const changes: OntologyDiffChange[] = [
      buildObjectUpdateChange(objectTypes[0], { ...objectTypes[0], name: '企业客户' }),
      buildPropertyCreateChange({ id: 'prop2', projectId: 'p1', objectTypeId: 'customer', code: 'phone', name: '电话', dataType: 'string', required: false, ruleJson: '{}', sortOrder: 20 })
    ];
    const presentation = deriveDiffPresentation(changes);
    const nodes = buildCanvasNodes(objectTypes, indexPropertiesByObject(properties), new Map([['customer', { x: 10, y: 20 }]]), changes, presentation);

    expect(nodes[0].data.label).toBe('企业客户');
    expect(nodes[0].position).toEqual({ x: 10, y: 20 });
    expect(nodes[0].dragHandle).toBe('.node-card');
    expect(nodes[0].data.diffState).toBe('updated');
    expect(nodes[0].data.objectFieldDiffs).toEqual([{ field: 'name', before: '客户', after: '企业客户' }]);
    expect(nodes[0].data.properties.map((property) => property.code)).toEqual(['name', 'phone']);
    expect(nodes[0].data.properties[1].diffState).toBe('created');
  });

  it('uses a working layout update before saved canvas positions', () => {
    const changes: OntologyDiffChange[] = [{
      type: 'layout.update',
      entityId: 'canvas',
      entityName: '画布',
      id: 'change-layout-test',
      before: null,
      after: {
        layoutJson: JSON.stringify({
          nodes: [
            { id: 'customer', x: 80, y: 80 },
            { id: 'order', x: 340, y: 80 }
          ],
          edges: []
        })
      },
      summary: '更新画布布局'
    }];

    const nodes = buildCanvasNodes(
      [
        ...objectTypes,
        { id: 'order', projectId: 'p1', code: 'order', name: '订单', status: 'DRAFT' }
      ],
      new Map(),
      new Map([
        ['customer', { x: 520, y: 360 }],
        ['order', { x: 120, y: 260 }]
      ]),
      changes,
      deriveDiffPresentation(changes)
    );

    expect(nodes.find((node) => node.id === 'customer')?.position).toEqual({ x: 80, y: 80 });
    expect(nodes.find((node) => node.id === 'order')?.position).toEqual({ x: 340, y: 80 });
  });

  it('marks deleted links as visual previews', () => {
    const changes: OntologyDiffChange[] = [{
      id: 'change-link-delete-link1',
      type: 'link.delete',
      entityId: 'link1',
      entityName: '客户下单',
      before: links[0],
      after: null,
      summary: '删除链接：客户下单'
    }];
    const edges = buildCanvasEdges(links, changes, deriveDiffPresentation(changes));

    expect(edges[0].id).toBe('link1');
    expect(edges[0].type).toBe('ontology');
    expect(edges[0].data).toMatchObject({ diffState: 'deleted' });
    expect(edges[0].className).toContain('edge-diff-deleted');
  });
});


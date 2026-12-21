import { describe, expect, it } from 'vitest';
import type {
  ActionTypeSummary,
  GrantEntry,
  ObjectQueryExpression,
  OntologyObjectType,
  OntologyProperty
} from '../api/types';
import {
  buildGrantMatrix,
  buildMemberGrantPayload,
  describeCondition,
  emptyConditionEditorState,
  type GrantMatrixModel
} from './dataPermissionsModel';

const types: OntologyObjectType[] = [
  { id: 'type-customer', projectId: 'p1', code: 'customer', name: '客户', status: 'ACTIVE' },
  { id: 'type-order', projectId: 'p1', code: 'order', name: '订单', status: 'ACTIVE' }
];

const propertiesByType: Record<string, OntologyProperty[]> = {
  'type-customer': [
    { id: 'prop-name', projectId: 'p1', objectTypeId: 'type-customer', code: 'name', name: '名称', dataType: 'string', required: false, sortOrder: 1 },
    { id: 'prop-level', projectId: 'p1', objectTypeId: 'type-customer', code: 'level', name: '等级', dataType: 'string', required: false, sortOrder: 2 }
  ],
  'type-order': [
    { id: 'prop-amount', projectId: 'p1', objectTypeId: 'type-order', code: 'amount', name: '金额', dataType: 'number', required: false, sortOrder: 1 }
  ]
};

const actions: ActionTypeSummary[] = [
  { id: 'act-freeze', code: 'freeze', name: '冻结', targetObjectTypeId: 'type-customer', status: 'ENABLED', parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1 },
  { id: 'act-close', code: 'close', name: '关单', targetObjectTypeId: 'type-order', status: 'ENABLED', parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1 }
];

describe('buildGrantMatrix', () => {
  it('groups grants into a per-type matrix with type deny, property view/edit columns and action toggles', () => {
    const grants: GrantEntry[] = [
      { grantType: 'OBJECT_TYPE_DENY', objectTypeId: 'type-customer' },
      { grantType: 'PROPERTY_VIEW_DENY', objectTypeId: 'type-customer', propertyId: 'prop-name' },
      { grantType: 'PROPERTY_EDIT_DENY', objectTypeId: 'type-customer', propertyId: 'prop-level' },
      { grantType: 'ACTION_APPLY_DENY', objectTypeId: 'type-customer', actionTypeId: 'act-freeze' },
      // 未知类型/属性/动作引用（模型已被删改）不应让页面崩溃或出现在矩阵里
      { grantType: 'OBJECT_TYPE_DENY', objectTypeId: 'type-missing' },
      { grantType: 'PROPERTY_VIEW_DENY', objectTypeId: 'type-customer', propertyId: 'prop-gone' },
      { grantType: 'ACTION_APPLY_DENY', objectTypeId: 'type-customer', actionTypeId: 'act-gone' }
    ];

    const matrix = buildGrantMatrix(grants, types, propertiesByType, actions);

    expect(matrix.typeRows).toHaveLength(2);
    const customer = matrix.typeRows[0];
    expect(customer.typeId).toBe('type-customer');
    expect(customer.typeDeny).toBe(true);
    expect(customer.properties.map((property) => [property.id, property.viewDeny, property.editDeny])).toEqual([
      ['prop-name', true, false],
      ['prop-level', false, true]
    ]);    expect(customer.actions.map((action) => [action.id, action.applyDeny])).toEqual([['act-freeze', true]]);

    const order = matrix.typeRows[1];
    expect(order.typeDeny).toBe(false);
    expect(order.properties.map((property) => property.viewDeny)).toEqual([false]);
    expect(order.actions.map((action) => action.applyDeny)).toEqual([false]);
  });
});

describe('buildMemberGrantPayload', () => {
  const baseMatrix: GrantMatrixModel = {
    typeRows: [
      {
        typeId: 'type-customer',
        typeName: '客户',
        typeDeny: true,
        properties: [
          { id: 'prop-name', code: 'name', name: '名称', viewDeny: true, editDeny: false },
          { id: 'prop-level', code: 'level', name: '等级', viewDeny: false, editDeny: true }
        ],
        actions: [{ id: 'act-freeze', name: '冻结', applyDeny: true }]
      },
      {
        typeId: 'type-order',
        typeName: '订单',
        typeDeny: false,
        properties: [{ id: 'prop-amount', code: 'amount', name: '金额', viewDeny: false, editDeny: false }],
        actions: [{ id: 'act-close', name: '关单', applyDeny: false }]
      }
    ]
  };

  it('builds a full PUT payload from the drawer state', () => {
    const payload = buildMemberGrantPayload(baseMatrix, ['marking-1', 'marking-2']);

    expect(payload.grants).toEqual([
      { grantType: 'OBJECT_TYPE_DENY', objectTypeId: 'type-customer', propertyId: null, actionTypeId: null },
      { grantType: 'PROPERTY_VIEW_DENY', objectTypeId: 'type-customer', propertyId: 'prop-name', actionTypeId: null },
      { grantType: 'PROPERTY_EDIT_DENY', objectTypeId: 'type-customer', propertyId: 'prop-level', actionTypeId: null },
      { grantType: 'ACTION_APPLY_DENY', objectTypeId: 'type-customer', propertyId: null, actionTypeId: 'act-freeze' }
    ]);
    expect(payload.clearanceMarkingIds).toEqual(['marking-1', 'marking-2']);
  });

  it('omits all entries for a type once every deny is cleared', () => {
    const cleared: GrantMatrixModel = {
      typeRows: baseMatrix.typeRows.map((row) =>
        row.typeId === 'type-customer'
          ? {
              ...row,
              typeDeny: false,
              properties: row.properties.map((property) => ({ ...property, viewDeny: false, editDeny: false })),
              actions: row.actions.map((action) => ({ ...action, applyDeny: false }))
            }
          : row
      )
    };

    const payload = buildMemberGrantPayload(cleared, []);

    expect(payload.grants).toEqual([]);
    expect(payload.clearanceMarkingIds).toEqual([]);
  });
});

describe('condition editor helpers', () => {
  it('builds an undefined condition when no predicate rows are filled', () => {
    const state = emptyConditionEditorState();
    expect(state.combinator).toBe('AND');
    expect(state.predicates).toHaveLength(0);
  });
});

describe('describeCondition（条件可读表达式）', () => {
  const names: Record<string, string> = {
    sales_id: '销售',
    region: '区域',
    amount: '金额',
    level: '客户等级'
  };

  it('renders a single predicate with display name and symbol operator', () => {
    const condition: ObjectQueryExpression = { kind: 'PREDICATE', operator: 'EQ', property: 'sales_id', value: 'S100012' };
    expect(describeCondition(condition, names)).toBe('销售 = S100012');
  });

  it('keeps the raw property code when no display name is known', () => {
    const condition: ObjectQueryExpression = { kind: 'PREDICATE', operator: 'NE', property: 'ghost', value: 'x' };
    expect(describeCondition(condition, names)).toBe('ghost ≠ x');
  });

  it('maps every operator to its expected label', () => {
    expect(describeCondition({ kind: 'PREDICATE', operator: 'GT', property: 'amount', value: 100 }, names)).toBe('金额 > 100');
    expect(describeCondition({ kind: 'PREDICATE', operator: 'GTE', property: 'amount', value: 10000 }, names)).toBe('金额 ≥ 10000');
    expect(describeCondition({ kind: 'PREDICATE', operator: 'LT', property: 'amount', value: 5 }, names)).toBe('金额 < 5');
    expect(describeCondition({ kind: 'PREDICATE', operator: 'LTE', property: 'amount', value: 5 }, names)).toBe('金额 ≤ 5');
    expect(describeCondition({ kind: 'PREDICATE', operator: 'CONTAINS', property: 'memo', value: '华' })).toBe('memo 包含 华');
    expect(describeCondition({ kind: 'PREDICATE', operator: 'EXISTS', property: 'memo' })).toBe('memo 有值');
  });

  it('renders IN as 属于 (a, b, c)', () => {
    const condition: ObjectQueryExpression = { kind: 'PREDICATE', operator: 'IN', property: 'level', value: ['GOLD', 'VIP'] };
    expect(describeCondition(condition, names)).toBe('客户等级 属于 (GOLD, VIP)');
  });

  it('combines a flat GROUP with 且 / 或', () => {
    const condition: ObjectQueryExpression = {
      kind: 'GROUP',
      operator: 'AND',
      children: [
        { kind: 'PREDICATE', operator: 'EQ', property: 'region', value: '华东' },
        { kind: 'PREDICATE', operator: 'GTE', property: 'amount', value: 10000 }
      ]
    };
    expect(describeCondition(condition, names)).toBe('区域 = 华东 且 金额 ≥ 10000');
  });

  it('parenthesizes nested groups with a different operator', () => {
    const condition: ObjectQueryExpression = {
      kind: 'GROUP',
      operator: 'AND',
      children: [
        { kind: 'PREDICATE', operator: 'EQ', property: 'region', value: '华东' },
        {
          kind: 'GROUP',
          operator: 'OR',
          children: [
            { kind: 'PREDICATE', operator: 'GTE', property: 'amount', value: 10000 },
            { kind: 'PREDICATE', operator: 'EQ', property: 'level', value: 'VIP' }
          ]
        }
      ]
    };
    expect(describeCondition(condition, names)).toBe('区域 = 华东 且 (金额 ≥ 10000 或 客户等级 = VIP)');
  });

  it('renders NOT as 非(…)', () => {
    const condition: ObjectQueryExpression = {
      kind: 'GROUP',
      operator: 'NOT',
      children: [{ kind: 'PREDICATE', operator: 'EQ', property: 'level', value: 'VIP' }]
    };
    expect(describeCondition(condition, names)).toBe('非(客户等级 = VIP)');
  });

  it('returns null for empty conditions (always-true rules)', () => {
    expect(describeCondition(null)).toBeNull();
    expect(describeCondition(undefined)).toBeNull();
  });

  it('falls back to raw JSON for malformed expressions', () => {
    expect(describeCondition({ kind: 'WEIRD' } as unknown as ObjectQueryExpression)).toBe('{"kind":"WEIRD"}');
  });
});

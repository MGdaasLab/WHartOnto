import { describe, expect, it } from 'vitest';
import type { AiToolEvent, OntologyDiffChange } from '../api/types';
import { applyAiToolEvents } from './aiToolEvents';

describe('AI tool event adapter', () => {
  it('applies backend-produced update on top of existing create using merge semantics', () => {
    const created: OntologyDiffChange = {
      id: 'change-object-customer',
      type: 'object.create',
      entityId: 'customer',
      entityName: '客户',
      before: null,
      after: { id: 'customer', code: 'customer', name: '客户' },
      summary: '新增对象：客户'
    };
    const event = appliedEvent({
      id: 'change-object-update-customer',
      type: 'object.update',
      entityId: 'customer',
      entityName: '企业客户',
      before: { id: 'customer', code: 'customer', name: '客户' },
      after: { id: 'customer', code: 'customer', name: '企业客户', description: '更新后' },
      summary: '修改对象：企业客户'
    });

    const result = applyAiToolEvents([created], [event]);

    expect(result.changes).toHaveLength(1);
    expect(result.changes[0]).toMatchObject({
      id: 'change-object-customer',
      type: 'object.create',
      entityName: '企业客户',
      after: expect.objectContaining({ name: '企业客户', description: '更新后' })
    });
    expect(result.appliedChangeIds).toEqual(['change-object-customer']);
  });

  it('ignores failed events', () => {
    const existing = objectUpdateChange('customer', '客户');
    const event: AiToolEvent = {
      toolCallId: 'tool-1',
      type: 'object.update',
      status: 'FAILED',
      message: 'Could not update',
      change: objectUpdateChange('customer', '企业客户'),
      errorCode: 'AI_TOOL_FAILED'
    };

    const result = applyAiToolEvents([existing], [event]);

    expect(result.changes).toEqual([existing]);
    expect(result.appliedChangeIds).toEqual([]);
  });

  it('ignores applied events with invalid diff type', () => {
    const current = [objectUpdateChange('customer', '客户')];
    const event = appliedEvent({
      ...objectUpdateChange('customer', '企业客户'),
      type: 'object.rename'
    } as unknown as OntologyDiffChange);

    const result = applyAiToolEvents(current, [event]);

    expect(result.changes).toEqual(current);
    expect(result.appliedChangeIds).toEqual([]);
  });

  it('ignores skipped events', () => {
    const current = [objectUpdateChange('customer', '客户')];
    const event: AiToolEvent = {
      toolCallId: 'tool-1',
      type: 'object.update',
      status: 'SKIPPED',
      message: 'No change needed',
      change: objectUpdateChange('customer', '企业客户')
    };

    const result = applyAiToolEvents(current, [event]);

    expect(result.changes).toEqual(current);
    expect(result.appliedChangeIds).toEqual([]);
  });

  it('replaces existing layout changes and reports only the final layout id', () => {
    const existingLayout: OntologyDiffChange = {
      id: 'change-layout-old',
      type: 'layout.update',
      entityId: 'canvas',
      entityName: '画布',
      before: null,
      after: { layoutJson: '{"nodes":[]}' },
      summary: '更新画布布局'
    };
    const objectChange = objectUpdateChange('customer', '客户');
    const newLayout: OntologyDiffChange = {
      id: 'change-layout-new',
      type: 'layout.update',
      entityId: 'canvas',
      entityName: '画布',
      before: null,
      after: { layoutJson: '{"nodes":[{"id":"customer","x":120,"y":80}]}' },
      summary: '更新画布布局'
    };
    const finalLayout: OntologyDiffChange = {
      ...newLayout,
      id: 'change-layout-final',
      after: { layoutJson: '{"nodes":[{"id":"customer","x":200,"y":120}]}' }
    };

    const result = applyAiToolEvents([existingLayout, objectChange], [appliedEvent(newLayout), appliedEvent(finalLayout)]);

    expect(result.changes).toEqual([objectChange, finalLayout]);
    expect(result.appliedChangeIds).toEqual(['change-layout-final']);
  });

  it('reports the final tracked id once when multiple events merge into one object change', () => {
    const created: OntologyDiffChange = {
      id: 'change-object-customer',
      type: 'object.create',
      entityId: 'customer',
      entityName: '客户',
      before: null,
      after: { id: 'customer', code: 'customer', name: '客户' },
      summary: '新增对象：客户'
    };
    const firstUpdate = objectUpdateChange('customer', '企业客户');
    const secondUpdate = objectUpdateChange('customer', '核心客户');

    const result = applyAiToolEvents([created], [appliedEvent(firstUpdate), appliedEvent(secondUpdate)]);

    expect(result.changes).toHaveLength(1);
    expect(result.changes[0]).toMatchObject({
      id: 'change-object-customer',
      type: 'object.create',
      entityName: '核心客户'
    });
    expect(result.appliedChangeIds).toEqual(['change-object-customer']);
  });

  it('does not report a tracked id when create and delete cancel each other', () => {
    const created: OntologyDiffChange = {
      id: 'change-object-customer',
      type: 'object.create',
      entityId: 'customer',
      entityName: '客户',
      before: null,
      after: { id: 'customer', code: 'customer', name: '客户' },
      summary: '新增对象：客户'
    };
    const deleted: OntologyDiffChange = {
      id: 'change-object-delete-customer',
      type: 'object.delete',
      entityId: 'customer',
      entityName: '客户',
      before: { id: 'customer', code: 'customer', name: '客户' },
      after: null,
      summary: '删除对象：客户'
    };

    const result = applyAiToolEvents([], [appliedEvent(created), appliedEvent(deleted)]);

    expect(result.changes).toEqual([]);
    expect(result.appliedChangeIds).toEqual([]);
  });

  it('applies create/delete events whose null before/after keys were dropped by backend serialization', () => {
    const createdWithoutBefore = {
      id: 'change-customer',
      type: 'object.create',
      entityId: 'customer',
      entityName: '客户',
      after: { id: 'customer', code: 'customer', name: '客户' },
      summary: '新增对象：客户'
    } as unknown as OntologyDiffChange;
    const deletedWithoutAfter = {
      id: 'change-delete-order',
      type: 'object.delete',
      entityId: 'order',
      entityName: '订单',
      before: { id: 'order', code: 'order', name: '订单' },
      summary: '删除对象：订单'
    } as unknown as OntologyDiffChange;
    const existingOrder: OntologyDiffChange = {
      id: 'change-order',
      type: 'object.create',
      entityId: 'order',
      entityName: '订单',
      before: null,
      after: { id: 'order', code: 'order', name: '订单' },
      summary: '新增对象：订单'
    };

    const result = applyAiToolEvents([existingOrder], [
      appliedEvent(createdWithoutBefore),
      appliedEvent(deletedWithoutAfter)
    ]);

    expect(result.changes).toEqual([
      { ...createdWithoutBefore, before: null, after: createdWithoutBefore.after }
    ]);
    expect(result.appliedChangeIds).toEqual(['change-customer']);
  });

  it('ignores applied events missing both before and after fields', () => {
    const current = [objectUpdateChange('customer', '客户')];
    const { before: _before, after: _after, ...missingBoth } = objectUpdateChange('customer', '企业客户');

    const result = applyAiToolEvents(current, [
      appliedEvent(missingBoth as unknown as OntologyDiffChange)
    ]);

    expect(result.changes).toEqual(current);
    expect(result.appliedChangeIds).toEqual([]);
  });
});

function appliedEvent(change: OntologyDiffChange): AiToolEvent {
  return {
    toolCallId: `tool-${change.id}`,
    type: change.type,
    status: 'APPLIED',
    message: change.summary,
    change
  };
}

function objectUpdateChange(entityId: string, name: string): OntologyDiffChange {
  return {
    id: `change-object-update-${entityId}`,
    type: 'object.update',
    entityId,
    entityName: name,
    before: { id: entityId, code: entityId, name: '客户' },
    after: { id: entityId, code: entityId, name },
    summary: `修改对象：${name}`
  };
}

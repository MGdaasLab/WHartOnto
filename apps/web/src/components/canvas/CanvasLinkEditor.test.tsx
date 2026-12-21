import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { CanvasLinkEditor, type LinkEditorValue } from './CanvasLinkEditor';

describe('CanvasLinkEditor', () => {
  it('saves edited link fields', async () => {
    const onSave = vi.fn();
    const value: LinkEditorValue = {
      id: 'link1',
      code: 'customer_order',
      name: '客户下单',
      description: '',
      sourceObjectTypeId: 'customer',
      targetObjectTypeId: 'order',
      sourceName: '客户',
      targetName: '订单',
      cardinality: 'ONE_TO_MANY',
      ruleJson: '{}'
    };

    render(<CanvasLinkEditor value={value} canEdit onSave={onSave} onDelete={vi.fn()} />);

    await userEvent.clear(screen.getByLabelText('关系名称'));
    await userEvent.type(screen.getByLabelText('关系名称'), '客户拥有订单');
    await userEvent.selectOptions(screen.getByLabelText('基数'), 'MANY_TO_MANY');
    await userEvent.click(screen.getByRole('button', { name: '保存关系' }));

    expect(onSave).toHaveBeenCalledWith(expect.objectContaining({
      name: '客户拥有订单',
      cardinality: 'MANY_TO_MANY'
    }));
  });
});

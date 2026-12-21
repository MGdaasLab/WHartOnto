import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { CanvasNodeEditor, type NodeEditorValue } from './CanvasNodeEditor';

afterEach(() => cleanup());

describe('CanvasNodeEditor', () => {
  const properties: NodeEditorValue['properties'] = [
    {
      id: 'property-id',
      objectTypeId: 'customer',
      code: 'customer_id',
      name: '客户编号',
      dataType: 'string',
      required: true,
      ruleJson: '{}',
      sourceRef: '',
      sortOrder: 10
    },
    {
      id: 'property-name',
      objectTypeId: 'customer',
      code: 'customer_name',
      name: '客户姓名',
      dataType: 'string',
      required: false,
      ruleJson: '{}',
      sourceRef: '',
      sortOrder: 20
    }
  ];

  it('saves node fields and edited properties', async () => {
    const onSave = vi.fn();
    const value: NodeEditorValue = {
      id: 'customer',
      code: 'customer',
      name: '客户',
      description: '',
      primaryKeyProperty: 'id',
      properties: []
    };

    render(<CanvasNodeEditor value={value} canEdit onSave={onSave} onDelete={vi.fn()} />);

    await userEvent.clear(screen.getByLabelText('对象类型名称'));
    await userEvent.type(screen.getByLabelText('对象类型名称'), '企业客户');
    await userEvent.click(screen.getByRole('button', { name: '添加属性' }));
    expect(screen.queryByRole('dialog', { name: '编辑属性' })).not.toBeInTheDocument();
    expect(screen.getByRole('heading', { name: '编辑属性' })).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('属性名称'), '客户姓名');
    await userEvent.clear(screen.getByLabelText('属性标识符'));
    await userEvent.type(screen.getByLabelText('属性标识符'), 'customer_name');
    await userEvent.click(screen.getByRole('button', { name: '保存属性' }));
    await userEvent.click(screen.getByRole('button', { name: '保存对象类型' }));

    expect(onSave).toHaveBeenCalledWith(expect.objectContaining({
      name: '企业客户',
      properties: [expect.objectContaining({ code: 'customer_name', name: '客户姓名', dataType: 'string' })]
    }));
  });

  it('selects the primary key from the property list', async () => {
    const user = userEvent.setup();
    const onSave = vi.fn();
    const value: NodeEditorValue = {
      id: 'customer',
      code: 'customer',
      name: '客户',
      description: '',
      primaryKeyProperty: 'customer_id',
      properties
    };

    render(<CanvasNodeEditor value={value} canEdit onSave={onSave} onDelete={vi.fn()} />);

    expect(screen.queryByLabelText('主键字段')).not.toBeInTheDocument();
    expect(screen.getByRole('radio', { name: '设为主键 客户编号 (customer_id)' })).toBeChecked();
    expect(screen.getByRole('radio', { name: '设为主键 客户姓名 (customer_name)' })).not.toBeChecked();

    await user.click(screen.getByRole('radio', { name: '设为主键 客户姓名 (customer_name)' }));
    await user.click(screen.getByRole('button', { name: '保存对象类型' }));

    expect(onSave).toHaveBeenCalledWith(expect.objectContaining({ primaryKeyProperty: 'customer_name' }));
  });

  it('keeps the primary key selected when its property code changes', async () => {
    const user = userEvent.setup();
    const onSave = vi.fn();
    const value: NodeEditorValue = {
      id: 'customer',
      code: 'customer',
      name: '客户',
      primaryKeyProperty: 'customer_id',
      properties
    };

    render(<CanvasNodeEditor value={value} canEdit onSave={onSave} onDelete={vi.fn()} />);

    await user.click(screen.getByRole('button', { name: '编辑 客户编号' }));
    await user.clear(screen.getByLabelText('属性标识符'));
    await user.type(screen.getByLabelText('属性标识符'), 'customer_code');
    await user.click(screen.getByRole('button', { name: '保存属性' }));
    expect(screen.getByRole('radio', { name: '设为主键 客户编号 (customer_code)' })).toBeChecked();

    await user.click(screen.getByRole('button', { name: '保存对象类型' }));

    expect(onSave).toHaveBeenCalledWith(expect.objectContaining({ primaryKeyProperty: 'customer_code' }));
  });

  it('clears the primary key when the selected property is deleted', async () => {
    const user = userEvent.setup();
    const onSave = vi.fn();
    const value: NodeEditorValue = {
      id: 'customer',
      code: 'customer',
      name: '客户',
      primaryKeyProperty: 'customer_id',
      properties
    };

    render(<CanvasNodeEditor value={value} canEdit onSave={onSave} onDelete={vi.fn()} />);

    await user.click(screen.getByRole('button', { name: '删除 客户编号' }));
    await user.click(screen.getByRole('button', { name: '保存对象类型' }));

    expect(onSave).toHaveBeenCalledWith(expect.objectContaining({ primaryKeyProperty: undefined }));
  });

  it('repairs an unmatched legacy primary key by selecting a property', async () => {
    const user = userEvent.setup();
    const onSave = vi.fn();
    const value: NodeEditorValue = {
      id: 'customer',
      code: 'customer',
      name: '客户',
      primaryKeyProperty: 'id',
      properties
    };

    render(<CanvasNodeEditor value={value} canEdit onSave={onSave} onDelete={vi.fn()} />);

    expect(screen.getAllByRole('radio')).toHaveLength(2);
    expect(screen.getAllByRole('radio').every((radio) => !(radio as HTMLInputElement).checked)).toBe(true);

    await user.click(screen.getByRole('radio', { name: '设为主键 客户编号 (customer_id)' }));
    await user.click(screen.getByRole('button', { name: '保存对象类型' }));

    expect(onSave).toHaveBeenCalledWith(expect.objectContaining({ primaryKeyProperty: 'customer_id' }));
  });

  it('preserves an unsaved primary-key selection across equivalent parent rerenders', async () => {
    const user = userEvent.setup();
    const onSave = vi.fn();
    const value: NodeEditorValue = {
      id: 'customer',
      code: 'customer',
      name: '客户',
      primaryKeyProperty: 'customer_id',
      properties
    };
    const view = render(<CanvasNodeEditor value={value} canEdit onSave={onSave} onDelete={vi.fn()} />);

    await user.click(screen.getByRole('radio', { name: '设为主键 客户姓名 (customer_name)' }));
    view.rerender(<CanvasNodeEditor value={{ ...value }} canEdit onSave={onSave} onDelete={vi.fn()} />);
    await user.click(screen.getByRole('button', { name: '保存对象类型' }));

    expect(onSave).toHaveBeenCalledWith(expect.objectContaining({ primaryKeyProperty: 'customer_name' }));
  });

  it('distinguishes same-name properties by code in primary-key controls', () => {
    const sameNameProperties = properties.map((property) => ({ ...property, name: '标识' }));
    const value: NodeEditorValue = {
      id: 'customer',
      code: 'customer',
      name: '客户',
      properties: sameNameProperties
    };

    render(<CanvasNodeEditor value={value} canEdit onSave={vi.fn()} onDelete={vi.fn()} />);

    expect(screen.getByRole('radio', { name: '设为主键 标识 (customer_id)' })).toBeInTheDocument();
    expect(screen.getByRole('radio', { name: '设为主键 标识 (customer_name)' })).toBeInTheDocument();
  });
});

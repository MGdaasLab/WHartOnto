import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { DropdownField } from './DropdownField';

const options = [
  { value: '', label: '请选择…' },
  { value: 'store', label: '门店' },
  { value: 'customer', label: '客户' }
];

describe('DropdownField', () => {
  afterEach(() => {
    cleanup();
  });

  it('shows the selected option label on the trigger', () => {
    render(<DropdownField label="对象类型 *" value="store" options={options} onChange={() => undefined} />);

    const trigger = screen.getByRole('combobox', { name: '对象类型 *' });
    expect(trigger).toHaveTextContent('门店');
    expect(trigger).toHaveAttribute('aria-expanded', 'false');
  });

  it('opens the listbox and renders every option label', async () => {
    render(<DropdownField label="对象类型 *" value="" options={options} onChange={() => undefined} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('combobox', { name: '对象类型 *' }));

    const listbox = screen.getByRole('listbox', { name: '对象类型 *' });
    expect(within(listbox).getAllByRole('option').map((option) => option.textContent)).toEqual([
      '请选择…',
      '门店',
      '客户'
    ]);
  });

  it('calls onChange with the chosen value and closes', async () => {
    const onChange = vi.fn();
    render(<DropdownField label="标记 *" value="" options={options} onChange={onChange} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('combobox', { name: '标记 *' }));
    await user.click(screen.getByRole('option', { name: '客户' }));

    expect(onChange).toHaveBeenCalledWith('customer');
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
  });

  it('supports keyboard selection with ArrowDown and Enter', async () => {
    const onChange = vi.fn();
    render(<DropdownField label="对象类型 *" value="" options={options} onChange={onChange} />);
    const user = userEvent.setup();
    const trigger = screen.getByRole('combobox', { name: '对象类型 *' });

    trigger.focus();
    await user.keyboard('{ArrowDown}');
    expect(screen.getByRole('listbox')).toBeInTheDocument();
    // 首次打开时激活项 = 当前值（'' 落在第 0 项），再按一次下移到"门店"
    await user.keyboard('{ArrowDown}{Enter}');

    expect(onChange).toHaveBeenCalledWith('store');
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
  });

  it('closes on Escape without changing the value', async () => {
    const onChange = vi.fn();
    render(<DropdownField label="对象类型 *" value="customer" options={options} onChange={onChange} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('combobox', { name: '对象类型 *' }));
    await user.keyboard('{Escape}');

    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
    expect(onChange).not.toHaveBeenCalled();
  });

  it('keeps the menu open while scrolling inside the option list', async () => {
    render(<DropdownField label="对象类型 *" value="" options={options} onChange={() => undefined} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('combobox', { name: '对象类型 *' }));
    const listbox = screen.getByRole('listbox', { name: '对象类型 *' });

    // 滚轮操作列表自身（jsdom 以 scroll 事件模拟）不应收起弹层
    fireEvent.scroll(listbox);

    expect(screen.getByRole('listbox', { name: '对象类型 *' })).toBeInTheDocument();
  });

  it('closes the menu when the page itself scrolls', async () => {
    render(<DropdownField label="对象类型 *" value="" options={options} onChange={() => undefined} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('combobox', { name: '对象类型 *' }));
    expect(screen.getByRole('listbox', { name: '对象类型 *' })).toBeInTheDocument();

    fireEvent.scroll(document);

    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
  });

  it('does not open when disabled', async () => {
    render(<DropdownField label="属性 1" value="" options={options} onChange={() => undefined} disabled />);
    const user = userEvent.setup();

    const trigger = screen.getByRole('combobox', { name: '属性 1' });
    expect(trigger).toBeDisabled();
    await user.click(trigger);

    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
  });
});

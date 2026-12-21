import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Select, SelectField } from './index';

describe('Select & SelectField', () => {
  afterEach(() => {
    cleanup();
  });

  it('opens a custom portal dropdown menu matching the design system and updates value', async () => {
    const onChange = vi.fn();
    render(
      <SelectField label="表字段" value="a" onChange={(event) => onChange(event.target.value)}>
        <option value="a">Store Code · store_code · STRING</option>
        <option value="b">Store Name · store_name · STRING</option>
        <option value="c" disabled>Operation · op · STRING</option>
      </SelectField>
    );

    const trigger = screen.getByRole('button', { name: '表字段：Store Code · store_code · STRING' });
    await userEvent.click(trigger);

    const listbox = screen.getByRole('listbox', { name: '表字段' });
    expect(listbox).toHaveClass('dropdown-menu');
    expect(within(listbox).getByRole('option', { name: 'Operation · op · STRING' })).toBeDisabled();

    await userEvent.click(within(listbox).getByRole('option', { name: 'Store Name · store_name · STRING' }));
    expect(onChange).toHaveBeenCalledWith('b');
    expect(screen.queryByRole('listbox', { name: '表字段' })).not.toBeInTheDocument();
  });

  it('preserves native selectOptions and FormData submission support', async () => {
    let submittedRole: FormDataEntryValue | null = null;
    render(
      <form
        onSubmit={(event) => {
          event.preventDefault();
          submittedRole = new FormData(event.currentTarget).get('role');
        }}
      >
        <Select aria-label="系统角色" name="role" defaultValue="USER">
          <option value="USER">USER</option>
          <option value="SYSTEM_ADMIN">SYSTEM_ADMIN</option>
        </Select>
        <button type="submit">提交</button>
      </form>
    );

    await userEvent.selectOptions(screen.getByLabelText('系统角色'), 'SYSTEM_ADMIN');
    expect(screen.getByRole('button', { name: '系统角色：SYSTEM_ADMIN' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '提交' }));
    expect(submittedRole).toBe('SYSTEM_ADMIN');
  });
});

import { useState } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { OntologyObjectType, OntologyProperty, QuiverParams } from '../../api/types';
import { QuiverParameterBar } from './QuiverParameterBar';

const objectTypes: OntologyObjectType[] = [
  { id: 'ot-customer', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
];

const properties: OntologyProperty[] = [
  {
    id: 'p-type',
    projectId: 'p1',
    objectTypeId: 'ot-customer',
    code: 'customer_type',
    name: '客户类型',
    dataType: 'enum',
    required: false,
    ruleJson: '{"enumValues":["对公","个人","个体工商户"]}',
    sortOrder: 1
  },
  {
    id: 'p-amount',
    projectId: 'p1',
    objectTypeId: 'ot-customer',
    code: 'amount',
    name: '授信金额',
    dataType: 'number',
    required: false,
    sortOrder: 2
  },
  {
    id: 'p-active',
    projectId: 'p1',
    objectTypeId: 'ot-customer',
    code: 'active',
    name: '是否有效',
    dataType: 'boolean',
    required: false,
    sortOrder: 3
  }
];

function Harness({ initialParams }: { initialParams: QuiverParams }) {
  const [params, setParams] = useState<QuiverParams>(initialParams);
  return (
    <QuiverParameterBar
      objectTypes={objectTypes}
      properties={properties}
      params={params}
      onParamsChange={(patch) => setParams((current) => ({ ...current, ...patch }))}
      onRun={vi.fn()}
      onReset={vi.fn()}
      running={false}
    />
  );
}

describe('QuiverParameterBar', () => {
  afterEach(() => {
    cleanup();
  });

  it('filters operators by dataType, renders enum dropdown for EQ/NE, and resets incompatible operator on property switch', async () => {
    const user = userEvent.setup();
    render(
      <Harness
        initialParams={{
          objectTypeId: 'ot-customer',
          filters: [{ property: 'customer_type', operator: 'EQ', value: '' }]
        }}
      />
    );

    const operatorSelect = screen.getByLabelText('筛选操作符 1') as HTMLSelectElement;
    const enumOpValues = within(operatorSelect).getAllByRole('option').map((opt) => (opt as HTMLOptionElement).value);
    expect(enumOpValues).toEqual(['EQ', 'NE', 'CONTAINS']);

    // enum + EQ renders enum dropdown
    const enumValueSelect = screen.getByLabelText('筛选值 1') as HTMLSelectElement;
    expect(enumValueSelect.tagName).toBe('SELECT');
    await user.selectOptions(enumValueSelect, '对公');
    expect(enumValueSelect.value).toBe('对公');

    // enum + CONTAINS switches to free-text input
    await user.selectOptions(operatorSelect, 'CONTAINS');
    const containsInput = screen.getByLabelText('筛选值 1') as HTMLInputElement;
    expect(containsInput.tagName).toBe('INPUT');
    expect(containsInput.value).toBe('对公');

    // Switching from enum(CONTAINS) to number resets operator to EQ and hides CONTAINS
    await user.selectOptions(screen.getByLabelText('筛选属性 1'), 'amount');
    expect((screen.getByLabelText('筛选操作符 1') as HTMLSelectElement).value).toBe('EQ');
    const numberOpValues = within(screen.getByLabelText('筛选操作符 1'))
      .getAllByRole('option')
      .map((opt) => (opt as HTMLOptionElement).value);
    expect(numberOpValues).toEqual(['EQ', 'NE', 'GT', 'GTE', 'LT', 'LTE']);

    // Switching to boolean restricts operators to EQ/NE and renders boolean select
    await user.selectOptions(screen.getByLabelText('筛选操作符 1'), 'GTE');
    await user.selectOptions(screen.getByLabelText('筛选属性 1'), 'active');
    expect((screen.getByLabelText('筛选操作符 1') as HTMLSelectElement).value).toBe('EQ');
    const boolOpValues = within(screen.getByLabelText('筛选操作符 1'))
      .getAllByRole('option')
      .map((opt) => (opt as HTMLOptionElement).value);
    expect(boolOpValues).toEqual(['EQ', 'NE']);
    const boolSelect = screen.getByLabelText('筛选值 1') as HTMLSelectElement;
    expect(boolSelect.tagName).toBe('SELECT');
    expect(boolSelect.value).toBe('');
  });
});

import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { OntologyNode } from './OntologyNode';

vi.mock('@xyflow/react', () => ({
  Handle: () => <span data-testid="handle" />,
  Position: { Left: 'left', Right: 'right' }
}));

function prop(id: string, name: string, diffState: 'created' | 'updated' | 'deleted' | 'unchanged' = 'unchanged') {
  return {
    id,
    projectId: 'p1',
    objectTypeId: 'ot1',
    code: id,
    name,
    dataType: 'string',
    required: false,
    ruleJson: '{}',
    sortOrder: 10,
    diffState
  };
}

describe('OntologyNode', () => {
  afterEach(() => cleanup());

  it('marks changed object fields without marking unchanged properties', () => {
    const { container } = render(
      <OntologyNode
        data={{
          label: '企业客户',
          code: 'customer',
          diffState: 'updated',
          objectFieldDiffs: [{ field: 'name', before: '客户', after: '企业客户' }],
          properties: [prop('prop1', '客户姓名')]
        }}
      />
    );

    expect(container.querySelector('.node-card')).not.toHaveClass('node-card-updated');
    expect(screen.getByText('企业客户')).toHaveClass('object-field-updated');
    expect(screen.getByText('客户姓名').closest('.node-card-prop')).toHaveClass('property-unchanged');
    expect(screen.getByText('客户姓名').closest('.node-card-prop')).not.toHaveClass('property-updated');
  });

  it('collapses unchanged properties past the cap into a hover-expandable hint', () => {
    const properties = [
      prop('p1', '属性一'), prop('p2', '属性二'), prop('p3', '属性三'),
      prop('p4', '属性四'), prop('p5', '属性五'), prop('p6', '属性六'), prop('p7', '属性七')
    ];
    const { container } = render(<OntologyNode data={{ label: '员工', code: 'employee', properties }} />);

    expect(container.querySelectorAll('.node-card-prop.hover-hidden')).toHaveLength(2);
    expect(screen.getByText(/2 项未变/)).toBeInTheDocument();
    // first five stay visible in natural order
    expect(container.querySelectorAll('.node-card-prop:not(.hover-hidden):not(.node-card-collapse)')).toHaveLength(5);
    expect(screen.getByText('属性一')).toBeInTheDocument();
    expect(screen.getByText('属性七')).toBeInTheDocument();
  });

  it('always renders a mid-list updated property even past the cap, in its natural position', () => {
    const properties = [
      prop('p1', '属性一'), prop('p2', '属性二'), prop('p3', '属性三'),
      prop('p4', '属性四'), prop('p5', '属性五'),
      prop('p6', '中间被改', 'updated'),
      prop('p7', '属性七')
    ];
    const { container } = render(<OntologyNode data={{ label: '员工', code: 'employee', properties }} />);

    const updatedRow = screen.getByText('中间被改').closest('.node-card-prop');
    expect(updatedRow).toHaveClass('property-updated');
    expect(updatedRow).not.toHaveClass('hover-hidden');
    // only the single unchanged overflow row is hidden
    expect(container.querySelectorAll('.node-card-prop.hover-hidden')).toHaveLength(1);
    expect(container.querySelector('.node-card-collapse')?.textContent).toContain('1 项未变');
    // the collapse marker comes after the mid-list updated row (natural position preserved)
    const rows = Array.from(container.querySelectorAll('.node-card-props > *'));
    const collapseIdx = rows.findIndex((row) => row.classList.contains('node-card-collapse'));
    const updatedIdx = rows.findIndex((row) => row.classList.contains('property-updated'));
    expect(updatedIdx).toBeGreaterThan(-1);
    expect(updatedIdx).toBeLessThan(collapseIdx);
  });

  it('shows a property change summary chip group in the header when any property changed', () => {
    const properties = [
      prop('p1', '属性一', 'created'),
      prop('p2', '属性二', 'updated'),
      prop('p3', '属性三', 'deleted')
    ];
    const { container } = render(<OntologyNode data={{ label: '员工', code: 'employee', properties }} />);

    const summary = container.querySelector('.prop-change-summary');
    expect(summary).not.toBeNull();
    expect(summary?.querySelector('.prop-change-chip.created')?.textContent).toBe('+1');
    expect(summary?.querySelector('.prop-change-chip.updated')?.textContent).toBe('~1');
    expect(summary?.querySelector('.prop-change-chip.deleted')?.textContent).toBe('✕1');
  });

  it('hides the summary when no property changed', () => {
    const { container } = render(
      <OntologyNode data={{ label: '员工', code: 'employee', properties: [prop('p1', '属性一')] }} />
    );
    expect(container.querySelector('.prop-change-summary')).toBeNull();
  });

  it('renders node code and primary-key badge on matching property', () => {
    render(
      <OntologyNode
        data={{
          label: '客户',
          code: 'customer',
          primaryKeyProperty: 'p1',
          properties: [prop('p1', '客户编号'), prop('p2', '客户姓名')]
        }}
      />
    );

    expect(screen.getByText('customer')).toHaveClass('node-card-code');
    expect(screen.getByText('PK')).toHaveClass('node-card-pk');
    expect(screen.getByText('客户编号').closest('.node-card-prop')).toHaveTextContent('PK');
    expect(screen.getByText('客户姓名').closest('.node-card-prop')).not.toHaveTextContent('PK');
  });
});

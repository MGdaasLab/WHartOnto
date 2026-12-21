import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import { CanvasDiffBadge } from './CanvasDiffBadge';
import { CanvasDiffDetail } from './CanvasDiffDetail';
import { CanvasDiffMiniMap } from './CanvasDiffMiniMap';

describe('visual diff components', () => {
  it('renders diff badge text by state', () => {
    render(<CanvasDiffBadge state="created" />);
    expect(screen.getByText('新增')).toBeInTheDocument();
  });

  it('renders before and after field changes', () => {
    render(<CanvasDiffDetail title="修改对象：客户" fields={[{ field: 'name', before: '客户', after: '企业客户' }]} />);
    expect(screen.getByText('修改对象：客户')).toBeInTheDocument();
    expect(screen.getByText('name')).toBeInTheDocument();
    expect(screen.getByText('客户')).toBeInTheDocument();
    expect(screen.getByText('企业客户')).toBeInTheDocument();
  });

  it('renders impact preview counts by entity kind', () => {
    render(<CanvasDiffMiniMap changes={[
      { id: 'c1', type: 'object.create', entityId: 'customer', entityName: '客户', before: null, after: {}, summary: '新增对象：客户' },
      { id: 'c2', type: 'property.update', entityId: 'prop1', entityName: '客户姓名', before: {}, after: {}, summary: '修改属性：客户姓名' }
    ]} />);

    expect(screen.getByText('节点 1')).toBeInTheDocument();
    expect(screen.getByText('属性 1')).toBeInTheDocument();
  });
});

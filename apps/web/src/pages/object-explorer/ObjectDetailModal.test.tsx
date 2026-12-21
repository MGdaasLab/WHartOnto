import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type {
  ObjectLinkPage, ObjectPropertyLineageSummary, ObjectRecordSummary,
  ObjectTraversalResult, OntologyLinkType, OntologyObjectType
} from '../../api/types';
import { ObjectDetailModal } from './ObjectDetailModal';

vi.mock('@xyflow/react', () => ({
  Background: () => null,
  Handle: () => null,
  Controls: () => null,
  ReactFlow: () => null,
  ReactFlowProvider: ({ children }: { children?: React.ReactNode }) => <>{children}</>,
  useReactFlow: () => ({ zoomIn: vi.fn(), zoomOut: vi.fn(), fitView: vi.fn() }),
  useNodesInitialized: () => true,
  useViewport: () => ({ x: 0, y: 0, zoom: 1 }),
  useStore: () => undefined,
  BaseEdge: () => null,
  EdgeLabelRenderer: ({ children }: { children?: React.ReactNode }) => <>{children}</>,
  Position: { Top: 'top', Bottom: 'bottom', Left: 'left', Right: 'right' },
  MarkerType: { ArrowClosed: 'arrowclosed' }
}));

const objectTypes: OntologyObjectType[] = [
  { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' },
  { id: 'order-type', projectId: 'p1', code: 'order', name: '订单', primaryKeyProperty: 'order_id', status: 'ACTIVE' }
];
const linkTypes: OntologyLinkType[] = [
  { id: 'lt-1', projectId: 'p1', code: 'order_customer', name: '订单客户', sourceObjectTypeId: 'order-type', targetObjectTypeId: 'customer-type', cardinality: 'MANY_TO_ONE' }
];
const detail: ObjectRecordSummary = {
  id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-10086', objectKey: 'Q1VTVC0x',
  properties: { customer_id: 'CUST-10086', name: '华东能源集团' }, objectVersion: 2,
  ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-01-01', updatedAt: '2026-01-01'
};
const lineage: ObjectPropertyLineageSummary[] = [
  { propertyCode: 'name', value: '华东能源集团', mappingId: 'mapping-crm', sourceVersion: 'sv', sourceRunId: 'sr', sourcePriority: 25, conflictPolicy: 'PRIORITY', winner: true },
  { propertyCode: 'name', value: '华东能源', mappingId: 'mapping-erp', sourceVersion: 'sv', sourceRunId: 'sr', sourcePriority: 10, conflictPolicy: 'PRIORITY', winner: false }
];
const links: ObjectLinkPage = {
  items: [{
    id: 'link-1', linkTypeId: 'lt-1', direction: 'INCOMING',
    neighbor: { id: 'o2', objectTypeId: 'order-type', primaryKey: 'ORDER-1001', objectKey: 'T1JERVIx', properties: {}, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-01-01', updatedAt: '2026-01-01' }
  }],
  page: 0, size: 50, totalElements: 1, totalPages: 1
};
const traversalResult: ObjectTraversalResult = {
  nodes: [{
    depth: 1,
    object: { id: 'o2', objectTypeId: 'order-type', primaryKey: 'ORDER-1001', objectKey: 'T1JERVIx', properties: {}, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-01-01', updatedAt: '2026-01-01' }
  }],
  edges: [], reachedDepth: 1, truncated: false
};

function baseProps() {
  return {
    open: true,
    navStack: [{ objectTypeId: 'customer-type', objectKey: 'Q1VTVC0x', label: '客户 CUST-10086' }],
    selectedTypeName: '客户',
    detail, detailLoading: false,
    lineage, lineageLoading: false,
    links, linksLoading: false,
    linkTypes, objectTypes,
    relationPage: 0,
    traversalDepth: 1, traversalResult: null, traversalPending: false,
    graphMode: true,
    onGraphModeChange: vi.fn(), onRelationPageChange: vi.fn(), onTraversalDepthChange: vi.fn(),
    onTraverse: vi.fn(), onNavigate: vi.fn(), onNavBack: vi.fn(), onClose: vi.fn()
  };
}

describe('ObjectDetailModal', () => {
  afterEach(cleanup);

  it('renders breadcrumb, header meta and merged property table with expandable sources', async () => {
    render(<ObjectDetailModal {...baseProps()} />);
    const dialog = screen.getByRole('dialog', { name: '对象 360°' });
    expect(dialog).toHaveClass('modal-lg');
    expect(within(dialog).getByText('客户 CUST-10086')).toBeInTheDocument();
    expect(within(dialog).getAllByText('CUST-10086').length).toBeGreaterThanOrEqual(2);

    const merged = within(dialog).getByRole('table', { name: '属性与来源' });
    expect(within(merged).getByText('mapping-crm')).toBeInTheDocument();
    expect(within(merged).queryByText('mapping-erp')).not.toBeInTheDocument();
    await userEvent.click(within(merged).getByRole('button', { name: '展开属性 name 的候选来源' }));
    expect(within(merged).getByText('mapping-erp')).toBeInTheDocument();
    expect(within(merged).getAllByText('—').length).toBeGreaterThanOrEqual(3);
  });

  it('switches between graph and list modes', async () => {
    const props = baseProps();
    render(<ObjectDetailModal {...props} />);
    await userEvent.click(screen.getByRole('button', { name: '切换到列表视图' }));
    expect(props.onGraphModeChange).toHaveBeenCalledWith(false);
  });

  it('supports segmented depth selection and full-width graph toggle', async () => {
    const props = baseProps();
    const { container } = render(<ObjectDetailModal {...props} />);
    await userEvent.click(screen.getByRole('button', { name: '2 跳' }));
    expect(props.onTraversalDepthChange).toHaveBeenCalledWith(2);

    await userEvent.click(screen.getByRole('button', { name: '全宽展开图谱' }));
    expect(container.querySelector('.object-detail-grid')).toHaveClass('is-graph-expanded');
    await userEvent.click(screen.getByRole('button', { name: '还原双栏视图' }));
    expect(container.querySelector('.object-detail-grid')).not.toHaveClass('is-graph-expanded');
  });

  it('shows list view relations with pagination and neighbor view button', async () => {
    const props = { ...baseProps(), graphMode: false };
    render(<ObjectDetailModal {...props} />);
    const dialog = screen.getByRole('dialog', { name: '对象 360°' });
    const table = within(dialog).getByRole('table', { name: '对象关系列表' });
    await userEvent.click(within(table).getByRole('button', { name: '查看 ORDER-1001' }));
    expect(props.onNavigate).toHaveBeenCalledWith('order-type', 'T1JERVIx');
  });

  it('renders traversal table in list mode', () => {
    render(<ObjectDetailModal {...baseProps()} graphMode={false} traversalResult={traversalResult} />);
    const table = screen.getByRole('table', { name: '周边对象列表' });
    expect(within(table).getByText('ORDER-1001')).toBeInTheDocument();
  });

  it('calls onNavBack when clicking a history breadcrumb', async () => {
    const props = {
      ...baseProps(),
      navStack: [
        { objectTypeId: 'customer-type', objectKey: 'Q1VTVC0x', label: '客户 CUST-10086' },
        { objectTypeId: 'order-type', objectKey: 'T1JERVIx', label: '订单 ORDER-1001' }
      ]
    };
    render(<ObjectDetailModal {...props} />);
    await userEvent.click(screen.getByRole('button', { name: '返回 客户 CUST-10086' }));
    expect(props.onNavBack).toHaveBeenCalledWith(0);
  });

  it('shows loading state for detail', () => {
    render(<ObjectDetailModal {...baseProps()} detail={undefined} detailLoading />);
    expect(screen.getByText('正在加载对象详情...')).toBeInTheDocument();
  });
});

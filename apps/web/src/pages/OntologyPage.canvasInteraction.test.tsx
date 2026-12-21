import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import { QueryClientProvider } from '@tanstack/react-query';
import userEvent from '@testing-library/user-event';
import type { ReactElement } from 'react';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { createAppQueryClient } from '../api/queryClient';
import { ToastProvider } from '../components/ui';
import { UnsavedChangesProvider } from '../navigation/UnsavedChangesGuard';
import { adminPermissions, apiResponse, renderWithProviders as renderWithBaseProviders } from '../test/testUtils';
import { OntologyPage } from './OntologyPage';

vi.mock('@xyflow/react', async () => {
  const React = await import('react');

  type NodeLike = { id: string; position: { x: number; y: number }; data?: { label?: string } };
  type EdgeLike = { id: string };
  type NodeChangeLike = { id: string; type: string; position?: { x: number; y: number } };
  type EdgeChangeLike = { id: string; type: string };

  function applyNodeChanges(changes: NodeChangeLike[], nodes: NodeLike[]) {
    return nodes
      .filter((node) => !changes.some((change) => change.id === node.id && change.type === 'remove'))
      .map((node) => {
        const positionChange = changes.find((change) => change.id === node.id && change.type === 'position');
        return positionChange?.position ? { ...node, position: positionChange.position } : node;
      });
  }

  function applyEdgeChanges(changes: EdgeChangeLike[], edges: EdgeLike[]) {
    return edges.filter((edge) => !changes.some((change) => change.id === edge.id && change.type === 'remove'));
  }

  return {
    Background: () => React.createElement('div', { 'data-testid': 'flow-background' }),
    ReactFlow: ({
      nodes,
      edges,
      nodesDraggable,
      nodesConnectable,
      panOnDrag,
      onInit,
      onNodesChange,
      onEdgesChange,
      onNodeClick,
      children
    }: {
      nodes: NodeLike[];
      edges: EdgeLike[];
      nodesDraggable?: boolean;
      nodesConnectable?: boolean;
      panOnDrag?: boolean;
      onInit?: (instance: unknown) => void;
      onNodesChange?: (changes: NodeChangeLike[]) => void;
      onEdgesChange?: (changes: EdgeChangeLike[]) => void;
      onNodeClick?: (event: unknown, node: NodeLike) => void;
      children?: React.ReactNode;
    }) => {
      React.useEffect(() => {
        onInit?.({
          fitView: () => undefined,
          zoomIn: () => undefined,
          zoomOut: () => undefined
        });
      }, [onInit]);

      return React.createElement(
        'div',
        {
          'data-testid': 'react-flow',
          'data-nodes-draggable': String(Boolean(nodesDraggable)),
          'data-nodes-connectable': String(Boolean(nodesConnectable)),
          'data-pan-on-drag': String(Boolean(panOnDrag)),
          'data-node-labels': JSON.stringify(nodes.map((node) => node.data?.label ?? node.id)),
          'data-node-positions': JSON.stringify(nodes.map((node) => ({ id: node.id, position: node.position }))),
          'data-edge-count': String(edges.length)
        },
        React.createElement(
          'button',
          {
            type: 'button',
            onClick: () => onNodesChange?.([{ id: 'customer', type: 'position', position: { x: 900, y: 700 } }])
          },
          '模拟拖动客户'
        ),
        React.createElement(
          'button',
          {
            type: 'button',
            onClick: () => onNodesChange?.([{ id: 'customer', type: 'remove' }])
          },
          '模拟删除客户'
        ),
        React.createElement(
          'button',
          {
            type: 'button',
            onClick: () => onEdgesChange?.([{ id: 'customer-order', type: 'remove' }])
          },
          '模拟删除客户订单关系'
        ),
        nodes.map((node) => React.createElement(
          'button',
          {
            key: `select-${node.id}`,
            type: 'button',
            onClick: () => onNodeClick?.({}, node)
          },
          `选择节点 ${node.data?.label ?? node.id}`
        )),
        children
      );
    },
    useNodesState: (initialNodes: NodeLike[]) => {
      const [nodes, setNodes] = React.useState(initialNodes);
      const onNodesChange = React.useCallback((changes: NodeChangeLike[]) => {
        setNodes((current) => applyNodeChanges(changes, current));
      }, []);
      return [nodes, setNodes, onNodesChange];
    },
    useEdgesState: (initialEdges: unknown[]) => {
      const [edges, setEdges] = React.useState(initialEdges);
      const onEdgesChange = React.useCallback((changes: EdgeChangeLike[]) => {
        setEdges((current) => applyEdgeChanges(changes, current as EdgeLike[]));
      }, []);
      return [edges, setEdges, onEdgesChange];
    },
    applyNodeChanges,
    applyEdgeChanges
  };
});

describe('ontology canvas interactions', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('can create an object type when crypto.randomUUID is unavailable', async () => {
    stubOntologyApi();
    vi.stubGlobal('crypto', {});

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '对象类型' }));

    expect(screen.getByRole('heading', { name: '新建对象类型' })).toBeInTheDocument();
  });

  it('keeps nodes draggable after selecting an editable branch with the workflow dock open', async () => {
    stubOntologyApi();

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));

    await waitFor(() => {
      expect(screen.getByTestId('react-flow')).toHaveAttribute('data-nodes-draggable', 'true');
      expect(screen.getByTestId('react-flow')).toHaveAttribute('data-pan-on-drag', 'true');
    });
  });

  it('keeps a dragged node position after recording the layout change', async () => {
    stubOntologyApi();

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '模拟拖动客户' }));

    await waitFor(() => {
      const positions = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-positions') ?? '[]') as Array<{
        id: string;
        position: { x: number; y: number };
      }>;
      expect(positions.find((node) => node.id === 'customer')?.position).toEqual({ x: 900, y: 700 });
    });
  });

  it('records a delete change when a node is removed from the canvas', async () => {
    stubOntologyApi();

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '模拟删除客户' }));
    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));

    await waitFor(() => {
      expect(screen.getByText('删除对象：客户')).toBeInTheDocument();
      expect(screen.getByText('删除链接：客户订单')).toBeInTheDocument();
    });
  });

  it('records a delete change when an edge is removed from the canvas', async () => {
    stubOntologyApi();

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '模拟删除客户订单关系' }));
    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));

    await waitFor(() => {
      expect(screen.getByText('删除链接：客户订单')).toBeInTheDocument();
    });
  });

  it('serializes an explicit null when clearing a primary key selected by a branch change', async () => {
    const fetch = stubOntologyApi({
      branches: [openBranch('b1', 'feature/one'), openBranch('b2', 'feature/two')],
      objectTypes: [
        {
          id: 'customer',
          projectId: 'p1',
          code: 'customer',
          name: '客户',
          status: 'DRAFT'
        }
      ],
      propertiesByObject: {
        customer: [
          {
            id: 'customer-id',
            projectId: 'p1',
            objectTypeId: 'customer',
            code: 'customer_id',
            name: '客户编号',
            dataType: 'string',
            required: true,
            ruleJson: '{}',
            sortOrder: 10
          }
        ]
      },
      commits: [{
        id: 'set-customer-primary-key',
        projectId: 'p1',
        branchId: 'b1',
        commitNo: 1,
        title: '设置客户主键',
        diffJson: JSON.stringify({
          changes: [{
            id: 'set-customer-primary-key-change',
            type: 'object.update',
            entityId: 'customer',
            entityName: '客户',
            before: { id: 'customer', code: 'customer', name: '客户' },
            after: { id: 'customer', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id' },
            summary: '设置客户主键'
          }]
        }),
        createdAt: '2026-08-03T00:00:00'
      }]
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);
    await openWorkflowAndSelectBranch('feature/one');
    await userEvent.click(screen.getByRole('button', { name: '选择节点 客户' }));
    await userEvent.click(await screen.findByRole('button', { name: '删除 客户编号' }));
    await userEvent.click(screen.getByRole('button', { name: '保存对象类型' }));

    const nameInput = screen.getByLabelText('对象类型名称');
    await userEvent.clear(nameInput);
    await userEvent.type(nameInput, '核心客户');
    await userEvent.click(screen.getByRole('button', { name: '保存对象类型' }));

    await userEvent.click(screen.getByRole('button', { name: /^feature\/two/ }));
    await userEvent.type(screen.getByLabelText('提交标题'), '清空主键');
    await userEvent.click(screen.getByRole('button', { name: '提交并继续' }));

    await waitFor(() => expect(findCommitCall(fetch, 'b1')).toBeDefined());
    const commitBody = JSON.parse(String((findCommitCall(fetch, 'b1')?.[1] as RequestInit | undefined)?.body));
    const changes = JSON.parse(commitBody.diffJson).changes as Array<{ type: string; after?: Record<string, unknown> }>;
    const objectUpdate = changes.find((change) => change.type === 'object.update');
    expect(objectUpdate?.after).toEqual(expect.objectContaining({
      name: '核心客户',
      primaryKeyProperty: null
    }));
  });

  it('removes an unsaved object type draft without recording a delete diff', async () => {
    stubOntologyApi();

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '对象类型' }));
    expect(screen.getByRole('heading', { name: '新建对象类型' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '删除对象类型' }));
    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));

    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).not.toContain('新对象类型');
      expect(screen.queryByText(/删除对象/)).not.toBeInTheDocument();
    });
  });

  it('returns from a branch to the read-only main baseline', async () => {
    stubOntologyApi({
      commits: [{
        id: 'c1',
        projectId: 'p1',
        branchId: 'b1',
        commitNo: 1,
        title: '新增合同节点',
        diffJson: JSON.stringify({
          changes: [{
            id: 'change-contract',
            type: 'object.create',
            entityId: 'contract',
            entityName: '合同',
            before: null,
            after: { id: 'contract', projectId: 'p1', code: 'contract', name: '合同', status: 'DRAFT' },
            summary: '新增对象：合同'
          }]
        }),
        createdAt: '2026-07-03T00:01:00'
      }]
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));

    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).toContain('合同');
      expect(screen.getByTestId('react-flow')).toHaveAttribute('data-nodes-draggable', 'true');
    });

    await userEvent.click(await screen.findByRole('button', { name: '返回 main' }));

    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).not.toContain('合同');
      expect(screen.getByTestId('react-flow')).toHaveAttribute('data-nodes-draggable', 'false');
      expect(screen.getByLabelText('main @ v0')).toHaveTextContent('main @ v0');
    });
  });

  it('commits working changes before switching branches', async () => {
    const fetch = stubOntologyApi({
      branches: [openBranch('b1', 'feature/one'), openBranch('b2', 'feature/two')]
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await openWorkflowAndSelectBranch('feature/one');
    await userEvent.click(screen.getByRole('button', { name: '模拟拖动客户' }));
    await userEvent.click(screen.getByRole('button', { name: /^feature\/two/ }));

    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('提交标题'), '保存布局调整');
    await userEvent.click(screen.getByRole('button', { name: '提交并继续' }));

    await waitFor(() => expect(findCommitCall(fetch, 'b1')).toBeDefined());
    const commitBody = JSON.parse(String((findCommitCall(fetch, 'b1')?.[1] as RequestInit | undefined)?.body));
    expect(commitBody.title).toBe('保存布局调整');
    expect(JSON.parse(commitBody.diffJson).changes).toEqual(expect.arrayContaining([
      expect.objectContaining({ type: 'layout.update' })
    ]));
    await waitFor(() => expect(screen.getByRole('button', { name: /^feature\/two/ })).toHaveClass('active'));
    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
    expect(screen.getByText('0 个未提交变更 · OPEN')).toBeInTheDocument();
  });

  it('reconfirms changes that arrive after the guarded commit snapshot', async () => {
    let resolveAiResponse!: (response: Response) => void;
    const fetch = stubOntologyApi({
      branches: [openBranch('b1', 'feature/one'), openBranch('b2', 'feature/two')],
      aiResponse: () => new Promise<Response>((resolve) => {
        resolveAiResponse = resolve;
      })
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await openWorkflowAndSelectBranch('feature/one');
    await userEvent.click(screen.getByRole('button', { name: '模拟拖动客户' }));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));
    await waitFor(() => expect(findAiCall(fetch)).toBeDefined());

    const targetBranchButton = screen.getByRole('button', { name: /^feature\/two/ });
    await userEvent.click(targetBranchButton);
    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();

    resolveAiResponse(sseResponse(defaultAiTurnStreamFrames()));
    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).toContain('合同');
    });

    await userEvent.type(screen.getByLabelText('提交标题'), '保存弹窗快照');
    await userEvent.click(screen.getByRole('button', { name: '提交并继续' }));

    await waitFor(() => expect(findCommitCall(fetch, 'b1')).toBeDefined());
    const commitBody = JSON.parse(String((findCommitCall(fetch, 'b1')?.[1] as RequestInit | undefined)?.body));
    expect(JSON.parse(commitBody.diffJson).changes).toEqual([
      expect.objectContaining({ type: 'layout.update' })
    ]);
    await waitFor(() => expect(screen.getByText('1 个未提交变更 · OPEN')).toBeInTheDocument());
    expect(screen.getByRole('button', { name: /^feature\/one/ })).toHaveClass('active');
    expect(targetBranchButton).not.toHaveClass('active');
    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    await waitFor(() => expect(targetBranchButton).toHaveClass('active'));
    expect(screen.getByText('0 个未提交变更 · OPEN')).toBeInTheDocument();
  });

  it('uses discard and switch branches with working changes', async () => {
    const fetch = stubOntologyApi({
      branches: [openBranch('b1', 'feature/one'), openBranch('b2', 'feature/two')]
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await openWorkflowAndSelectBranch('feature/one');
    await userEvent.click(screen.getByRole('button', { name: '模拟拖动客户' }));
    await userEvent.click(screen.getByRole('button', { name: /^feature\/two/ }));
    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    await waitFor(() => expect(screen.getByRole('button', { name: /^feature\/two/ })).toHaveClass('active'));
    expect(findCommitCall(fetch, 'b1')).toBeUndefined();
    expect(screen.getByText('0 个未提交变更 · OPEN')).toBeInTheDocument();
  });

  it('can cancel branch switch and keep working changes', async () => {
    stubOntologyApi({
      branches: [openBranch('b1', 'feature/one'), openBranch('b2', 'feature/two')]
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await openWorkflowAndSelectBranch('feature/one');
    await userEvent.click(screen.getByRole('button', { name: '模拟拖动客户' }));
    await userEvent.click(screen.getByRole('button', { name: /^feature\/two/ }));
    await userEvent.click(screen.getByRole('button', { name: '取消' }));

    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /^feature\/one/ })).toHaveClass('active');
    expect(screen.getByText('1 个未提交变更 · OPEN')).toBeInTheDocument();
  });

  it('guards return to main when the branch has working changes', async () => {
    stubOntologyApi();

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await openWorkflowAndSelectBranch('feature/new-ontology');
    await userEvent.click(screen.getByRole('button', { name: '模拟拖动客户' }));
    await userEvent.click(screen.getByRole('button', { name: '返回 main' }));

    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    await waitFor(() => {
      expect(screen.getByLabelText('main @ v0')).toHaveTextContent('main @ v0');
      expect(screen.getByTestId('react-flow')).toHaveAttribute('data-nodes-draggable', 'false');
    });
  });

  it('keeps the branch switch pending when commit fails', async () => {
    const fetch = stubOntologyApi({
      branches: [openBranch('b1', 'feature/one'), openBranch('b2', 'feature/two')],
      commitResponse: () => new Response(JSON.stringify({
        success: false,
        message: '保存提交失败',
        timestamp: '2026-07-13T00:00:00'
      }), { status: 500, headers: { 'Content-Type': 'application/json' } })
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await openWorkflowAndSelectBranch('feature/one');
    await userEvent.click(screen.getByRole('button', { name: '模拟拖动客户' }));
    await userEvent.click(screen.getByRole('button', { name: /^feature\/two/ }));
    await userEvent.type(screen.getByLabelText('提交标题'), '保存布局调整');
    await userEvent.click(screen.getByRole('button', { name: '提交并继续' }));

    await waitFor(() => expect(findCommitCall(fetch, 'b1')).toBeDefined());
    expect(await screen.findByRole('alert')).toHaveTextContent('保存提交失败');
    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /^feature\/one/ })).toHaveClass('active');
    expect(screen.getByText('1 个未提交变更 · OPEN')).toBeInTheDocument();
  });

  it('switches clean branches without prompting', async () => {
    stubOntologyApi({
      branches: [openBranch('b1', 'feature/one'), openBranch('b2', 'feature/two')]
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await openWorkflowAndSelectBranch('feature/one');
    await userEvent.click(screen.getByRole('button', { name: /^feature\/two/ }));

    await waitFor(() => expect(screen.getByRole('button', { name: /^feature\/two/ })).toHaveClass('active'));
    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
  });

  it('guards branch creation when the current branch has working changes', async () => {
    const fetch = stubOntologyApi({
      branches: [openBranch('b1', 'feature/one')]
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await openWorkflowAndSelectBranch('feature/one');
    await userEvent.click(screen.getByRole('button', { name: '模拟拖动客户' }));
    await userEvent.clear(screen.getByLabelText('分支名称'));
    await userEvent.type(screen.getByLabelText('分支名称'), 'feature/guarded-create');
    await userEvent.click(screen.getByRole('button', { name: '新建分支' }));

    expect(findCreateBranchCall(fetch)).toBeUndefined();
    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    await waitFor(() => expect(findCreateBranchCall(fetch)).toBeDefined());
    const createBody = JSON.parse(String((findCreateBranchCall(fetch)?.[1] as RequestInit | undefined)?.body));
    expect(createBody.name).toBe('feature/guarded-create');
    await waitFor(() => expect(screen.getByRole('button', { name: /^feature\/guarded-create/ })).toHaveClass('active'));
    expect(screen.getByText('0 个未提交变更 · OPEN')).toBeInTheDocument();
  });

  it('fully resets branch-local canvas and AI state after creating a branch', async () => {
    const queryClient = createAppQueryClient({
      queries: { retry: false },
      mutations: { retry: false }
    });
    stubOntologyApi({
      branches: [openBranch('b1', 'feature/one')],
      aiConversations: {
        b1: [conversationSummary('conv-old-branch', '旧分支记录', 'b1')]
      },
      aiConversationDetails: {
        'conv-old-branch': conversationSnapshot('conv-old-branch', '旧分支记录', [
          { role: 'user', content: '旧分支会话', toolEvents: [] },
          { role: 'assistant', content: '旧分支回复', toolEvents: [] }
        ])
      }
    });

    renderOntologyPage(queryClient);

    await openWorkflowAndSelectBranch('feature/one');
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    expect(await screen.findByText('旧分支会话')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '对象类型' }));
    expect(screen.getByRole('heading', { name: '新建对象类型' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '连线' }));
    expect(screen.getByTestId('react-flow')).toHaveAttribute('data-nodes-connectable', 'true');

    await userEvent.clear(screen.getByLabelText('分支名称'));
    await userEvent.type(screen.getByLabelText('分支名称'), 'feature/reset-state');
    await userEvent.click(screen.getByRole('button', { name: '新建分支' }));

    await waitFor(() => expect(screen.getByRole('button', { name: /^feature\/reset-state/ })).toHaveClass('active'));
    expect(screen.getByRole('heading', { name: '对象类型属性' }).closest('aside')).not.toHaveClass('open');
    expect(screen.getByTestId('react-flow')).toHaveAttribute('data-nodes-connectable', 'false');
    expect(screen.queryByText('旧分支会话')).not.toBeInTheDocument();
    expect(queryClient.getQueryData(['ai-conversation', 'p1', 'b1'])).toBeUndefined();
  });

  it('allows a new merge proposal after the previous one was rejected', async () => {
    const fetch = stubOntologyApi({
      commits: [{
        id: 'c1',
        projectId: 'p1',
        branchId: 'b1',
        commitNo: 1,
        title: '新增客户节点',
        diffJson: JSON.stringify({ changes: [] }),
        createdAt: '2026-07-03T00:01:00'
      }],
      proposals: [{
        id: 'pr1',
        projectId: 'p1',
        branchId: 'b1',
        title: '首次合并提案',
        status: 'REJECTED',
        diffJson: '{}',
        targetBranch: 'main',
        baseVersionNo: 0,
        createdAt: '2026-07-03T00:02:00',
        updatedAt: '2026-07-03T00:03:00'
      }]
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('tab', { name: '合并提案' }));
    await userEvent.type(screen.getByLabelText('提案标题'), '再次提交提案');
    await userEvent.click(screen.getByRole('button', { name: '创建提案' }));

    await waitFor(() => {
      expect(fetch).toHaveBeenCalledWith(expect.stringContaining('/projects/p1/ontology/branches/b1/proposal'), expect.objectContaining({ method: 'POST' }));
    });
  });

  it('runs AI modeling tool events directly into the working diff', async () => {
    const fetch = stubOntologyApi();

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    expect(screen.getByLabelText('AI 模型')).toHaveValue('model-1');
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      expect(screen.getByText('create_object_type(合同) -> 已写入 diff')).toBeInTheDocument();
    });

    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));

    await waitFor(() => {
      expect(screen.getByText('新增对象：合同')).toBeInTheDocument();
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).toContain('合同');
    });

    expect(fetch).toHaveBeenCalledWith(expect.stringContaining('/projects/p1/ai/modeling/agent-turn'), expect.objectContaining({ method: 'POST' }));
    const request = readAiRequest(fetch);
    expect(request).toMatchObject({
      branchId: 'b1',
      modelId: 'model-1',
      message: '创建合同节点',
      messages: []
    });
    expect(request).not.toHaveProperty('autoCreateNodes');
    expect(request.context.objectTypes.map((item: { name: string }) => item.name)).toEqual(['客户', '订单']);
    expect(request.context.linkTypes).toHaveLength(1);
    expect(request.context.workingChanges).toEqual([]);
  });

  it('sends the live canvas layout to the AI after local node movement', async () => {
    const fetch = stubOntologyApi();

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '模拟拖动客户' }));
    await waitFor(() => {
      const positions = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-positions') ?? '[]') as Array<{ id: string; position: { x: number; y: number } }>;
      expect(positions).toContainEqual({ id: 'customer', position: { x: 900, y: 700 } });
    });

    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '基于当前布局继续建模');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => expect(findAiCall(fetch)).toBeDefined());
    const layout = JSON.parse(readAiRequest(fetch).context.layoutJson) as {
      nodes: Array<{ id: string; label: string; x: number; y: number }>;
      edges: Array<{ id: string; source: string; target: string; label: string }>;
    };
    expect(layout.nodes).toEqual(expect.arrayContaining([
      expect.objectContaining({ id: 'customer', label: '客户', x: 900, y: 700 })
    ]));
    expect(layout.edges).toEqual(expect.arrayContaining([
      expect.objectContaining({ id: 'customer-order', source: 'customer', target: 'order', label: '客户订单' })
    ]));
  });

  it('appends streamed assistant segments and tool results in event order', async () => {
    const toolEvent = defaultAiModelingResponse().toolEvents[0];
    stubOntologyApi({
      aiStreamEvents: [
        { type: 'assistant_delta', delta: '我先检查现有模型。' },
        { type: 'tool_result', toolEvent },
        { type: 'assistant_delta', delta: '客户对象已经创建。' },
        {
          type: 'turn_completed',
          runId: 'run-1',
          conversationId: 'conv-1',
          assistantMessage: '我先检查现有模型。客户对象已经创建。',
          toolEvents: [toolEvent],
          warnings: [],
          usage: {}
        }
      ]
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      const items = screen.getAllByTestId('ai-timeline-item');
      expect(items.map((item) => item.textContent)).toEqual([
        '创建合同节点',
        '我先检查现有模型。',
        'create_object_type(合同) -> 已写入 diff',
        '客户对象已经创建。'
      ]);
      expect(items.filter((item) => item.classList.contains('assistant'))).toHaveLength(2);
    });
  });

  it('keeps repeated invocations of the same tool as separate timeline items', async () => {
    const firstToolEvent = {
      ...defaultAiModelingResponse().toolEvents[0],
      message: 'create_object_type(合同) -> 已写入 diff'
    };
    const secondToolEvent = {
      ...defaultAiModelingResponse().toolEvents[0],
      message: 'create_object_type(订单) -> 编码已存在',
      status: 'FAILED',
      change: undefined,
      errorCode: 'ONTOLOGY_OBJECT_TYPE_CODE_EXISTS'
    };
    stubOntologyApi({
      aiStreamEvents: [
        { type: 'tool_result', toolEvent: firstToolEvent },
        { type: 'tool_result', toolEvent: secondToolEvent },
        {
          type: 'turn_completed',
          runId: 'run-1',
          conversationId: 'conv-1',
          assistantMessage: '工具调用完成。',
          toolEvents: [firstToolEvent, secondToolEvent],
          warnings: [],
          usage: {}
        }
      ]
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '连续调用两次对象工具');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      const texts = screen.getAllByTestId('ai-timeline-item').map((item) => item.textContent);
      expect(texts).toEqual([
        '连续调用两次对象工具',
        'create_object_type(合同) -> 已写入 diff',
        'create_object_type(订单) -> 编码已存在ONTOLOGY_OBJECT_TYPE_CODE_EXISTS',
        '工具调用完成。'
      ]);
    });
  });

  it('requests the branch conversation list, selects the first item, and restores its detail', async () => {
    const fetch = stubOntologyApi({
      aiConversations: { b1: [conversationSummary('conv-1', '合同建模')] },
      aiConversationDetails: {
        'conv-1': conversationSnapshot('conv-1', '合同建模', [
          { role: 'user', content: '上一轮建模', toolEvents: [] },
          {
            role: 'assistant',
            content: '已创建合同。',
            toolEvents: defaultAiModelingResponse().toolEvents
          }
        ])
      }
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));

    expect(await screen.findByText('上一轮建模')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: '合同建模' })).toBeInTheDocument();
    expect(screen.getByText('已创建合同。')).toBeInTheDocument();
    expect(screen.getByText('create_object_type(合同) -> 已写入 diff')).toBeInTheDocument();
    expect(fetch).toHaveBeenCalledWith(expect.stringContaining('/projects/p1/ai/modeling/conversations?branchId=b1'), expect.objectContaining({ method: 'GET' }));
    expect(fetch).toHaveBeenCalledWith(expect.stringContaining('/projects/p1/ai/modeling/conversations/conv-1?branchId=b1'), expect.objectContaining({ method: 'GET' }));

    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '继续补充');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      expect(readAiRequest(fetch)).toMatchObject({
        conversationId: 'conv-1',
        messages: []
      });
    });
  });

  it('renders restored conversation segments chronologically', async () => {
    stubOntologyApi({
      aiConversations: { b1: [conversationSummary('conv-seg', '分段会话')] },
      aiConversationDetails: {
        'conv-seg': conversationSnapshot('conv-seg', '分段会话', [
          { role: 'user', content: '建合同模型', toolEvents: [] },
          {
            role: 'assistant',
            content: '我先创建合同。合同已创建。',
            toolEvents: defaultAiModelingResponse().toolEvents,
            segments: [
              { type: 'text', text: '我先创建合同。' },
              { type: 'tool', toolEvent: defaultAiModelingResponse().toolEvents[0] },
              { type: 'text', text: '合同已创建。' }
            ]
          }
        ])
      }
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));

    expect(await screen.findByText('建合同模型')).toBeInTheDocument();
    const items = screen.getAllByTestId('ai-timeline-item').map((element) => element.textContent);
    expect(items).toEqual([
      '建合同模型',
      '我先创建合同。',
      'create_object_type(合同) -> 已写入 diff',
      '合同已创建。'
    ]);
  });

  it('restores partial text and its terminal error from conversation segments', async () => {
    stubOntologyApi({
      aiConversations: { b1: [conversationSummary('conv-failed', '失败轮次')] },
      aiConversationDetails: {
        'conv-failed': conversationSnapshot('conv-failed', '失败轮次', [{
          role: 'assistant',
          content: '已经完成部分建模。',
          toolEvents: [],
          segments: [
            { type: 'text', text: '已经完成部分建模。' },
            { type: 'error', errorCode: 'AI_MODEL_CALL_FAILED', message: 'Insufficient Balance' }
          ]
        }])
      }
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));

    expect(await screen.findByText('已经完成部分建模。')).toBeInTheDocument();
    const errorCard = await screen.findByRole('alert');
    expect(errorCard).toHaveTextContent('Insufficient Balance');
    expect(errorCard).toHaveTextContent('AI_MODEL_CALL_FAILED');
  });

  it('continues a newly created AI conversation after switching away and back to its branch', async () => {
    let conversationCreated = false;
    const fetch = stubOntologyApi({
      branches: [
        { id: 'b1', projectId: 'p1', name: 'feature/one', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-03T00:00:00', updatedAt: '2026-07-03T00:00:00' },
        { id: 'b2', projectId: 'p1', name: 'feature/two', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-03T00:00:00', updatedAt: '2026-07-03T00:00:00' }
      ],
      aiConversationsResponse: (branchId) => apiResponse(
        branchId === 'b1' && conversationCreated ? [conversationSummary('conv-1', '第一轮建模', 'b1')] : []
      ),
      aiConversationResponse: () => apiResponse(conversationSnapshot('conv-1', '第一轮建模', [
        { role: 'user', content: '第一轮建模', toolEvents: [] },
        { role: 'assistant', content: '第一轮已完成。', toolEvents: [] }
      ])),
      aiResponse: () => {
        conversationCreated = true;
        return sseResponse(defaultAiTurnStreamFrames());
      }
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByRole('button', { name: /^feature\/one/ }));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '第一轮建模');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));
    await waitFor(() => expect(aiStreamRequests(fetch)).toHaveLength(1));

    await userEvent.click(screen.getByRole('button', { name: /^feature\/two/ }));
    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.click(screen.getByRole('button', { name: /^feature\/one/ }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '第二轮建模');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => expect(aiStreamRequests(fetch)).toHaveLength(2));
    expect(readAiRequestCall(aiStreamRequests(fetch)[1])).toMatchObject({ conversationId: 'conv-1' });
  });

  it('waits for conversation restoration before enabling a new turn', async () => {
    let resolveConversations!: (response: Response) => void;
    const fetch = stubOntologyApi({
      aiConversationsResponse: () => new Promise<Response>((resolve) => {
        resolveConversations = resolve;
      })
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('AI 模型')).toHaveValue('model-1'));

    expect(screen.getByLabelText('建模指令')).toBeDisabled();

    resolveConversations(apiResponse([]));

    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '继续建模');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      expect(readAiRequest(fetch)).not.toHaveProperty('conversationId');
    });
  });

  it('starts a blank conversation without an id and continues with the id returned on completion', async () => {
    const fetch = stubOntologyApi({
      aiConversations: { b1: [conversationSummary('conv-old', '旧会话')] },
      aiConversationDetails: {
        'conv-old': conversationSnapshot('conv-old', '旧会话', [
          { role: 'assistant', content: '旧会话内容', toolEvents: [] }
        ])
      },
      aiStreamEvents: defaultAiTurnStreamFrames().map((event) => (
        (event as { type: string }).type === 'turn_completed'
          ? { ...event, conversationId: 'conv-new' }
          : event
      ))
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    expect(await screen.findByText('旧会话内容')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '新建会话' }));
    expect(screen.queryByText('旧会话内容')).not.toBeInTheDocument();
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建新会话');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => expect(aiStreamRequests(fetch)).toHaveLength(1));
    expect(readAiRequestCall(aiStreamRequests(fetch)[0])).not.toHaveProperty('conversationId');

    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '继续新会话');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));
    await waitFor(() => expect(aiStreamRequests(fetch)).toHaveLength(2));
    expect(readAiRequestCall(aiStreamRequests(fetch)[1])).toMatchObject({ conversationId: 'conv-new' });
  });

  it('switches conversation detail exactly once and sends with the selected id', async () => {
    let secondDetailRequests = 0;
    const fetch = stubOntologyApi({
      aiConversations: {
        b1: [conversationSummary('conv-1', '第一会话'), conversationSummary('conv-2', '第二会话')]
      },
      aiConversationResponse: (_branchId, conversationId) => {
        if (conversationId === 'conv-2') secondDetailRequests += 1;
        return apiResponse(conversationSnapshot(conversationId, conversationId === 'conv-1' ? '第一会话' : '第二会话', [
          { role: 'assistant', content: conversationId === 'conv-1' ? '第一会话内容' : '第二会话内容', toolEvents: [] }
        ]));
      }
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);
    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    expect(await screen.findByText('第一会话内容')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '选择会话 第二会话' }));
    expect(await screen.findByText('第二会话内容')).toBeInTheDocument();
    expect(screen.queryByText('第一会话内容')).not.toBeInTheDocument();
    expect(secondDetailRequests).toBe(1);

    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '继续第二会话');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));
    await waitFor(() => expect(aiStreamRequests(fetch)).toHaveLength(1));
    expect(readAiRequest(fetch)).toMatchObject({ conversationId: 'conv-2' });
  });

  it('renames a conversation through PATCH and updates the visible title', async () => {
    const fetch = stubOntologyApi({
      aiConversations: { b1: [conversationSummary('conv-1', '旧标题')] },
      aiConversationDetails: { 'conv-1': conversationSnapshot('conv-1', '旧标题') }
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);
    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await screen.findByRole('heading', { name: '旧标题' });

    await userEvent.click(screen.getByRole('button', { name: '重命名会话 旧标题' }));
    const titleInput = screen.getByLabelText('会话标题');
    await userEvent.clear(titleInput);
    await userEvent.type(titleInput, '新标题');
    await userEvent.click(screen.getByRole('button', { name: '保存' }));

    await waitFor(() => expect(screen.getByRole('heading', { name: '新标题' })).toBeInTheDocument());
    const patchCall = fetch.mock.calls.find(([input, init]) => String(input).endsWith('/conversations/conv-1') && init?.method === 'PATCH');
    expect(patchCall).toBeDefined();
    expect(JSON.parse(String(patchCall?.[1]?.body))).toEqual({ title: '新标题' });
  });

  it('keeps a pending rename scoped to the branch where it started', async () => {
    let resolveRename!: (response: Response) => void;
    const listRequests = new Map<string, number>();
    const queryClient = createAppQueryClient({ queries: { retry: false }, mutations: { retry: false } });
    stubOntologyApi({
      branches: [
        { id: 'b1', projectId: 'p1', name: 'feature/one', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-03T00:00:00', updatedAt: '2026-07-03T00:00:00' },
        { id: 'b2', projectId: 'p1', name: 'feature/two', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-03T00:00:00', updatedAt: '2026-07-03T00:00:00' }
      ],
      aiConversationsResponse: (branchId) => {
        listRequests.set(branchId, (listRequests.get(branchId) ?? 0) + 1);
        return apiResponse(branchId === 'b1'
          ? [conversationSummary('conv-1', '分支一会话', 'b1')]
          : [conversationSummary('conv-2', '分支二会话', 'b2')]);
      },
      aiConversationResponse: (branchId, conversationId) => apiResponse(
        conversationSnapshot(conversationId, branchId === 'b1' ? '分支一会话' : '分支二会话')
      ),
      renameAiConversationResponse: () => new Promise<Response>((resolve) => {
        resolveRename = resolve;
      })
    });

    renderOntologyPage(queryClient);
    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/one'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await screen.findByRole('heading', { name: '分支一会话' });

    await userEvent.click(screen.getByRole('button', { name: '重命名会话 分支一会话' }));
    const titleInput = screen.getByLabelText('会话标题');
    await userEvent.clear(titleInput);
    await userEvent.type(titleInput, '分支一新标题');
    await userEvent.click(screen.getByRole('button', { name: '保存' }));
    await waitFor(() => expect(resolveRename).toBeDefined());

    await userEvent.click(await screen.findByText('feature/two'));
    await screen.findByRole('heading', { name: '分支二会话' });
    expect(listRequests.get('b2')).toBe(1);

    resolveRename(apiResponse(conversationSummary('conv-1', '分支一新标题', 'b1')));
    await waitFor(() => expect(screen.queryByLabelText('会话标题')).not.toBeInTheDocument());
    await flushPromises();

    expect(listRequests.get('b2')).toBe(1);
    expect(queryClient.getQueryData(['ai-conversations', 'p1', 'b2'])).toEqual([
      conversationSummary('conv-2', '分支二会话', 'b2')
    ]);
    expect(screen.getByRole('heading', { name: '分支二会话' })).toBeInTheDocument();
  });

  it('deletes the selected conversation to next, previous, and then blank state', async () => {
    let active = [
      conversationSummary('conv-a', '会话 A', 'b1', '2026-07-13T10:00:00'),
      conversationSummary('conv-b', '会话 B', 'b1', '2026-07-13T09:00:00'),
      conversationSummary('conv-c', '会话 C', 'b1', '2026-07-13T08:00:00')
    ];
    stubOntologyApi({
      aiConversationsResponse: () => apiResponse(active),
      aiConversationResponse: (_branchId, id) => apiResponse(conversationSnapshot(id, active.find((item) => item.id === id)?.title ?? id)),
      deleteAiConversationResponse: (id) => {
        active = active.filter((item) => item.id !== id);
        return apiResponse(undefined);
      }
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);
    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await screen.findByRole('heading', { name: '会话 A' });

    await deleteConversation('会话 A');
    await screen.findByRole('heading', { name: '会话 B' });
    await userEvent.click(screen.getByRole('button', { name: '选择会话 会话 C' }));
    await screen.findByRole('heading', { name: '会话 C' });
    await deleteConversation('会话 C');
    await screen.findByRole('heading', { name: '会话 B' });
    await deleteConversation('会话 B');
    await screen.findByRole('heading', { name: '新会话' });
    expect(screen.getByText('暂无会话')).toBeInTheDocument();
  });

  it('deletes an unselected conversation without changing the current selection', async () => {
    let active = [conversationSummary('conv-a', '会话 A'), conversationSummary('conv-b', '会话 B')];
    stubOntologyApi({
      aiConversationsResponse: () => apiResponse(active),
      aiConversationResponse: (_branchId, id) => apiResponse(conversationSnapshot(id, active.find((item) => item.id === id)?.title ?? id)),
      deleteAiConversationResponse: (id) => {
        active = active.filter((item) => item.id !== id);
        return apiResponse(undefined);
      }
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);
    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await screen.findByRole('heading', { name: '会话 A' });

    await deleteConversation('会话 B');
    expect(screen.getByRole('heading', { name: '会话 A' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '选择会话 会话 A' })).toHaveAttribute('aria-current', 'true');
  });

  it('keeps a pending delete scoped to the branch where it started', async () => {
    let resolveDelete!: (response: Response) => void;
    const listRequests = new Map<string, number>();
    const queryClient = createAppQueryClient({ queries: { retry: false }, mutations: { retry: false } });
    stubOntologyApi({
      branches: [
        { id: 'b1', projectId: 'p1', name: 'feature/one', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-03T00:00:00', updatedAt: '2026-07-03T00:00:00' },
        { id: 'b2', projectId: 'p1', name: 'feature/two', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-03T00:00:00', updatedAt: '2026-07-03T00:00:00' }
      ],
      aiConversationsResponse: (branchId) => {
        listRequests.set(branchId, (listRequests.get(branchId) ?? 0) + 1);
        return apiResponse(branchId === 'b1'
          ? [conversationSummary('conv-1', '分支一会话', 'b1')]
          : [conversationSummary('conv-2', '分支二会话', 'b2')]);
      },
      aiConversationResponse: (branchId, conversationId) => apiResponse(
        conversationSnapshot(conversationId, branchId === 'b1' ? '分支一会话' : '分支二会话')
      ),
      deleteAiConversationResponse: () => new Promise<Response>((resolve) => {
        resolveDelete = resolve;
      })
    });

    renderOntologyPage(queryClient);
    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/one'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await screen.findByRole('heading', { name: '分支一会话' });

    await userEvent.click(screen.getByRole('button', { name: '删除会话 分支一会话' }));
    await userEvent.click(screen.getByRole('button', { name: '确认删除' }));
    await waitFor(() => expect(resolveDelete).toBeDefined());

    await userEvent.click(await screen.findByText('feature/two'));
    await screen.findByRole('heading', { name: '分支二会话' });
    expect(listRequests.get('b2')).toBe(1);

    resolveDelete(apiResponse(undefined));
    await waitFor(() => expect(screen.queryByText('确认删除「分支一会话」？')).not.toBeInTheDocument());
    await flushPromises();

    expect(listRequests.get('b2')).toBe(1);
    expect(queryClient.getQueryData(['ai-conversations', 'p1', 'b2'])).toEqual([
      conversationSummary('conv-2', '分支二会话', 'b2')
    ]);
    expect(screen.getByRole('heading', { name: '分支二会话' })).toBeInTheDocument();
  });

  it('disables conversation controls while a stream is running', async () => {
    let resolveStream!: (response: Response) => void;
    stubOntologyApi({
      aiConversations: { b1: [conversationSummary('conv-1', '运行会话')] },
      aiConversationDetails: { 'conv-1': conversationSnapshot('conv-1', '运行会话') },
      aiResponse: () => new Promise<Response>((resolve) => {
        resolveStream = resolve;
      })
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);
    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await screen.findByRole('heading', { name: '运行会话' });
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '开始运行');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => expect(screen.getByRole('button', { name: '停止' })).toBeEnabled());
    expect(screen.getByRole('button', { name: '新建会话' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '选择会话 运行会话' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '重命名会话 运行会话' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '删除会话 运行会话' })).toBeDisabled();

    resolveStream(sseResponse(defaultAiTurnStreamFrames()));
    await waitFor(() => expect(screen.getByRole('button', { name: '新建会话' })).toBeEnabled());
  });

  it('keeps the working diff and undo checkpoint when starting a new conversation', async () => {
    stubOntologyApi();
    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));
    await waitFor(() => expect(screen.getByRole('button', { name: '撤销本轮' })).toBeEnabled());

    await userEvent.click(screen.getByRole('button', { name: '新建会话' }));

    expect(screen.getByRole('button', { name: '撤销本轮' })).toBeEnabled();
    const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
    expect(labels).toContain('合同');
  });

  it('removes the previous branch list and detail caches when switching branches', async () => {
    const queryClient = createAppQueryClient({ queries: { retry: false }, mutations: { retry: false } });
    stubOntologyApi({
      branches: [
        { id: 'b1', projectId: 'p1', name: 'feature/one', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-03T00:00:00', updatedAt: '2026-07-03T00:00:00' },
        { id: 'b2', projectId: 'p1', name: 'feature/two', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-03T00:00:00', updatedAt: '2026-07-03T00:00:00' }
      ],
      aiConversations: {
        b1: [conversationSummary('conv-1', '分支一会话', 'b1')],
        b2: []
      },
      aiConversationDetails: { 'conv-1': conversationSnapshot('conv-1', '分支一会话') }
    });

    renderOntologyPage(queryClient);
    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/one'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await screen.findByRole('heading', { name: '分支一会话' });
    expect(queryClient.getQueryData(['ai-conversations', 'p1', 'b1'])).toBeDefined();
    expect(queryClient.getQueryData(['ai-conversation', 'p1', 'b1', 'conv-1'])).toBeDefined();

    await userEvent.click(await screen.findByText('feature/two'));
    await waitFor(() => expect(queryClient.getQueryData(['ai-conversations', 'p1', 'b1'])).toBeUndefined());
    expect(queryClient.getQueryData(['ai-conversation', 'p1', 'b1', 'conv-1'])).toBeUndefined();
    expect(screen.queryByRole('heading', { name: '分支一会话' })).not.toBeInTheDocument();
  });

  it('does not let a background conversation refetch overwrite a new local turn', async () => {
    let conversationRequestCount = 0;
    let resolveRefetch!: (response: Response) => void;
    const fetch = stubOntologyApi({
      aiConversations: { b1: [conversationSummary('conv-cached', '缓存会话')] },
      aiStreamEvents: defaultAiTurnStreamFrames().map((event) => (
        (event as { type: string }).type === 'turn_completed'
          ? { ...event, conversationId: 'conv-cached' }
          : event
      )),
      aiConversationResponse: () => {
        conversationRequestCount += 1;
        if (conversationRequestCount === 1) {
          return apiResponse(conversationSnapshot('conv-cached', '缓存会话', [
              { role: 'user', content: '缓存中的上一轮', toolEvents: [] },
              { role: 'assistant', content: '缓存回复。', toolEvents: [] }
          ]));
        }
        return new Promise<Response>((resolve) => {
          resolveRefetch = resolve;
        });
      }
    });
    const queryClient = createAppQueryClient({
      queries: { retry: false },
      mutations: { retry: false }
    });

    renderOntologyPage(queryClient);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    expect(await screen.findByText('缓存中的上一轮')).toBeInTheDocument();

    const refetchPromise = queryClient.invalidateQueries({ queryKey: ['ai-conversation', 'p1', 'b1', 'conv-cached'] });
    await waitFor(() => expect(conversationRequestCount).toBe(2));

    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '后台刷新期间的新一轮');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));
    expect(await screen.findByText('后台刷新期间的新一轮')).toBeInTheDocument();
    expect(readAiRequest(fetch)).toMatchObject({ conversationId: 'conv-cached' });

    resolveRefetch(apiResponse(conversationSnapshot('conv-cached', '缓存会话', [
        { role: 'user', content: '缓存中的上一轮', toolEvents: [] },
        { role: 'assistant', content: '缓存回复。', toolEvents: [] },
        { role: 'assistant', content: '服务器迟到的旧快照。', toolEvents: [] }
      ])));

    await refetchPromise;
    await flushPromises();
    expect(screen.queryByText('服务器迟到的旧快照。')).not.toBeInTheDocument();
    expect(screen.getByText('后台刷新期间的新一轮')).toBeInTheDocument();
  });

  it('keeps sending disabled after a failed restoration until a retry succeeds', async () => {
    let conversationRequestCount = 0;
    const queryClient = createAppQueryClient({
      queries: { retry: false },
      mutations: { retry: false }
    });
    stubOntologyApi({
      aiConversations: { b1: [conversationSummary('conv-retry', '待恢复会话')] },
      aiConversationResponse: () => {
        conversationRequestCount += 1;
        if (conversationRequestCount === 1) {
          return new Response(JSON.stringify({
            success: false,
            errorCode: 'AI_CONVERSATION_LOAD_FAILED',
            message: 'restore failed'
          }), {
            status: 500,
            headers: { 'Content-Type': 'application/json' }
          });
        }
        return apiResponse(conversationSnapshot('conv-retry', '待恢复会话'));
      }
    });

    renderOntologyPage(queryClient);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(conversationRequestCount).toBe(1));
    await waitFor(() => expect(screen.getByLabelText('AI 模型')).toHaveValue('model-1'));

    expect(screen.getByLabelText('建模指令')).toBeDisabled();

    await queryClient.invalidateQueries({ queryKey: ['ai-conversation', 'p1', 'b1', 'conv-retry'] });

    await waitFor(() => expect(conversationRequestCount).toBe(2));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
  });

  it('applies AI tool events from stream completion when no incremental tool result is emitted', async () => {
    stubOntologyApi({
      aiStreamEvents: [{
        type: 'turn_completed',
        runId: 'run-1',
        assistantMessage: '已更新画布 diff。',
        toolEvents: defaultAiModelingResponse().toolEvents,
        warnings: [],
        usage: {}
      }]
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      expect(screen.getByText('create_object_type(合同) -> 已写入 diff')).toBeInTheDocument();
    });

    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));

    await waitFor(() => {
      expect(screen.getByText('新增对象：合同')).toBeInTheDocument();
    });
  });

  it('does not send AI modeling requests from the read-only main canvas', async () => {
    const fetch = stubOntologyApi();

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开 AI 建模助手' }));

    expect(screen.getByLabelText('建模指令')).toBeDisabled();
    expect(screen.getByRole('button', { name: '发送建模指令' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '创建客户节点，包含 ID、姓名、电话' })).toBeDisabled();

    await userEvent.click(screen.getByRole('button', { name: '创建客户节点，包含 ID、姓名、电话' }));

    expect(findAiCall(fetch)).toBeUndefined();
  });

  it('disables AI modeling when no enabled model is configured', async () => {
    const fetch = stubOntologyApi({ modelOptions: [] });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));

    expect(screen.getByLabelText('建模指令')).toBeDisabled();
    expect(screen.getByPlaceholderText('请先配置可用 AI 模型')).toBeInTheDocument();
    expect(findAiCall(fetch)).toBeUndefined();
  });

  it('falls back to the first available model when the backend default is missing', async () => {
    const fetch = stubOntologyApi({
      modelOptionsResponse: {
        defaultModelId: 'missing-model',
        models: [
          { id: 'model-1', providerId: 'provider-1', providerName: 'DeepSeek', providerType: 'deepseek', displayName: 'DeepSeek Chat', modelName: 'deepseek-chat', defaultModel: true },
          { id: 'model-2', providerId: 'provider-2', providerName: 'Ollama', providerType: 'ollama', displayName: 'Qwen Local', modelName: 'qwen2.5', defaultModel: false }
        ]
      }
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));

    await waitFor(() => {
      expect(screen.getByLabelText('AI 模型')).toHaveValue('model-1');
    });

    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      expect(screen.getByText('create_object_type(合同) -> 已写入 diff')).toBeInTheDocument();
    });

    expect(readAiRequest(fetch)).toMatchObject({ modelId: 'model-1' });
  });

  it('preserves the current valid model selection after model options refetch', async () => {
    let currentModelOptions = {
      defaultModelId: 'model-1',
      models: [
        { id: 'model-1', providerId: 'provider-1', providerName: 'DeepSeek', providerType: 'deepseek', displayName: 'DeepSeek Chat', modelName: 'deepseek-chat', defaultModel: true },
        { id: 'model-2', providerId: 'provider-2', providerName: 'Ollama', providerType: 'ollama', displayName: 'Qwen Local', modelName: 'qwen2.5', defaultModel: false }
      ]
    };
    const fetch = stubOntologyApi({
      getModelOptionsResponse: () => currentModelOptions
    });
    const queryClient = createAppQueryClient({
      queries: { retry: false },
      mutations: { retry: false }
    });

    renderOntologyPage(queryClient);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));

    await waitFor(() => {
      expect(screen.getByLabelText('AI 模型')).toHaveValue('model-1');
    });

    await userEvent.selectOptions(screen.getByLabelText('AI 模型'), 'model-2');
    expect(screen.getByLabelText('AI 模型')).toHaveValue('model-2');

    currentModelOptions = {
      defaultModelId: 'model-1',
      models: [
        { id: 'model-1', providerId: 'provider-1', providerName: 'DeepSeek', providerType: 'deepseek', displayName: 'DeepSeek Chat', modelName: 'deepseek-chat', defaultModel: true },
        { id: 'model-2', providerId: 'provider-2', providerName: 'Ollama', providerType: 'ollama', displayName: 'Qwen Local', modelName: 'qwen2.5', defaultModel: false },
        { id: 'model-3', providerId: 'provider-3', providerName: 'OpenAI', providerType: 'openai', displayName: 'GPT-4.1', modelName: 'gpt-4.1', defaultModel: false }
      ]
    };
    await queryClient.invalidateQueries({ queryKey: ['ai-model-options', 'p1'] });

    await waitFor(() => {
      expect(screen.getByLabelText('AI 模型')).toHaveValue('model-2');
    });

    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      expect(screen.getByText('create_object_type(合同) -> 已写入 diff')).toBeInTheDocument();
    });

    expect(readAiRequest(fetch)).toMatchObject({ modelId: 'model-2' });
  });

  it('undoes the latest AI run without dropping pre-existing working changes', async () => {
    stubOntologyApi();

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '模拟拖动客户' }));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).toContain('合同');
    });

    await userEvent.click(screen.getByRole('button', { name: '撤销本轮' }));
    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));

    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).not.toContain('合同');
      expect(screen.getByText('更新画布布局')).toBeInTheDocument();
      expect(screen.queryByText('新增对象：合同')).not.toBeInTheDocument();
    });
  });

  it('keeps partial tool changes undoable when the AI stream ends with an error', async () => {
    const toolEvent = defaultAiModelingResponse().toolEvents[0];
    let failed = false;
    const queryClient = createAppQueryClient({
      queries: { retry: false, staleTime: Infinity },
      mutations: { retry: false }
    });
    stubOntologyApi({
      aiConversationsResponse: () => apiResponse(
        failed ? [conversationSummary('conv-failed', '创建合同节点')] : []
      ),
      aiResponse: () => {
        failed = true;
        return sseResponseKeepingOpen([
          { type: 'assistant_delta', delta: '已经完成部分建模。' },
          { type: 'tool_result', toolEvent },
          {
            type: 'error',
            runId: 'run-failed',
            conversationId: 'conv-failed',
            assistantMessage: '已经完成部分建模。',
            toolEvents: [toolEvent],
            errorCode: 'AI_MODEL_CALL_FAILED',
            message: 'Insufficient Balance'
          }
        ]);
      }
    });

    renderOntologyPage(queryClient);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '模拟拖动客户' }));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).toContain('合同');
    });
    expect(screen.getByRole('button', { name: '撤销本轮' })).toBeEnabled();

    const errorCard = await screen.findByRole('alert');
    expect(errorCard).toHaveTextContent('Insufficient Balance');
    expect(errorCard).toHaveTextContent('AI_MODEL_CALL_FAILED');
    expect(screen.getAllByRole('alert')).toHaveLength(1);
    expect(document.querySelector('.toast.error')).not.toBeInTheDocument();
    expect(screen.getByLabelText('建模指令')).toBeEnabled();
    expect(screen.getByText('已经完成部分建模。').closest('[data-testid="ai-timeline-item"]'))
      .not.toHaveAttribute('data-streaming');
    expect(screen.getAllByTestId('ai-timeline-item').map((item) => item.textContent)).toEqual([
      '创建合同节点',
      '已经完成部分建模。',
      toolEvent.message,
      '建模失败Insufficient BalanceAI_MODEL_CALL_FAILED'
    ]);
    await waitFor(() => expect(queryClient.getQueryData([
      'ai-conversation', 'p1', 'b1', 'conv-failed'
    ])).toMatchObject({
      conversationId: 'conv-failed',
      messages: [
        { role: 'user', content: '创建合同节点' },
        {
          role: 'assistant',
          content: '已经完成部分建模。',
          segments: expect.arrayContaining([
            expect.objectContaining({ type: 'error', errorCode: 'AI_MODEL_CALL_FAILED' })
          ])
        }
      ]
    }));

    await userEvent.click(screen.getByRole('button', { name: '撤销本轮' }));
    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));
    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).not.toContain('合同');
      expect(screen.getByText('更新画布布局')).toBeInTheDocument();
    });
  });

  it('shows a fallback inline for legacy stream errors without a message', async () => {
    stubOntologyApi({
      aiResponse: () => sseResponseKeepingOpen([
        { type: 'error', errorCode: 'AI_MODEL_CALL_FAILED' }
      ])
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    const errorCard = await screen.findByRole('alert');
    expect(errorCard).toHaveTextContent('建模请求失败，请稍后重试。');
    expect(errorCard).toHaveTextContent('AI_MODEL_CALL_FAILED');
    expect(screen.getAllByRole('alert')).toHaveLength(1);
    expect(document.querySelector('.toast.error')).not.toBeInTheDocument();
    expect(screen.getByLabelText('建模指令')).toBeEnabled();
  });

  it('shows the original request error message inline without a toast', async () => {
    stubOntologyApi({
      aiResponse: async () => new Response(JSON.stringify({
        success: false,
        errorCode: 'AI_GATEWAY_OFFLINE',
        message: '模型网关连接失败'
      }), { status: 503, headers: { 'Content-Type': 'application/json' } })
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    const errorCard = await screen.findByRole('alert');
    expect(errorCard).toHaveTextContent('模型网关连接失败');
    expect(errorCard).toHaveTextContent('AI_GATEWAY_OFFLINE');
    expect(document.querySelector('.toast.error')).not.toBeInTheDocument();
  });

  it('preserves the message from a rejected error object', async () => {
    stubOntologyApi({
      aiResponse: () => Promise.reject({
        errorCode: 'AI_GATEWAY_OFFLINE',
        message: '对象形式的模型网关错误'
      })
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    const errorCard = await screen.findByRole('alert');
    expect(errorCard).toHaveTextContent('对象形式的模型网关错误');
    expect(errorCard).toHaveTextContent('AI_GATEWAY_OFFLINE');
    expect(document.querySelector('.toast.error')).not.toBeInTheDocument();
  });

  it('shows friendly copy for a known modeling error code', async () => {
    stubOntologyApi({ aiStreamEvents: [{ type: 'error', errorCode: 'AI_MODEL_TIMEOUT' }] });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    const errorCard = await screen.findByRole('alert');
    expect(errorCard).toHaveTextContent('模型响应超时，请稍后重试。');
    expect(errorCard).toHaveTextContent('AI_MODEL_TIMEOUT');
    expect(document.querySelector('.toast.error')).not.toBeInTheDocument();
  });

  it('ignores stale AI modeling responses after switching back to main', async () => {
    let resolveAiResponse!: (response: Response) => void;
    const fetch = stubOntologyApi({
      aiResponse: () => new Promise<Response>((resolve) => {
        resolveAiResponse = resolve;
      })
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => expect(findAiCall(fetch)).toBeDefined());

    await userEvent.click(await screen.findByRole('button', { name: '返回 main' }));
    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));
    await waitFor(() => {
      expect(screen.getByLabelText('main @ v0')).toHaveTextContent('main @ v0');
      expect(screen.getByTestId('react-flow')).toHaveAttribute('data-nodes-draggable', 'false');
    });
    resolveAiResponse(apiResponse(defaultAiModelingResponse()));
    await flushPromises();

    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).not.toContain('合同');
      expect(screen.getByTestId('react-flow')).toHaveAttribute('data-nodes-draggable', 'false');
      expect(screen.queryByText('create_object_type(合同) -> 已写入 diff')).not.toBeInTheDocument();
    });
  });

  it('stops a streaming AI turn before discarding changes and switching branches', async () => {
    const toolEvent = defaultAiModelingResponse().toolEvents[0];
    const fetch = stubOntologyApi({
      branches: [openBranch('b1', 'feature/one'), openBranch('b2', 'feature/two')],
      aiResponse: () => sseResponseKeepingOpen([{ type: 'tool_result', toolEvent }])
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await openWorkflowAndSelectBranch('feature/one');
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('AI 模型')).toHaveValue('model-1'));
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).toContain('合同');
    });

    const aiSignal = (findAiCall(fetch)?.[1] as RequestInit | undefined)?.signal as AbortSignal;
    const targetBranchButton = screen.getByRole('button', { name: /^feature\/two/ });
    const transitionOrder: string[] = [];
    aiSignal.addEventListener('abort', () => transitionOrder.push('abort'));
    const observer = new MutationObserver(() => {
      if (targetBranchButton.classList.contains('active')) transitionOrder.push('switch');
    });
    observer.observe(targetBranchButton, { attributes: true, attributeFilter: ['class'] });

    await userEvent.click(targetBranchButton);
    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    await waitFor(() => expect(targetBranchButton).toHaveClass('active'));
    observer.disconnect();
    expect(aiSignal.aborted).toBe(true);
    expect(transitionOrder).toEqual(['abort', 'switch']);
    expect(screen.getByText('0 个未提交变更 · OPEN')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(document.querySelector('.toast.error')).not.toBeInTheDocument();
  });

  it('ignores same-branch AI modeling responses after stopping the run', async () => {
    let resolveAiResponse!: (response: Response) => void;
    const fetch = stubOntologyApi({
      aiResponse: () => new Promise<Response>((resolve) => {
        resolveAiResponse = resolve;
      })
    });

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => expect(findAiCall(fetch)).toBeDefined());

    await userEvent.click(screen.getByRole('button', { name: '停止' }));
    expect(((findAiCall(fetch)?.[1] as RequestInit | undefined)?.signal as AbortSignal | undefined)?.aborted).toBe(true);
    resolveAiResponse(apiResponse(defaultAiModelingResponse()));
    await flushPromises();

    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).not.toContain('合同');
      expect(screen.queryByText('create_object_type(合同) -> 已写入 diff')).not.toBeInTheDocument();
    });
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(document.querySelector('.toast.error')).not.toBeInTheDocument();
  });

  it('does not restore discarded AI changes when undoing the latest run', async () => {
    stubOntologyApi();

    renderWithProviders(<OntologyPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/new-ontology'));
    await userEvent.click(screen.getByRole('button', { name: '打开 AI 建模助手' }));
    await waitFor(() => expect(screen.getByLabelText('建模指令')).toBeEnabled());
    await userEvent.type(screen.getByLabelText('建模指令'), '创建合同节点');
    await userEvent.click(screen.getByRole('button', { name: '发送建模指令' }));

    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).toContain('合同');
    });

    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));
    await userEvent.click(screen.getByRole('button', { name: '丢弃 新增对象：合同' }));

    await waitFor(() => {
      const labels = JSON.parse(screen.getByTestId('react-flow').getAttribute('data-node-labels') ?? '[]') as string[];
      expect(labels).not.toContain('合同');
    });

    expect(screen.getByRole('button', { name: '撤销本轮' })).toBeDisabled();
  });
});

function renderOntologyPage(queryClient: ReturnType<typeof createAppQueryClient>) {
  const router = createMemoryRouter([{
    path: '*',
    element: (
      <UnsavedChangesProvider>
        <OntologyPage projectId="p1" permissions={adminPermissions} />
      </UnsavedChangesProvider>
    )
  }]);

  return render(
    <ToastProvider>
      <QueryClientProvider client={queryClient}>
        <RouterProvider router={router} />
      </QueryClientProvider>
    </ToastProvider>
  );
}

function stubOntologyApi(options: {
  objectTypes?: unknown[];
  propertiesByObject?: Record<string, unknown[]>;
  branches?: unknown[];
  commits?: unknown[];
  proposals?: unknown[];
  modelOptions?: unknown[];
  modelOptionsResponse?: { defaultModelId?: string; models: unknown[] };
  getModelOptionsResponse?: () => { defaultModelId?: string; models: unknown[] };
  aiResponse?: () => Response | Promise<Response>;
  aiStreamEvents?: unknown[];
  commitResponse?: (branchId: string, body: unknown) => Response | Promise<Response>;
  aiConversations?: Record<string, unknown[]>;
  aiConversationsResponse?: (branchId: string) => Response | Promise<Response>;
  aiConversationDetails?: Record<string, unknown>;
  aiConversationResponse?: (branchId: string, conversationId: string) => Response | Promise<Response>;
  renameAiConversationResponse?: (conversationId: string, title: string) => Response | Promise<Response>;
  deleteAiConversationResponse?: (conversationId: string) => Response | Promise<Response>;
} = {}) {
  const createdBranches: ReturnType<typeof openBranch>[] = [];
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    const method = init?.method ?? 'GET';
    if (url.endsWith('/projects/p1/ontology/object-types')) {
      return apiResponse(options.objectTypes ?? [
        { id: 'customer', projectId: 'p1', code: 'customer', name: '客户', status: 'DRAFT' },
        { id: 'order', projectId: 'p1', code: 'order', name: '订单', status: 'DRAFT' }
      ]);
    }
    const propertyMatch = url.match(/\/projects\/p1\/ontology\/object-types\/([^/]+)\/properties$/);
    if (propertyMatch) return apiResponse(options.propertiesByObject?.[propertyMatch[1]] ?? []);
    if (url.endsWith('/projects/p1/ontology/link-types')) {
      return apiResponse([
        { id: 'customer-order', projectId: 'p1', code: 'customer_order', name: '客户订单', sourceObjectTypeId: 'customer', targetObjectTypeId: 'order', cardinality: 'ONE_TO_MANY' }
      ]);
    }
    if (url.endsWith('/projects/p1/ontology/canvas-layout')) {
      return apiResponse({
        projectId: 'p1',
        layoutJson: JSON.stringify({
          nodes: [
            { id: 'customer', x: 80, y: 80 },
            { id: 'order', x: 340, y: 80 }
          ],
          edges: []
        })
      });
    }
    if (url.endsWith('/projects/p1/ai/model-options')) {
      const modelOptionsResponse = options.getModelOptionsResponse?.() ?? options.modelOptionsResponse;
      return apiResponse({
        projectId: 'p1',
        defaultModelId: modelOptionsResponse?.defaultModelId ?? 'model-1',
        models: modelOptionsResponse?.models ?? options.modelOptions ?? [
          { id: 'model-1', providerId: 'provider-1', providerName: 'DeepSeek', providerType: 'deepseek', displayName: 'DeepSeek Chat', modelName: 'deepseek-chat', defaultModel: true }
        ]
      });
    }
    if (url.endsWith('/projects/p1/ontology/branches') && method === 'POST') {
      const body = JSON.parse(String(init?.body)) as { name: string };
      const branch = openBranch(`created-${createdBranches.length + 1}`, body.name);
      createdBranches.push(branch);
      return apiResponse(branch);
    }
    if (url.endsWith('/projects/p1/ontology/branches')) {
      return apiResponse((options.branches ?? [openBranch('b1', 'feature/new-ontology')]).concat(createdBranches));
    }
    const commitMatch = url.match(/\/projects\/p1\/ontology\/branches\/([^/]+)\/commits$/);
    if (commitMatch && method === 'POST') {
      const branchId = commitMatch[1];
      const body = JSON.parse(String(init?.body));
      return options.commitResponse?.(branchId, body) ?? apiResponse({
        id: `commit-${branchId}`,
        projectId: 'p1',
        branchId,
        commitNo: 1,
        title: body.title,
        description: body.description,
        diffJson: body.diffJson,
        createdAt: '2026-07-13T00:00:00'
      });
    }
    if (commitMatch) return apiResponse(options.commits ?? []);
    if (url.endsWith('/projects/p1/ontology/branches/b1/proposal') && method === 'POST') {
      return apiResponse({
        id: 'pr2',
        projectId: 'p1',
        branchId: 'b1',
        title: '再次提交提案',
        status: 'DRAFT',
        diffJson: '{}',
        targetBranch: 'main',
        baseVersionNo: 0,
        createdAt: '2026-07-03T00:04:00',
        updatedAt: '2026-07-03T00:04:00'
      });
    }
    if (url.endsWith('/projects/p1/ai/modeling/agent-turn/stream') && method === 'POST') {
      return options.aiResponse?.() ?? sseResponse(options.aiStreamEvents ?? defaultAiTurnStreamFrames());
    }
    const conversationListMatch = url.match(/\/projects\/p1\/ai\/modeling\/conversations\?branchId=([^&]+)/);
    if (conversationListMatch && method === 'GET') {
      const branchId = decodeURIComponent(conversationListMatch[1]);
      return options.aiConversationsResponse?.(branchId) ?? apiResponse(options.aiConversations?.[branchId] ?? []);
    }
    const conversationDetailMatch = url.match(/\/projects\/p1\/ai\/modeling\/conversations\/([^?]+)\?branchId=([^&]+)/);
    if (conversationDetailMatch && method === 'GET') {
      const conversationId = decodeURIComponent(conversationDetailMatch[1]);
      const branchId = decodeURIComponent(conversationDetailMatch[2]);
      return options.aiConversationResponse?.(branchId, conversationId)
        ?? apiResponse(options.aiConversationDetails?.[conversationId] ?? conversationSnapshot(conversationId));
    }
    const conversationMutationMatch = url.match(/\/projects\/p1\/ai\/modeling\/conversations\/([^?]+)$/);
    if (conversationMutationMatch && method === 'PATCH') {
      const conversationId = decodeURIComponent(conversationMutationMatch[1]);
      const title = JSON.parse(String(init?.body)).title as string;
      return options.renameAiConversationResponse?.(conversationId, title) ?? apiResponse(conversationSummary(conversationId, title));
    }
    if (conversationMutationMatch && method === 'DELETE') {
      const conversationId = decodeURIComponent(conversationMutationMatch[1]);
      return options.deleteAiConversationResponse?.(conversationId) ?? apiResponse(undefined);
    }
    if (url.endsWith('/projects/p1/ai/modeling/agent-turn') && method === 'POST') {
      return options.aiResponse?.() ?? apiResponse(defaultAiModelingResponse());
    }
    if (url.endsWith('/projects/p1/ontology/proposals')) return apiResponse(options.proposals ?? []);
    if (url.endsWith('/projects/p1/ontology/versions/latest')) return apiResponse({ id: 'v0', projectId: 'p1', versionNo: 0, schemaSnapshot: '{}', publishedAt: '2026-07-03T00:00:00' });
    return apiResponse([]);
  });
  vi.stubGlobal('fetch', fetch);
  return fetch;
}

function conversationSummary(id: string, title = `会话 ${id}`, branchId = 'b1', updatedAt = '2026-07-13T08:00:00') {
  return {
    id,
    branchId,
    title,
    createdAt: '2026-07-13T07:00:00',
    updatedAt
  };
}

function conversationSnapshot(
  conversationId: string,
  title = `会话 ${conversationId}`,
  messages: Array<{ role: 'user' | 'assistant'; content: string; toolEvents: unknown[]; segments?: unknown[] }> = []
) {
  return {
    conversationId,
    title,
    updatedAt: '2026-07-13T08:00:00',
    messages
  };
}

function defaultAiModelingResponse() {
  return {
    runId: 'run-1',
    conversationId: 'conv-1',
    assistantMessage: '已更新画布 diff。',
    warnings: [],
    usage: {},
    toolEvents: [{
      toolCallId: 'call-1',
      type: 'object.create',
      status: 'APPLIED',
      message: 'create_object_type(合同) -> 已写入 diff',
      targetRef: '合同',
      change: {
        id: 'change-contract',
        type: 'object.create',
        entityId: 'contract',
        entityName: '合同',
        before: null,
        after: { id: 'contract', projectId: 'p1', code: 'contract', name: '合同', primaryKeyProperty: 'id', status: 'DRAFT' },
        summary: '新增对象：合同'
      }
    }]
  };
}

function defaultAiTurnStreamFrames() {
  const response = defaultAiModelingResponse();
  const [toolEvent] = response.toolEvents;
  return [
    { type: 'assistant_delta', delta: '已更新' },
    { type: 'tool_result', toolEvent },
    {
      type: 'turn_completed',
      runId: response.runId,
      conversationId: response.conversationId,
      assistantMessage: response.assistantMessage,
      toolEvents: response.toolEvents,
      warnings: response.warnings,
      usage: response.usage
    }
  ];
}

function sseResponse(events: unknown[]) {
  const encoder = new TextEncoder();
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      events.forEach((event) => controller.enqueue(encoder.encode(`event:${(event as { type: string }).type}\ndata:${JSON.stringify(event)}\n\n`)));
      controller.close();
    }
  });
  return new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } });
}

function findAiCall(fetch: ReturnType<typeof stubOntologyApi>) {
  return fetch.mock.calls.find(([input]) => String(input).includes('/projects/p1/ai/modeling/agent-turn'));
}

function sseResponseKeepingOpen(events: unknown[]) {
  const encoder = new TextEncoder();
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      events.forEach((event) => controller.enqueue(encoder.encode(`event:${(event as { type: string }).type}\ndata:${JSON.stringify(event)}\n\n`)));
    }
  });
  return new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } });
}

function findCommitCall(fetch: ReturnType<typeof stubOntologyApi>, branchId: string) {
  return fetch.mock.calls.find(([input, init]) => (
    String(input).endsWith(`/projects/p1/ontology/branches/${branchId}/commits`)
    && (init as RequestInit | undefined)?.method === 'POST'
  ));
}

function findCreateBranchCall(fetch: ReturnType<typeof stubOntologyApi>) {
  return fetch.mock.calls.find(([input, init]) => (
    String(input).endsWith('/projects/p1/ontology/branches')
    && (init as RequestInit | undefined)?.method === 'POST'
  ));
}

function openBranch(id: string, name: string) {
  return {
    id,
    projectId: 'p1',
    name,
    baseVersionNo: 0,
    status: 'OPEN',
    createdAt: '2026-07-03T00:00:00',
    updatedAt: '2026-07-03T00:00:00'
  };
}

async function openWorkflowAndSelectBranch(name: string) {
  await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
  await userEvent.click(await screen.findByText(name));
}

function renderWithProviders(element: ReactElement) {
  return renderWithBaseProviders(
    <UnsavedChangesProvider>{element}</UnsavedChangesProvider>
  );
}

function aiStreamRequests(fetch: ReturnType<typeof stubOntologyApi>) {
  return fetch.mock.calls.filter(([input]) => String(input).includes('/projects/p1/ai/modeling/agent-turn/stream'));
}

function readAiRequestCall(call: ReturnType<typeof stubOntologyApi>['mock']['calls'][number]) {
  return JSON.parse(String((call[1] as RequestInit | undefined)?.body));
}

function readAiRequest(fetch: ReturnType<typeof stubOntologyApi>) {
  const call = findAiCall(fetch);
  expect(call).toBeDefined();
  return JSON.parse(String((call?.[1] as RequestInit | undefined)?.body));
}

async function deleteConversation(title: string) {
  await userEvent.click(screen.getByRole('button', { name: `删除会话 ${title}` }));
  await userEvent.click(screen.getByRole('button', { name: '确认删除' }));
  await waitFor(() => expect(screen.queryByText(`确认删除「${title}」？`)).not.toBeInTheDocument());
}

async function flushPromises() {
  await new Promise((resolve) => setTimeout(resolve, 0));
}

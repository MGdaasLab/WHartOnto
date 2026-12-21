import { useEffect, useLayoutEffect, useMemo, useState, type CSSProperties } from 'react';
import { Maximize, Minus, Plus, ZoomIn, ZoomOut } from 'lucide-react';
import {
  Background,
  BaseEdge,
  EdgeLabelRenderer,
  Handle,
  MarkerType,
  Position,
  ReactFlow,
  ReactFlowProvider,
  useReactFlow,
  useViewport,
  type Edge,
  type EdgeProps,
  type Node,
  type NodeProps
} from '@xyflow/react';
import type { ObjectTraversalResult, OntologyLinkType, OntologyObjectType } from '../../api/types';
import { api } from '../../api/client';
import { Button } from '../../components/ui';
import {
  buildGraphViewModel,
  type GraphDirection,
  type GraphEdgeVM,
  type GraphIncrement,
  type GraphNodeVM,
  type GraphViewModel
} from './objectGraphModel';

type ObjectNodeData = {
  kind: GraphNodeVM['kind'];
  color: string;
  width: number;
  height: number;
  depth: number;
  label?: string;
  displayName?: string;
  typeName?: string;
  aggregateCount?: number;
  expanded?: boolean;
  canExpand?: boolean;
  onHoverStart?: () => void;
  onHoverEnd?: () => void;
  onSelect?: () => void;
  onOpen?: () => void;
  onExpand?: () => void;
};

type BundledEdgeData = {
  color: string;
  width: number;
  opacity: number;
  path: string;
  labelX: number;
  labelY: number;
  relationName: string;
  dashed?: boolean;
  highlighted?: boolean;
  showLabel?: boolean;
};

function ObjectNode({ data, selected }: NodeProps<Node<ObjectNodeData>>) {
  const className = [
    'object-graph-node',
    data.kind === 'center' ? 'is-center' : '',
    data.kind === 'aggregate' ? 'is-aggregate' : '',
    data.depth > 1 ? 'is-deep' : '',
    selected ? 'is-selected' : ''
  ].filter(Boolean).join(' ');
  return (
    <div
      className={className}
      style={{ width: data.width, height: data.height, ['--node-color' as string]: data.color } as CSSProperties}
      title={`${data.displayName ?? data.label ?? ''}${data.typeName ? ` · ${data.typeName}` : ''}`}
      onMouseEnter={data.onHoverStart}
      onMouseLeave={data.onHoverEnd}
      onClick={data.onSelect}
      onDoubleClick={data.onOpen}
    >
      {/* xyflow 需要至少一个 source/target handle 才会计算边,视觉上隐藏。 */}
      <Handle type="source" position={Position.Bottom} className="object-graph-handle" isConnectable={false} />
      <Handle type="target" position={Position.Top} className="object-graph-handle" isConnectable={false} />
      {data.kind === 'aggregate' ? (
        <span className="object-graph-node-count">{data.label}</span>
      ) : (
        <>
          <span className="object-graph-node-dot" aria-hidden="true" />
          <span className="object-graph-node-text">
            <b>{data.label}</b>
            {data.kind === 'center' && data.typeName && <i>{data.typeName} · 当前对象</i>}
          </span>
        </>
      )}
      {data.canExpand && (
        <span
          role="button"
          tabIndex={0}
          className="object-graph-expand"
          aria-label={data.expanded ? `收起 ${data.displayName ?? data.label ?? ''}` : `展开 ${data.displayName ?? data.label ?? ''}`}
          onClick={(event) => {
            event.stopPropagation();
            data.onExpand?.();
          }}
          onKeyDown={(event) => {
            if (event.key !== 'Enter' && event.key !== ' ') return;
            event.preventDefault();
            event.stopPropagation();
            data.onExpand?.();
          }}
        >
          {data.expanded ? <Minus size={11} aria-hidden="true" /> : <Plus size={11} aria-hidden="true" />}
        </span>
      )}
    </div>
  );
}

/** 边路径在布局模型里已算好（束化贝塞尔），这里只负责描边与高亮。 */
function BundledEdge({ id, data, markerEnd, selected }: EdgeProps<Edge<BundledEdgeData>>) {
  if (!data?.path) return null;
  const width = data.width ?? 1.4;
  const active = Boolean(selected || data.highlighted);
  const strokeWidth = active ? Math.max(width, 2.2) : 1.35;
  const opacity = active ? 1 : data.opacity ?? 0.45;

  return (
    <>
      <BaseEdge
        id={id}
        path={data.path}
        markerEnd={markerEnd}
        style={{
          stroke: active ? (data.color ?? 'var(--accent)') : (data.color ?? '#94a3b8'),
          strokeWidth,
          opacity,
          strokeDasharray: data.dashed ? '4 4' : active ? '5 4' : undefined
        }}
      />
      {data.showLabel && (
        <EdgeLabelRenderer>
          <div
            className={`object-graph-edge-label${data.highlighted ? ' is-highlighted' : ''}`}
            style={{
              position: 'absolute',
              transform: `translate(-50%, -50%) translate(${data.labelX}px, ${data.labelY}px)`,
              pointerEvents: 'none'
            }}
          >
            {data.relationName}
          </div>
        </EdgeLabelRenderer>
      )}
    </>
  );
}

const nodeTypes = { objectNode: ObjectNode };
const edgeTypes = { bundledEdge: BundledEdge };

export const TOOLTIP_WIDTH = 220;
export const TOOLTIP_HEIGHT_ESTIMATE = 140;
const TOOLTIP_GAP = 14;
const TOOLTIP_EDGE = 12;
/** 悬停后延迟弹出，避免鼠标掠过节点时弹窗乱闪、也留出点击展开按钮的时间。 */
const TOOLTIP_DELAY = 220;

/**
 * 信息弹窗位置：默认贴在节点右侧且完全避开节点本体（含右下角展开按钮），
 * 右侧空间不足时翻到左侧，纵向居中并夹在画布内。
 */
export function tooltipPosition({
  anchorX,
  anchorY,
  nodeWidth,
  nodeHeight,
  canvasWidth,
  canvasHeight
}: {
  anchorX: number;
  anchorY: number;
  nodeWidth: number;
  nodeHeight: number;
  canvasWidth: number;
  canvasHeight: number;
}): { left: number; top: number; placement: 'right' | 'left' } {
  const halfWidth = nodeWidth / 2;
  const right = anchorX + halfWidth + TOOLTIP_GAP;
  const placement = canvasWidth > 0 && right + TOOLTIP_WIDTH > canvasWidth - TOOLTIP_EDGE ? 'left' : 'right';
  const left = placement === 'left'
    ? anchorX - halfWidth - TOOLTIP_GAP - TOOLTIP_WIDTH
    : right;
  const centeredTop = anchorY - TOOLTIP_HEIGHT_ESTIMATE / 2;
  const maxTop = canvasHeight > 0
    ? Math.max(TOOLTIP_EDGE, canvasHeight - TOOLTIP_HEIGHT_ESTIMATE - TOOLTIP_EDGE)
    : centeredTop;
  return {
    left: Math.max(TOOLTIP_EDGE, left),
    top: Math.min(Math.max(TOOLTIP_EDGE, centeredTop), maxTop),
    placement
  };
}

function NodeTooltip({
  node,
  viewModel,
  canvasSize
}: {
  node?: GraphNodeVM;
  viewModel: GraphViewModel;
  canvasSize?: { width: number; height: number };
}) {
  const { x, y, zoom } = useViewport();
  if (!node || node.kind === 'aggregate') return null;
  const position = tooltipPosition({
    anchorX: node.x * zoom + x,
    anchorY: node.y * zoom + y,
    nodeWidth: node.width * zoom,
    nodeHeight: node.height * zoom,
    canvasWidth: canvasSize?.width ?? 0,
    canvasHeight: canvasSize?.height ?? 0
  });
  return (
    <div
      className="object-graph-tooltip"
      style={{ left: position.left, top: position.top }}
      data-placement={position.placement}
      role="tooltip"
    >
      <div className="object-graph-tooltip-head">
        <span className="object-graph-tooltip-key">{node.displayName ?? node.primaryKey}</span>
        <span className="object-graph-tooltip-type">{node.typeName ?? node.objectTypeId}</span>
      </div>
      {node.primaryKey && (
        <div className="object-graph-tooltip-row">
          <span>主键</span>
          <b>{node.primaryKey}</b>
        </div>
      )}
      <div className="object-graph-tooltip-row">
        <span>关系</span>
        <b>{viewModel.edges.find((edge) => edge.source === node.id || edge.target === node.id)?.relationName ?? '—'}</b>
      </div>
      <div className="object-graph-tooltip-row">
        <span>深度</span>
        <b>{node.depth} 跳</b>
      </div>
      <div className="object-graph-tooltip-foot">双击查看 360° ›</div>
    </div>
  );
}

export function ObjectRelationGraph({
  result,
  objectTypes,
  linkTypes,
  pending,
  onNodeOpen,
  projectId
}: {
  result?: ObjectTraversalResult;
  objectTypes: OntologyObjectType[];
  linkTypes: OntologyLinkType[];
  pending: boolean;
  onNodeOpen: (objectTypeId: string, objectKey: string) => void;
  projectId?: string;
}) {
  const [hiddenLinkTypeIds, setHiddenLinkTypeIds] = useState<Set<string>>(new Set());
  const [increments, setIncrements] = useState<Map<string, GraphIncrement>>(new Map());
  const [expandedGroupKeys, setExpandedGroupKeys] = useState<Set<string>>(new Set());
  const [expandingKey, setExpandingKey] = useState<string | null>(null);
  // 用回调 ref 拿画布元素：图谱首帧可能还在 loading（画布未挂载），
  // 用 useRef + 空依赖会永远拿不到元素，尺寸自适应就失效了。
  const [canvasElement, setCanvasElement] = useState<HTMLDivElement | null>(null);
  const [viewport, setViewport] = useState<{ width: number; height: number }>();

  // 画布尺寸决定环半径与每组可见节点数：窄窗下自动减少节点而不是把图缩到看不清。
  useLayoutEffect(() => {
    const element = canvasElement;
    if (!element) return;
    const update = () => {
      const rect = element.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) {
        setViewport((current) => (
          current && Math.abs(current.width - rect.width) < 1 && Math.abs(current.height - rect.height) < 1
            ? current
            : { width: Math.round(rect.width), height: Math.round(rect.height) }
        ));
      }
    };
    update();
    const observer = new ResizeObserver(update);
    observer.observe(element);
    return () => observer.disconnect();
  }, [canvasElement]);

  useEffect(() => {
    setHiddenLinkTypeIds(new Set());
    setIncrements(new Map());
    setExpandedGroupKeys(new Set());
    setExpandingKey(null);
  }, [result]);

  const viewModel = useMemo(() => {
    if (!result) return undefined;
    return buildGraphViewModel({
      result,
      linkTypes,
      objectTypes,
      hiddenLinkTypeIds,
      increments: Array.from(increments.values()),
      expandedGroupKeys,
      viewport
    });
  }, [result, linkTypes, objectTypes, hiddenLinkTypeIds, increments, expandedGroupKeys, viewport]);

  if (pending) return <p className="muted">正在加载图谱...</p>;
  if (!viewModel || !viewModel.nodes.length) return <p className="muted">暂无图谱数据,请调整深度后重新遍历。</p>;

  const toggleRelation = (linkTypeId: string) => {
    setHiddenLinkTypeIds((current) => {
      const next = new Set(current);
      if (next.has(linkTypeId)) next.delete(linkTypeId);
      else next.add(linkTypeId);
      return next;
    });
  };

  const expandAggregate = async (node: GraphNodeVM) => {
    const key = node.expandKey;
    if (!key) return;
    const collapse = expandedGroupKeys.has(key);
    if (collapse) {
      setExpandedGroupKeys((current) => {
        const next = new Set(current);
        next.delete(key);
        return next;
      });
      setIncrements((current) => {
        const next = new Map(current);
        next.delete(key);
        return next;
      });
      return;
    }
    if (!projectId || !node.parentObjectId || !node.parentObjectTypeId || !node.parentObjectKey || !node.linkTypeId || !node.direction) {
      setExpandedGroupKeys((current) => new Set(current).add(key));
      return;
    }
    setExpandingKey(key);
    try {
      const page = await api.objectLinks(
        projectId,
        node.parentObjectTypeId,
        node.parentObjectKey,
        node.direction,
        node.linkTypeId,
        0,
        100
      );
      const increment: GraphIncrement = {
        rootObjectId: node.parentObjectId,
        nodes: page.items.map((item) => ({ depth: 1, object: item.neighbor })),
        edges: page.items.map((item) => ({
          linkId: item.id,
          linkTypeId: item.linkTypeId,
          sourceObjectId: item.direction === 'OUTGOING' ? node.parentObjectId! : item.neighbor.id,
          targetObjectId: item.direction === 'OUTGOING' ? item.neighbor.id : node.parentObjectId!
        }))
      };
      setIncrements((current) => new Map(current).set(key, increment));
      setExpandedGroupKeys((current) => new Set(current).add(key));
    } finally {
      setExpandingKey(null);
    }
  };

  const expandNode = async (node: GraphNodeVM) => {
    const key = `node:${node.id}`;
    if (!projectId || !node.objectTypeId || !node.objectKey) return;
    const collapse = expandedGroupKeys.has(key);
    if (collapse) {
      setExpandedGroupKeys((current) => {
        const next = new Set(current);
        next.delete(key);
        return next;
      });
      setIncrements((current) => {
        const next = new Map(current);
        next.delete(key);
        return next;
      });
      return;
    }
    setExpandingKey(key);
    try {
      const expansion = await api.traverseObjects(projectId, {
        objectTypeId: node.objectTypeId,
        objectKey: node.objectKey,
        direction: 'BOTH',
        linkTypeIds: [],
        maxDepth: 1,
        maxNodes: 100
      });
      setIncrements((current) => new Map(current).set(key, {
        rootObjectId: node.id,
        nodes: expansion.nodes,
        edges: expansion.edges
      }));
      setExpandedGroupKeys((current) => new Set(current).add(key));
    } finally {
      setExpandingKey(null);
    }
  };

  return (
    <ReactFlowProvider>
      <ObjectGraphCanvas
        viewModel={viewModel}
        truncated={Boolean(result?.truncated)}
        exactTotals={Boolean(result?.groups?.length)}
        pendingExpansion={expandingKey}
        hiddenLinkTypeIds={hiddenLinkTypeIds}
        onToggleRelation={toggleRelation}
        onAggregateExpand={(node) => { void expandAggregate(node); }}
        onNodeExpand={(node) => { void expandNode(node); }}
        expandedKeys={expandedGroupKeys}
        onNodeOpen={onNodeOpen}
        canvasRef={setCanvasElement}
        canvasSize={viewport}
      />
    </ReactFlowProvider>
  );
}

function ObjectGraphCanvas({
  viewModel,
  truncated,
  exactTotals,
  pendingExpansion,
  hiddenLinkTypeIds,
  expandedKeys,
  onToggleRelation,
  onAggregateExpand,
  onNodeExpand,
  onNodeOpen,
  canvasRef,
  canvasSize
}: {
  viewModel: GraphViewModel;
  truncated: boolean;
  exactTotals: boolean;
  pendingExpansion: string | null;
  hiddenLinkTypeIds: ReadonlySet<string>;
  expandedKeys: ReadonlySet<string>;
  onToggleRelation: (linkTypeId: string) => void;
  onAggregateExpand: (node: GraphNodeVM) => void;
  onNodeExpand: (node: GraphNodeVM) => void;
  onNodeOpen: (objectTypeId: string, objectKey: string) => void;
  canvasRef: (element: HTMLDivElement | null) => void;
  canvasSize?: { width: number; height: number };
}) {
  const { zoomIn, zoomOut, fitView } = useReactFlow();
  const { zoom } = useViewport();
  const [hoveredId, setHoveredId] = useState<string | null>(null);
  const [selectedNodeId, setSelectedNodeId] = useState<string | null>(null);
  // 弹窗单独延迟显示：鼠标掠过节点时不闪，也留出点右下角展开按钮的时间。
  const [tooltipId, setTooltipId] = useState<string | null>(null);

  const activeFocusId = hoveredId ?? selectedNodeId;
  const nodeById = useMemo(() => new Map(viewModel.nodes.map((node) => [node.id, node])), [viewModel]);
  const tooltipNode = tooltipId ? nodeById.get(tooltipId) : undefined;

  useEffect(() => {
    setSelectedNodeId(null);
    setHoveredId(null);
  }, [viewModel]);

  useEffect(() => {
    if (!hoveredId) {
      setTooltipId(null);
      return;
    }
    const timer = window.setTimeout(() => setTooltipId(hoveredId), TOOLTIP_DELAY);
    return () => window.clearTimeout(timer);
  }, [hoveredId]);

  // 数据/过滤/展开变化后重新适配视图；初始适配由 ReactFlow 的 fitView 属性兜底。
  // maxZoom 防止稀疏图被放到 ~2x 撑满画布。
  const fitOptions = { padding: 0.12, maxZoom: 1.3, duration: 300 };
  useEffect(() => {
    const timer = window.setTimeout(() => {
      fitView(fitOptions);
    }, 60);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [viewModel]);

  // 节点对象必须保持引用稳定：xyflow 会在 props 变化时重置 measured，
  // 重建节点会让节点短暂 visibility:hidden（鼠标悬停时表现为闪烁）。
  const nodes = useMemo<Array<Node<ObjectNodeData>>>(() => viewModel.nodes.map((node) => {
    const data: ObjectNodeData = {
      kind: node.kind,
      color: node.color,
      width: node.width,
      height: node.height,
      depth: node.depth,
      label: node.label,
      displayName: node.displayName,
      typeName: node.typeName,
      aggregateCount: node.aggregateCount,
      canExpand: node.kind === 'aggregate' || (node.kind === 'neighbor' && node.depth >= 1),
      expanded: node.kind === 'aggregate'
        ? Boolean(node.expandKey && expandedKeys.has(node.expandKey))
        : expandedKeys.has(`node:${node.id}`),
      onHoverStart: () => setHoveredId(node.id),
      onHoverEnd: () => setHoveredId((current) => (current === node.id ? null : current)),
      onSelect: () => {
        // 聚合节点：单击本体即展开/收起该关系组；普通节点单击切换聚焦高亮。
        if (node.kind === 'aggregate') {
          if (!pendingExpansion) onAggregateExpand(node);
          return;
        }
        setSelectedNodeId((current) => (current === node.id ? null : node.id));
      },
      onOpen: () => {
        if (node.objectTypeId && node.objectKey) onNodeOpen(node.objectTypeId, node.objectKey);
      },
      onExpand: () => {
        if (pendingExpansion) return;
        if (node.kind === 'aggregate') onAggregateExpand(node);
        else onNodeExpand(node);
      }
    };
    return {
      id: node.id,
      type: 'objectNode',
      position: { x: node.x - node.width / 2, y: node.y - node.height / 2 },
      // 显式宽高：xyflow 在节点 props 更新时会重置 measured，缺少尺寸会短暂隐藏节点。
      width: node.width,
      height: node.height,
      initialWidth: node.width,
      initialHeight: node.height,
      data,
      selected: selectedNodeId === node.id,
      draggable: node.kind !== 'center',
      selectable: true,
      zIndex: node.kind === 'center' ? 12 : 10
    };
  }), [viewModel, expandedKeys, pendingExpansion, selectedNodeId, onAggregateExpand, onNodeExpand, onNodeOpen]);

  // 默认始终展示关系标签：<= 10 条边全部展示，> 10 条时每组关系取中位代表边展示，避免空白无标签或标签重叠。
  const defaultLabelEdgeIds = useMemo(() => {
    if (viewModel.edges.length <= 10) {
      return new Set(viewModel.edges.map((edge) => edge.id));
    }
    const buckets = new Map<string, GraphEdgeVM[]>();
    viewModel.edges.forEach((edge) => {
      const key = `${edge.linkTypeId}:${edge.direction ?? ''}`;
      const list = buckets.get(key) ?? [];
      list.push(edge);
      buckets.set(key, list);
    });
    const ids = new Set<string>();
    buckets.forEach((list) => {
      const mid = list[Math.floor(list.length / 2)];
      if (mid) ids.add(mid.id);
    });
    return ids;
  }, [viewModel.edges]);

  const edges = useMemo<Array<Edge<BundledEdgeData>>>(() => viewModel.edges.map((edge: GraphEdgeVM) => {
    const hasFocus = Boolean(activeFocusId);
    const highlighted = hasFocus && (edge.source === activeFocusId || edge.target === activeFocusId);
    const dimmed = hasFocus && !highlighted;
    const edgeOpacity = highlighted ? 1 : dimmed ? 0.16 : 0.46;
    const data: BundledEdgeData = {
      color: edge.color,
      width: edge.width,
      opacity: edgeOpacity,
      path: edge.path,
      labelX: edge.labelX,
      labelY: edge.labelY,
      relationName: edge.relationName,
      dashed: edge.dashed,
      highlighted,
      showLabel: highlighted || (!hasFocus && defaultLabelEdgeIds.has(edge.id))
    };
    return {
      id: edge.id,
      source: edge.source,
      target: edge.target,
      type: 'bundledEdge',
      data,
      animated: highlighted,
      markerEnd: { type: MarkerType.ArrowClosed, width: 10, height: 10, color: edge.color },
      style: { opacity: edgeOpacity }
    };
  }), [viewModel, activeFocusId, defaultLabelEdgeIds]);

  const folded = viewModel.foldedCount;
  const loadedNeighbors = viewModel.nodes.filter((node) => node.kind === 'neighbor').length;
  // 后端给了精确计数时，用「总邻居数 / 已加载」表达截断，比累加折叠数更直观。
  const totalNeighbors = viewModel.legend.reduce((sum, item) => sum + item.count, 0);
  const summaryText = truncated
    ? `${exactTotals ? `共 ${totalNeighbors} 个邻居 · 已加载 ${loadedNeighbors} 个 · ` : ''}节点达上限 100（已截断）`
    : `已加载 ${loadedNeighbors} 个邻居${folded > 0 ? ` · 折叠 ${folded} 个` : ''}`;

  return (
    <div className="object-graph-wrap" aria-label="关系图谱">
      {/* 工具栏放在画布之外：图例不再压住节点，画布拿到完整的可用尺寸。 */}
      <div className="object-graph-toolbar">
        <div className="object-graph-summary" role="status">
          {summaryText}
        </div>
        <div className="object-graph-legend" role="group" aria-label="关系图例">
          <span className="object-graph-legend-title">关系筛选</span>
          {viewModel.legend.map((item) => {
            const hidden = hiddenLinkTypeIds.has(item.linkTypeId);
            return (
              <button
                key={item.linkTypeId}
                type="button"
                className={`object-graph-legend-row${hidden ? ' is-hidden' : ''}`}
                style={{ ['--legend-color' as string]: item.color } as CSSProperties}
                aria-pressed={!hidden}
                aria-label={`切换关系 ${item.label}`}
                onClick={() => onToggleRelation(item.linkTypeId)}
              >
                <span className="object-graph-legend-dot" style={{ background: item.color }} />
                <span className="object-graph-legend-name">{item.label}</span>
                {item.typeName && item.typeName !== item.label && (
                  <span className="object-graph-legend-type">· {item.typeName}</span>
                )}
                <span className="object-graph-legend-count mono">{item.count}</span>
              </button>
            );
          })}
        </div>
      </div>

      <div ref={canvasRef} className="object-graph-canvas">
        <ReactFlow
          nodes={nodes}
          edges={edges}
          nodeTypes={nodeTypes}
          edgeTypes={edgeTypes}
          nodesDraggable
          nodesConnectable={false}
          elementsSelectable
          panOnDrag
          fitView
          fitViewOptions={fitOptions}
          minZoom={0.15}
          maxZoom={2.5}
          proOptions={{ hideAttribution: true }}
          onPaneClick={() => setSelectedNodeId(null)}
          onNodeDoubleClick={(_, node) => {
            const source = nodeById.get(node.id);
            if (source?.objectTypeId && source.objectKey) onNodeOpen(source.objectTypeId, source.objectKey);
          }}
        >
          <Background color="color-mix(in srgb, var(--muted) 26%, transparent)" gap={20} size={1.2} />
        </ReactFlow>

        <NodeTooltip node={tooltipNode} viewModel={viewModel} canvasSize={canvasSize} />

        <div className="object-graph-controls" role="group" aria-label="图谱视图控制">
          <Button type="button" variant="secondary" size="sm" aria-label="放大" onClick={() => zoomIn({ duration: 200 })}>
            <ZoomIn size={14} aria-hidden="true" />
          </Button>
          <span className="object-graph-zoom mono" aria-label={`图谱缩放 ${Math.round(zoom * 100)}%`}>{Math.round(zoom * 100)}%</span>
          <Button type="button" variant="secondary" size="sm" aria-label="缩小" onClick={() => zoomOut({ duration: 200 })}>
            <ZoomOut size={14} aria-hidden="true" />
          </Button>
          <span className="object-graph-controls-sep" aria-hidden="true" />
          <Button type="button" variant="secondary" size="sm" onClick={() => fitView({ duration: 200, padding: 0.14 })}>
            <Maximize size={13} aria-hidden="true" /> 适应画布
          </Button>
        </div>

        <div className="object-graph-hint" aria-hidden="true">
          <span>单击高亮关联 · 双击下钻 360° · + 展开邻居</span>
        </div>
      </div>
    </div>
  );
}

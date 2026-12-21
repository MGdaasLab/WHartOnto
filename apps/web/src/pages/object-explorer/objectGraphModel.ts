import type {
  ObjectRecordSummary,
  ObjectTraversalGroup,
  ObjectTraversalResult,
  OntologyLinkType,
  OntologyObjectType
} from '../../api/types';

/** 关系类型色板（8 色，前三色对齐品牌蓝/青/靛）。按项目内 link type 的稳定顺序分配，过滤图例时颜色不漂移。 */
export const RELATION_PALETTE = [
  '#01a8fd',
  '#0dc3a4',
  '#6366f1',
  '#d97706',
  '#e11d48',
  '#0891b2',
  '#65a30d',
  '#db2777'
];

export type GraphDirection = 'OUTGOING' | 'INCOMING';

/** 后端 View-DENY 掩码哨兵：被拒属性值以字面量 "***" 返回。 */
const MASKED_PROPERTY_VALUE = '***';

/** 节点尺寸：胶囊横向排布，贴合弹窗内「宽而扁」的图谱画布。 */
const CENTER_BOX = { width: 136, height: 44 };
const NEIGHBOR_BOX = { width: 108, height: 32 };
const DEEP_BOX = { width: 88, height: 28 };
const AGGREGATE_BOX = { width: 64, height: 30 };
/** 邻居胶囊按文本宽度自适应，但有上下限。 */
const NEIGHBOR_MIN_WIDTH = 76;
const NEIGHBOR_MAX_WIDTH = 160;
const NEIGHBOR_FONT = 12;

/** 深度 1 的基准环半径（椭圆），会按画布尺寸自适应。 */
const BASE_RING = { rx: 250, ry: 175 };
/** 每深一层，环半径放大的倍数。 */
const DEPTH_SCALE = 1.55;
/** 槽位宽度 = 节点宽度 + 间距。 */
const SLOT_GAP = 16;
/** 组间固定间隙。 */
const GROUP_GAP = (10 * Math.PI) / 180;
/** 非展开状态每组最多槽位。 */
const MAX_SLOTS = 6;
const DEEP_MAX_SLOTS = 3;
/** 展开状态每组最多槽位。 */
const EXPANDED_MAX_SLOTS = 12;
/** 深度 2 起的子扇区最小角度（避免父槽位太窄导致全部折叠）。 */
const MIN_CHILD_CONE = 0.3;
/** 期望的 fitView 缩放：按它反解环半径，保证标签有效字号 ≈ 12px。 */
const TARGET_ZOOM = 1;
/** 环半径下限：再小节点就会互相压住。 */
const MIN_RING_Y = 86;
/** 环半径上限（大屏时避免节点过于稀疏）。 */
const MAX_RING_Y = BASE_RING.ry * 1.5;
/** 环外留给组标签/节点本身的像素。 */
const CONTENT_PAD_X = 170;
const CONTENT_PAD_Y = 130;
/** 拿不到画布尺寸时的保守默认值。 */
const DEFAULT_VIEWPORT = { width: 780, height: 520 };

export interface GraphIncrement {
  rootObjectId: string;
  nodes: ObjectTraversalResult['nodes'];
  edges: ObjectTraversalResult['edges'];
}

export interface GraphNodeVM {
  id: string;
  kind: 'center' | 'neighbor' | 'aggregate';
  depth: number;
  groupKey: string;
  color: string;
  objectTypeId?: string;
  objectKey?: string;
  primaryKey?: string;
  /** 人可读名称（name → *_name → 主键）。 */
  displayName?: string;
  typeName?: string;
  x: number;
  y: number;
  width: number;
  height: number;
  /** 节点内展示的文本（已截断）。 */
  label?: string;
  aggregateCount?: number;
  /** 聚合节点所属父对象（用于按关系加载更多）。 */
  parentObjectId?: string;
  parentObjectTypeId?: string;
  parentObjectKey?: string;
  linkTypeId?: string;
  direction?: GraphDirection;
  /** 展开/收起状态键；聚合节点与可展开节点使用。 */
  expandKey?: string;
}

export interface GraphEdgeVM {
  id: string;
  source: string;
  target: string;
  linkTypeId: string;
  relationName: string;
  color: string;
  width: number;
  opacity: number;
  /** 预先算好的 SVG 路径（起点为语义源、终点为语义目标，箭头落在终点）。 */
  path: string;
  /** 路径中点，用于 hover 时挂关系名。 */
  labelX: number;
  labelY: number;
  direction?: GraphDirection;
  dashed?: boolean;
}

export interface GraphLegendItem {
  linkTypeId: string;
  label: string;
  color: string;
  count: number;
  /** 邻居对象类型名：类型不再逐节点重复，由图例承载。 */
  typeName?: string;
}

export interface GraphModelInput {
  result: ObjectTraversalResult;
  linkTypes: OntologyLinkType[];
  objectTypes: OntologyObjectType[];
  hiddenLinkTypeIds?: ReadonlySet<string>;
  increments?: GraphIncrement[];
  expandedGroupKeys?: ReadonlySet<string>;
  /** 图谱画布可用尺寸（px），用于自适应环半径与密度。 */
  viewport?: { width: number; height: number };
}

export interface GraphViewModel {
  nodes: GraphNodeVM[];
  edges: GraphEdgeVM[];
  legend: GraphLegendItem[];
  relationColors: Map<string, string>;
  visibleCount: number;
  foldedCount: number;
  /** 估算的 fitView 缩放，供组件判断是否进入紧凑模式。 */
  estimatedZoom: number;
}

interface EdgeRecord {
  linkId: string;
  linkTypeId: string;
  sourceObjectId: string;
  targetObjectId: string;
}

interface NodeRecord {
  depth: number;
  object: ObjectRecordSummary;
}

interface ChildLink {
  childId: string;
  edge: EdgeRecord;
}

interface ChildGroup {
  key: string;
  linkTypeId: string;
  direction: GraphDirection;
  childTypeId: string;
  relationName: string;
  color: string;
  count: number;
  children: ChildLink[];
  expanded: boolean;
  merged: boolean;
}

interface Point {
  x: number;
  y: number;
}

interface Box {
  width: number;
  height: number;
}

function hashString(value: string): number {
  let hash = 0;
  for (let index = 0; index < value.length; index += 1) {
    hash = (hash * 31 + value.charCodeAt(index)) >>> 0;
  }
  return hash;
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max);
}

function round(value: number): number {
  return Math.round(value * 100) / 100;
}

function fmt(point: Point): string {
  return `${round(point.x)} ${round(point.y)}`;
}

function polarPoint(rx: number, ry: number, angle: number): Point {
  return { x: rx * Math.cos(angle), y: ry * Math.sin(angle) };
}

/** 从矩形中心沿给定方向射出，与矩形边界的交点距离。 */
function boxRadius(box: Box, angle: number): number {
  const cos = Math.abs(Math.cos(angle));
  const sin = Math.abs(Math.sin(angle));
  const halfW = box.width / 2;
  const halfH = box.height / 2;
  const denominator = Math.max(cos / halfW, sin / halfH);
  return denominator === 0 ? Math.max(halfW, halfH) : 1 / denominator;
}

function isUsableName(value: unknown): value is string {
  return typeof value === 'string' && value.trim().length > 0 && value !== MASKED_PROPERTY_VALUE;
}

/**
 * 节点的「人可读名称」：name → 任意 *_name（字典序第一个）→ 主键。
 * 与对象 360° 头部（properties.name ?? primaryKey）保持一致，并补了 *_name 兜底。
 */
export function displayNameOf(object: ObjectRecordSummary): string {
  const properties = object.properties ?? {};
  if (isUsableName(properties.name)) return properties.name.trim();
  const nameKeys = Object.keys(properties).filter((key) => /_name$/i.test(key)).sort();
  for (const key of nameKeys) {
    if (isUsableName(properties[key])) return (properties[key] as string).trim();
  }
  return object.primaryKey;
}

/** 关系类型 → 色板颜色；按 code/id 排序后分配，保证过滤时颜色稳定。 */
export function relationColors(linkTypes: OntologyLinkType[]): Map<string, string> {
  const sorted = [...linkTypes].sort((left, right) => {
    const codeCompare = (left.code ?? '').localeCompare(right.code ?? '');
    return codeCompare !== 0 ? codeCompare : left.id.localeCompare(right.id);
  });
  const colors = new Map<string, string>();
  sorted.forEach((linkType, index) => {
    colors.set(linkType.id, RELATION_PALETTE[index % RELATION_PALETTE.length]);
  });
  return colors;
}

/** 节点文本缩写：超长时保留头尾（主键前缀常相同，尾部更有区分度）。 */
export function truncateGraphLabel(value: string, maxLen = 10): string {
  if (value.length <= maxLen) return value;
  const head = Math.ceil((maxLen - 1) / 2);
  const tail = maxLen - 1 - head;
  return `${value.slice(0, head)}…${value.slice(-tail)}`;
}

/** 名称类文本用「前缀 + …」截断：名称的重点在开头，保留头尾反而更难读。 */
function truncateTail(value: string, maxLen: number): string {
  return value.length <= maxLen ? value : `${value.slice(0, maxLen - 1)}…`;
}

/** 估算文本像素宽度（中文按全角、拉丁按半角），用于给标签节点预留尺寸。 */
function estimateTextWidth(text: string, fontSize = 10): number {
  let width = 0;
  for (const char of text) {
    width += /[\u2e80-\u9fff\uff00-\uffef]/.test(char) ? fontSize : fontSize * 0.56;
  }
  return width;
}

/**
 * 束化贝塞尔路径：同组边先沿扇区中线汇成一条「树干」，再散向各自的子节点。
 *
 * 连接点做了切线连续处理：起点取父节点边界上「朝走廊方向」的交点、终点取
 * 子节点边界上「朝走廊方向」的交点，两个控制点都指向同一个走廊点，因此边在
 * 节点边界处不会出现折角，也不会斜插进节点里。
 *
 * INCOMING 时反向绘制同一条曲线，使箭头落在语义目标（父节点）上。
 */
function bundledPath(
  parent: Point,
  parentBox: Box,
  child: Point,
  childBox: Box,
  bisector: number,
  direction: GraphDirection
): { path: string; labelX: number; labelY: number } {
  const dx = child.x - parent.x;
  const dy = child.y - parent.y;
  const distance = Math.hypot(dx, dy) || 1;
  const cosBis = Math.cos(bisector);
  const sinBis = Math.sin(bisector);
  // 走廊点：父节点沿扇区中线、距离 55% 处。同组边共享它 → 收束成一条主干。
  const corridor: Point = {
    x: parent.x + cosBis * distance * 0.55,
    y: parent.y + sinBis * distance * 0.55
  };
  // 起点：父节点边界上的落点。按「中线 → 子节点方向」插值 55%，让同组边的落点
  // 沿边界略微错开（否则 INCOMING 时多条箭头会叠成一点），同时仍靠近中线。
  const childAngle = Math.atan2(dy, dx);
  let angleDiff = childAngle - bisector;
  while (angleDiff > Math.PI) angleDiff -= Math.PI * 2;
  while (angleDiff < -Math.PI) angleDiff += Math.PI * 2;
  const startAngle = bisector + angleDiff * 0.55;
  const startDistance = boxRadius(parentBox, startAngle) + 3;
  const from: Point = {
    x: parent.x + Math.cos(startAngle) * startDistance,
    y: parent.y + Math.sin(startAngle) * startDistance
  };
  // 终点：子节点边界上朝向走廊方向的交点
  const toCorridorX = corridor.x - child.x;
  const toCorridorY = corridor.y - child.y;
  const toCorridorAngle = Math.atan2(toCorridorY, toCorridorX);
  const endDistance = boxRadius(childBox, toCorridorAngle) + 2;
  const to: Point = {
    x: child.x + Math.cos(toCorridorAngle) * endDistance,
    y: child.y + Math.sin(toCorridorAngle) * endDistance
  };
  // 两端控制点都朝走廊点，保证边界处切线连续（无折角）
  const c1: Point = { x: from.x + (corridor.x - from.x) * 0.55, y: from.y + (corridor.y - from.y) * 0.55 };
  const c2: Point = { x: to.x + (corridor.x - to.x) * 0.55, y: to.y + (corridor.y - to.y) * 0.55 };
  // 三次贝塞尔 t=0.5 处：(P0 + 3C1 + 3C2 + P3) / 8
  const labelX = (from.x + 3 * c1.x + 3 * c2.x + to.x) / 8;
  const labelY = (from.y + 3 * c1.y + 3 * c2.y + to.y) / 8;
  const path = direction === 'INCOMING'
    ? `M ${fmt(to)} C ${fmt(c2)} ${fmt(c1)} ${fmt(from)}`
    : `M ${fmt(from)} C ${fmt(c1)} ${fmt(c2)} ${fmt(to)}`;
  return { path, labelX: round(labelX), labelY: round(labelY) };
}

/** 非树边（跨层/同层连接）用轻微外凸的曲线，避免与束化边混淆。 */
function bowedPath(from: Point, fromBox: Box, to: Point, toBox: Box): { path: string; labelX: number; labelY: number } {
  const dx = to.x - from.x;
  const dy = to.y - from.y;
  const distance = Math.hypot(dx, dy) || 1;
  const angle = Math.atan2(dy, dx);
  const startDistance = boxRadius(fromBox, angle) + 2;
  const endDistance = boxRadius(toBox, angle) + 2;
  const start: Point = { x: from.x + Math.cos(angle) * startDistance, y: from.y + Math.sin(angle) * startDistance };
  const end: Point = { x: to.x - Math.cos(angle) * endDistance, y: to.y - Math.sin(angle) * endDistance };
  const bow = Math.min(distance * 0.16, 48);
  const mid: Point = { x: (start.x + end.x) / 2 - Math.sin(angle) * bow, y: (start.y + end.y) / 2 + Math.cos(angle) * bow };
  // 二次贝塞尔 t=0.5 处：(P0 + 2C + P1) / 4
  const labelX = (start.x + 2 * mid.x + end.x) / 4;
  const labelY = (start.y + 2 * mid.y + end.y) / 4;
  return { path: `M ${fmt(start)} Q ${fmt(mid)} ${fmt(end)}`, labelX: round(labelX), labelY: round(labelY) };
}

function emptyViewModel(colors: Map<string, string>): GraphViewModel {
  return { nodes: [], edges: [], legend: [], relationColors: colors, visibleCount: 0, foldedCount: 0, estimatedZoom: 1 };
}

/** 按画布尺寸反解环半径：目标是 fitView 后缩放 ≈ TARGET_ZOOM（标签有效字号 ≈ 12px）。 */
function chooseRing(viewport: { width: number; height: number }): { rx: number; ry: number; aspect: number } {
  const aspect = clamp(viewport.width / Math.max(viewport.height, 1), 1.15, 1.75);
  const ryByHeight = (viewport.height * 0.9 / TARGET_ZOOM - CONTENT_PAD_Y) / 2;
  const rxByHeight = ryByHeight * aspect;
  const rxCap = (viewport.width * 0.9 / TARGET_ZOOM - CONTENT_PAD_X) / 2;
  let rx = Math.min(rxByHeight, rxCap);
  let ry = rx / aspect;
  if (ry < MIN_RING_Y) {
    // 画布太矮：环不能无限缩，接受低于目标的缩放（但节点仍然可读）。
    ry = MIN_RING_Y;
    rx = ry * aspect;
  }
  if (ry > MAX_RING_Y) {
    ry = MAX_RING_Y;
    rx = ry * aspect;
  }
  return { rx: Math.max(rx, 60), ry: Math.max(ry, 50), aspect };
}

/** traverse 结果 + 增量展开 → 扇区聚合布局的视图模型（纯函数）。 */
export function buildGraphViewModel(input: GraphModelInput): GraphViewModel {
  const {
    result,
    linkTypes,
    objectTypes,
    hiddenLinkTypeIds = new Set<string>(),
    increments = [],
    expandedGroupKeys = new Set<string>(),
    viewport = DEFAULT_VIEWPORT
  } = input;
  const colors = relationColors(linkTypes);
  const linkTypeName = new Map(linkTypes.map((linkType) => [linkType.id, linkType.name]));
  const typeName = new Map(objectTypes.map((type) => [type.id, type.name]));
  const colorOf = (linkTypeId: string) => colors.get(linkTypeId) ?? RELATION_PALETTE[hashString(linkTypeId) % RELATION_PALETTE.length];
  const nameOf = (linkTypeId: string) => linkTypeName.get(linkTypeId) ?? linkTypeId;

  // ---- 1. 合并基础结果与增量展开结果 ----
  const nodeById = new Map<string, NodeRecord>();
  (result.nodes ?? []).forEach((node) => {
    const existing = nodeById.get(node.object.id);
    if (!existing || node.depth < existing.depth) {
      nodeById.set(node.object.id, { depth: node.depth, object: node.object });
    }
  });
  const edgeById = new Map<string, EdgeRecord>();
  (result.edges ?? []).forEach((edge) => edgeById.set(edge.linkId, edge));
  increments.forEach((increment) => {
    const root = nodeById.get(increment.rootObjectId);
    if (!root) return;
    increment.nodes.forEach((node) => {
      if (node.object.id === increment.rootObjectId) return;
      const depth = root.depth + node.depth;
      const existing = nodeById.get(node.object.id);
      if (!existing || depth < existing.depth) {
        nodeById.set(node.object.id, { depth, object: node.object });
      }
    });
    increment.edges.forEach((edge) => {
      if (!edgeById.has(edge.linkId)) edgeById.set(edge.linkId, edge);
    });
  });
  const centerEntry = Array.from(nodeById.values()).find((node) => node.depth === 0);
  if (!centerEntry) return emptyViewModel(colors);
  const center = centerEntry.object;
  const centerId = center.id;

  const maxDepth = Math.max(...Array.from(nodeById.values()).map((node) => node.depth), 0);
  const allEdges = Array.from(edgeById.values()).filter(
    (edge) => nodeById.has(edge.sourceObjectId) && nodeById.has(edge.targetObjectId)
  );

  // ---- 2. 关系过滤 + 从中心可达性裁剪 ----
  const visibleEdges = allEdges.filter((edge) => !hiddenLinkTypeIds.has(edge.linkTypeId));
  const adjacency = new Map<string, Array<{ edge: EdgeRecord; otherId: string }>>();
  visibleEdges.forEach((edge) => {
    const forward = adjacency.get(edge.sourceObjectId) ?? [];
    forward.push({ edge, otherId: edge.targetObjectId });
    adjacency.set(edge.sourceObjectId, forward);
    if (edge.targetObjectId !== edge.sourceObjectId) {
      const backward = adjacency.get(edge.targetObjectId) ?? [];
      backward.push({ edge, otherId: edge.sourceObjectId });
      adjacency.set(edge.targetObjectId, backward);
    }
  });
  const reachable = new Set<string>([centerId]);
  const queue = [centerId];
  while (queue.length) {
    const current = queue.shift()!;
    (adjacency.get(current) ?? []).forEach(({ otherId }) => {
      if (!reachable.has(otherId)) {
        reachable.add(otherId);
        queue.push(otherId);
      }
    });
  }

  // ---- 3. 树父节点（按深度差）与子节点索引 ----
  const parentOf = new Map<string, { parentId: string; edge: EdgeRecord }>();
  const sortedNodeIds = Array.from(nodeById.keys()).sort((left, right) => {
    const depthDiff = nodeById.get(left)!.depth - nodeById.get(right)!.depth;
    return depthDiff !== 0 ? depthDiff : left.localeCompare(right);
  });
  sortedNodeIds.forEach((nodeId) => {
    if (nodeId === centerId || !reachable.has(nodeId)) return;
    const info = nodeById.get(nodeId)!;
    const candidates = (adjacency.get(nodeId) ?? []).filter(({ otherId }) => {
      const other = nodeById.get(otherId);
      return Boolean(other) && other!.depth === info.depth - 1;
    });
    if (!candidates.length) return;
    candidates.sort((left, right) => left.edge.linkId.localeCompare(right.edge.linkId));
    parentOf.set(nodeId, { parentId: candidates[0].otherId, edge: candidates[0].edge });
  });
  const childrenByParent = new Map<string, ChildLink[]>();
  parentOf.forEach(({ parentId, edge }, childId) => {
    const list = childrenByParent.get(parentId) ?? [];
    list.push({ childId, edge });
    childrenByParent.set(parentId, list);
  });
  childrenByParent.forEach((list) => {
    list.sort((left, right) => {
      const leftKey = displayNameOf(nodeById.get(left.childId)!.object);
      const rightKey = displayNameOf(nodeById.get(right.childId)!.object);
      return leftKey.localeCompare(rightKey) || left.childId.localeCompare(right.childId);
    });
  });

  // ---- 4. 分组计数（优先后端 groups 的精确值） ----
  const exactCounts = new Map<string, number>();
  (result.groups ?? []).forEach((group: ObjectTraversalGroup) => {
    exactCounts.set(`${group.linkTypeId}|${group.direction}|${group.neighborObjectTypeId}`, group.count);
  });
  const buildGroups = (parentId: string): ChildGroup[] => {
    const groups = new Map<string, ChildGroup>();
    (childrenByParent.get(parentId) ?? []).forEach((child) => {
      const childNode = nodeById.get(child.childId)!;
      const direction: GraphDirection = child.edge.sourceObjectId === parentId ? 'OUTGOING' : 'INCOMING';
      const key = `${child.edge.linkTypeId}|${direction}|${childNode.object.objectTypeId}`;
      let group = groups.get(key);
      if (!group) {
        group = {
          key,
          linkTypeId: child.edge.linkTypeId,
          direction,
          childTypeId: childNode.object.objectTypeId,
          relationName: nameOf(child.edge.linkTypeId),
          color: colorOf(child.edge.linkTypeId),
          count: 0,
          children: [],
          expanded: expandedGroupKeys.has(`${parentId}|${key}`),
          merged: false
        };
        groups.set(key, group);
      }
      group.children.push(child);
    });
    groups.forEach((group) => {
      const exact = exactCounts.get(group.key) ?? 0;
      group.count = Math.max(exact, group.children.length);
      if (group.expanded) group.count = Math.max(group.count, group.children.length);
    });
    // 截断时后端 groups 里可能出现「有计数但没有加载到任何邻居」的关系：
    // 补一个纯聚合组，让每种关系在图上都有落脚点，避免图例与图不一致。
    if (parentId === centerId) {
      (result.groups ?? []).forEach((group: ObjectTraversalGroup) => {
        const key = `${group.linkTypeId}|${group.direction}|${group.neighborObjectTypeId}`;
        if (groups.has(key) || hiddenLinkTypeIds.has(group.linkTypeId) || group.count <= 0) return;
        groups.set(key, {
          key,
          linkTypeId: group.linkTypeId,
          direction: group.direction,
          childTypeId: group.neighborObjectTypeId,
          relationName: nameOf(group.linkTypeId),
          color: colorOf(group.linkTypeId),
          count: group.count,
          children: [],
          expanded: false,
          merged: false
        });
      });
    }
    const list = Array.from(groups.values());
    list.sort((left, right) => {
      return right.count - left.count
        || left.relationName.localeCompare(right.relationName)
        || (typeName.get(left.childTypeId) ?? left.childTypeId).localeCompare(typeName.get(right.childTypeId) ?? right.childTypeId);
    });
    return list;
  };

  // ---- 5. 图例（1 跳关系类型计数；不受图例过滤影响） ----
  const legendMap = new Map<string, GraphLegendItem>();
  if (result.groups?.length) {
    result.groups.forEach((group) => {
      const item = legendMap.get(group.linkTypeId) ?? {
        linkTypeId: group.linkTypeId,
        label: nameOf(group.linkTypeId),
        color: colorOf(group.linkTypeId),
        count: 0,
        typeName: typeName.get(group.neighborObjectTypeId) ?? group.neighborObjectTypeId
      };
      item.count += group.count;
      legendMap.set(group.linkTypeId, item);
    });
  } else {
    const seenNeighbors = new Map<string, Set<string>>();
    const edgeLegend = new Map<string, GraphLegendItem>();
    allEdges.forEach((edge) => {
      const neighborId = edge.sourceObjectId === centerId
        ? edge.targetObjectId
        : edge.targetObjectId === centerId
          ? edge.sourceObjectId
          : '';
      if (!neighborId || nodeById.get(neighborId)?.depth !== 1) return;
      const seen = seenNeighbors.get(edge.linkTypeId) ?? new Set<string>();
      if (seen.has(neighborId)) return;
      seen.add(neighborId);
      seenNeighbors.set(edge.linkTypeId, seen);
      const neighborTypeId = nodeById.get(neighborId)!.object.objectTypeId;
      const item = edgeLegend.get(edge.linkTypeId) ?? {
        linkTypeId: edge.linkTypeId,
        label: nameOf(edge.linkTypeId),
        color: colorOf(edge.linkTypeId),
        count: 0,
        typeName: typeName.get(neighborTypeId) ?? neighborTypeId
      };
      item.count += 1;
      edgeLegend.set(edge.linkTypeId, item);
    });
    edgeLegend.forEach((item, linkTypeId) => legendMap.set(linkTypeId, item));
  }
  const legend = Array.from(legendMap.values()).sort((left, right) => right.count - left.count || left.label.localeCompare(right.label));

  // ---- 6. 布局（椭圆环 + 画布自适应密度） ----
  const ring = chooseRing(viewport);
  const ringFor = (depth: number) => {
    const scale = Math.pow(DEPTH_SCALE, Math.max(0, depth - 1));
    return { rx: ring.rx * scale, ry: ring.ry * scale };
  };

  // 每个对象节点的显示文本与自适应宽度：名称长的节点占更宽，短名称不会被撑开。
  const labelOf = new Map<string, string>();
  const widthOf = new Map<string, number>();
  nodeById.forEach((record, id) => {
    const name = displayNameOf(record.object);
    // 名称用前缀截断；回退到主键时保留头尾（主键尾部通常才是序号）。
    const label = name === record.object.primaryKey
      ? truncateGraphLabel(name, record.depth <= 1 ? 13 : 10)
      : truncateTail(name, record.depth <= 1 ? 12 : 10);
    labelOf.set(id, label);
    if (record.depth === 0) {
      widthOf.set(id, Math.round(clamp(estimateTextWidth(label, 13) + 46, 104, 210)));
    } else if (record.depth === 1) {
      widthOf.set(id, Math.round(clamp(estimateTextWidth(label, NEIGHBOR_FONT) + 44, NEIGHBOR_MIN_WIDTH, NEIGHBOR_MAX_WIDTH)));
    } else {
      widthOf.set(id, DEEP_BOX.width);
    }
  });
  const neighborSlotWidth = Math.max(
    NEIGHBOR_BOX.width,
    ...Array.from(nodeById.values())
      .filter((record) => record.depth === 1)
      .map((record) => widthOf.get(record.object.id) ?? NEIGHBOR_BOX.width)
  ) + SLOT_GAP;

  const nodes: GraphNodeVM[] = [];
  const edges: GraphEdgeVM[] = [];
  const placed = new Map<string, { angle: number; rx: number; ry: number }>();
  const boxById = new Map<string, Box>();
  const treeEdgeIds = new Set<string>();
  let collapsedCount = 0;

  const centerDisplayName = displayNameOf(center);
  const centerWidth = widthOf.get(centerId) ?? CENTER_BOX.width;
  nodes.push({
    id: centerId,
    kind: 'center',
    depth: 0,
    groupKey: '',
    color: 'var(--accent)',
    objectTypeId: center.objectTypeId,
    objectKey: center.objectKey,
    primaryKey: center.primaryKey,
    displayName: centerDisplayName,
    typeName: typeName.get(center.objectTypeId) ?? center.objectTypeId,
    x: 0,
    y: 0,
    width: centerWidth,
    height: CENTER_BOX.height,
    label: labelOf.get(centerId) ?? truncateGraphLabel(centerDisplayName, 13)
  });
  placed.set(centerId, { angle: -Math.PI / 2, rx: 0, ry: 0 });
  boxById.set(centerId, { width: centerWidth, height: CENTER_BOX.height });

  const slotFor = (group: ChildGroup, depth: number, groupCount: number): number => {
    // 完全没加载到邻居的组（截断导致）：只占 1 个槽位，全部用聚合节点表达。
    if (!group.children.length) return 1;
    if (group.expanded) {
      return Math.max(1, Math.min(group.children.length, EXPANDED_MAX_SLOTS));
    }
    // 多关系并存时压低单组上限，避免大组吃掉所有槽位、小组只剩聚合节点。
    const cap = depth >= 2 ? DEEP_MAX_SLOTS : groupCount >= 3 ? 3 : MAX_SLOTS;
    // 小组全量展示（≤ 上限），大组占满上限后折叠其余为聚合节点。
    return Math.max(1, Math.min(cap, group.count));
  };

  const mergeOverflow = (groups: ChildGroup[], capacity: number, parentId: string): ChildGroup[] => {
    if (groups.length <= capacity) return groups;
    const keepCount = Math.max(1, capacity - 1);
    const kept = groups.slice(0, keepCount);
    const rest = groups.slice(keepCount);
    if (!rest.length) return kept;
    const merged: ChildGroup = {
      key: `__other__|${parentId}`,
      linkTypeId: '__other__',
      direction: 'OUTGOING',
      childTypeId: '__other__',
      relationName: '其他关系',
      color: '#64748b',
      count: rest.reduce((sum, group) => sum + group.count, 0),
      children: rest.flatMap((group) => group.children),
      expanded: false,
      merged: true
    };
    return [...kept, merged];
  };

  const placeChildren = (
    parentId: string,
    coneStart: number,
    coneSpan: number,
    childDepth: number
  ): void => {
    if (childDepth > maxDepth) return;
    const baseGroups = buildGroups(parentId);
    if (!baseGroups.length) return;
    const { rx, ry } = ringFor(childDepth);
    const slotWidth = childDepth === 1 ? neighborSlotWidth : DEEP_BOX.width + SLOT_GAP;
    const effectiveSpan = childDepth === 1 ? coneSpan : Math.max(coneSpan, MIN_CHILD_CONE);
    // 容量按「弧长 / 槽位宽」算：椭圆用平均半径近似弧长。
    const averageRadius = (rx + ry) / 2;
    const capacity = Math.max(baseGroups.length, Math.floor((effectiveSpan * averageRadius) / slotWidth));
    const groups = mergeOverflow(baseGroups, capacity, parentId);
    const slots = groups.map((group) => slotFor(group, childDepth, groups.length));
    let total = slots.reduce((sum, value) => sum + value, 0);
    while (total > capacity) {
      let target = -1;
      let maxSlots = 1;
      slots.forEach((value, index) => {
        if (value > maxSlots) {
          maxSlots = value;
          target = index;
        }
      });
      if (target < 0) break;
      slots[target] -= 1;
      total -= 1;
    }
    const gap = groups.length > 1 ? Math.min(GROUP_GAP, (effectiveSpan * 0.4) / groups.length) : 0;
    const available = Math.max(effectiveSpan - gap * (groups.length - 1), effectiveSpan * 0.5);
    const slotSum = slots.reduce((sum, value) => sum + value, 0);
    let cursor = coneStart;

    const parentPlaced = placed.get(parentId) ?? { angle: 0, rx: 0, ry: 0 };
    const parentPoint = polarPoint(parentPlaced.rx, parentPlaced.ry, parentPlaced.angle);
    const parentBox = boxById.get(parentId) ?? CENTER_BOX;

    groups.forEach((group, groupIndex) => {
      const groupSlots = slots[groupIndex];
      const groupSpan = (available * groupSlots) / slotSum;
      const groupStart = cursor;
      cursor += groupSpan + gap;
      const bisector = groupStart + groupSpan / 2;
      const slotSpan = groupSpan / groupSlots;
      const children = group.children;
      let visible = Math.min(children.length, groupSlots);
      let aggregate = Math.max(0, group.count - visible);
      if (aggregate > 0) {
        visible = Math.min(visible, groupSlots - 1);
        aggregate = Math.max(0, group.count - visible);
      }

      // 组标签（类型名 + 计数）不再画在画布上：宽胶囊会与节点/邻居重叠，
      // 类型名改由图例承载（见 GraphLegendItem.typeName），画布只留节点与聚合。

      const placedChildren: string[] = [];
      for (let index = 0; index < visible; index += 1) {
        const child = children[index];
        const childInfo = nodeById.get(child.childId)!;
        const angle = groupStart + slotSpan * (index + 0.5);
        const position = polarPoint(rx, ry, angle);
        const object = childInfo.object;
        const childDisplayName = displayNameOf(object);
        const childBox: Box = {
          width: widthOf.get(child.childId) ?? NEIGHBOR_BOX.width,
          height: childDepth === 1 ? NEIGHBOR_BOX.height : DEEP_BOX.height
        };
        nodes.push({
          id: child.childId,
          kind: 'neighbor',
          depth: childDepth,
          groupKey: `${parentId}|${group.key}`,
          color: group.color,
          objectTypeId: object.objectTypeId,
          objectKey: object.objectKey,
          primaryKey: object.primaryKey,
          displayName: childDisplayName,
          typeName: typeName.get(object.objectTypeId) ?? object.objectTypeId,
          x: round(position.x),
          y: round(position.y),
          width: childBox.width,
          height: childBox.height,
          label: labelOf.get(child.childId) ?? truncateGraphLabel(childDisplayName, 12),
          parentObjectId: parentId,
          parentObjectTypeId: nodeById.get(parentId)!.object.objectTypeId,
          parentObjectKey: nodeById.get(parentId)!.object.objectKey,
          linkTypeId: group.linkTypeId,
          direction: group.direction,
          expandKey: `${parentId}|${group.key}`
        });
        placed.set(child.childId, { angle, rx, ry });
        boxById.set(child.childId, childBox);
        placedChildren.push(child.childId);
        treeEdgeIds.add(child.edge.linkId);
        edges.push({
          id: child.edge.linkId,
          source: child.edge.sourceObjectId,
          target: child.edge.targetObjectId,
          linkTypeId: group.linkTypeId,
          relationName: group.relationName,
          color: group.color,
          width: 1.4,
          opacity: 0.55,
          ...bundledPath(parentPoint, parentBox, position, childBox, bisector, group.direction),
          direction: group.direction
        });
      }

      if (aggregate > 0) {
        const aggregateId = `agg:${parentId}:${group.key}`;
        const angle = groupStart + slotSpan * (groupSlots - 0.5);
        const position = polarPoint(rx, ry, angle);
        nodes.push({
          id: aggregateId,
          kind: 'aggregate',
          depth: childDepth,
          groupKey: `${parentId}|${group.key}`,
          color: group.color,
          objectTypeId: group.merged ? undefined : group.childTypeId,
          typeName: group.merged ? '其他关系' : typeName.get(group.childTypeId) ?? group.childTypeId,
          x: round(position.x),
          y: round(position.y),
          width: AGGREGATE_BOX.width,
          height: AGGREGATE_BOX.height,
          label: `+${aggregate}`,
          aggregateCount: aggregate,
          parentObjectId: parentId,
          parentObjectTypeId: nodeById.get(parentId)!.object.objectTypeId,
          parentObjectKey: nodeById.get(parentId)!.object.objectKey,
          linkTypeId: group.linkTypeId,
          direction: group.direction,
          expandKey: `${parentId}|${group.key}`
        });
        placed.set(aggregateId, { angle, rx, ry });
        boxById.set(aggregateId, AGGREGATE_BOX);
        collapsedCount += aggregate;
        edges.push({
          id: `agg-edge:${parentId}:${group.key}`,
          source: parentId,
          target: aggregateId,
          linkTypeId: group.linkTypeId,
          relationName: group.relationName,
          color: group.color,
          width: 2.2,
          opacity: 0.9,
          ...bundledPath(parentPoint, parentBox, position, AGGREGATE_BOX, bisector, 'OUTGOING'),
          direction: group.direction
        });
      }

      placedChildren.forEach((childId) => {
        if (childDepth >= maxDepth) return;
        const angle = placed.get(childId)!.angle;
        placeChildren(childId, angle - slotSpan / 2, slotSpan, childDepth + 1);
      });
    });
  };

  const rootAngle = -Math.PI / 2;
  placeChildren(centerId, rootAngle, Math.PI * 2, 1);
  const foldedCount = collapsedCount;

  // 非树边（跨环/环内连接）低透明度补画，避免信息丢失。
  visibleEdges.forEach((edge) => {
    if (treeEdgeIds.has(edge.linkId)) return;
    if (!placed.has(edge.sourceObjectId) || !placed.has(edge.targetObjectId)) return;
    const sourcePlaced = placed.get(edge.sourceObjectId)!;
    const targetPlaced = placed.get(edge.targetObjectId)!;
    const sourcePoint = polarPoint(sourcePlaced.rx, sourcePlaced.ry, sourcePlaced.angle);
    const targetPoint = polarPoint(targetPlaced.rx, targetPlaced.ry, targetPlaced.angle);
    edges.push({
      id: edge.linkId,
      source: edge.sourceObjectId,
      target: edge.targetObjectId,
      linkTypeId: edge.linkTypeId,
      relationName: nameOf(edge.linkTypeId),
      color: colorOf(edge.linkTypeId),
      width: 1,
      opacity: 0.18,
      ...bowedPath(
        sourcePoint,
        boxById.get(edge.sourceObjectId) ?? NEIGHBOR_BOX,
        targetPoint,
        boxById.get(edge.targetObjectId) ?? NEIGHBOR_BOX
      ),
      dashed: true
    });
  });

  // 估算 fitView 缩放（含组标签的额外占位），供组件决定是否进入紧凑模式。
  // 估算 fitView 缩放（含胶囊宽度与上下留白），供组件与测试判断可读性。
  const contentWidth = ring.rx * 2 + NEIGHBOR_MAX_WIDTH + 40;
  const contentHeight = ring.ry * 2 + NEIGHBOR_BOX.height + 30;
  const estimatedZoom = Math.min(
    (viewport.width * 0.9) / Math.max(contentWidth, 1),
    (viewport.height * 0.9) / Math.max(contentHeight, 1)
  );

  return {
    nodes,
    edges,
    legend,
    relationColors: colors,
    visibleCount: nodes.length,
    foldedCount,
    estimatedZoom: round(estimatedZoom)
  };
}

import type {
  ActionTypeSummary,
  GrantEntry,
  MemberGrantPutRequest,
  OntologyObjectType,
  OntologyProperty,
  ObjectQueryExpression,
  ObjectQueryGroupOperator,
  ObjectQueryPredicateOperator
} from '../api/types';

/* ===== 成员授权抽屉：grants ↔ 矩阵视图模型 ===== */

export interface GrantPropertyCell {
  id: string;
  code: string;
  name: string;
  /** 属性不可见（PROPERTY_VIEW_DENY）。 */
  viewDeny: boolean;
  /** 属性不可编辑（PROPERTY_EDIT_DENY）。 */
  editDeny: boolean;
}

export interface GrantActionCell {
  id: string;
  name: string;
  /** 动作不可执行（ACTION_APPLY_DENY）。 */
  applyDeny: boolean;
}

export interface GrantTypeRow {
  typeId: string;
  typeName: string;
  /** 整类型不可见（OBJECT_TYPE_DENY）。 */
  typeDeny: boolean;
  properties: GrantPropertyCell[];
  actions: GrantActionCell[];
}

export interface GrantMatrixModel {
  typeRows: GrantTypeRow[];
}

/** 只在本体中仍然存在的类型/属性/动作会进入矩阵；悬空引用（模型已删改）被静默丢弃。 */
export function buildGrantMatrix(
  grants: GrantEntry[],
  objectTypes: OntologyObjectType[],
  propertiesByType: Record<string, OntologyProperty[]>,
  actionTypes: ActionTypeSummary[]
): GrantMatrixModel {
  const deniedTypeIds = new Set(
    grants.filter((grant) => grant.grantType === 'OBJECT_TYPE_DENY' && grant.objectTypeId).map((grant) => grant.objectTypeId!)
  );
  const viewDeniedPropertyIds = new Set(
    grants.filter((grant) => grant.grantType === 'PROPERTY_VIEW_DENY' && grant.propertyId).map((grant) => grant.propertyId!)
  );
  const editDeniedPropertyIds = new Set(
    grants.filter((grant) => grant.grantType === 'PROPERTY_EDIT_DENY' && grant.propertyId).map((grant) => grant.propertyId!)
  );
  const deniedActionIds = new Set(
    grants.filter((grant) => grant.grantType === 'ACTION_APPLY_DENY' && grant.actionTypeId).map((grant) => grant.actionTypeId!)
  );

  const typeRows = objectTypes.map((type) => ({
    typeId: type.id,
    typeName: type.name,
    typeDeny: deniedTypeIds.has(type.id),
    properties: (propertiesByType[type.id] ?? []).map((property) => ({
      id: property.id,
      code: property.code,
      name: property.name,
      viewDeny: viewDeniedPropertyIds.has(property.id),
      editDeny: editDeniedPropertyIds.has(property.id)
    })),
    actions: actionTypes
      .filter((action) => action.targetObjectTypeId === type.id)
      .map((action) => ({
        id: action.id,
        name: action.name,
        applyDeny: deniedActionIds.has(action.id)
      }))
  }));

  return { typeRows };
}

/** 矩阵 → 全量 PUT payload；某类型所有 deny 均关闭时该类型不产生任何条目。 */
export function buildMemberGrantPayload(matrix: GrantMatrixModel, clearanceMarkingIds: string[]): MemberGrantPutRequest {
  const grants: GrantEntry[] = [];
  for (const row of matrix.typeRows) {
    if (row.typeDeny) {
      grants.push({ grantType: 'OBJECT_TYPE_DENY', objectTypeId: row.typeId, propertyId: null, actionTypeId: null });
    }
    for (const property of row.properties) {
      if (property.viewDeny) {
        grants.push({ grantType: 'PROPERTY_VIEW_DENY', objectTypeId: row.typeId, propertyId: property.id, actionTypeId: null });
      }
      if (property.editDeny) {
        grants.push({ grantType: 'PROPERTY_EDIT_DENY', objectTypeId: row.typeId, propertyId: property.id, actionTypeId: null });
      }
    }
    for (const action of row.actions) {
      if (action.applyDeny) {
        grants.push({ grantType: 'ACTION_APPLY_DENY', objectTypeId: row.typeId, propertyId: null, actionTypeId: action.id });
      }
    }
  }
  return { grants, clearanceMarkingIds };
}

/** 深拷贝矩阵，供抽屉本地编辑（不直接改动 query 缓存中的数据）。 */
export function cloneGrantMatrix(matrix: GrantMatrixModel): GrantMatrixModel {
  return {
    typeRows: matrix.typeRows.map((row) => ({
      ...row,
      properties: row.properties.map((property) => ({ ...property })),
      actions: row.actions.map((action) => ({ ...action }))
    }))
  };
}

/* ===== 打标规则条件编辑器（简版：谓词行 + AND/OR 一层组合） ===== */

export const CONDITION_OPERATORS: ObjectQueryPredicateOperator[] = ['EQ', 'NE', 'GT', 'GTE', 'LT', 'LTE', 'CONTAINS', 'IN', 'EXISTS'];

export interface ConditionPredicateRow {
  key: string;
  property: string;
  operator: ObjectQueryPredicateOperator;
  value: string;
}

export interface ConditionEditorState {
  combinator: 'AND' | 'OR';
  predicates: ConditionPredicateRow[];
}

export function emptyConditionEditorState(): ConditionEditorState {
  return { combinator: 'AND', predicates: [] };
}

export const newPredicateKey = () => Math.random().toString(36).slice(2, 10);

/** value → JSON 值：IN 拆逗号列表，EXISTS 无值，数字属性转 number，布尔转 boolean。 */
function predicateValue(row: ConditionPredicateRow, properties: OntologyProperty[]): unknown {
  if (row.operator === 'EXISTS') return undefined;
  if (row.operator === 'IN') {
    return row.value.split(',').map((item) => item.trim()).filter(Boolean);
  }
  const dataType = properties.find((property) => property.code === row.property)?.dataType?.toLowerCase();
  if (['integer', 'long', 'number', 'decimal', 'float', 'double'].includes(dataType ?? '')) {
    const parsed = Number(row.value);
    return Number.isNaN(parsed) ? row.value : parsed;
  }
  if (dataType === 'boolean') {
    return row.value.toLowerCase() === 'true';
  }
  return row.value;
}

/** 编辑器状态 → QueryExpression；无已填谓词时返回 undefined（恒真规则）。 */
export function buildCondition(state: ConditionEditorState, properties: OntologyProperty[]): ObjectQueryExpression | undefined {
  const predicates = state.predicates
    .filter((row) => row.property && (row.operator === 'EXISTS' || row.value.trim()))
    .map((row) => ({
      kind: 'PREDICATE' as const,
      operator: row.operator,
      property: row.property,
      value: predicateValue(row, properties)
    }));
  if (!predicates.length) return undefined;
  if (predicates.length === 1) return predicates[0];
  return { kind: 'GROUP', operator: state.combinator, children: predicates };
}

/** 既有规则 condition（QueryExpression）→ 编辑器状态；仅支持一层 GROUP/谓词。 */
export function conditionFromExpression(condition: unknown): ConditionEditorState {
  const state = emptyConditionEditorState();
  if (!condition || typeof condition !== 'object') return state;
  const expression = condition as ObjectQueryExpression;
  if (expression.kind === 'PREDICATE') {
    state.predicates = [predicateFromExpression(expression)];
    return state;
  }
  if (expression.kind === 'GROUP') {
    if (expression.operator === 'AND' || expression.operator === 'OR') {
      state.combinator = expression.operator;
    }
    state.predicates = (expression.children ?? [])
      .filter((child): child is ObjectQueryExpression => Boolean(child) && typeof child === 'object' && (child as ObjectQueryExpression).kind === 'PREDICATE')
      .map(predicateFromExpression);
  }
  return state;
}

function predicateFromExpression(expression: ObjectQueryExpression): ConditionPredicateRow {
  const value = expression.value;
  let text: string;
  if (Array.isArray(value)) text = value.map(String).join(',');
  else if (value === undefined || value === null) text = '';
  else text = String(value);
  return {
    key: newPredicateKey(),
    property: expression.property ?? '',
    operator: (expression.operator as ObjectQueryPredicateOperator) ?? 'EQ',
    value: text
  };
}

/* ===== 条件可读表达式渲染（WHONTO QjzWAW9q：条件列/回填弹窗/审计摘要共用） ===== */

/** 操作符 → 中文/通用符号（与缺陷单给出的期望展示一致）。 */
const OPERATOR_LABELS: Record<string, string> = {
  EQ: '=',
  NE: '≠',
  GT: '>',
  GTE: '≥',
  LT: '<',
  LTE: '≤',
  CONTAINS: '包含',
  IN: '属于',
  EXISTS: '有值'
};

const GROUP_CONNECTORS: Record<string, string> = {
  AND: '且',
  OR: '或'
};

/**
 * QueryExpression → 可读表达式；属性 code 尽量替换为属性显示名（仅有一层映射时直接替换，
 * 名称与 code 相同或查不到时原样保留 code）。
 * - PREDICATE：`销售 = S100012` / `等级 属于 (GOLD, VIP)` / `备注 有值`
 * - GROUP(AND/OR)：子式用 `且` / `或` 连接；与父级连接词不同的子 GROUP 加括号，
 *   例如 `区域 = 华东 且 (金额 ≥ 10000 或 客户等级 = VIP)`
 * - GROUP(NOT)：`非(子式)`
 * 空条件（恒真）返回 null；结构不认识时降级为原始 JSON 字符串。
 */
export function describeCondition(
  condition: ObjectQueryExpression | null | undefined,
  propertyNames?: Record<string, string>
): string | null {
  if (!condition || typeof condition !== 'object') return null;
  try {
    return renderExpression(condition, propertyNames ?? {});
  } catch {
    return JSON.stringify(condition);
  }
}

function renderExpression(expression: ObjectQueryExpression, propertyNames: Record<string, string>): string {
  if (expression.kind === 'GROUP') {
    const operator = expression.operator as ObjectQueryGroupOperator;
    const children = (expression.children ?? []).filter(Boolean);
    if (operator === 'NOT') {
      return `非(${children.map((child) => renderExpression(child, propertyNames)).join(' 且 ')})`;
    }
    const connector = GROUP_CONNECTORS[operator] ?? String(operator);
    return children
      .map((child) => renderGroupChild(child, operator, propertyNames))
      .join(` ${connector} `);
  }
  if (expression.kind === 'PREDICATE') {
    return renderPredicate(expression, propertyNames);
  }
  throw new Error(`Unsupported expression kind: ${String(expression.kind)}`);
}

/** 与父 GROUP 连接词不同的子 GROUP 需要括号，同词的嵌套加括号也不损失可读性但保持简洁。 */
function renderGroupChild(
  child: ObjectQueryExpression,
  parentOperator: string,
  propertyNames: Record<string, string>
): string {
  const rendered = renderExpression(child, propertyNames);
  if (child.kind === 'GROUP' && child.operator !== parentOperator && child.operator !== 'NOT') {
    return `(${rendered})`;
  }
  return rendered;
}

function renderPredicate(expression: ObjectQueryExpression, propertyNames: Record<string, string>): string {
  const code = expression.property ?? '';
  // 尽量替换为属性显示名；查不到时保留 code（原始 JSON 在悬停 tooltip 中可查）
  const label = propertyNames[code] || code;
  const operator = OPERATOR_LABELS[String(expression.operator)] ?? String(expression.operator);
  if (expression.operator === 'EXISTS') {
    return `${label} ${operator}`;
  }
  const value = Array.isArray(expression.value)
    ? `(${expression.value.map((item) => formatValue(item)).join(', ')})`
    : formatValue(expression.value);
  return `${label} ${operator} ${value}`;
}

function formatValue(value: unknown): string {
  if (value === undefined || value === null) return '∅';
  if (typeof value === 'string') return value;
  return JSON.stringify(value);
}

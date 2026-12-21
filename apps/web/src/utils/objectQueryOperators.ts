import type { ObjectQueryPredicateOperator, OntologyProperty } from '../api/types';

const COMPARABLE_OPERATORS = new Set<ObjectQueryPredicateOperator>(['GT', 'GTE', 'LT', 'LTE']);

const COMPARABLE_TYPES = new Set([
  'integer',
  'long',
  'number',
  'decimal',
  'float',
  'double',
  'date',
  'datetime',
  'timestamp'
]);

const CONTAINS_TYPES = new Set(['string', 'text', 'enum']);

export function isOperatorSupportedForDataType(
  operator: ObjectQueryPredicateOperator,
  dataType?: string | null
): boolean {
  const normalized = dataType?.trim().toLowerCase();
  if (!normalized) {
    return true;
  }
  if (COMPARABLE_OPERATORS.has(operator)) {
    return COMPARABLE_TYPES.has(normalized);
  }
  if (operator === 'CONTAINS') {
    return CONTAINS_TYPES.has(normalized);
  }
  return true;
}

export function filterSupportedOperators<T extends ObjectQueryPredicateOperator>(
  operators: readonly T[],
  dataType?: string | null
): T[] {
  return operators.filter((operator) => isOperatorSupportedForDataType(operator, dataType));
}

export function normalizeOperatorForDataType<T extends ObjectQueryPredicateOperator>(
  operator: T,
  operators: readonly T[],
  dataType?: string | null
): T {
  if (isOperatorSupportedForDataType(operator, dataType)) {
    return operator;
  }
  const supported = filterSupportedOperators(operators, dataType);
  if (supported.includes('EQ' as T)) {
    return 'EQ' as T;
  }
  return supported[0] ?? operator;
}

export function parseEnumValues(
  property?: Pick<OntologyProperty, 'dataType' | 'ruleJson'> | null
): string[] {
  if (!property || property.dataType?.trim().toLowerCase() !== 'enum' || !property.ruleJson) {
    return [];
  }
  try {
    const parsed = JSON.parse(property.ruleJson) as { enumValues?: unknown; values?: unknown } | null;
    if (!parsed || typeof parsed !== 'object') {
      return [];
    }
    const rawList = Array.isArray(parsed.enumValues)
      ? parsed.enumValues
      : Array.isArray(parsed.values)
        ? parsed.values
        : [];
    const seen = new Set<string>();
    const result: string[] = [];
    for (const item of rawList) {
      if (typeof item !== 'string') continue;
      const trimmed = item.trim();
      if (!trimmed || seen.has(trimmed)) continue;
      seen.add(trimmed);
      result.push(trimmed);
    }
    return result;
  } catch {
    return [];
  }
}

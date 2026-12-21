import { describe, expect, it } from 'vitest';
import type { ObjectQueryPredicateOperator } from '../api/types';
import {
  filterSupportedOperators,
  isOperatorSupportedForDataType,
  normalizeOperatorForDataType,
  parseEnumValues
} from './objectQueryOperators';

const ALL_OPERATORS: ObjectQueryPredicateOperator[] = [
  'EQ',
  'NE',
  'CONTAINS',
  'GT',
  'GTE',
  'LT',
  'LTE',
  'IN',
  'EXISTS'
];

describe('objectQueryOperators', () => {
  it('filters operators according to backend dataType rules', () => {
    expect(filterSupportedOperators(ALL_OPERATORS, 'string')).toEqual(['EQ', 'NE', 'CONTAINS', 'IN', 'EXISTS']);
    expect(filterSupportedOperators(ALL_OPERATORS, 'enum')).toEqual(['EQ', 'NE', 'CONTAINS', 'IN', 'EXISTS']);
    expect(filterSupportedOperators(ALL_OPERATORS, 'number')).toEqual(['EQ', 'NE', 'GT', 'GTE', 'LT', 'LTE', 'IN', 'EXISTS']);
    expect(filterSupportedOperators(ALL_OPERATORS, 'datetime')).toEqual(['EQ', 'NE', 'GT', 'GTE', 'LT', 'LTE', 'IN', 'EXISTS']);
    expect(filterSupportedOperators(ALL_OPERATORS, 'boolean')).toEqual(['EQ', 'NE', 'IN', 'EXISTS']);
    expect(filterSupportedOperators(ALL_OPERATORS, 'reference')).toEqual(['EQ', 'NE', 'IN', 'EXISTS']);
  });

  it('keeps all operators when dataType is missing', () => {
    expect(filterSupportedOperators(ALL_OPERATORS, undefined)).toEqual(ALL_OPERATORS);
    expect(isOperatorSupportedForDataType('CONTAINS', '')).toBe(true);
  });

  it('normalizes unsupported operators back to EQ', () => {
    expect(normalizeOperatorForDataType('CONTAINS', ALL_OPERATORS, 'number')).toBe('EQ');
    expect(normalizeOperatorForDataType('GTE', ALL_OPERATORS, 'enum')).toBe('EQ');
    expect(normalizeOperatorForDataType('CONTAINS', ALL_OPERATORS, 'enum')).toBe('CONTAINS');
    expect(normalizeOperatorForDataType('GTE', ALL_OPERATORS, 'decimal')).toBe('GTE');
  });

  it('parses enumValues and legacy values from ruleJson safely', () => {
    expect(parseEnumValues({ dataType: 'enum', ruleJson: '{"enumValues":["对公","个人","对公"]}' }))
      .toEqual(['对公', '个人']);
    expect(parseEnumValues({ dataType: 'ENUM', ruleJson: '{"values":["A","B"]}' }))
      .toEqual(['A', 'B']);
    expect(parseEnumValues({ dataType: 'string', ruleJson: '{"enumValues":["A"]}' }))
      .toEqual([]);
    expect(parseEnumValues({ dataType: 'enum', ruleJson: 'not-json' }))
      .toEqual([]);
  });
});

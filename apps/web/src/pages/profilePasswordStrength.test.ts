import { describe, expect, it } from 'vitest';
import { evaluatePasswordStrength, PASSWORD_STRENGTH_META } from './profilePasswordStrength';

describe('evaluatePasswordStrength', () => {
  it('treats empty input as empty', () => {
    expect(evaluatePasswordStrength('')).toBe('empty');
  });

  it('marks short passwords as weak regardless of variety', () => {
    expect(evaluatePasswordStrength('abc')).toBe('weak');
    expect(evaluatePasswordStrength('Aa1!')).toBe('weak');
  });

  it('marks long single-category passwords as weak', () => {
    expect(evaluatePasswordStrength('abcdefgh')).toBe('weak');
    expect(evaluatePasswordStrength('12345678')).toBe('weak');
  });

  it('marks two-category passwords as medium', () => {
    expect(evaluatePasswordStrength('abcdefgh1')).toBe('medium');
    expect(evaluatePasswordStrength('ABCDEFGH1')).toBe('medium');
  });

  it('marks three-or-more-category passwords as strong', () => {
    expect(evaluatePasswordStrength('Abcdefgh1')).toBe('strong');
    expect(evaluatePasswordStrength('Abcdefgh1!')).toBe('strong');
  });
});

describe('PASSWORD_STRENGTH_META', () => {
  it('maps each strength to tone and segment count', () => {
    expect(PASSWORD_STRENGTH_META.weak).toEqual({ label: '弱', tone: 'danger', segments: 1 });
    expect(PASSWORD_STRENGTH_META.medium).toEqual({ label: '中', tone: 'warn', segments: 2 });
    expect(PASSWORD_STRENGTH_META.strong).toEqual({ label: '强', tone: 'success', segments: 3 });
  });
});

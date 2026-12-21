import { describe, it, expect } from 'vitest';
import { formatDateTime } from './format';

describe('formatDateTime', () => {
  it('formats an ISO timestamp as yyyy-MM-dd HH:mm (24h)', () => {
    expect(formatDateTime('2026-08-13T09:05:00')).toBe('2026-08-13 09:05');
  });

  it('uses 24-hour time for afternoon values', () => {
    expect(formatDateTime('2026-01-02T15:07:30')).toBe('2026-01-02 15:07');
  });

  it('pads single-digit month, day, hour, and minute', () => {
    expect(formatDateTime('2026-03-04T05:09:00')).toBe('2026-03-04 05:09');
  });

  it('returns a dash for empty values', () => {
    expect(formatDateTime(undefined)).toBe('-');
    expect(formatDateTime('')).toBe('-');
    expect(formatDateTime(null)).toBe('-');
  });

  it('returns a dash for unparseable input', () => {
    expect(formatDateTime('not-a-date')).toBe('-');
  });
});

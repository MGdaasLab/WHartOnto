import { describe, expect, it } from 'vitest';
import { applyRunEvents, type AgentRunEventDto } from './agentRuns';

const ev = (sequence: number, type: string, payload = '{}'): AgentRunEventDto => ({ sequence, type, payload });

describe('applyRunEvents', () => {
  it('appends only unseen events ordered by sequence', () => {
    const state = applyRunEvents([ev(1, 'run_started'), ev(2, 'tool_result')], [ev(2, 'tool_result'), ev(3, 'approval_required')]);
    expect(state.events.map((e) => e.sequence)).toEqual([1, 2, 3]);
    expect(state.lastSequence).toBe(3);
  });

  it('ignores out-of-order duplicates from reconnect replay', () => {
    const state = applyRunEvents([ev(1, 'run_started')], [ev(1, 'run_started'), ev(1, 'run_started'), ev(2, 'tool_result')]);
    expect(state.events.map((e) => e.sequence)).toEqual([1, 2]);
    expect(state.lastSequence).toBe(2);
  });

  it('returns empty state when no events were ever received', () => {
    const state = applyRunEvents([], []);
    expect(state.events).toEqual([]);
    expect(state.lastSequence).toBe(0);
  });

  it('sorts incoming batches delivered out of order', () => {
    const state = applyRunEvents([], [ev(3, 'run_status_changed'), ev(1, 'run_started'), ev(2, 'tool_result')]);
    expect(state.events.map((e) => e.sequence)).toEqual([1, 2, 3]);
  });
});

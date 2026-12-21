import { afterEach, describe, expect, it, vi } from 'vitest';
import { api, AUTH_SESSION_INVALID_EVENT } from './client';
import type { AiTurnStreamEvent } from './types';

function sseResponse(frames: string[]) {
  const encoder = new TextEncoder();
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      frames.forEach((frame) => controller.enqueue(encoder.encode(frame)));
      controller.close();
    }
  });
  return new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } });
}

function openSseResponse(frame: string) {
  const encoder = new TextEncoder();
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      controller.enqueue(encoder.encode(frame));
    }
  });
  return new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } });
}

function errorResponse(status: number, errorCode: string) {
  return new Response(JSON.stringify({
    success: false,
    errorCode,
    message: 'Request failed',
    timestamp: '2026-07-23T00:00:00Z'
  }), { status, headers: { 'Content-Type': 'application/json' } });
}

describe('vibeModelingTurnStream', () => {
  afterEach(() => vi.restoreAllMocks());

  it('parses SSE frames into typed events, tolerating chunk splits', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(sseResponse([
      'event: assistant_delta\ndata: {"type":"assistant_delta","del',
      'ta":"你好"}\n\nevent: turn_completed\ndata: {"type":"turn_completed","runId":"r1","assistantMessage":"完成","toolEvents":[],"warnings":[],"usage":{}}\n\n'
    ])));

    const events: AiTurnStreamEvent[] = [];
    await api.vibeModelingTurnStream('p1', {} as never, (event) => events.push(event));

    expect(events.map((event) => event.type)).toEqual(['assistant_delta', 'turn_completed']);
  });

  it('throws with errorCode when server rejects before streaming', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(
      JSON.stringify({ errorCode: 'ONTOLOGY_BRANCH_NOT_OPEN', message: 'closed' }),
      { status: 400, headers: { 'Content-Type': 'application/json' } }
    )));

    await expect(api.vibeModelingTurnStream('p1', {} as never, () => undefined))
      .rejects.toMatchObject({ errorCode: 'ONTOLOGY_BRANCH_NOT_OPEN' });
  });

  it('rejects when the stream closes without a terminal event', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(sseResponse([
      'event: tool_result\ndata: {"type":"tool_result","toolEvent":{"toolCallId":"call-1","type":"object.create","status":"APPLIED","message":"created"}}\n\n'
    ])));
    const events: AiTurnStreamEvent[] = [];

    await expect(api.vibeModelingTurnStream('p1', {} as never, (event) => events.push(event)))
      .rejects.toMatchObject({ errorCode: 'AI_STREAM_INCOMPLETE' });
    expect(events.map((event) => event.type)).toEqual(['tool_result']);
  });

  it('accepts an error event as a terminal stream event', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(sseResponse([
      'event: error\ndata: {"type":"error","errorCode":"AI_MODEL_CALL_FAILED","message":"Insufficient Balance"}\n\n'
    ])));
    const events: AiTurnStreamEvent[] = [];

    await expect(api.vibeModelingTurnStream('p1', {} as never, (event) => events.push(event)))
      .resolves.toBeUndefined();
    expect(events).toEqual([{
      type: 'error',
      errorCode: 'AI_MODEL_CALL_FAILED',
      message: 'Insufficient Balance'
    }]);
  });

  it('stops reading after a terminal event when the server keeps the connection open', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(openSseResponse(
      'event: error\ndata: {"type":"error","errorCode":"AI_MODEL_CALL_FAILED"}\n\n'
    )));
    const controller = new AbortController();
    const events: AiTurnStreamEvent[] = [];
    const streamResult = api.vibeModelingTurnStream(
      'p1', {} as never, (event) => events.push(event), controller.signal
    ).then(() => 'resolved', () => 'rejected');

    const outcome = await Promise.race([
      streamResult,
      new Promise<'timeout'>((resolve) => setTimeout(() => resolve('timeout'), 100))
    ]);
    controller.abort();

    expect(outcome).toBe('resolved');
    expect(events).toEqual([{ type: 'error', errorCode: 'AI_MODEL_CALL_FAILED' }]);
  });

  it('emits session invalidation when a protected stream returns 401', async () => {
    const listener = vi.fn();
    window.addEventListener(AUTH_SESSION_INVALID_EVENT, listener);
    vi.stubGlobal('fetch', vi.fn(async () =>
      errorResponse(401, 'AUTH_SESSION_INVALID')));

    await expect(api.vibeModelingTurnStream(
      'p1', {} as never, vi.fn()
    )).rejects.toThrow('Request failed');

    expect(listener).toHaveBeenCalledOnce();
    window.removeEventListener(AUTH_SESSION_INVALID_EVENT, listener);
  });
});

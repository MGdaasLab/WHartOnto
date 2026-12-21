import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from './client';
import type { AiConversationSnapshot, AiConversationSummary } from './types';

function apiResponse<T>(data?: T) {
  return new Response(JSON.stringify({
    success: true,
    data,
    timestamp: '2026-07-13T00:00:00Z'
  }), {
    status: 200,
    headers: { 'Content-Type': 'application/json' }
  });
}

describe('AI conversation client', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('lists conversations for an encoded branch id', async () => {
    const summaries: AiConversationSummary[] = [{
      id: 'conversation-1',
      branchId: 'branch / one',
      title: 'First conversation',
      createdAt: '2026-07-12T00:00:00Z',
      updatedAt: '2026-07-13T00:00:00Z'
    }];
    const fetch = vi.fn().mockResolvedValue(apiResponse(summaries));
    vi.stubGlobal('fetch', fetch);

    await expect(api.aiConversations('project-1', 'branch / one')).resolves.toEqual(summaries);
    expect(fetch).toHaveBeenCalledWith(
      '/api/v1/projects/project-1/ai/modeling/conversations?branchId=branch%20%2F%20one',
      expect.objectContaining({
        method: 'GET',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json' }
      })
    );
  });

  it('loads a conversation snapshot for an encoded branch id', async () => {
    const snapshot: AiConversationSnapshot = {
      conversationId: 'conversation-1',
      title: 'First conversation',
      updatedAt: '2026-07-13T00:00:00Z',
      messages: [{ role: 'assistant', content: 'Done', toolEvents: [] }]
    };
    const fetch = vi.fn().mockResolvedValue(apiResponse(snapshot));
    vi.stubGlobal('fetch', fetch);

    await expect(api.aiConversation('project-1', 'branch / one', 'conversation-1')).resolves.toEqual(snapshot);
    expect(fetch).toHaveBeenCalledWith(
      '/api/v1/projects/project-1/ai/modeling/conversations/conversation-1?branchId=branch%20%2F%20one',
      expect.objectContaining({
        method: 'GET',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json' }
      })
    );
  });

  it('renames a conversation with a JSON PATCH request', async () => {
    const renamed: AiConversationSummary = {
      id: 'conversation-1',
      branchId: 'branch-1',
      title: 'Renamed conversation',
      createdAt: '2026-07-12T00:00:00Z',
      updatedAt: '2026-07-13T00:00:00Z'
    };
    const fetch = vi.fn().mockResolvedValue(apiResponse(renamed));
    vi.stubGlobal('fetch', fetch);

    await expect(api.renameAiConversation('project-1', 'conversation-1', { title: 'Renamed conversation' }))
      .resolves.toEqual(renamed);
    expect(fetch).toHaveBeenCalledWith(
      '/api/v1/projects/project-1/ai/modeling/conversations/conversation-1',
      expect.objectContaining({
        method: 'PATCH',
        credentials: 'include',
        body: JSON.stringify({ title: 'Renamed conversation' }),
        headers: { 'Content-Type': 'application/json' }
      })
    );
  });

  it('deletes a conversation with DELETE', async () => {
    const fetch = vi.fn().mockResolvedValue(apiResponse());
    vi.stubGlobal('fetch', fetch);

    await expect(api.deleteAiConversation('project-1', 'conversation-1')).resolves.toBeUndefined();
    expect(fetch).toHaveBeenCalledWith(
      '/api/v1/projects/project-1/ai/modeling/conversations/conversation-1',
      expect.objectContaining({
        method: 'DELETE',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json' }
      })
    );
  });
});

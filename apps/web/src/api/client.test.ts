import { afterEach, describe, expect, it, vi } from 'vitest';
import { api, AUTH_SESSION_INVALID_EVENT } from './client';

function jsonResponse<T>(data: T) {
  return new Response(JSON.stringify({ success: true, data, timestamp: '2026-07-17T00:00:00Z' }), {
    status: 200,
    headers: { 'Content-Type': 'application/json' }
  });
}

function errorResponse(status: number, errorCode: string) {
  return new Response(JSON.stringify({
    success: false,
    errorCode,
    message: 'Request failed',
    timestamp: '2026-07-23T00:00:00Z'
  }), { status, headers: { 'Content-Type': 'application/json' } });
}

function callInit(fetch: ReturnType<typeof vi.fn>, index = 0): RequestInit {
  const call = fetch.mock.calls[index] as unknown as [string, RequestInit?];
  return call[1] ?? {};
}

describe('api client transport', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
    localStorage.clear();
  });

  it('sends credentials: include on every request and never sets an Authorization header', async () => {
    const fetch = vi.fn(async () => jsonResponse({ ok: true }));
    vi.stubGlobal('fetch', fetch);

    await api.authConfig();

    expect(fetch).toHaveBeenCalledWith(
      '/api/v1/auth/config',
      expect.objectContaining({ credentials: 'include' })
    );
    const headers = callInit(fetch).headers as Record<string, string>;
    expect(headers.Authorization).toBeUndefined();
    expect(headers.authorization).toBeUndefined();
  });

  it('does not expose token storage helpers or write auth tokens to localStorage', () => {
    expect(Object.keys(localStorage)).toEqual([]);
    expect('getAccessToken' in api).toBe(false);
    expect('setAccessToken' in api).toBe(false);
  });

  it('copies the XSRF-TOKEN cookie into the X-XSRF-TOKEN header on mutating requests', async () => {
    document.cookie = 'XSRF-TOKEN=csrf-token-value; path=/';
    const fetch = vi.fn(async () => jsonResponse(null));
    vi.stubGlobal('fetch', fetch);

    await api.switchProject('p1');

    const init = callInit(fetch);
    const headers = init.headers as Record<string, string>;
    expect(headers['X-XSRF-TOKEN']).toBe('csrf-token-value');
    expect(init.credentials).toBe('include');
  });

  it('omits the X-XSRF-TOKEN header on safe GET requests', async () => {
    const fetch = vi.fn(async () => jsonResponse([]));
    vi.stubGlobal('fetch', fetch);

    await api.projects();

    const headers = callInit(fetch).headers as Record<string, string>;
    expect(headers['X-XSRF-TOKEN']).toBeUndefined();
  });

  it('logs in through POST /auth/session without storing a token', async () => {
    const me = {
      user: { id: 'u1', username: 'admin', displayName: 'Admin', email: 'a@local' },
      systemRole: 'SYSTEM_ADMIN' as const,
      systemPermissions: [],
      projects: []
    };
    const fetch = vi.fn(async () => jsonResponse(me));
    vi.stubGlobal('fetch', fetch);

    const result = await api.loginSession({ username: 'admin', password: 'admin' });

    expect(fetch).toHaveBeenCalledWith(
      '/api/v1/auth/session',
      expect.objectContaining({
        method: 'POST',
        credentials: 'include',
        body: JSON.stringify({ username: 'admin', password: 'admin' })
      })
    );
    expect(result).toEqual(me);
    expect(Object.keys(localStorage)).toEqual([]);
  });

  it('logs out through DELETE /auth/session', async () => {
    const fetch = vi.fn(async () => jsonResponse(null));
    vi.stubGlobal('fetch', fetch);

    const result = await api.logoutSession();

    const init = callInit(fetch);
    const call = fetch.mock.calls[0] as unknown as [string, RequestInit?];
    expect(call[0]).toBe('/api/v1/auth/session');
    expect(init.method).toBe('DELETE');
    expect(init.credentials).toBe('include');
    expect(result).toBeNull();
    expect(Object.keys(localStorage)).toEqual([]);
  });

  it('emits session invalidation for a protected 401 response', async () => {
    const listener = vi.fn();
    window.addEventListener(AUTH_SESSION_INVALID_EVENT, listener);
    vi.stubGlobal('fetch', vi.fn(async () =>
      errorResponse(401, 'AUTH_SESSION_INVALID')));

    await expect(api.me()).rejects.toThrow('Request failed');

    expect(listener).toHaveBeenCalledOnce();
    window.removeEventListener(AUTH_SESSION_INVALID_EVENT, listener);
  });

  it('does not invalidate for rejected LOCAL credentials', async () => {
    const listener = vi.fn();
    window.addEventListener(AUTH_SESSION_INVALID_EVENT, listener);
    vi.stubGlobal('fetch', vi.fn(async () =>
      errorResponse(401, 'AUTH_INVALID_CREDENTIALS')));

    await expect(api.loginSession({ username: 'admin', password: 'wrong' }))
      .rejects.toThrow('Request failed');

    expect(listener).not.toHaveBeenCalled();
    window.removeEventListener(AUTH_SESSION_INVALID_EVENT, listener);
  });

  it('does not emit session invalidation for a 500 response', async () => {
    const listener = vi.fn();
    window.addEventListener(AUTH_SESSION_INVALID_EVENT, listener);
    vi.stubGlobal('fetch', vi.fn(async () =>
      errorResponse(500, 'INTERNAL_ERROR')));

    await expect(api.me()).rejects.toThrow('Request failed');

    expect(listener).not.toHaveBeenCalled();
    window.removeEventListener(AUTH_SESSION_INVALID_EVENT, listener);
  });

  it('uses encoded mapping hydration paths for creation, listing, retry, and restart', async () => {
    const fetch = vi.fn(async () => jsonResponse({ id: 'hydration-1' }));
    vi.stubGlobal('fetch', fetch);
    const projectId = 'project / one';
    const mappingId = 'mapping / one';
    const versionId = 'version / one';

    await api.createMappingHydration(projectId, mappingId);
    await api.mappingHydrationRuns(projectId, mappingId);
    await api.retryMappingHydration(projectId, mappingId, versionId);
    await api.restartMappingHydration(projectId, mappingId, versionId);

    expect(fetch).toHaveBeenNthCalledWith(
      1,
      '/api/v1/projects/project%20%2F%20one/ontology-mappings/mapping%20%2F%20one/hydration-runs',
      expect.objectContaining({ method: 'POST' })
    );
    expect(fetch).toHaveBeenNthCalledWith(
      2,
      '/api/v1/projects/project%20%2F%20one/ontology-mappings/mapping%20%2F%20one/hydration-runs?limit=20',
      expect.any(Object)
    );
    const listCall = fetch.mock.calls[1] as unknown as [string, RequestInit];
    expect(new Request(`http://localhost${listCall[0]}`, listCall[1]).method).toBe('GET');
    expect(fetch).toHaveBeenNthCalledWith(
      3,
      '/api/v1/projects/project%20%2F%20one/ontology-mappings/mapping%20%2F%20one/hydration-runs/version%20%2F%20one/retry',
      expect.objectContaining({ method: 'POST' })
    );
    expect(fetch).toHaveBeenNthCalledWith(
      4,
      '/api/v1/projects/project%20%2F%20one/ontology-mappings/mapping%20%2F%20one/hydration-runs/version%20%2F%20one/restart',
      expect.objectContaining({ method: 'POST' })
    );
  });

  it('uses encoded mapping update and shadow-draft paths', async () => {
    const fetch = vi.fn(async () => jsonResponse({ id: 'mapping-1' }));
    vi.stubGlobal('fetch', fetch);
    const projectId = 'project / one';
    const mappingId = 'mapping / one';
    const mappingBody = {
      name: '员工映射',
      datasetId: 'dataset-1',
      objectTypeId: 'employee',
      schemaSnapshotId: 'snapshot-2',
      fields: [{ sourceFieldId: 'field-1', targetPropertyId: 'property-1', fieldRole: 'PRIMARY_KEY' as const }]
    };
    const draftBody = {
      name: '员工映射修改',
      schemaSnapshotId: 'snapshot-2',
      fields: mappingBody.fields,
      linkMappings: [],
      missingRowPolicy: 'RETAIN' as const,
      sourcePriority: 0,
      conflictPolicy: 'PRIORITY' as const,
      baseMappingUpdatedAt: '2026-08-28T00:00:00'
    };

    await api.updateMapping(projectId, mappingId, mappingBody);
    await api.prepareMappingDraft(projectId, mappingId);
    await api.mappingDraft(projectId, mappingId);
    await api.updateMappingDraft(projectId, mappingId, draftBody);
    await api.validateMappingDraft(projectId, mappingId);
    await api.applyMappingDraft(projectId, mappingId);

    const base = '/api/v1/projects/project%20%2F%20one/ontology-mappings/mapping%20%2F%20one';
    expect(fetch).toHaveBeenNthCalledWith(1, base, expect.objectContaining({
      method: 'PUT', body: JSON.stringify(mappingBody)
    }));
    expect(fetch).toHaveBeenNthCalledWith(2, `${base}/draft`, expect.objectContaining({ method: 'POST' }));
    expect(fetch).toHaveBeenNthCalledWith(3, `${base}/draft`, expect.any(Object));
    expect(callInit(fetch, 2).method ?? 'GET').toBe('GET');
    expect(fetch).toHaveBeenNthCalledWith(4, `${base}/draft`, expect.objectContaining({
      method: 'PUT', body: JSON.stringify(draftBody)
    }));
    expect(fetch).toHaveBeenNthCalledWith(5, `${base}/draft/validate`, expect.objectContaining({ method: 'POST' }));
    expect(fetch).toHaveBeenNthCalledWith(6, `${base}/draft/apply`, expect.objectContaining({ method: 'POST' }));
  });
});

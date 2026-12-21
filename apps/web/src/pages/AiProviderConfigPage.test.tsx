import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { AiProviderCollection, AiProviderConfig, ProjectPermission } from '../api/types';
import { adminPermissions, apiResponse, readOnlyPermissions, renderWithProviders } from '../test/testUtils';
import { AiProviderConfigPage } from './AiProviderConfigPage';

describe('AiProviderConfigPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('keeps provider list buttons self-styled instead of relying on a global button exclusion', () => {
    const css = readFileSync(resolve(process.cwd(), 'src/styles/app.css'), 'utf8');
    // 选中态可能与数据源/映射的列表项共用一个选择器组，按“含该选择器的规则”取声明块
    const activeStyle = css.match(/[^{}]*\.ai-provider-list-item\.active[^{}]*\{(?<body>[^}]*)\}/s)?.groups?.body ?? '';

    expect(css).not.toMatch(/\nbutton:not\(/);
    expect(activeStyle).toContain('border-color: var(--accent);');
    expect(activeStyle).toContain('background: var(--accent-10);');
    expect(activeStyle).not.toContain('box-shadow');
    expect(css).not.toContain('.ai-provider-list-item.active::before');
  });

  it('creates a provider with multiple models without echoing the API key', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    let savedProvider: unknown;
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        calls.push({ url, init });
        if (url.endsWith('/projects/p1/ai/providers') && init?.method === 'POST') {
          const body = JSON.parse(String(init.body));
          expect(body).toMatchObject({
            name: 'DeepSeek',
            providerType: 'deepseek',
            enabled: true,
            baseUrl: 'https://models.example.test/v1',
            apiKey: 'sk-new-secret',
            timeoutSeconds: 45,
            defaultProvider: true,
            models: [
              { displayName: 'DeepSeek Chat', modelName: 'deepseek-chat', enabled: true, defaultModel: true, sortOrder: 10 },
              { displayName: 'DeepSeek Reasoner', modelName: 'deepseek-reasoner', enabled: true, defaultModel: false, sortOrder: 20 }
            ]
          });
          savedProvider = {
            id: 'provider-1',
            projectId: 'p1',
            name: body.name,
            providerType: body.providerType,
            enabled: body.enabled,
            baseUrl: body.baseUrl,
            timeoutSeconds: body.timeoutSeconds,
            defaultProvider: true,
            apiKeyConfigured: true,
            maskedApiKey: 'sk-n****cret',
            models: body.models.map((model: Record<string, unknown>, index: number) => ({
              ...model,
              id: `model-${index + 1}`,
              providerId: 'provider-1'
            })),
            updatedAt: '2026-07-07T00:00:00'
          };
          return apiResponse(savedProvider);
        }
        if (url.endsWith('/projects/p1/ai/providers')) {
          return apiResponse({
            projectId: 'p1',
            defaultProviderId: savedProvider ? 'provider-1' : undefined,
            defaultModelId: savedProvider ? 'model-1' : undefined,
            providers: savedProvider ? [savedProvider] : []
          });
        }
        return apiResponse([]);
      })
    );

    renderWithProviders(<AiProviderConfigPage projectId="p1" permissions={adminPermissions} />);

    // P1 页面模板：页内不再重复菜单同名 h2，页面说明由 PageHeader 承载。
    expect(await screen.findByText('配置项目可用的 AI 供应商、模型与密钥。')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'AI 供应商配置', level: 2 })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '新增供应商' }));
    await userEvent.clear(screen.getByLabelText('供应商名称'));
    await userEvent.type(screen.getByLabelText('供应商名称'), 'DeepSeek');
    await userEvent.click(screen.getByRole('switch', { name: '启用供应商' }));
    await userEvent.selectOptions(screen.getByLabelText('供应商类型'), 'deepseek');
    await userEvent.type(screen.getByLabelText('Base URL'), 'https://models.example.test/v1');
    await userEvent.type(screen.getByLabelText('API Key'), 'sk-new-secret');
    await userEvent.clear(screen.getByLabelText('超时时间（秒）'));
    await userEvent.type(screen.getByLabelText('超时时间（秒）'), '45');
    await userEvent.click(screen.getByRole('switch', { name: '设为默认供应商' }));
    await userEvent.click(screen.getByRole('button', { name: '新增模型' }));

    const firstModel = screen.getByRole('group', { name: '模型 1' });
    await userEvent.clear(within(firstModel).getByLabelText('显示名称'));
    await userEvent.type(within(firstModel).getByLabelText('显示名称'), 'DeepSeek Chat');
    await userEvent.type(within(firstModel).getByLabelText('模型名称'), 'deepseek-chat');
    await userEvent.click(screen.getByRole('button', { name: '新增模型' }));
    const secondModel = screen.getByRole('group', { name: '模型 2' });
    await userEvent.type(within(secondModel).getByLabelText('显示名称'), 'DeepSeek Reasoner');
    await userEvent.type(within(secondModel).getByLabelText('模型名称'), 'deepseek-reasoner');

    await userEvent.click(screen.getByRole('button', { name: '保存配置' }));

    await waitFor(() => {
      expect(calls.some((call) => call.url.endsWith('/projects/p1/ai/providers') && call.init?.method === 'POST')).toBe(true);
    });
    expect(await screen.findByText(/sk-n\*\*\*\*cret/, undefined, { timeout: 10_000 })).toBeInTheDocument();
    expect(screen.queryByText('sk-new-secret')).not.toBeInTheDocument();
  }, 45_000);

  it('starts new drafts as non-default providers and saves disabled providers with no models', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    let savedProvider: AiProviderConfig | undefined;
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        calls.push({ url, init });
        if (url.endsWith('/projects/p1/ai/providers') && init?.method === 'POST') {
          const body = JSON.parse(String(init.body));
          expect(body).toMatchObject({
            name: 'Disabled Provider',
            providerType: 'openai-compatible',
            enabled: false,
            baseUrl: '',
            timeoutSeconds: 60,
            defaultProvider: false,
            models: []
          });
          expect(body.apiKey).toBeUndefined();
          savedProvider = {
            id: 'provider-disabled',
            projectId: 'p1',
            name: body.name,
            providerType: body.providerType,
            enabled: body.enabled,
            baseUrl: body.baseUrl,
            timeoutSeconds: body.timeoutSeconds,
            defaultProvider: body.defaultProvider,
            apiKeyConfigured: false,
            models: [],
            updatedAt: '2026-07-07T00:00:00'
          };
          return apiResponse(savedProvider);
        }
        if (url.endsWith('/projects/p1/ai/providers')) {
          return apiResponse({
            projectId: 'p1',
            defaultProviderId: undefined,
            defaultModelId: undefined,
            providers: savedProvider ? [savedProvider] : []
          });
        }
        return apiResponse([]);
      })
    );

    renderWithProviders(<AiProviderConfigPage projectId="p1" permissions={adminPermissions} />);

    expect(await screen.findByText('新增供应商后，智能工作台即可选择模型。')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '新增供应商' }));

    expect(screen.getByRole('switch', { name: '设为默认供应商' })).not.toBeChecked();

    await userEvent.type(screen.getByLabelText('供应商名称'), 'Disabled Provider');
    const blankModel = screen.queryByRole('group', { name: '模型 1' });
    if (blankModel) {
      await userEvent.click(within(blankModel).getByRole('button', { name: '删除模型 1' }));
    }

    await userEvent.click(screen.getByRole('button', { name: '保存配置' }));

    await waitFor(() => {
      expect(calls.some((call) => call.url.endsWith('/projects/p1/ai/providers') && call.init?.method === 'POST')).toBe(true);
    });
    expect(screen.queryByRole('group', { name: '模型 1' })).not.toBeInTheDocument();
  }, 20_000);

  it('disables provider editing without manage permission', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () =>
        apiResponse({
          projectId: 'p1',
          defaultProviderId: 'provider-1',
          defaultModelId: 'model-1',
          providers: [
            {
              id: 'provider-1',
              projectId: 'p1',
              name: 'DeepSeek',
              providerType: 'deepseek',
              enabled: true,
              baseUrl: 'https://models.example.test/v1',
              timeoutSeconds: 60,
              defaultProvider: true,
              apiKeyConfigured: true,
              maskedApiKey: 'sk-t****cret',
              models: [
                {
                  id: 'model-1',
                  providerId: 'provider-1',
                  displayName: 'DeepSeek Chat',
                  modelName: 'deepseek-chat',
                  enabled: true,
                  defaultModel: true,
                  sortOrder: 10
                }
              ]
            }
          ]
        })
      )
    );

    renderWithProviders(<AiProviderConfigPage projectId="p1" permissions={readOnlyPermissions} />);

    expect(await screen.findByRole('button', { name: '保存配置' })).toBeDisabled();
    expect(await screen.findByText('当前项目角色只有查看权限，需 AI_CONFIG_MANAGE 才能保存供应商配置。')).toBeInTheDocument();
  });

  it('shows a loading state before provider data resolves', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        () =>
          new Promise<Response>((resolve) => {
            setTimeout(() => {
              resolve(apiResponse({ projectId: 'p1', providers: [] }));
            }, 50);
          })
      )
    );

    renderWithProviders(<AiProviderConfigPage projectId="p1" permissions={adminPermissions} />);

    expect(screen.getByText('正在加载供应商配置...')).toBeInTheDocument();
    expect(screen.queryByText('新增供应商后，智能工作台即可选择模型。')).not.toBeInTheDocument();
    expect(await screen.findByText('新增供应商后，智能工作台即可选择模型。')).toBeInTheDocument();
  });

  it('shows an error state when provider data fails to load', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () =>
        new Response(JSON.stringify({ success: false, message: 'boom' }), {
          status: 500,
          headers: { 'Content-Type': 'application/json' }
        })
      )
    );

    renderWithProviders(<AiProviderConfigPage projectId="p1" permissions={adminPermissions} />);

    expect(await screen.findByText('供应商配置加载失败，请稍后重试。')).toBeInTheDocument();
    expect(screen.queryByText('新增供应商后，智能工作台即可选择模型。')).not.toBeInTheDocument();
  });

  it('updates an existing provider and clears the saved key without echoing it', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    const collection = createProviderCollection();
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        calls.push({ url, init });
        if (url.endsWith('/projects/p1/ai/providers/provider-1') && init?.method === 'PUT') {
          const body = JSON.parse(String(init.body));
          expect(body).toMatchObject({
            name: 'DeepSeek Updated',
            providerType: 'deepseek',
            enabled: true,
            baseUrl: 'https://models.example.test/v2',
            clearApiKey: true,
            timeoutSeconds: 90,
            defaultProvider: true
          });
          expect(body.apiKey).toBeUndefined();
          collection.providers = [{
            ...collection.providers[0],
            name: body.name,
            baseUrl: body.baseUrl,
            timeoutSeconds: body.timeoutSeconds,
            apiKeyConfigured: false,
            maskedApiKey: undefined,
            models: body.models.map((model: Record<string, unknown>) => ({
              ...collection.providers[0].models.find((candidate) => candidate.id === model.id),
              ...model
            }))
          }];
          return apiResponse(collection.providers[0]);
        }
        if (url.endsWith('/projects/p1/ai/providers')) {
          return apiResponse(collection);
        }
        return apiResponse([]);
      })
    );

    renderWithProviders(<AiProviderConfigPage projectId="p1" permissions={adminPermissions} />);

    await waitFor(() => {
      expect(screen.getByLabelText('供应商名称')).toHaveValue('DeepSeek');
    });
    await userEvent.clear(screen.getByLabelText('供应商名称'));
    await userEvent.type(screen.getByLabelText('供应商名称'), 'DeepSeek Updated');
    await userEvent.clear(screen.getByLabelText('Base URL'));
    await userEvent.type(screen.getByLabelText('Base URL'), 'https://models.example.test/v2');
    await userEvent.clear(screen.getByLabelText('超时时间（秒）'));
    await userEvent.type(screen.getByLabelText('超时时间（秒）'), '90');
    await userEvent.click(screen.getByRole('switch', { name: '清除已保存密钥' }));

    await userEvent.click(screen.getByRole('button', { name: '保存配置' }));

    await waitFor(() => {
      expect(calls.some((call) => call.url.endsWith('/projects/p1/ai/providers/provider-1') && call.init?.method === 'PUT')).toBe(true);
    });
    await waitFor(() => {
      expect(screen.getByText('未配置')).toBeInTheDocument();
    }, { timeout: 10_000 });
    expect(screen.queryByText(/sk-t\*\*\*\*cret/)).not.toBeInTheDocument();
    expect(screen.queryByDisplayValue('sk-t****cret')).not.toBeInTheDocument();
  }, 45_000);

  it('reassigns the default model when disabling or removing the current default and supports deleting the provider', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    const collection = createProviderCollection({
      providers: [{
        ...createProviderCollection().providers[0],
        models: [
          {
            id: 'model-1',
            providerId: 'provider-1',
            displayName: 'DeepSeek Chat',
            modelName: 'deepseek-chat',
            enabled: true,
            defaultModel: true,
            sortOrder: 10
          },
          {
            id: 'model-2',
            providerId: 'provider-1',
            displayName: 'DeepSeek Reasoner',
            modelName: 'deepseek-reasoner',
            enabled: true,
            defaultModel: false,
            sortOrder: 20
          }
        ]
      }]
    });
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        calls.push({ url, init });
        if (url.endsWith('/projects/p1/ai/providers/provider-1') && init?.method === 'PUT') {
          const body = JSON.parse(String(init.body));
          expect(body.models).toEqual([
            expect.objectContaining({ id: 'model-1', enabled: false, defaultModel: false }),
            expect.objectContaining({ id: 'model-2', enabled: true, defaultModel: true })
          ]);
          collection.providers = [{
            ...collection.providers[0],
            models: body.models.map((model: Record<string, unknown>) => ({
              ...collection.providers[0].models.find((candidate) => candidate.id === model.id),
              ...model
            }))
          }];
          return apiResponse(collection.providers[0]);
        }
        if (url.endsWith('/projects/p1/ai/providers/provider-1') && init?.method === 'DELETE') {
          collection.providers = [];
          return apiResponse(null);
        }
        if (url.endsWith('/projects/p1/ai/providers')) {
          return apiResponse(collection);
        }
        return apiResponse([]);
      })
    );

    renderWithProviders(<AiProviderConfigPage projectId="p1" permissions={adminPermissions} />);

    const firstModel = await screen.findByRole('group', { name: '模型 1' });
    await userEvent.click(within(firstModel).getByRole('switch', { name: '启用模型 1' }));
    await userEvent.click(screen.getByRole('button', { name: '保存配置' }));

    await waitFor(() => {
      expect(calls.some((call) => call.url.endsWith('/projects/p1/ai/providers/provider-1') && call.init?.method === 'PUT')).toBe(true);
    });

    await userEvent.click(screen.getByRole('button', { name: '删除模型 2' }));
    expect(within(await screen.findByRole('group', { name: '模型 1' })).getByRole('switch', { name: '默认模型 1' })).toBeChecked();

    await userEvent.click(screen.getByRole('button', { name: '删除供应商' }));

    await waitFor(() => {
      expect(calls.some((call) => call.url.endsWith('/projects/p1/ai/providers/provider-1') && call.init?.method === 'DELETE')).toBe(true);
    });
    expect(await screen.findByText('新增供应商后，智能工作台即可选择模型。')).toBeInTheDocument();
  });

  it('displays 4 KPI telemetry cards and switches between configured providers', async () => {
    const collection = createProviderCollection({
      providers: [
        ...createProviderCollection().providers,
        {
          id: 'provider-2',
          projectId: 'p1',
          name: 'Ollama Local',
          providerType: 'ollama',
          enabled: false,
          baseUrl: 'http://localhost:11434/v1',
          timeoutSeconds: 120,
          defaultProvider: false,
          apiKeyConfigured: false,
          models: [
            {
              id: 'model-local',
              providerId: 'provider-2',
              displayName: 'Qwen2.5 72B',
              modelName: 'qwen2.5:72b',
              enabled: true,
              defaultModel: true,
              sortOrder: 10
            }
          ]
        }
      ]
    });
    vi.stubGlobal('fetch', vi.fn(async () => apiResponse(collection)));

    renderWithProviders(<AiProviderConfigPage projectId="p1" permissions={adminPermissions} />);

    expect(await screen.findByText('PROVIDERS · 供应商节点')).toBeInTheDocument();
    expect(screen.getByText('MODELS · 接入模型')).toBeInTheDocument();
    expect(screen.getByText('DEFAULT ROUTE · 默认路由')).toBeInTheDocument();
    expect(screen.getByText('DeepSeek Chat')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /Ollama Local/ }));
    expect(screen.getByLabelText('供应商名称')).toHaveValue('Ollama Local');
    expect(screen.getByLabelText('Base URL')).toHaveValue('http://localhost:11434/v1');
  });
});

function createProviderCollection(overrides?: Partial<AiProviderCollection>): AiProviderCollection {
  return {
    projectId: 'p1',
    defaultProviderId: 'provider-1',
    defaultModelId: 'model-1',
    providers: [
      {
        id: 'provider-1',
        projectId: 'p1',
        name: 'DeepSeek',
        providerType: 'deepseek',
        enabled: true,
        baseUrl: 'https://models.example.test/v1',
        timeoutSeconds: 60,
        defaultProvider: true,
        apiKeyConfigured: true,
        maskedApiKey: 'sk-t****cret',
        models: [
          {
            id: 'model-1',
            providerId: 'provider-1',
            displayName: 'DeepSeek Chat',
            modelName: 'deepseek-chat',
            enabled: true,
            defaultModel: true,
            sortOrder: 10
          }
        ]
      } satisfies AiProviderConfig
    ],
    ...overrides
  };
}

import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router-dom';
import { HomePage } from './HomePage';
import { apiResponse, renderWithProviders } from '../test/testUtils';

describe('HomePage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('only shows the canvas modeling CTA and navigates to the canvas workspace', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => apiResponse([])));

    renderWithProviders(
      <Routes>
        <Route index element={<HomePage projectId="p1" />} />
        <Route path="/ontology" element={<h1>画布建模</h1>} />
      </Routes>
    );

    expect(await screen.findByRole('button', { name: '进入画布建模' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '新建提案' })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '进入画布建模' }));

    expect(await screen.findByRole('heading', { name: '画布建模' })).toBeInTheDocument();
  });
});

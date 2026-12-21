import { cleanup, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { projectAccess, renderWithProviders } from '../../test/testUtils';
import { ProjectPicker } from './ProjectPicker';

const projects = [
  projectAccess(),
  projectAccess({ id: 'p2', code: 'drp', name: 'DRP 资产穿透项目' })
];

describe('ProjectPicker', () => {
  afterEach(() => {
    cleanup();
  });

  it('opens a system-styled menu and switches projects', async () => {
    const onProjectChange = vi.fn();

    renderWithProviders(<ProjectPicker projects={projects} selectedProjectId="p1" onProjectChange={onProjectChange} />);

    await userEvent.click(screen.getByRole('button', { name: '当前项目：通用经营项目' }));
    const menu = screen.getByRole('listbox', { name: '当前项目' });
    expect(menu).toBeInTheDocument();

    await userEvent.click(within(menu).getByRole('option', { name: 'DRP 资产穿透项目' }));

    expect(onProjectChange).toHaveBeenCalledWith('p2');
    expect(screen.queryByRole('listbox', { name: '当前项目' })).not.toBeInTheDocument();
  });

  it('shows a create project action in the menu', async () => {
    const onCreateProject = vi.fn();

    renderWithProviders(
      <ProjectPicker
        projects={projects}
        selectedProjectId="p1"
        onProjectChange={vi.fn()}
        onCreateProject={onCreateProject}
      />
    );

    await userEvent.click(screen.getByRole('button', { name: '当前项目：通用经营项目' }));
    await userEvent.click(screen.getByRole('button', { name: '新建项目' }));

    expect(onCreateProject).toHaveBeenCalledOnce();
    expect(screen.queryByRole('listbox', { name: '当前项目' })).not.toBeInTheDocument();
  });
});

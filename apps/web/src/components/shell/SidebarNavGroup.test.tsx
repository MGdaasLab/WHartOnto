import { cleanup, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it } from 'vitest';
import { renderWithProviders } from '../../test/testUtils';
import type { MenuGroup } from '../../navigation/menu';
import { SidebarNavGroup } from './SidebarNavGroup';

const group: MenuGroup = {
  key: 'modeling',
  label: '建模',
  sortOrder: 30,
  items: [
    {
      itemKey: 'canvas',
      label: '本体建模',
      path: '/ontology/canvas',
      iconKey: 'canvas',
      groupKey: 'modeling',
      groupLabel: '建模',
      groupSortOrder: 30,
      enabled: true,
      fixed: true,
      sortOrder: 10,
      routePath: '/ontology'
    },
    {
      itemKey: 'object-sets',
      label: '对象集合',
      path: '/object-sets',
      iconKey: 'layers',
      groupKey: 'modeling',
      groupLabel: '建模',
      groupSortOrder: 30,
      enabled: true,
      fixed: true,
      sortOrder: 20,
      routePath: '/object-sets'
    }
  ]
};

describe('SidebarNavGroup', () => {
  afterEach(() => {
    cleanup();
  });

  it('collapses and expands secondary menu items from the group header', async () => {
    renderWithProviders(<SidebarNavGroup group={group} />);

    const toggle = screen.getByRole('button', { name: '折叠建模菜单' });
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByRole('link', { name: '本体建模' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '对象集合' })).toBeInTheDocument();

    await userEvent.click(toggle);

    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    expect(toggle).toHaveAccessibleName('展开建模菜单');
    expect(screen.queryByRole('link', { name: '本体建模' })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: '对象集合' })).not.toBeInTheDocument();

    await userEvent.click(toggle);

    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByRole('link', { name: '本体建模' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '对象集合' })).toBeInTheDocument();
  });
});

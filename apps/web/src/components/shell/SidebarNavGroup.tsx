import { useState } from 'react';
import { ChevronDown } from 'lucide-react';
import { NavLink } from 'react-router-dom';
import { MenuIcon } from '../../navigation/icons';
import type { MenuGroup } from '../../navigation/menu';

export function SidebarNavGroup({ group, badges = {} }: { group: MenuGroup; badges?: Record<string, string | number> }) {
  const [isExpanded, setIsExpanded] = useState(true);

  return (
    <div className="nav-group">
      <button
        type="button"
        className="nav-group-header"
        aria-expanded={isExpanded}
        aria-label={`${isExpanded ? '折叠' : '展开'}${group.label}菜单`}
        onClick={() => setIsExpanded((expanded) => !expanded)}
      >
        {group.label}
        <ChevronDown aria-hidden="true" className="arrow" />
      </button>
      {isExpanded && (
        <div className="nav-group-items">
          {group.items.map((item) => {
            const badge = badges[item.itemKey];
            return (
              <NavLink key={item.itemKey} to={item.routePath} className={({ isActive }) => (isActive ? 'nav-item active' : 'nav-item')}>
                <MenuIcon name={item.iconKey} className="nav-icon" />
                <span className="nav-label">{item.label}</span>
                {badge !== undefined && badge !== '' && (
                  <span className="nav-badge" aria-label={`${badge}`}>{badge}</span>
                )}
              </NavLink>
            );
          })}
        </div>
      )}
    </div>
  );
}

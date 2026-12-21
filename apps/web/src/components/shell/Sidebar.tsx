import type { MenuGroup } from '../../navigation/menu';
import { SidebarNavGroup } from './SidebarNavGroup';

export function Sidebar({
  menuGroups,
  navBadges = {}
}: {
  menuGroups: MenuGroup[];
  /** itemKey → 数量文本（如 '12'），由 AppShell 通过真实接口汇总；没有数据的项不显示 */
  navBadges?: Record<string, string | number>;
}) {
  return (
    <aside className="sidebar">
      <nav className="nav" aria-label="主导航">
        {menuGroups.map((group) => (
          <SidebarNavGroup key={group.key} group={group} badges={navBadges} />
        ))}
      </nav>
    </aside>
  );
}

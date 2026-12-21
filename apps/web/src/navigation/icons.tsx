import {
  BarChart3,
  Bell,
  Bot,
  Boxes,
  Circle,
  Database,
  Home,
  KeyRound,
  Layers3,
  Menu,
  Network,
  Search,
  Send,
  Settings,
  ShieldCheck,
  Sparkles,
  Users
} from 'lucide-react';
import type { ComponentType, SVGProps } from 'react';

type IconComponent = ComponentType<SVGProps<SVGSVGElement>>;

const icons: Record<string, IconComponent> = {
  bell: Bell,
  bot: Bot,
  canvas: Boxes,
  chart: BarChart3,
  circle: Circle,
  database: Database,
  home: Home,
  key: KeyRound,
  layers: Layers3,
  mapping: Network,
  menu: Menu,
  search: Search,
  send: Send,
  settings: Settings,
  shield: ShieldCheck,
  'shield-check': ShieldCheck,
  sparkles: Sparkles,
  users: Users
};

export function MenuIcon({ name, className }: { name?: string; className?: string }) {
  const Icon = icons[name ?? 'circle'] ?? Circle;
  return <Icon aria-hidden="true" className={className} />;
}

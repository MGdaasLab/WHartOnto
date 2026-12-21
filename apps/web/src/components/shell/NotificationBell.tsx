import { Bell } from 'lucide-react';

export function NotificationBell() {
  return (
    <button className="notification-bell" aria-label="通知">
      <Bell aria-hidden="true" size={18} />
      <span className="notification-dot" />
    </button>
  );
}

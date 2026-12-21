import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react';
import { ChevronDown, LogOut, ShieldCheck, UserRound } from 'lucide-react';
import type { UserSummary } from '../../api/types';
import { SYSTEM_ROLE_LABELS } from './MainHeader';

/** 单字头像：中文取首字，英文取首字母大写。 */
function avatarGlyph(name: string) {
  const ch = name.trim().charAt(0);
  return ch ? (/[\u4e00-\u9fa5]/.test(ch) ? ch : ch.toUpperCase()) : 'U';
}

export function UserMenu({
  user,
  onOpenProfile,
  onLogout
}: {
  user?: UserSummary;
  onOpenProfile: () => void;
  onLogout: () => void;
}) {
  const [isOpen, setIsOpen] = useState(false);
  const menuRef = useRef<HTMLDivElement>(null);
  const menuId = useId();
  const displayName = user?.displayName ?? user?.username ?? '未登录';
  const roleLabel = user?.systemRole ? SYSTEM_ROLE_LABELS[user.systemRole] : (user?.username ?? '访客');
  const glyph = avatarGlyph(displayName);

  useEffect(() => {
    if (!isOpen) return;

    function handlePointerDown(event: PointerEvent) {
      if (!menuRef.current?.contains(event.target as Node)) {
        setIsOpen(false);
      }
    }

    document.addEventListener('pointerdown', handlePointerDown);
    return () => document.removeEventListener('pointerdown', handlePointerDown);
  }, [isOpen]);

  function closeAndRun(action: () => void) {
    setIsOpen(false);
    action();
  }

  function handleKeyDown(event: KeyboardEvent<HTMLButtonElement>) {
    if (event.key === 'Escape') {
      setIsOpen(false);
    }
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      setIsOpen((open) => !open);
    }
  }

  return (
    <div className="user-menu-wrap" ref={menuRef}>
      <button
        type="button"
        className="user-menu"
        aria-label={`用户菜单：${displayName}`}
        aria-expanded={isOpen}
        aria-haspopup="menu"
        aria-controls={isOpen ? menuId : undefined}
        onClick={() => setIsOpen((open) => !open)}
        onKeyDown={handleKeyDown}
      >
        <span className="user-avatar" aria-hidden={!user?.avatarUrl}>
          {user?.avatarUrl ? <img src={user.avatarUrl} alt={`${displayName}头像`} /> : glyph}
        </span>
        <span className="user-info">
          <span className="name">{displayName}</span>
          <span className="role">{roleLabel}</span>
        </span>
        <ChevronDown aria-hidden="true" size={14} className="user-menu-chevron" />
      </button>
      {isOpen && (
        <div className="user-dropdown" role="menu" id={menuId} aria-label="用户菜单">
          <div className="user-dropdown-head">
            <span className="user-avatar user-avatar-lg" aria-hidden={!user?.avatarUrl}>
              {user?.avatarUrl ? <img src={user.avatarUrl} alt="" /> : glyph}
            </span>
            <span className="user-dropdown-identity">
              <strong>{displayName}</strong>
              <small className="user-dropdown-role">{roleLabel}</small>
              {user?.email && <small>{user.email}</small>}
            </span>
          </div>
          <div className="user-dropdown-body">
            <button type="button" className="user-dropdown-item" role="menuitem" onClick={() => closeAndRun(onOpenProfile)}>
              <UserRound aria-hidden="true" size={14} />
              个人资料
            </button>
            <div className="user-dropdown-meta" aria-label="会话状态">
              <ShieldCheck aria-hidden="true" size={14} />
              权限与凭据审计
              <span className="user-dropdown-tag">会话正常</span>
            </div>
          </div>
          <button type="button" className="user-dropdown-item danger" role="menuitem" onClick={() => closeAndRun(onLogout)}>
            <LogOut aria-hidden="true" size={14} />
            注销
          </button>
        </div>
      )}
    </div>
  );
}

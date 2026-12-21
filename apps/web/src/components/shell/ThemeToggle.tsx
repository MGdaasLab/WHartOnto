import { useEffect, useState } from 'react';
import { Moon, Sun } from 'lucide-react';
import { IconButton } from '../ui/IconButton';

export type ThemePreference = 'light' | 'dark' | 'system';

const STORAGE_KEY = 'whartonto.theme';

export function readStoredTheme(): ThemePreference {
  try {
    const stored = localStorage.getItem(STORAGE_KEY);
    if (stored === 'light' || stored === 'dark' || stored === 'system') return stored;
  } catch {
    // localStorage 不可用（隐私模式等）时回退到跟随系统
  }
  return 'system';
}

function writeStoredTheme(theme: ThemePreference) {
  try {
    localStorage.setItem(STORAGE_KEY, theme);
  } catch {
    // 忽略写入失败：仅影响下次刷新的偏好恢复
  }
}

function resolveTheme(preference: ThemePreference): 'light' | 'dark' {
  if (preference === 'system') {
    return prefersDark() ? 'dark' : 'light';
  }
  return preference;
}

function prefersDark(): boolean {
  return typeof window !== 'undefined' && typeof window.matchMedia === 'function'
    ? window.matchMedia('(prefers-color-scheme: dark)').matches
    : false;
}

/** 把主题应用到 <html>，供初始脚本和 React 侧共用。 */
export function applyTheme(theme: 'light' | 'dark') {
  document.documentElement.classList.toggle('dark', theme === 'dark');
}

/** 启动时在 React 挂载前调用，避免首屏闪白。 */
export function bootstrapTheme() {
  applyTheme(resolveTheme(readStoredTheme()));
}

export function ThemeToggle() {
  const [preference, setPreference] = useState<ThemePreference>(() => readStoredTheme());
  const [resolved, setResolved] = useState<'light' | 'dark'>(() => resolveTheme(preference));

  useEffect(() => {
    applyTheme(resolved);
  }, [resolved]);

  // 跟随系统时监听系统主题变化
  useEffect(() => {
    if (preference !== 'system' || typeof window.matchMedia !== 'function') return;
    const media = window.matchMedia('(prefers-color-scheme: dark)');
    const onChange = (event: MediaQueryListEvent) => setResolved(event.matches ? 'dark' : 'light');
    media.addEventListener('change', onChange);
    return () => media.removeEventListener('change', onChange);
  }, [preference]);

  const toggle = () => {
    const next: ThemePreference = resolved === 'dark' ? 'light' : 'dark';
    setPreference(next);
    setResolved(next);
    writeStoredTheme(next);
  };

  const isDark = resolved === 'dark';
  return (
    <IconButton
      type="button"
      onClick={toggle}
      aria-label={isDark ? '切换到浅色主题' : '切换到深色主题'}
      title={isDark ? '切换到浅色主题' : '切换到深色主题'}
    >
      {isDark ? <Sun aria-hidden="true" size={16} /> : <Moon aria-hidden="true" size={16} />}
    </IconButton>
  );
}

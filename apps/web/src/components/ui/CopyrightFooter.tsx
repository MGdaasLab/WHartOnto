/**
 * 统一的平台版权页脚组件（用于登录页与工作台首页）。
 */
export function CopyrightFooter({ className = '' }: { className?: string }) {
  const year = new Date().getFullYear();

  return (
    <footer className={['copyright-footer', className].filter(Boolean).join(' ')} aria-label="版权信息">
      <div className="copyright-footer-brand">
        <span>© {year} 山东麦港数据系统有限公司</span>
        <span>版权所有</span>
      </div>
      <span className="copyright-footer-meta">WHartOnto · 企业级智能业务本体平台</span>
    </footer>
  );
}

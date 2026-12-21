import type { ReactNode } from 'react';

export function CanvasShell({
  children,
  toolbar,
  sidePanel,
  actionButton,
  workflowDock,
  statusBadge,
  banner,
  legend
}: {
  children: ReactNode;
  toolbar: ReactNode;
  sidePanel?: ReactNode;
  actionButton: ReactNode;
  workflowDock?: ReactNode;
  statusBadge?: ReactNode;
  banner?: ReactNode;
  legend?: ReactNode;
}) {
  return (
    <div className="canvas-view" aria-label="本体关系画布">
      <div className="canvas-grid" />
      {children}
      {statusBadge}
      {banner}
      {legend}
      <div className="canvas-toolbar">{toolbar}</div>
      {actionButton}
      {sidePanel}
      {workflowDock}
    </div>
  );
}

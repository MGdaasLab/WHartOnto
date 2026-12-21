import { GitBranch, Maximize, Plus, Trash2, WandSparkles, ZoomIn, ZoomOut } from 'lucide-react';
import { Button } from '../ui';

export function CanvasToolbar({
  canEdit,
  linkMode,
  zoomPercent,
  onZoomIn,
  onZoomOut,
  onFitView,
  onAutoLayout,
  onAddObjectType,
  onToggleLinkMode,
  onDeleteSelected
}: {
  canEdit: boolean;
  linkMode: boolean;
  zoomPercent?: number;
  onZoomIn: () => void;
  onZoomOut: () => void;
  onFitView: () => void;
  onAutoLayout: () => void;
  onAddObjectType: () => void;
  onToggleLinkMode: () => void;
  onDeleteSelected: () => void;
}) {
  return (
    <>
      <Button variant="secondary" size="sm" aria-label="放大" onClick={onZoomIn}>
        <ZoomIn aria-hidden="true" size={14} />
      </Button>
      {typeof zoomPercent === 'number' && (
        <span className="canvas-toolbar-zoom mono" aria-label={`缩放比例 ${zoomPercent}%`}>
          {zoomPercent}%
        </span>
      )}
      <Button variant="secondary" size="sm" aria-label="缩小" onClick={onZoomOut}>
        <ZoomOut aria-hidden="true" size={14} />
      </Button>
      <Button variant="secondary" size="sm" aria-label="适应画布" onClick={onFitView}>
        <Maximize aria-hidden="true" size={14} />
      </Button>
      <Button variant="secondary" size="sm" disabled={!canEdit} onClick={onAutoLayout}>
        <WandSparkles aria-hidden="true" size={14} /> 自动布局
      </Button>
      <span className="toolbar-separator" />
      <Button className="canvas-toolbar-create" variant="secondary" size="sm" disabled={!canEdit} onClick={onAddObjectType}>
        <Plus aria-hidden="true" size={14} /> 对象类型
      </Button>
      <Button variant={linkMode ? 'primary' : 'secondary'} size="sm" disabled={!canEdit} onClick={onToggleLinkMode}>
        <GitBranch aria-hidden="true" size={14} /> 连线
      </Button>
      <span className="toolbar-separator" />
      <Button variant="secondary" size="sm" disabled={!canEdit} aria-label="删除选中" onClick={onDeleteSelected}>
        <Trash2 aria-hidden="true" size={14} />
      </Button>
    </>
  );
}

import type { OntologyDiffChange } from '../../api/types';

export function CanvasDiffMiniMap({ changes }: { changes: OntologyDiffChange[] }) {
  const counts = changes.reduce(
    (acc, change) => {
      if (change.type.startsWith('object.')) acc.objects += 1;
      if (change.type.startsWith('property.')) acc.properties += 1;
      if (change.type.startsWith('link.')) acc.links += 1;
      if (change.type === 'layout.update') acc.layout += 1;
      return acc;
    },
    { objects: 0, properties: 0, links: 0, layout: 0 }
  );

  return (
    <div className="canvas-diff-minimap" aria-label="变更影响预览">
      <span>节点 {counts.objects}</span>
      <span>属性 {counts.properties}</span>
      <span>关系 {counts.links}</span>
      <span>布局 {counts.layout}</span>
    </div>
  );
}

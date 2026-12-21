import { BaseEdge, EdgeLabelRenderer, getBezierPath, type Edge, type EdgeProps } from '@xyflow/react';
import type { CanvasLinkData } from '../../pages/canvasModel';

type OntologyEdgeProps = EdgeProps<Edge<CanvasLinkData>>;

export function OntologyEdge({
  id,
  sourceX,
  sourceY,
  targetX,
  targetY,
  sourcePosition,
  targetPosition,
  style,
  markerEnd,
  markerStart,
  label,
  labelStyle,
  labelBgStyle,
  labelBgPadding,
  labelBgBorderRadius,
  data,
  selected,
  interactionWidth
}: OntologyEdgeProps) {
  const [edgePath, labelX, labelY] = getBezierPath({
    sourceX,
    sourceY,
    targetX,
    targetY,
    sourcePosition,
    targetPosition
  });
  const name = data?.name ?? (typeof label === 'string' ? label : '');

  return (
    <>
      <BaseEdge
        id={id}
        path={edgePath}
        labelX={labelX}
        labelY={labelY}
        markerEnd={markerEnd}
        markerStart={markerStart}
        style={style}
        interactionWidth={interactionWidth}
        labelStyle={labelStyle}
        labelBgStyle={labelBgStyle}
        labelBgPadding={labelBgPadding}
        labelBgBorderRadius={labelBgBorderRadius}
        // Default SVG label stays under nodes; selected state uses elevated HTML label instead.
        label={selected ? undefined : label}
        labelShowBg={!selected}
      />
      {selected && name ? (
        <EdgeLabelRenderer>
          <div
            className="ontology-edge-label ontology-edge-label-selected"
            data-testid={`edge-label-${id}`}
            style={{
              transform: `translate(-50%, -50%) translate(${labelX}px, ${labelY}px)`
            }}
          >
            {name}
          </div>
        </EdgeLabelRenderer>
      ) : null}
    </>
  );
}

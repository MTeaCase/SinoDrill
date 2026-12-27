import { useMemo } from 'react';
import { computeSenseGraphLayout } from '@/core/senseGraphLayout';
import type { SenseGraphEdge, SenseGraphNode } from '@/types/contracts';

interface SenseGraphSvgProps {
  nodes: SenseGraphNode[];
  edges: SenseGraphEdge[];
  activeSenseId?: string | null;
  masteredSenseIds?: Set<string>;
  onSelectSense?: (senseId: string) => void;
}

export function SenseGraphSvg({
  nodes,
  edges,
  activeSenseId,
  masteredSenseIds,
  onSelectSense,
}: SenseGraphSvgProps) {
  const layout = useMemo(() => computeSenseGraphLayout(nodes, edges), [nodes, edges]);

  if (layout.nodes.length === 0) {
    return (
      <div className="text-sm text-[var(--sd-text-muted)] py-6 text-center">
        暂无义项关系图数据
      </div>
    );
  }

  return (
    <div className="w-full overflow-x-auto pb-1">
      <svg
        width={layout.width}
        height={layout.height}
        viewBox={`0 0 ${layout.width} ${layout.height}`}
        style={{ minWidth: layout.width }}
        className="block h-auto select-none"
        role="img"
        aria-label="本义与引申义关系图"
      >
        <defs>
          <marker
            id="sd-graph-arrow"
            viewBox="0 0 10 10"
            refX="8"
            refY="5"
            markerWidth="6"
            markerHeight="6"
            orient="auto-start-reverse"
          >
            <path d="M 0 1 L 10 5 L 0 9 z" fill="var(--sd-graph-edge)" />
          </marker>
        </defs>

        {/* Edges */}
        {layout.edges.map((edge, idx) => (
          <g key={`${edge.from}-${edge.to}-${idx}`}>
            <path
              d={edge.pathD}
              fill="none"
              stroke="var(--sd-graph-edge)"
              strokeWidth="1.75"
              markerEnd="url(#sd-graph-arrow)"
            />
            {edge.label && (
              <g transform={`translate(${edge.labelX}, ${edge.labelY})`}>
                <rect
                  x={-Math.max(22, edge.label.length * 8 + 10) / 2}
                  y={-10}
                  width={Math.max(22, edge.label.length * 8 + 10)}
                  height={20}
                  rx={10}
                  fill="var(--sd-surface)"
                  stroke="var(--sd-border)"
                  strokeWidth="1"
                />
                <text
                  textAnchor="middle"
                  dominantBaseline="central"
                  fontSize="11"
                  fill="var(--sd-text-secondary)"
                >
                  {edge.label}
                </text>
              </g>
            )}
          </g>
        ))}

        {/* Nodes */}
        {layout.nodes.map((node) => {
          const isRoot = node.node_type === 'root';
          const isActive = Boolean(activeSenseId && node.sense_id === activeSenseId);
          const isMastered = Boolean(node.sense_id && masteredSenseIds?.has(node.sense_id));
          const clickable = Boolean(node.sense_id && onSelectSense);

          const fill = isRoot ? 'var(--sd-graph-node-root-bg)' : 'var(--sd-graph-node-bg)';
          const stroke = isActive
            ? 'var(--sd-primary)'
            : isRoot
              ? 'var(--sd-graph-node-root-border)'
              : isMastered
                ? 'var(--sd-secondary)'
                : 'var(--sd-graph-node-border)';

          return (
            <g
              key={node.id}
              transform={`translate(${node.x}, ${node.y})`}
              className={
                clickable
                  ? 'cursor-pointer focus:outline-none focus-visible:opacity-90'
                  : 'cursor-default'
              }
              role={clickable ? 'button' : undefined}
              tabIndex={clickable ? 0 : undefined}
              aria-label={
                clickable
                  ? `${isRoot ? '本义：' : ''}${node.label}${isMastered ? '（已掌握）' : ''}`
                  : undefined
              }
              onClick={() => {
                if (node.sense_id && onSelectSense) {
                  onSelectSense(node.sense_id);
                }
              }}
              onKeyDown={(e) => {
                if (clickable && (e.key === 'Enter' || e.key === ' ')) {
                  e.preventDefault();
                  onSelectSense!(node.sense_id!);
                }
              }}
            >
              {node.label.length > 7 && <title>{`${isRoot ? '本义：' : ''}${node.label}`}</title>}
              {isActive && (
                <rect
                  x={-3}
                  y={-3}
                  width={node.width + 6}
                  height={node.height + 6}
                  rx={11}
                  fill="none"
                  stroke="var(--sd-primary)"
                  strokeOpacity="0.35"
                  strokeWidth="3"
                />
              )}
              <rect
                x={0}
                y={0}
                width={node.width}
                height={node.height}
                rx={9}
                fill={fill}
                stroke={stroke}
                strokeWidth={isRoot || isActive ? 2 : 1.25}
                strokeDasharray={!isRoot && !isMastered && node.sense_id ? '4 2' : undefined}
              />
              {isRoot && (
                <g transform="translate(8, 12)">
                  <rect x={0} y={0} width={28} height={20} rx={4} fill="var(--sd-accent-seal)" />
                  <text
                    x={14}
                    y={10}
                    textAnchor="middle"
                    dominantBaseline="central"
                    fontSize="10"
                    fontWeight="600"
                    fill="var(--sd-on-primary)"
                  >
                    本义
                  </text>
                </g>
              )}
              <text
                x={isRoot ? 42 : node.width / 2}
                y={node.height / 2}
                textAnchor={isRoot ? 'start' : 'middle'}
                dominantBaseline="central"
                fontSize="13"
                fontWeight={isRoot || isActive ? '600' : '500'}
                fill="var(--sd-text-primary)"
              >
                {node.label.length > 7 ? `${node.label.slice(0, 7)}…` : node.label}
              </text>
              {node.sense_id && (
                <circle
                  cx={node.width - 10}
                  cy={10}
                  r={3.5}
                  fill={isMastered ? 'var(--sd-success)' : 'none'}
                  stroke={isMastered ? 'var(--sd-success)' : 'var(--sd-text-muted)'}
                  strokeWidth={1.25}
                />
              )}
            </g>
          );
        })}
      </svg>
    </div>
  );
}

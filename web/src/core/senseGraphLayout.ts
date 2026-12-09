import type { SenseGraphEdge, SenseGraphNode } from '@/types/contracts';

export interface PositionedGraphNode extends SenseGraphNode {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface PositionedGraphEdge extends SenseGraphEdge {
  fromX: number;
  fromY: number;
  toX: number;
  toY: number;
  pathD: string;
  labelX: number;
  labelY: number;
}

export interface SenseGraphLayout {
  width: number;
  height: number;
  nodes: PositionedGraphNode[];
  edges: PositionedGraphEdge[];
}

const NODE_WIDTH = 132;
const NODE_HEIGHT = 44;
const ROW_GAP = 86;
const COL_GAP = 24;
const PADDING_X = 24;
const PADDING_Y = 24;

/**
 * Computes deterministic tiered DAG coordinates (`tier: 0..6`) for SVG rendering
 * without force-directed layout jitter.
 */
export function computeSenseGraphLayout(
  nodes: SenseGraphNode[],
  edges: SenseGraphEdge[]
): SenseGraphLayout {
  if (nodes.length === 0) {
    return { width: 320, height: 120, nodes: [], edges: [] };
  }

  const byTier = new Map<number, SenseGraphNode[]>();
  let maxTier = 0;
  for (const node of nodes) {
    const tier = Math.max(0, Math.min(6, node.tier));
    maxTier = Math.max(maxTier, tier);
    const list = byTier.get(tier) ?? [];
    list.push(node);
    byTier.set(tier, list);
  }

  let maxCols = 1;
  for (const list of byTier.values()) {
    maxCols = Math.max(maxCols, list.length);
  }

  const minWidth = Math.max(340, PADDING_X * 2 + maxCols * NODE_WIDTH + Math.max(0, maxCols - 1) * COL_GAP);
  const totalHeight = PADDING_Y * 2 + (maxTier + 1) * NODE_HEIGHT + maxTier * (ROW_GAP - NODE_HEIGHT) + 12;

  const positionedNodes: PositionedGraphNode[] = [];
  const nodeMap = new Map<string, PositionedGraphNode>();

  const tiersSorted = Array.from(byTier.keys()).sort((a, b) => a - b);
  for (const tier of tiersSorted) {
    const rowNodes = byTier.get(tier) ?? [];
    const rowTotalWidth = rowNodes.length * NODE_WIDTH + Math.max(0, rowNodes.length - 1) * COL_GAP;
    const startX = (minWidth - rowTotalWidth) / 2;
    const y = PADDING_Y + tier * ROW_GAP;

    rowNodes.forEach((n, idx) => {
      const x = startX + idx * (NODE_WIDTH + COL_GAP);
      const pos: PositionedGraphNode = {
        ...n,
        x,
        y,
        width: NODE_WIDTH,
        height: NODE_HEIGHT,
      };
      positionedNodes.push(pos);
      nodeMap.set(n.id, pos);
    });
  }

  const positionedEdges: PositionedGraphEdge[] = [];
  for (const edge of edges) {
    const fromNode = nodeMap.get(edge.from);
    const toNode = nodeMap.get(edge.to);
    if (!fromNode || !toNode) continue;

    const fromX = fromNode.x + fromNode.width / 2;
    const fromY = fromNode.y + fromNode.height;
    const toX = toNode.x + toNode.width / 2;
    const toY = toNode.y;

    const midY = (fromY + toY) / 2;
    const pathD = `M ${fromX} ${fromY} C ${fromX} ${midY}, ${toX} ${midY}, ${toX} ${toY - 4}`;

    positionedEdges.push({
      ...edge,
      fromX,
      fromY,
      toX,
      toY,
      pathD,
      labelX: (fromX + toX) / 2,
      labelY: midY,
    });
  }

  return {
    width: minWidth,
    height: totalHeight,
    nodes: positionedNodes,
    edges: positionedEdges,
  };
}

package com.sinodrill.app.core.graph

import com.sinodrill.app.core.model.SenseGraphEdge
import com.sinodrill.app.core.model.SenseGraphNode
import kotlin.math.max

data class PositionedGraphNode(
    val node: SenseGraphNode,
    val xDp: Float,
    val yDp: Float,
    val widthDp: Float,
    val heightDp: Float
)

data class PositionedGraphEdge(
    val edge: SenseGraphEdge,
    val fromXDp: Float,
    val fromYDp: Float,
    val toXDp: Float,
    val toYDp: Float,
    val ctrlYDp: Float,
    val labelXDp: Float,
    val labelYDp: Float
)

data class SenseGraphLayoutResult(
    val widthDp: Float,
    val heightDp: Float,
    val nodes: List<PositionedGraphNode>,
    val edges: List<PositionedGraphEdge>
)

/**
 * Deterministic tiered DAG layout (`tier: 0..6`) matching Web's `computeSenseGraphLayout`.
 */
object SenseGraphLayout {
    private const val NODE_WIDTH = 148f
    private const val NODE_HEIGHT = 46f
    private const val ROW_GAP = 104f
    private const val COL_GAP = 24f
    private const val PADDING_X = 24f
    private const val PADDING_Y = 24f

    fun compute(
        nodes: List<SenseGraphNode>,
        edges: List<SenseGraphEdge>
    ): SenseGraphLayoutResult {
        if (nodes.isEmpty()) {
            return SenseGraphLayoutResult(320f, 120f, emptyList(), emptyList())
        }

        val byTier = LinkedHashMap<Int, MutableList<SenseGraphNode>>()
        var maxTier = 0
        for (n in nodes) {
            val tier = n.tier.coerceIn(0, 6)
            maxTier = max(maxTier, tier)
            byTier.getOrPut(tier) { mutableListOf() }.add(n)
        }

        val maxCols = max(1, byTier.values.maxOfOrNull { it.size } ?: 1)
        val totalWidth = max(
            340f,
            PADDING_X * 2f + maxCols * NODE_WIDTH + max(0, maxCols - 1) * COL_GAP
        )
        val totalHeight = PADDING_Y * 2f +
            (maxTier + 1) * NODE_HEIGHT +
            maxTier * (ROW_GAP - NODE_HEIGHT) + 12f

        val positionedNodes = ArrayList<PositionedGraphNode>(nodes.size)
        val nodeMap = HashMap<String, PositionedGraphNode>(nodes.size)

        for (tier in byTier.keys.sorted()) {
            val rowNodes = byTier.getValue(tier)
            val rowTotalWidth = rowNodes.size * NODE_WIDTH + max(0, rowNodes.size - 1) * COL_GAP
            val startX = (totalWidth - rowTotalWidth) / 2f
            val y = PADDING_Y + tier * ROW_GAP

            rowNodes.forEachIndexed { idx, n ->
                val x = startX + idx * (NODE_WIDTH + COL_GAP)
                val pos = PositionedGraphNode(
                    node = n,
                    xDp = x,
                    yDp = y,
                    widthDp = NODE_WIDTH,
                    heightDp = NODE_HEIGHT
                )
                positionedNodes.add(pos)
                nodeMap[n.id] = pos
            }
        }

        val positionedEdges = ArrayList<PositionedGraphEdge>(edges.size)
        for (edge in edges) {
            val fromNode = nodeMap[edge.from] ?: continue
            val toNode = nodeMap[edge.to] ?: continue
            val fromX = fromNode.xDp + fromNode.widthDp / 2f
            val fromY = fromNode.yDp + fromNode.heightDp
            val toX = toNode.xDp + toNode.widthDp / 2f
            val toY = toNode.yDp
            val midY = (fromY + toY) / 2f
            positionedEdges.add(
                PositionedGraphEdge(
                    edge = edge,
                    fromXDp = fromX,
                    fromYDp = fromY,
                    toXDp = toX,
                    toYDp = toY,
                    ctrlYDp = midY,
                    labelXDp = (fromX + toX) / 2f,
                    labelYDp = midY
                )
            )
        }

        return SenseGraphLayoutResult(
            widthDp = totalWidth,
            heightDp = totalHeight,
            nodes = positionedNodes,
            edges = positionedEdges
        )
    }
}

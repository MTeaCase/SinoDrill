package com.sinodrill.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinodrill.app.core.graph.SenseGraphLayout
import com.sinodrill.app.core.model.SenseGraphEdge
import com.sinodrill.app.core.model.SenseGraphNode
import com.sinodrill.app.core.theme.LocalSinoDrillColors
import com.sinodrill.app.core.theme.LocalSinoDrillRadii

@Composable
fun SenseGraphView(
    nodes: List<SenseGraphNode>,
    edges: List<SenseGraphEdge>,
    activeSenseId: String?,
    masteredSenseIds: Set<String>,
    onSelectSense: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSinoDrillColors.current
    val radii = LocalSinoDrillRadii.current
    val layout = remember(nodes, edges) { SenseGraphLayout.compute(nodes, edges) }

    Box(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .width(layout.widthDp.dp)
                .height(layout.heightDp.dp)
        ) {
            // Background Canvas: Cubic Bezier edges + arrowheads
            Canvas(modifier = Modifier.fillMaxSize()) {
                val edgeColor = colors.graphEdge
                val strokePx = 1.75.dp.toPx()
                val arrowSize = 5.dp.toPx()

                for (edge in layout.edges) {
                    val fx = edge.fromXDp.dp.toPx()
                    val fy = edge.fromYDp.dp.toPx()
                    val tx = edge.toXDp.dp.toPx()
                    val ty = edge.toYDp.dp.toPx() - 3.dp.toPx()
                    val cy = edge.ctrlYDp.dp.toPx()

                    val path = Path().apply {
                        moveTo(fx, fy)
                        cubicTo(fx, cy, tx, cy, tx, ty)
                    }
                    drawPath(
                        path = path,
                        color = edgeColor,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )

                    val arrow = Path().apply {
                        moveTo(tx, ty + 3.dp.toPx())
                        lineTo(tx - arrowSize * 0.7f, ty - arrowSize * 0.5f)
                        lineTo(tx + arrowSize * 0.7f, ty - arrowSize * 0.5f)
                        close()
                    }
                    drawPath(arrow, color = edgeColor)
                }
            }

            // Edge relation pills
            for (edge in layout.edges) {
                val label = edge.edge.label?.takeIf { it.isNotBlank() } ?: continue
                Surface(
                    shape = RoundedCornerShape(radii.xs),
                    color = colors.surfaceVariant,
                    border = BorderStroke(0.5.dp, colors.border),
                    modifier = Modifier
                        .offset(
                            x = (edge.labelXDp - 18f).dp,
                            y = (edge.labelYDp - 10f).dp
                        )
                ) {
                    Text(
                        text = label,
                        fontSize = 10.sp,
                        color = colors.textMuted,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }

            // Interactive Sense Nodes
            for (item in layout.nodes) {
                val node = item.node
                val isRoot = node.nodeType == "root" || node.tier == 0
                val isActive = node.senseId != null && node.senseId == activeSenseId
                val isMastered = node.senseId != null && node.senseId in masteredSenseIds

                val bg = when {
                    isActive -> colors.highlightTargetBg
                    isRoot -> colors.graphNodeRootBg
                    else -> colors.graphNodeBg
                }
                val borderColor = when {
                    isActive -> colors.primary
                    isRoot -> colors.graphNodeRootBorder
                    else -> colors.graphNodeBorder
                }
                val borderWidth = if (isActive || isRoot) 1.75.dp else 1.dp

                Surface(
                    onClick = {
                        node.senseId?.let(onSelectSense)
                    },
                    enabled = node.senseId != null,
                    shape = RoundedCornerShape(radii.md),
                    color = bg,
                    border = BorderStroke(borderWidth, borderColor),
                    shadowElevation = if (isActive) 2.dp else 0.dp,
                    modifier = Modifier
                        .offset(x = item.xDp.dp, y = item.yDp.dp)
                        .width(item.widthDp.dp)
                        .height(item.heightDp.dp)
                        .semantics {
                            contentDescription = if (isRoot) {
                                "本义 ${node.label}"
                            } else {
                                "引申义 ${node.label}"
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (isMastered) {
                            Box(
                                modifier = Modifier
                                    .padding(end = 5.dp)
                                    .size(7.dp)
                                    .background(colors.success, CircleShape)
                            )
                        }
                        Text(
                            text = if (isRoot) "本义·${node.label}" else node.label,
                            fontSize = 12.sp,
                            fontWeight = if (isRoot || isActive) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isActive) colors.primary else colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

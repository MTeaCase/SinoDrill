package com.sinodrill.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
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
import kotlin.math.max
import kotlin.math.roundToInt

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
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
    val layout = remember(nodes, edges) { SenseGraphLayout.compute(nodes, edges) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(radii.md))
            .background(colors.surfaceVariant.copy(alpha = 0.25f))
    ) {
        val containerWidthDp = maxWidth.value
        val displayWidthDp = max(containerWidthDp, layout.widthDp)
        val centerShiftDp = (displayWidthDp - layout.widthDp) / 2f

        Box(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
        ) {
            Box(
                modifier = Modifier
                    .width(displayWidthDp.dp)
                    .height(layout.heightDp.dp)
            ) {
                // Background dot-grid + cubic Bezier edges & arrowheads
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val dotColor = colors.border.copy(alpha = 0.7f)
                    val dotPitch = 16.dp.toPx()
                    val dotRadius = 1.dp.toPx()
                    var gx = dotPitch / 2f
                    while (gx < size.width) {
                        var gy = dotPitch / 2f
                        while (gy < size.height) {
                            drawCircle(color = dotColor, radius = dotRadius, center = Offset(gx, gy))
                            gy += dotPitch
                        }
                        gx += dotPitch
                    }

                    val edgeColor = colors.graphEdge
                    val strokePx = 1.6.dp.toPx()
                    val arrowSize = 5.dp.toPx()

                    for (edge in layout.edges) {
                        val fx = (edge.fromXDp + centerShiftDp).dp.toPx()
                        val fy = edge.fromYDp.dp.toPx()
                        val tx = (edge.toXDp + centerShiftDp).dp.toPx()
                        val ty = edge.toYDp.dp.toPx() - 4.dp.toPx()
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
                            moveTo(tx, ty + 4.dp.toPx())
                            lineTo(tx - arrowSize * 0.7f, ty - arrowSize * 0.45f)
                            lineTo(tx + arrowSize * 0.7f, ty - arrowSize * 0.45f)
                            close()
                        }
                        drawPath(arrow, color = edgeColor)
                    }
                }

                // Centered edge relation pills
                for (edge in layout.edges) {
                    val label = edge.edge.label?.takeIf { it.isNotBlank() } ?: continue
                    Surface(
                        shape = RoundedCornerShape(radii.pill),
                        color = colors.surface,
                        border = BorderStroke(0.8.dp, colors.border),
                        modifier = Modifier.layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            val cx = (edge.labelXDp + centerShiftDp).dp.toPx().roundToInt()
                            val cy = edge.labelYDp.dp.toPx().roundToInt()
                            layout(placeable.width, placeable.height) {
                                placeable.placeRelative(
                                    x = cx - placeable.width / 2,
                                    y = cy - placeable.height / 2
                                )
                            }
                        }
                    ) {
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            color = colors.textMuted,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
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
                        isMastered -> colors.secondary
                        else -> colors.graphNodeBorder
                    }
                    val useDashedBorder = !isRoot && !isActive && !isMastered

                    Surface(
                        onClick = { node.senseId?.let(onSelectSense) },
                        enabled = node.senseId != null,
                        shape = RoundedCornerShape(radii.md),
                        color = bg,
                        border = if (useDashedBorder) null else BorderStroke(if (isActive || isRoot) 1.75.dp else 1.2.dp, borderColor),
                        shadowElevation = if (isActive) 2.dp else 0.dp,
                        modifier = Modifier
                            .offset(x = (item.xDp + centerShiftDp).dp, y = item.yDp.dp)
                            .width(item.widthDp.dp)
                            .height((item.heightDp * fontScale).dp)
                            .then(
                                if (useDashedBorder) {
                                    Modifier.drawBehind {
                                        drawRoundRect(
                                            color = borderColor,
                                            cornerRadius = CornerRadius(radii.md.toPx(), radii.md.toPx()),
                                            style = Stroke(
                                                width = 1.2.dp.toPx(),
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f)
                                            )
                                        )
                                    }
                                } else {
                                    Modifier
                                }
                            )
                            .semantics {
                                contentDescription = if (isRoot) "本义 ${node.label}" else "引申义 ${node.label}"
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                        ) {
                            if (isRoot) {
                                Surface(
                                    shape = RoundedCornerShape(radii.xs),
                                    color = colors.accentSeal
                                ) {
                                    Text(
                                        text = "本义",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.onPrimary,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = node.label,
                                fontSize = 12.sp,
                                fontWeight = if (isRoot || isActive) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isActive) colors.primary else colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (!isRoot && node.senseId != null) {
                                if (isMastered) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(colors.secondary, CircleShape)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .drawBehind {
                                                drawCircle(
                                                    color = colors.textMuted.copy(alpha = 0.6f),
                                                    style = Stroke(width = 1.4.dp.toPx())
                                                )
                                            }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

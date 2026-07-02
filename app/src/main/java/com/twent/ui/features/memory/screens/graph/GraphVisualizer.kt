package com.twent.ui.features.memory.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.twent.R
import com.twent.ui.features.memory.screens.graph.model.Edge
import com.twent.ui.features.memory.screens.graph.model.Graph
import com.twent.ui.features.memory.screens.graph.model.Node
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.PI
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.geometry.Rect
import com.twent.util.AppLogger

private fun Rect.intersects(other: Rect): Boolean {
    return left < other.right && right > other.left && top < other.bottom && bottom > other.top
}

@OptIn(ExperimentalTextApi::class)
@Composable
fun GraphVisualizer(
    graph: Graph,
    modifier: Modifier = Modifier,
    selectedNodeId: String? = null,
    boxSelectedNodeIds: Set<String> = emptySet(),
    isBoxSelectionMode: Boolean = false, // new：yesnoplaceatmode
    linkingNodeIds: List<String> = emptyList(),
    selectedEdgeId: Long? = null,
    onNodeClick: (Node) -> Unit,
    onEdgeClick: (Edge) -> Unit,
    onNodesSelected: (Set<String>) -> Unit // new：donebackcallback
) {
    AppLogger.d("GraphVisualizer", "Recomposing. isBoxSelectionMode: $isBoxSelectionMode")
    val textMeasurer = rememberTextMeasurer()
    val colorScheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val textStyle = remember(colorScheme) { TextStyle(fontSize = 12.sp, color = colorScheme.onSurface) }
    val singleCharWidth = remember(textMeasurer, textStyle, context) {
        textMeasurer.measure(
            text = AnnotatedString(context.getString(R.string.graph_char_for_measurement)),
            style = textStyle
        ).size.width.toFloat()
    }
    var nodePositions by remember { mutableStateOf(mapOf<String, Offset>()) }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var selectionRect by remember { mutableStateOf<Rect?>(null) } // used forselect

    LaunchedEffect(isBoxSelectionMode) {
        if (!isBoxSelectionMode) {
            selectionRect = null
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()

        val visibleWorldRect = remember(scale, offset, width, height) {
            val left = -offset.x / scale
            val top = -offset.y / scale
            val right = (width - offset.x) / scale
            val bottom = (height - offset.y) / scale
            val padding = max(width, height) / scale * 0.5f
            Rect(
                left = left - padding,
                top = top - padding,
                right = right + padding,
                bottom = bottom + padding
            )
        }

        // Force-directed layout simulation
        LaunchedEffect(graph.nodes, width, height) {
            if (graph.nodes.isNotEmpty()) {
                val currentPositions = nodePositions
                val newPositions = mutableMapOf<String, Offset>()
                val center = Offset(width / 2, height / 2)

                graph.nodes.forEach { node ->
                    newPositions[node.id] = currentPositions[node.id] ?: Offset(
                        (center.x + (Math.random() * 200 - 100)).toFloat(),
                        (center.y + (Math.random() * 200 - 100)).toFloat()
                    )
                }

                withContext(Dispatchers.Main) {
                    nodePositions = newPositions
                }

                // Run simulation in a background coroutine
                launch(Dispatchers.Default) {
                    val positions = newPositions.toMutableMap()
                    val velocities = mutableMapOf<String, Offset>()
                    graph.nodes.forEach { node -> velocities[node.id] = Offset.Zero }

                    val nodeArray = graph.nodes.toTypedArray() // convertforarray，high
                    val nodeCount = graph.nodes.size

                    // Tuned parameters for a more stable and visually pleasing layout
                    val iterations = when {
                        nodeCount > 200 -> 150  // largenodewhenmissingnext
                        nodeCount > 100 -> 200  // mediumetc.node
                        nodeCount > 50 -> 250   // missingnode
                        else -> 300             // verymissingnode，usingcomplete
                    }
                    val repulsionStrength = 150000f  // Stronger repulsion to prevent clumping
                    val attractionStrength = 0.15f   // Increased spring force to pull connected nodes closer
                    val idealEdgeLength = 200f       // Shorter ideal distance for edges to bring connected nodes closer
                    val gravityStrength = 0.02f      // Weaker gravity to allow graph to spread out
                    val maxSpeed = 50f
                    val damping = 0.95f
                    
                    val gridCellSize = idealEdgeLength * 2.5f // largesmallforedgelong2.5
                    val maxRepulsionDistance = idealEdgeLength * 3f // throughthisnodenot

                    for (i in 0 until iterations) {
                        val forces = mutableMapOf<String, Offset>()
                        graph.nodes.forEach { node -> forces[node.id] = Offset.Zero }

                        val grid = mutableMapOf<Pair<Int, Int>, MutableList<Int>>()
                        for (idx in nodeArray.indices) {
                            val pos = positions[nodeArray[idx].id] ?: continue
                            val gridX = (pos.x / gridCellSize).toInt()
                            val gridY = (pos.y / gridCellSize).toInt()
                            val key = gridX to gridY
                            grid.getOrPut(key) { mutableListOf() }.add(idx)
                        }

                        for ((gridKey, nodeIndices) in grid) {
                            val (gridX, gridY) = gridKey
                            
                            for (dx in -1..1) {
                                for (dy in -1..1) {
                                    val neighborKey = (gridX + dx) to (gridY + dy)
                                    val neighborIndices = grid[neighborKey] ?: continue
                                    
                                    for (idx1 in nodeIndices) {
                                        val n1 = nodeArray[idx1]
                                        val p1 = positions[n1.id] ?: continue
                                        
                                        for (idx2 in neighborIndices) {
                                            if (idx1 >= idx2) continue
                                            
                                            val n2 = nodeArray[idx2]
                                            val p2 = positions[n2.id] ?: continue
                                            
                                            val deltaX = kotlin.math.abs(p1.x - p2.x)
                                            val deltaY = kotlin.math.abs(p1.y - p2.y)
                                            val manhattanDistance = deltaX + deltaY
                                            
                                            if (manhattanDistance > maxRepulsionDistance * 1.5f) continue
                                            
                                            val delta = p1 - p2
                                            val distanceSq = deltaX * deltaX + deltaY * deltaY
                                            val distance = kotlin.math.sqrt(distanceSq).coerceAtLeast(1f)
                                            
                                            if (distanceSq > maxRepulsionDistance * maxRepulsionDistance) continue
                                            
                                            val force = repulsionStrength / distanceSq
                                            val invDistance = 1f / distance
                                            val forceX = (p1.x - p2.x) * invDistance * force
                                            val forceY = (p1.y - p2.y) * invDistance * force
                                            
                                            forces[n1.id] = forces[n1.id]!! + Offset(forceX, forceY)
                                            forces[n2.id] = forces[n2.id]!! - Offset(forceX, forceY)
                                        }
                                    }
                                }
                            }
                        }

                        // Attractive forces (spring model) along edges
                        for (edge in graph.edges) {
                            val sourcePos = positions[edge.sourceId]
                            val targetPos = positions[edge.targetId]
                            if (sourcePos != null && targetPos != null) {
                                val delta = targetPos - sourcePos
                                val deltaX = delta.x
                                val deltaY = delta.y
                                val distanceSq = deltaX * deltaX + deltaY * deltaY
                                val distance = kotlin.math.sqrt(distanceSq).coerceAtLeast(1f)
                                
                                // Spring force: k * (x - ideal_length)
                                // Weight-based attraction: stronger edges pull nodes closer
                                val weightMultiplier = 1f + edge.weight * 0.5f // Increase attraction for stronger edges
                                val adjustedAttraction = attractionStrength * weightMultiplier
                                val force = adjustedAttraction * (distance - idealEdgeLength)
                                val invDistance = 1f / distance
                                val forceX = deltaX * invDistance * force
                                val forceY = deltaY * invDistance * force
                                
                                forces[edge.sourceId] = forces[edge.sourceId]!! + Offset(forceX, forceY)
                                forces[edge.targetId] = forces[edge.targetId]!! - Offset(forceX, forceY)
                            }
                        }
                        
                        // Gravity force towards the center
                        for (node in graph.nodes) {
                            val p = positions[node.id] ?: continue
                            val delta = center - p
                            forces[node.id] = forces[node.id]!! + delta * gravityStrength
                        }

                        for (node in graph.nodes) {
                            val nodeForce = forces[node.id] ?: Offset.Zero
                            var nodeVelocity = velocities[node.id]!!
                            nodeVelocity = (nodeVelocity + nodeForce) * damping

                            val speed = nodeVelocity.getDistance()
                            if (speed > maxSpeed) {
                                nodeVelocity = nodeVelocity * (maxSpeed / speed)
                            }

                            velocities[node.id] = nodeVelocity
                            positions[node.id] = positions[node.id]!! + nodeVelocity
                        }

                        // Update UI
                        withContext(Dispatchers.Main) {
                            nodePositions = positions.toMap()
                        }
                        delay(16)
                    }
                }
            } else {
                 withContext(Dispatchers.Main) {
                    nodePositions = emptyMap()
                }
            }
        }

        Canvas(modifier = Modifier
            .fillMaxSize()
            .pointerInput(isBoxSelectionMode) { // KEY CHANGE: Relaunch gestures when mode changes
                AppLogger.d("GraphVisualizer", "pointerInput recomposed/restarted. NEW MODE: ${if (isBoxSelectionMode) "BoxSelect" else "Normal"}")
                coroutineScope {
                    if (isBoxSelectionMode) {
                        AppLogger.d("GraphVisualizer", "Setting up GESTURES FOR BOX SELECTION mode.")
                        launch {
                            var dragStart: Offset? = null
                            detectDragGestures(
                                onDragStart = { startOffset ->
                                    AppLogger.d("GraphVisualizer", "BoxSelect: onDragStart")
                                    dragStart = startOffset
                                    selectionRect = createNormalizedRect(startOffset, startOffset)
                                },
                                onDrag = { change, _ ->
                                    dragStart?.let { start ->
                                        selectionRect =
                                            createNormalizedRect(start, change.position)
                                    }
                                },
                                onDragEnd = {
                                    AppLogger.d("GraphVisualizer", "BoxSelect: onDragEnd")
                                    selectionRect?.let { rect ->
                                        val selectedIds = nodePositions.filter { (_, pos) ->
                                            val viewPos = pos * scale + offset
                                            rect.contains(viewPos)
                                        }.keys
                                        onNodesSelected(selectedIds)
                                    }
                                    selectionRect = null
                                    dragStart = null
                                },
                                onDragCancel = {
                                    AppLogger.d("GraphVisualizer", "BoxSelect: onDragCancel")
                                    selectionRect = null
                                    dragStart = null
                                }
                            )
                        }
                        launch {
                            detectTapGestures(onTap = { tapOffset ->
                                AppLogger.d("GraphVisualizer", "BoxSelect: onTap")
                                val clickedNode = graph.nodes.findLast { node ->
                                    nodePositions[node.id]?.let { pos ->
                                        val viewPos = pos * scale + offset
                                        (tapOffset - viewPos).getDistance() <= 60f * scale
                                    } ?: false
                                }
                                if (clickedNode != null) {
                                    onNodeClick(clickedNode)
                                }
                            })
                        }
                    } else {
                        AppLogger.d("GraphVisualizer", "Setting up GESTURES FOR NORMAL mode.")
                        launch {
                            AppLogger.d("GraphVisualizer", "Launching detectTransformGestures (Pan/Zoom).")
                            detectTransformGestures { centroid, pan, zoom, _ ->
                                val oldScale = scale
                                val newScale = (scale * zoom).coerceIn(0.2f, 5f)
                                offset = (offset - centroid) * (newScale / oldScale) + centroid + pan
                                scale = newScale
                            }
                        }
                        launch {
                            detectTapGestures(onTap = { tapOffset ->
                                AppLogger.d("GraphVisualizer", "Normal Mode: onTap")
                                val clickedNode = graph.nodes.findLast { node ->
                                    nodePositions[node.id]?.let { pos ->
                                        val viewPos = pos * scale + offset
                                        (tapOffset - viewPos).getDistance() <= 60f * scale
                                    } ?: false
                                }
                                val clickedEdge = if (clickedNode == null) {
                                    graph.edges.find { edge ->
                                        val sourcePos = nodePositions[edge.sourceId]
                                        val targetPos = nodePositions[edge.targetId]
                                        if (sourcePos != null && targetPos != null) {
                                            val nodeRadius = 50f * scale
                                            val sourceCenter = sourcePos * scale + offset
                                            val targetCenter = targetPos * scale + offset
                                            
                                            val delta = targetCenter - sourceCenter
                                            val distance = delta.getDistance().coerceAtLeast(1f)
                                            val direction = delta / distance
                                            
                                            val start = sourceCenter + direction * nodeRadius
                                            val end = targetCenter - direction * nodeRadius
                                            
                                            distanceToSegment(tapOffset, start, end) < 20f
                                        } else false
                                    }
                                } else null

                                if (clickedNode != null) {
                                    onNodeClick(clickedNode)
                                } else if (clickedEdge != null) {
                                    onEdgeClick(clickedEdge)
                                }
                            })
                        }
                    }
                }
            }
        ) {
            val screenVisibleRect = Rect(0f, 0f, size.width, size.height)
            val nodeRadius = 50f * scale
            
            selectionRect?.let { rect ->
                drawRect(
                    color = colorScheme.primary.copy(alpha = 0.3f),
                    topLeft = rect.topLeft,
                    size = rect.size
                )
                drawRect(
                    color = colorScheme.primary,
                    topLeft = rect.topLeft,
                    size = rect.size,
                    style = Stroke(width = 6f)
                )
            }

            graph.edges.forEach { edge ->
                val sourcePos = nodePositions[edge.sourceId]
                val targetPos = nodePositions[edge.targetId]
                if (sourcePos != null && targetPos != null) {
                    val sourceCenter = sourcePos * scale + offset
                    val targetCenter = targetPos * scale + offset
                    
                    val sourceVisible = screenVisibleRect.intersects(
                        Rect(
                            left = sourceCenter.x - nodeRadius,
                            top = sourceCenter.y - nodeRadius,
                            right = sourceCenter.x + nodeRadius,
                            bottom = sourceCenter.y + nodeRadius
                        )
                    )
                    val targetVisible = screenVisibleRect.intersects(
                        Rect(
                            left = targetCenter.x - nodeRadius,
                            top = targetCenter.y - nodeRadius,
                            right = targetCenter.x + nodeRadius,
                            bottom = targetCenter.y + nodeRadius
                        )
                    )
                    
                    if (!sourceVisible && !targetVisible) return@forEach
                    
                    val sourceRadius = nodeRadius
                    val targetRadius = nodeRadius
                    
                    val delta = targetCenter - sourceCenter
                    val distance = delta.getDistance().coerceAtLeast(1f)
                    val direction = delta / distance
                    
                    val start = sourceCenter + direction * sourceRadius
                    val end = targetCenter - direction * targetRadius
                    
                    val strokeWidth = (edge.weight * 3f).coerceIn(1f, 12f)
                    
                    if (edge.isCrossFolderLink) {
                        drawLine(
                            color = if (edge.id == selectedEdgeId) colorScheme.error else colorScheme.outline,
                            start = start,
                            end = end,
                            strokeWidth = strokeWidth,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                        )
                    } else {
                        drawLine(
                            color = if (edge.id == selectedEdgeId) colorScheme.error else colorScheme.outline,
                            start = start,
                            end = end,
                            strokeWidth = strokeWidth
                        )
                    }
                    
                    edge.label?.let { label ->
                        val center = (start + end) / 2f
                        if (screenVisibleRect.contains(center)) {
                            val angle = atan2(end.y - start.y, end.x - start.x)
                            
                            val textLayoutResult = textMeasurer.measure(
                                text = AnnotatedString(label),
                                style = TextStyle(fontSize = 10.sp, color = colorScheme.onSurfaceVariant)
                            )
                            
                            // Simple collision avoidance for label, could be improved
                            val labelOffset = if (angle > -Math.PI / 2 && angle < Math.PI / 2) -textLayoutResult.size.height.toFloat() else 0f
                            
                            drawText(
                                textLayoutResult = textLayoutResult,
                                topLeft = Offset(
                                    x = center.x - textLayoutResult.size.width / 2,
                                    y = center.y + labelOffset
                                )
                            )
                        }
                    }
                }
            }

            graph.nodes.forEach { node ->
                val position = nodePositions[node.id]
                if (position != null) {
                    val screenPosition = position * scale + offset
                    
                    val nodeRect = Rect(
                        left = screenPosition.x - nodeRadius,
                        top = screenPosition.y - nodeRadius,
                        right = screenPosition.x + nodeRadius,
                        bottom = screenPosition.y + nodeRadius
                    )
                    
                    if (!screenVisibleRect.intersects(nodeRect)) return@forEach
                    
                    val isSelected = node.id == selectedNodeId
                    val isLinkingCandidate = node.id in linkingNodeIds
                    val isBoxSelected = node.id in boxSelectedNodeIds // new：checkyesnoby
                    drawNode(
                        node = node,
                        position = screenPosition,
                        radius = nodeRadius,
                        textMeasurer = textMeasurer,
                        colorScheme = colorScheme,
                        isSelected = isSelected,
                        isLinkingCandidate = isLinkingCandidate,
                        isBoxSelected = isBoxSelected, // new：state
                        singleCharWidth = singleCharWidth
                    )
                }
            }
        }
    }
}

/**
 */
private fun createNormalizedRect(start: Offset, end: Offset): Rect {
    return Rect(
        left = min(start.x, end.x),
        top = min(start.y, end.y),
        right = max(start.x, end.x),
        bottom = max(start.y, end.y)
    )
}

private fun distanceToSegment(p: Offset, start: Offset, end: Offset): Float {
    val l2 = (start - end).getDistanceSquared()
    if (l2 == 0f) return (p - start).getDistance()
    val t = ((p.x - start.x) * (end.x - start.x) + (p.y - start.y) * (end.y - start.y)) / l2
    val tClamped = t.coerceIn(0f, 1f)
    val projection = start + (end - start) * tClamped
    return (p - projection).getDistance()
}

@OptIn(ExperimentalTextApi::class)
private fun DrawScope.drawNode(
    node: Node,
    position: Offset,
    radius: Float,
    textMeasurer: TextMeasurer,
    colorScheme: androidx.compose.material3.ColorScheme,
    isSelected: Boolean,
    isLinkingCandidate: Boolean,
    isBoxSelected: Boolean, // new：state
    singleCharWidth: Float
) {
    val color = if (isSelected) colorScheme.secondary else node.color
    drawCircle(
        color = color,
        radius = radius,
        center = position
    )

    if (isBoxSelected) {
        drawCircle(
            color = colorScheme.tertiary, // usingforhighbright
            radius = radius + 10f, // nodelarge
            center = position,
            style = Stroke(width = 8f)
        )
    }

    if (isLinkingCandidate) {
        drawCircle(
            color = colorScheme.error,
            radius = radius,
            center = position,
            style = Stroke(width = 8f, cap = StrokeCap.Round)
        )
    }
    
    val textStyle = TextStyle(fontSize = 12.sp, color = colorScheme.onSurface)
    val minLineWidth = singleCharWidth * 10 // eachmissing10wide
    
    val maxTextWidth = maxOf(radius * 2.5f, minLineWidth) // textmostlargewide，missingcan10
    val textLayoutResult = textMeasurer.measure(
        text = AnnotatedString(node.label),
        style = textStyle,
        constraints = Constraints(maxWidth = maxTextWidth.toInt())
    )
    
    val textPosition = Offset(
        x = position.x - textLayoutResult.size.width / 2,
        y = position.y - textLayoutResult.size.height / 2
    )
    
    drawText(textLayoutResult, topLeft = textPosition)
} 
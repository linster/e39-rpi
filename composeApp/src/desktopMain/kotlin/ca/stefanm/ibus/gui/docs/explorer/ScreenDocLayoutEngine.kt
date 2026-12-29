package ca.stefanm.ibus.gui.docs.explorer

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ca.stefanm.ibus.annotations.screendoc.GraphSlice
import ca.stefanm.ibus.annotations.screendoc.ScreenNode

/** Visual role of a node placed on the [ScreenDocPartitionExplorerScreen] canvas. */
enum class ScreenDocNodeRole {
    ROOT,
    EXTERNAL_ROOT,
    STANDARD,
    RESULT_RETURNING,
    EXTERNAL_OTHER_PARTITION,
    EXTERNAL_UNDOCUMENTED,
}

data class PlacedScreenDocNode(
    val fqn: String,
    val label: String,
    val subtitle: String,
    val role: ScreenDocNodeRole,
    val screen: ScreenNode?,
    val xDp: Dp,
    val yDp: Dp,
    val widthDp: Dp,
    val heightDp: Dp,
)

data class PlacedScreenDocEdge(
    val fromFqn: String,
    val toFqn: String,
    val fromX: Dp,
    val fromY: Dp,
    val toX: Dp,
    val toY: Dp,
    val label: String,
    val isExternal: Boolean,
    val isBackOrSameColumn: Boolean,
)

data class ScreenDocCanvasLayout(
    val widthDp: Dp,
    val heightDp: Dp,
    val nodes: List<PlacedScreenDocNode>,
    val edges: List<PlacedScreenDocEdge>,
)

/**
 * Pluggable XY layout engine for [ScreenDocPartitionExplorerScreen] (#104).
 *
 * Keeps layout math decoupled from Compose so a pure-Kotlin layered DAG layout can run
 * offline on Pi/CardputerZero today while Graphviz (`dot -Tplain`) or alternative engines
 * can snap in later without changing the explorer UI.
 */
interface ScreenDocLayoutEngine {
    fun layout(
        slice: GraphSlice,
        allScreensByFqn: Map<String, ScreenNode>,
    ): ScreenDocCanvasLayout
}

/**
 * Deterministic pure-Kotlin left-to-right layered DAG layout engine.
 *
 * - Places `slice.externalRoot` (if present) in column 0.
 * - Assigns internal slice screens to columns via BFS from root / zero-in-degree entries.
 * - Places `slice.externalTargets` (other-partition / undocumented targets) in the rightmost column.
 * - Runs a 2-pass barycenter vertical sort within columns to reduce edge crossings and vertically
 *   centers shorter columns so curved Bezier arrows fan out gracefully.
 */
object LayeredScreenDocLayoutEngine : ScreenDocLayoutEngine {

    val CARD_WIDTH_DP: Dp = 114.dp
    val CARD_HEIGHT_DP: Dp = 40.dp
    val COL_GAP_DP: Dp = 56.dp
    val ROW_GAP_DP: Dp = 16.dp
    val PADDING_DP: Dp = 24.dp

    private data class RawEdge(
        val fromFqn: String,
        val toFqn: String,
        val label: String,
        val isExternal: Boolean,
    )

    override fun layout(
        slice: GraphSlice,
        allScreensByFqn: Map<String, ScreenNode>,
    ): ScreenDocCanvasLayout {
        val sliceScreensByFqn = slice.screens.associateBy { it.fqn }
        val internalFqns = slice.screens.map { it.fqn }.toSet()

        // 1. Collect all directed edges relevant to this slice
        val rawEdges = mutableListOf<RawEdge>()
        val seenEdgeKeys = mutableSetOf<Pair<String, String>>()
        fun addEdge(from: String, to: String, label: String, isExternal: Boolean) {
            if (from == to) return
            if (!seenEdgeKeys.add(from to to)) return
            rawEdges += RawEdge(from, to, label, isExternal)
        }

        val extRoot = slice.externalRoot
        if (extRoot != null) {
            for (edge in extRoot.incomingEdges) {
                if (edge.targetFqn in internalFqns) {
                    addEdge(extRoot.rootFqn, edge.targetFqn, edge.linkDescription, isExternal = false)
                }
            }
            if (extRoot.incomingEdges.isEmpty()) {
                for (screen in slice.screens) {
                    if (screen.allowsGoRoot) {
                        addEdge(screen.fqn, extRoot.rootFqn, "Root", isExternal = true)
                    }
                }
            }
        }

        for (screen in slice.screens) {
            for (edge in screen.navigatesTo) {
                val targetIsInternal = edge.targetFqn in internalFqns
                val targetIsExternal = edge.targetFqn in slice.externalTargets ||
                    (extRoot != null && edge.targetFqn == extRoot.rootFqn)
                if (targetIsInternal || targetIsExternal) {
                    addEdge(screen.fqn, edge.targetFqn, edge.linkDescription, isExternal = !targetIsInternal)
                }
            }
            if (screen.setParentFqn != null && screen.setParentFqn in internalFqns) {
                addEdge(screen.setParentFqn!!, screen.fqn, "subscreen", isExternal = false)
            }
        }

        // 2. Compute left-to-right columns via BFS on internal nodes
        val internalColOffset = if (extRoot != null) 1 else 0
        val colByFqn = linkedMapOf<String, Int>()
        if (extRoot != null) {
            colByFqn[extRoot.rootFqn] = 0
        }

        val internalAdjacency = linkedMapOf<String, MutableList<String>>()
        val internalInDegree = slice.screens.associate { it.fqn to 0 }.toMutableMap()
        for (edge in rawEdges) {
            if (edge.fromFqn in internalFqns && edge.toFqn in internalFqns) {
                internalAdjacency.getOrPut(edge.fromFqn) { mutableListOf() }.add(edge.toFqn)
                internalInDegree[edge.toFqn] = (internalInDegree[edge.toFqn] ?: 0) + 1
            }
        }

        val roots = buildList {
            if (slice.rootScreenFqn != null && slice.rootScreenFqn in internalFqns) {
                add(slice.rootScreenFqn!!)
            }
            if (extRoot != null) {
                extRoot.incomingEdges
                    .map { it.targetFqn }
                    .filter { it in internalFqns && it !in this }
                    .forEach { add(it) }
            }
            slice.screens
                .filter { (internalInDegree[it.fqn] ?: 0) == 0 && it.fqn !in this }
                .sortedBy { it.screenName }
                .forEach { add(it.fqn) }
        }

        val queue = ArrayDeque<String>()
        for (r in roots) {
            if (r !in colByFqn) {
                colByFqn[r] = internalColOffset
                queue.addLast(r)
            }
        }
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            val curCol = colByFqn.getValue(cur)
            for (next in internalAdjacency[cur].orEmpty()) {
                if (next !in colByFqn) {
                    colByFqn[next] = curCol + 1
                    queue.addLast(next)
                }
            }
        }

        // Any cyclic / disconnected internal nodes not reached by roots
        val remaining = slice.screens.filter { it.fqn !in colByFqn }.sortedBy { it.screenName }
        if (remaining.isNotEmpty()) {
            val fallbackCol = (colByFqn.values.maxOrNull() ?: (internalColOffset - 1)) + 1
            for (s in remaining) {
                if (s.fqn !in colByFqn) {
                    colByFqn[s.fqn] = fallbackCol
                    val subQ = ArrayDeque<String>()
                    subQ.addLast(s.fqn)
                    while (subQ.isNotEmpty()) {
                        val cur = subQ.removeFirst()
                        val curCol = colByFqn.getValue(cur)
                        for (next in internalAdjacency[cur].orEmpty()) {
                            if (next !in colByFqn) {
                                colByFqn[next] = curCol + 1
                                subQ.addLast(next)
                            }
                        }
                    }
                }
            }
        }

        // External targets go in the rightmost column
        val externalTargetFqns = slice.externalTargets.keys
            .filter { it !in colByFqn }
            .sortedBy { slice.externalTargets.getValue(it).name }
        if (externalTargetFqns.isNotEmpty()) {
            val extCol = (colByFqn.values.maxOrNull() ?: 0) + 1
            externalTargetFqns.forEach { fqn -> colByFqn[fqn] = extCol }
        }

        // 3. Group nodes by column and run 2-pass barycenter ordering to minimize crossings
        val maxCol = colByFqn.values.maxOrNull() ?: 0
        val columns: MutableList<MutableList<String>> = MutableList(maxCol + 1) { mutableListOf() }
        for ((fqn, col) in colByFqn) {
            columns[col].add(fqn)
        }

        fun displayNameOf(fqn: String): String =
            sliceScreensByFqn[fqn]?.screenName
                ?: (if (extRoot?.rootFqn == fqn) extRoot.rootName else null)
                ?: slice.externalTargets[fqn]?.name
                ?: allScreensByFqn[fqn]?.screenName
                ?: fqn.substringAfterLast('.')

        columns.forEach { colList -> colList.sortBy { displayNameOf(it) } }

        val incomingByNode = rawEdges.groupBy({ it.toFqn }, { it.fromFqn })
        val outgoingByNode = rawEdges.groupBy({ it.fromFqn }, { it.toFqn })

        repeat(2) {
            // Left-to-right barycenter pass
            for (c in 1..maxCol) {
                val prevOrder = columns[c - 1].withIndex().associate { (i, fqn) -> fqn to i.toDouble() }
                columns[c].sortWith(
                    compareBy<String> { fqn ->
                        val preds = incomingByNode[fqn].orEmpty().mapNotNull { prevOrder[it] }
                        if (preds.isEmpty()) Double.MAX_VALUE else preds.average()
                    }.thenBy { displayNameOf(it) }
                )
            }
            // Right-to-left barycenter pass
            for (c in (maxCol - 1) downTo 0) {
                val nextOrder = columns[c + 1].withIndex().associate { (i, fqn) -> fqn to i.toDouble() }
                columns[c].sortWith(
                    compareBy<String> { fqn ->
                        val succs = outgoingByNode[fqn].orEmpty().mapNotNull { nextOrder[it] }
                        if (succs.isEmpty()) Double.MAX_VALUE else succs.average()
                    }.thenBy { displayNameOf(it) }
                )
            }
        }

        // 4. Compute exact Dp coordinates.
        // Center shorter columns vertically on compact graphs (<= 5 rows) for balanced symmetry;
        // top-align taller graphs so column 0/1 entry screens are immediately visible at scroll (0, 0).
        val maxRows = columns.maxOfOrNull { it.size } ?: 1
        val maxColumnHeight = (CARD_HEIGHT_DP * maxRows) + (ROW_GAP_DP * (maxRows - 1).coerceAtLeast(0))
        val centerColumnsVertically = maxRows <= 5

        val placedByFqn = linkedMapOf<String, PlacedScreenDocNode>()
        for (c in columns.indices) {
            val colList = columns[c]
            if (colList.isEmpty()) continue
            val colHeight = (CARD_HEIGHT_DP * colList.size) + (ROW_GAP_DP * (colList.size - 1).coerceAtLeast(0))
            val startY = if (centerColumnsVertically) {
                PADDING_DP + (maxColumnHeight - colHeight) / 2f
            } else {
                PADDING_DP
            }
            val x = PADDING_DP + (CARD_WIDTH_DP + COL_GAP_DP) * c

            colList.forEachIndexed { rowIdx, fqn ->
                val y = startY + (CARD_HEIGHT_DP + ROW_GAP_DP) * rowIdx
                val internalNode = sliceScreensByFqn[fqn]
                val fullNode = internalNode ?: allScreensByFqn[fqn]
                val role = when {
                    extRoot != null && fqn == extRoot.rootFqn -> ScreenDocNodeRole.EXTERNAL_ROOT
                    internalNode != null && fqn == slice.rootScreenFqn -> ScreenDocNodeRole.ROOT
                    internalNode != null && internalNode.returnsResult -> ScreenDocNodeRole.RESULT_RETURNING
                    internalNode != null -> ScreenDocNodeRole.STANDARD
                    slice.externalTargets[fqn]?.isDocumented == true -> ScreenDocNodeRole.EXTERNAL_OTHER_PARTITION
                    else -> ScreenDocNodeRole.EXTERNAL_UNDOCUMENTED
                }
                val subtitle = buildSubtitle(role, fullNode)
                placedByFqn[fqn] = PlacedScreenDocNode(
                    fqn = fqn,
                    label = displayNameOf(fqn),
                    subtitle = subtitle,
                    role = role,
                    screen = fullNode,
                    xDp = x,
                    yDp = y,
                    widthDp = CARD_WIDTH_DP,
                    heightDp = CARD_HEIGHT_DP,
                )
            }
        }

        // 5. Anchor edges to node borders
        val placedEdges = rawEdges.mapNotNull { edge ->
            val from = placedByFqn[edge.fromFqn] ?: return@mapNotNull null
            val to = placedByFqn[edge.toFqn] ?: return@mapNotNull null
            val fromCol = colByFqn[edge.fromFqn] ?: 0
            val toCol = colByFqn[edge.toFqn] ?: 0
            val isBackOrSame = toCol <= fromCol

            val (fx, fy, tx, ty) = if (!isBackOrSame) {
                Quad(
                    from.xDp + from.widthDp,
                    from.yDp + from.heightDp / 2f,
                    to.xDp,
                    to.yDp + to.heightDp / 2f,
                )
            } else if (toCol == fromCol) {
                // Same column: connect from right side to right side with a gentle outward bow
                Quad(
                    from.xDp + from.widthDp,
                    from.yDp + from.heightDp / 2f,
                    to.xDp + to.widthDp,
                    to.yDp + to.heightDp / 2f,
                )
            } else {
                // Back-edge (right to left): connect bottom-center to bottom-center
                Quad(
                    from.xDp + from.widthDp / 2f,
                    from.yDp + from.heightDp,
                    to.xDp + to.widthDp / 2f,
                    to.yDp + to.heightDp,
                )
            }

            PlacedScreenDocEdge(
                fromFqn = edge.fromFqn,
                toFqn = edge.toFqn,
                fromX = fx,
                fromY = fy,
                toX = tx,
                toY = ty,
                label = edge.label,
                isExternal = edge.isExternal,
                isBackOrSameColumn = isBackOrSame,
            )
        }

        val colCount = (maxCol + 1).coerceAtLeast(1)
        val totalWidth = (PADDING_DP * 2) + (CARD_WIDTH_DP * colCount) + (COL_GAP_DP * (colCount - 1).coerceAtLeast(0))
        val totalHeight = (PADDING_DP * 2) + maxColumnHeight

        return ScreenDocCanvasLayout(
            widthDp = totalWidth.coerceAtLeast(400.dp),
            heightDp = totalHeight.coerceAtLeast(240.dp),
            nodes = placedByFqn.values.toList(),
            edges = placedEdges,
        )
    }

    private fun buildSubtitle(role: ScreenDocNodeRole, node: ScreenNode?): String = when (role) {
        ScreenDocNodeRole.ROOT -> "Root Menu"
        ScreenDocNodeRole.EXTERNAL_ROOT -> "Root (external)"
        ScreenDocNodeRole.EXTERNAL_OTHER_PARTITION -> "Other Partition"
        ScreenDocNodeRole.EXTERNAL_UNDOCUMENTED -> "Undocumented"
        ScreenDocNodeRole.RESULT_RETURNING -> {
            val base = "Returns ${node?.resultTypeName ?: "Result"}"
            if (node?.requiresParameters == true) "$base · Params" else base
        }
        ScreenDocNodeRole.STANDARD -> when {
            node == null -> "Screen"
            node.requiresParameters -> "Requires Params"
            node.acceptsOptionalParameters -> "Optional Params"
            node.subScreens.isNotEmpty() -> "${node.subScreens.size} Sub-screen(s)"
            else -> "Screen"
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}

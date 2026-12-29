package ca.stefanm.ibus.annotations.screendoc

/**
 * Renders a [GraphSlice] as a Graphviz DOT `digraph` (`.dot`).
 *
 * Mirrors [MermaidRenderer]: `AllowsGoBack` and `AllowsGoRoot` render as node
 * badges by default and expand to dashed edges when `options.showAllEdges = true`.
 */
object GraphvizRenderer {

    fun render(
        slice: GraphSlice,
        options: ScreenDocRenderOptions = ScreenDocRenderOptions(),
    ): String = buildString {
        appendLine("// ${slice.title}")
        if (slice.description.isNotBlank()) {
            appendLine("// ${slice.description.replace('\n', ' ')}")
        }
        appendLine("digraph \"${escapeDot(slice.id)}\" {")
        appendLine("    rankdir=LR;")
        appendLine("    graph [fontname=\"Helvetica\", fontsize=12, label=\"${escapeDot(slice.title)}\", labelloc=t];")
        appendLine("    node  [shape=box, style=\"rounded,filled\", fontname=\"Helvetica\", fontsize=10, fillcolor=\"#1f3b5c\", color=\"#79b5dc\", fontcolor=\"#ffffff\"];")
        appendLine("    edge  [fontname=\"Helvetica\", fontsize=9, color=\"#4a6b8a\"];")
        appendLine()

        val screensByFqn = slice.screens.associateBy { it.fqn }

        // 0. External root menu node when this partition connects to/from the root screen
        slice.externalRoot?.let { extRoot ->
            val rootId = ScreenDocGraphBuilder.nodeId(extRoot.rootFqn)
            appendLine("    $rootId [label=\"${escapeDot(extRoot.rootName)}\\n(root menu)\", fillcolor=\"#2d5a27\", color=\"#9be58a\", penwidth=2.0];")
        }

        // 1. Documented screens & subscreen clusters
        for (screen in slice.screens) {
            val id = ScreenDocGraphBuilder.nodeId(screen.fqn)
            val label = formatScreenLabel(screen)
            val extraAttrs = when {
                screen.fqn == slice.rootScreenFqn -> ", fillcolor=\"#2d5a27\", color=\"#9be58a\", penwidth=2.0"
                screen.returnsResult -> ", fillcolor=\"#3a2d5c\", color=\"#c4a8f0\", peripheries=2"
                else -> ""
            }

            if (screen.subScreens.isEmpty()) {
                appendLine("    $id [label=\"$label\"$extraAttrs];")
            } else {
                appendLine("    subgraph cluster_$id {")
                appendLine("        label=\"${escapeDot(screen.screenName)}\";")
                appendLine("        style=\"rounded,dashed\";")
                appendLine("        color=\"#79b5dc\";")
                appendLine("        $id [label=\"$label\"$extraAttrs];")
                val declaredSubNames = screen.subScreens.map { it.name }.toSet()
                for (sub in screen.subScreens) {
                    val subId = ScreenDocGraphBuilder.subScreenNodeId(screen.fqn, sub.name)
                    val subLabel = formatSubScreenLabel(sub)
                    appendLine("        $subId [label=\"$subLabel\", shape=ellipse, fillcolor=\"#2e3d52\", color=\"#a0c4e2\"];")
                }
                for (opened in screen.opensSubScreens.distinct()) {
                    if (opened in declaredSubNames) {
                        val subId = ScreenDocGraphBuilder.subScreenNodeId(screen.fqn, opened)
                        appendLine("        $id -> $subId;")
                    }
                }
                for (sub in screen.subScreens) {
                    val fromId = ScreenDocGraphBuilder.subScreenNodeId(screen.fqn, sub.name)
                    for (target in sub.navigatesToSubscreens.distinct()) {
                        if (target in declaredSubNames) {
                            val toId = ScreenDocGraphBuilder.subScreenNodeId(screen.fqn, target)
                            appendLine("        $fromId -> $toId;")
                        }
                    }
                }
                appendLine("    }")
            }
        }

        // 2. External targets
        if (slice.externalTargets.isNotEmpty()) {
            appendLine()
            for ((fqn, target) in slice.externalTargets) {
                val id = ScreenDocGraphBuilder.nodeId(fqn)
                val tag = if (target.isDocumented) "other partition" else "undocumented"
                appendLine("    $id [label=\"${escapeDot(target.name)}\\n($tag)\", style=\"rounded,filled,dashed\", fillcolor=\"#3a3a3a\", color=\"#b0b0b0\", fontcolor=\"#e8e8e8\"];")
            }
        }

        // 3. Forward NavigateTo & SetParent edges (plus incoming edges from external root)
        appendLine()
        val incomingCallers = linkedMapOf<String, MutableList<String>>()
        slice.externalRoot?.let { extRoot ->
            val rootId = ScreenDocGraphBuilder.nodeId(extRoot.rootFqn)
            for (edge in extRoot.incomingEdges) {
                val toId = ScreenDocGraphBuilder.nodeId(edge.targetFqn)
                val edgeLabel = formatEdgeLabel(edge)
                if (edgeLabel != null) {
                    appendLine("    $rootId -> $toId [label=\"$edgeLabel\"];")
                } else {
                    appendLine("    $rootId -> $toId;")
                }
                incomingCallers.getOrPut(edge.targetFqn) { mutableListOf() }.add(extRoot.rootFqn)
            }
        }
        for (screen in slice.screens) {
            val fromId = ScreenDocGraphBuilder.nodeId(screen.fqn)
            for (edge in screen.navigatesTo) {
                val toId = ScreenDocGraphBuilder.nodeId(edge.targetFqn)
                val edgeLabel = formatEdgeLabel(edge)
                if (edgeLabel != null) {
                    appendLine("    $fromId -> $toId [label=\"$edgeLabel\"];")
                } else {
                    appendLine("    $fromId -> $toId;")
                }
                incomingCallers.getOrPut(edge.targetFqn) { mutableListOf() }.add(screen.fqn)
            }
            if (screen.setParentFqn != null) {
                val parentId = ScreenDocGraphBuilder.nodeId(screen.setParentFqn)
                appendLine("    $parentId -> $fromId [label=\"subscreen\"];")
                incomingCallers.getOrPut(screen.fqn) { mutableListOf() }.add(screen.setParentFqn)
            }
        }

        // 4. Optional explicit GoBack / GoRoot edges
        val rootId = slice.rootScreenFqn?.let { ScreenDocGraphBuilder.nodeId(it) }
        if (options.showAllEdges) {
            appendLine()
            appendLine("    // Explicit GoBack / GoRoot edges (screendoc.showAllEdges=true)")
            val validCallerFqns = screensByFqn.keys + listOfNotNull(slice.externalRoot?.rootFqn)
            for (screen in slice.screens) {
                val fromId = ScreenDocGraphBuilder.nodeId(screen.fqn)
                if (screen.allowsGoBack || screen.returnsResult) {
                    val callers = incomingCallers[screen.fqn].orEmpty().distinct()
                    val backLabel = formatReturnEdgeLabel(screen)
                    val edgeColor = if (screen.returnsResult) "#7a5ca8" else "#888888"
                    for (callerFqn in callers) {
                        if (callerFqn in validCallerFqns) {
                            val callerId = ScreenDocGraphBuilder.nodeId(callerFqn)
                            appendLine("    $fromId -> $callerId [label=\"$backLabel\", style=dashed, color=\"$edgeColor\", fontcolor=\"#555555\"];")
                        }
                    }
                }
                if (screen.allowsGoRoot && rootId != null && screen.fqn != slice.rootScreenFqn) {
                    appendLine("    $fromId -> $rootId [label=\"Root\", style=dotted, color=\"#888888\", fontcolor=\"#666666\"];")
                }
            }
        } else if (slice.externalRoot != null && slice.externalRoot.incomingEdges.isEmpty() && rootId != null) {
            for (screen in slice.screens) {
                if (screen.allowsGoRoot) {
                    val fromId = ScreenDocGraphBuilder.nodeId(screen.fqn)
                    appendLine("    $fromId -> $rootId [label=\"Root\", style=dotted, color=\"#888888\", fontcolor=\"#666666\"];")
                }
            }
        }

        appendLine("}")
    }

    private fun formatScreenLabel(screen: ScreenNode): String {
        val badges = buildList {
            for (param in screen.openParameters) {
                val mode = if (param.required) "requires" else "optional"
                val variants = if (param.parameterVariants.isNotEmpty()) {
                    ": ${param.parameterVariants.joinToString(" | ")}"
                } else ""
                add("[⊕ $mode ${param.parameterTypeName}$variants]")
            }
            if (screen.returnsResult) {
                val variants = if (screen.resultVariants.isNotEmpty()) {
                    ": ${screen.resultVariants.joinToString(" | ")}"
                } else ""
                add("[↩ returns ${screen.resultTypeName}$variants]")
            } else if (screen.allowsGoBack) {
                val extra = if (screen.goBackDescriptions.isNotEmpty()) {
                    ": ${screen.goBackDescriptions.joinToString(", ")}"
                } else ""
                add("[↩ Back$extra]")
            }
            if (screen.allowsGoRoot) {
                add("[⌂ Root]")
            }
        }
        val title = escapeDot(screen.screenName)
        return if (badges.isEmpty()) title else "$title\\n${escapeDot(badges.joinToString(" "))}"
    }

    private fun formatReturnEdgeLabel(screen: ScreenNode): String {
        if (screen.returnsResult) {
            val variants = if (screen.resultVariants.isNotEmpty()) {
                " (${screen.resultVariants.joinToString(" | ")})"
            } else ""
            return escapeDot("returns ${screen.resultTypeName}$variants")
        }
        return if (screen.goBackDescriptions.isEmpty()) {
            "Go Back"
        } else {
            escapeDot(screen.goBackDescriptions.joinToString(" / "))
        }
    }

    private fun formatSubScreenLabel(sub: SubScreenDef): String {
        val badges = buildList {
            if (sub.isDynamic) add("[dynamic]")
            if (sub.allowsCloseParent) add("[× Close parent]")
        }
        val title = escapeDot(sub.name)
        return if (badges.isEmpty()) title else "$title\\n${escapeDot(badges.joinToString(" "))}"
    }

    private fun formatEdgeLabel(edge: NavigateEdge): String? {
        val parts = listOf(edge.linkDescription, edge.targetDescription).filter { it.isNotBlank() }
        if (parts.isEmpty()) return null
        return escapeDot(parts.joinToString(" — "))
    }

    private fun escapeDot(text: String): String =
        text.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r\n", " ")
            .replace("\n", " ")
            .trim()
}

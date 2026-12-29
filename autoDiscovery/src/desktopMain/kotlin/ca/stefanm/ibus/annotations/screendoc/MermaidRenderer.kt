package ca.stefanm.ibus.annotations.screendoc

/**
 * Renders a [GraphSlice] as a Mermaid `flowchart LR` diagram (`.mmd`), ready to
 * embed directly in `e39-rpi-book` or GitHub Markdown.
 *
 * By default ([ScreenDocRenderOptions.showAllEdges] = `false`), `AllowsGoBack`
 * and `AllowsGoRoot` are rendered as compact badges on each screen node so the
 * diagram stays readable. Setting `showAllEdges = true` also emits explicit
 * dashed back/root edges.
 */
object MermaidRenderer {

    fun render(
        slice: GraphSlice,
        options: ScreenDocRenderOptions = ScreenDocRenderOptions(),
    ): String = buildString {
        appendLine("%% ${slice.title}")
        if (slice.description.isNotBlank()) {
            appendLine("%% ${slice.description.replace('\n', ' ')}")
        }
        appendLine("%% Mode: ${if (options.showAllEdges) "all edges" else "badges only (default)"}")
        appendLine("flowchart LR")

        // Class definitions for readable visual distinction
        appendLine("    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px")
        appendLine("    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px")
        appendLine("    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px")
        appendLine("    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2")
        appendLine("    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3")
        appendLine()

        val screensByFqn = slice.screens.associateBy { it.fqn }

        // 0. Emit external root menu node when this partition connects to/from the root screen
        slice.externalRoot?.let { extRoot ->
            val rootId = ScreenDocGraphBuilder.nodeId(extRoot.rootFqn)
            appendLine("    $rootId[\"${escapeMermaid(extRoot.rootName)}<br/><i>(root menu)</i>\"]:::rootScreen")
        }

        // 1. Emit documented screens (and subscreen subgraphs)
        for (screen in slice.screens) {
            val id = ScreenDocGraphBuilder.nodeId(screen.fqn)
            val label = formatScreenLabel(screen)
            val styleClass = when {
                screen.fqn == slice.rootScreenFqn -> "rootScreen"
                screen.returnsResult -> "resultScreen"
                else -> "screen"
            }
            // Subroutine shape [[...]] visually distinguishes result-returning screens (pickers/sub-flows).
            val nodeDecl = if (screen.returnsResult) {
                "$id[[\"$label\"]]:::$styleClass"
            } else {
                "$id[\"$label\"]:::$styleClass"
            }

            if (screen.subScreens.isEmpty()) {
                appendLine("    $nodeDecl")
            } else {
                appendLine("    subgraph ${id}_group[\"${escapeMermaid(screen.screenName)}\"]")
                appendLine("        $nodeDecl")
                val declaredSubNames = screen.subScreens.map { it.name }.toSet()
                for (sub in screen.subScreens) {
                    val subId = ScreenDocGraphBuilder.subScreenNodeId(screen.fqn, sub.name)
                    val subLabel = formatSubScreenLabel(sub)
                    appendLine("        $subId([\"$subLabel\"]):::subScreen")
                }
                for (opened in screen.opensSubScreens.distinct()) {
                    if (opened in declaredSubNames) {
                        val subId = ScreenDocGraphBuilder.subScreenNodeId(screen.fqn, opened)
                        appendLine("        $id --> $subId")
                    }
                }
                for (sub in screen.subScreens) {
                    val fromId = ScreenDocGraphBuilder.subScreenNodeId(screen.fqn, sub.name)
                    for (target in sub.navigatesToSubscreens.distinct()) {
                        if (target in declaredSubNames) {
                            val toId = ScreenDocGraphBuilder.subScreenNodeId(screen.fqn, target)
                            appendLine("        $fromId --> $toId")
                        }
                    }
                }
                appendLine("    end")
            }
        }

        // 2. Emit external targets referenced by screens in this slice
        if (slice.externalTargets.isNotEmpty()) {
            appendLine()
            for ((fqn, target) in slice.externalTargets) {
                val id = ScreenDocGraphBuilder.nodeId(fqn)
                val tag = if (target.isDocumented) "other partition" else "undocumented"
                appendLine("    $id[\"${escapeMermaid(target.name)}<br/><i>($tag)</i>\"]:::external")
            }
        }

        // 3. Emit forward NavigateTo & SetParent edges (plus incoming edges from external root)
        appendLine()
        val incomingCallers = linkedMapOf<String, MutableList<String>>()
        slice.externalRoot?.let { extRoot ->
            val rootId = ScreenDocGraphBuilder.nodeId(extRoot.rootFqn)
            for (edge in extRoot.incomingEdges) {
                val toId = ScreenDocGraphBuilder.nodeId(edge.targetFqn)
                val edgeLabel = formatEdgeLabel(edge)
                if (edgeLabel != null) {
                    appendLine("    $rootId -->|\"$edgeLabel\"| $toId")
                } else {
                    appendLine("    $rootId --> $toId")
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
                    appendLine("    $fromId -->|\"$edgeLabel\"| $toId")
                } else {
                    appendLine("    $fromId --> $toId")
                }
                incomingCallers.getOrPut(edge.targetFqn) { mutableListOf() }.add(screen.fqn)
            }
            if (screen.setParentFqn != null) {
                val parentId = ScreenDocGraphBuilder.nodeId(screen.setParentFqn)
                appendLine("    $parentId -->|\"subscreen\"| $fromId")
                incomingCallers.getOrPut(screen.fqn) { mutableListOf() }.add(screen.setParentFqn)
            }
        }

        // 4. Optional explicit dashed AllowsGoBack & AllowsGoRoot edges
        // (When externalRoot has no forward edges into this slice, emit its GoRoot arrows even in default mode so root isn't disconnected.)
        val rootId = slice.rootScreenFqn?.let { ScreenDocGraphBuilder.nodeId(it) }
        if (options.showAllEdges) {
            appendLine()
            appendLine("    %% Explicit GoBack / GoRoot edges (screendoc.showAllEdges=true)")
            val validCallerFqns = screensByFqn.keys + listOfNotNull(slice.externalRoot?.rootFqn)
            for (screen in slice.screens) {
                val fromId = ScreenDocGraphBuilder.nodeId(screen.fqn)
                if (screen.allowsGoBack || screen.returnsResult) {
                    val callers = incomingCallers[screen.fqn].orEmpty().distinct()
                    val backLabel = formatReturnEdgeLabel(screen)
                    for (callerFqn in callers) {
                        if (callerFqn in validCallerFqns) {
                            val callerId = ScreenDocGraphBuilder.nodeId(callerFqn)
                            appendLine("    $fromId -. \"$backLabel\" .-> $callerId")
                        }
                    }
                }
                if (screen.allowsGoRoot && rootId != null && screen.fqn != slice.rootScreenFqn) {
                    appendLine("    $fromId -. \"Root\" .-> $rootId")
                }
            }
        } else if (slice.externalRoot != null && slice.externalRoot.incomingEdges.isEmpty() && rootId != null) {
            for (screen in slice.screens) {
                if (screen.allowsGoRoot) {
                    val fromId = ScreenDocGraphBuilder.nodeId(screen.fqn)
                    appendLine("    $fromId -. \"Root\" .-> $rootId")
                }
            }
        }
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
        val title = escapeMermaid(screen.screenName)
        return if (badges.isEmpty()) {
            title
        } else {
            "$title<br/>${escapeMermaid(badges.joinToString(" "))}"
        }
    }

    private fun formatReturnEdgeLabel(screen: ScreenNode): String {
        if (screen.returnsResult) {
            val variants = if (screen.resultVariants.isNotEmpty()) {
                " (${screen.resultVariants.joinToString(" | ")})"
            } else ""
            return escapeMermaid("returns ${screen.resultTypeName}$variants")
        }
        return if (screen.goBackDescriptions.isEmpty()) {
            "Go Back"
        } else {
            escapeMermaid(screen.goBackDescriptions.joinToString(" / "))
        }
    }

    private fun formatSubScreenLabel(sub: SubScreenDef): String {
        val badges = buildList {
            if (sub.isDynamic) add("[dynamic]")
            if (sub.allowsCloseParent) add("[× Close parent]")
        }
        val title = escapeMermaid(sub.name)
        return if (badges.isEmpty()) title else "$title<br/>${escapeMermaid(badges.joinToString(" "))}"
    }

    private fun formatEdgeLabel(edge: NavigateEdge): String? {
        val parts = listOf(edge.linkDescription, edge.targetDescription).filter { it.isNotBlank() }
        if (parts.isEmpty()) return null
        return escapeMermaid(parts.joinToString(" — "))
    }

    private fun escapeMermaid(text: String): String =
        text.replace("\"", "&quot;")
            .replace("\r\n", " ")
            .replace("\n", " ")
            .trim()
}

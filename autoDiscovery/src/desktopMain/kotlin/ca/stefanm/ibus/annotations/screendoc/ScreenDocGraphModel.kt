package ca.stefanm.ibus.annotations.screendoc

/**
 * Frontend-agnostic intermediate model for `@ScreenDoc` navigation graphs.
 *
 * Intentionally has zero dependencies on `javax.annotation.processing.*`, KSP,
 * or reflection so that the kapt (#105), KSP (#103), and runtime (#104)
 * frontends can all populate [ScreenDocInput] and reuse [ScreenDocGraphBuilder]
 * and the Mermaid / Graphviz / Validation renderers unchanged.
 */

data class PartitionDef(
    /** Canonical FQN of the partition annotation class (e.g. `...MapScreenDocPartition`). */
    val annotationFqn: String,
    /** Human-readable partition name from `@ScreenDoc.GraphPartition(partitionName = ...)`. */
    val name: String,
    val description: String,
    /** FQNs of other `@ScreenDoc.GraphPartition` meta-annotations applied to this annotation class. */
    val parentPartitionFqns: Set<String> = emptySet(),
)

data class NavigateEdge(
    val targetFqn: String,
    val linkDescription: String = "",
    val targetDescription: String = "",
)

data class SubScreenDef(
    val name: String,
    val paneDescription: String,
    val isDynamic: Boolean = false,
    val allowsCloseParent: Boolean = false,
    val navigatesToSubscreens: List<String> = emptyList(),
)

data class OpenParameterDef(
    val parameterTypeFqn: String,
    val parameterTypeName: String,
    val reason: String = "",
    val required: Boolean = true,
    /** Concrete subclass names if the parameter type is a sealed class / sealed interface. */
    val parameterVariants: List<String> = emptyList(),
)

data class ScreenNode(
    val fqn: String,
    val simpleName: String,
    val screenName: String,
    val description: String,
    val navigatesTo: List<NavigateEdge> = emptyList(),
    val allowsGoBack: Boolean = false,
    val goBackDescriptions: List<String> = emptyList(),
    val allowsGoRoot: Boolean = false,
    val opensSubScreens: List<String> = emptyList(),
    val subScreens: List<SubScreenDef> = emptyList(),
    /** FQNs of `@ScreenDoc.GraphPartition`-annotated meta-annotations applied directly on this screen. */
    val directPartitionFqns: Set<String> = emptySet(),
    /** Optional parent screen FQN declared via `@ScreenDoc.SubScreen.SetParent`. */
    val setParentFqn: String? = null,
    /** Canonical FQN of `R` in `NavigationNode<R>`, or `null` when `R` is `Nothing` / `Void`. */
    val resultTypeFqn: String? = null,
    /** Short display name of `R` (e.g. `PoiSelectionResult` or `ContactPickerScreen.Result`). */
    val resultTypeName: String? = null,
    /** Concrete subclass names if `R` is a sealed class / sealed interface. */
    val resultVariants: List<String> = emptyList(),
    /** Open parameters declared via `@ScreenDoc.RequiresParameters` / `@ScreenDoc.OptionalParameters`. */
    val openParameters: List<OpenParameterDef> = emptyList(),
) {
    val returnsResult: Boolean get() = resultTypeName != null
    val requiresParameters: Boolean get() = openParameters.any { it.required }
    val acceptsOptionalParameters: Boolean get() = openParameters.any { !it.required }
    val canOpenWithoutParameters: Boolean get() = !requiresParameters
}

data class ScreenDocInput(
    val screens: List<ScreenNode>,
    val partitions: List<PartitionDef> = emptyList(),
    /** All concrete `NavigationNode` subclasses discovered in compilation (for undocumented-screen checks). */
    val allNavigationNodeFqns: Set<String> = emptySet(),
    /** Optional explicit root screen FQN; inferred (preferring `BMWMainMenu` / `EmptyMenu`) if null. */
    val rootScreenFqn: String? = null,
)

data class ScreenDocRenderOptions(
    /**
     * When `false` (default), `AllowsGoBack` and `AllowsGoRoot` are rendered as compact
     * badges on each node so the diagram isn't cluttered with reverse/root arrows.
     * When `true`, explicit dashed `AllowsGoBack` and `AllowsGoRoot` edges are also emitted.
     */
    val showAllEdges: Boolean = false,
)

data class ExternalTarget(
    val name: String,
    val isDocumented: Boolean,
)

/**
 * Context for rendering the global root screen (e.g. `BMWMainMenu`) on a partition slice
 * that doesn't directly belong to the root screen's own partition, whenever the root
 * screen links forward into this slice or a screen in this slice declares `@AllowsGoRoot`.
 */
data class RootEntryContext(
    val rootFqn: String,
    val rootName: String,
    val incomingEdges: List<NavigateEdge>,
    val hasGoRootScreens: Boolean,
)

data class GraphSlice(
    val id: String,
    val title: String,
    val description: String,
    val rootScreenFqn: String?,
    /** Screens belonging directly (or transitively via partition hierarchy) to this slice. */
    val screens: List<ScreenNode>,
    /**
     * Outgoing targets referenced by [screens] that live outside this slice
     * (either documented screens in another partition, or undocumented `NavigationNode`s).
     */
    val externalTargets: Map<String, ExternalTarget>,
    /**
     * Non-null when the global root screen lives outside [screens] yet links into this slice
     * or receives `@AllowsGoRoot` jumps from it.
     */
    val externalRoot: RootEntryContext? = null,
)

data class ValidationReport(
    val totalNavigationNodes: Int,
    val documentedScreenCount: Int,
    val resultReturningScreenCount: Int,
    val subScreenCount: Int,
    val partitionCount: Int,
    val undocumentedNavigationNodes: List<String>,
    val deadEndScreens: List<ScreenNode>,
    val unreachableScreens: List<ScreenNode>,
    val resultScreensMissingAllowsGoBack: List<ScreenNode>,
    val brokenNavigateTargets: List<Pair<ScreenNode, NavigateEdge>>,
    val brokenSubScreenRefs: List<Pair<ScreenNode, String>>,
    val unreferencedSubScreens: List<Pair<ScreenNode, String>>,
    val duplicateScreenNames: Map<String, List<String>>,
    val requiredParameterScreenCount: Int = 0,
    val optionalParameterScreenCount: Int = 0,
)

/**
 * Runtime diff comparing screens registered in `NavigationModule.provideAllNodes`
 * against declared `@AutoDiscover` / `@ScreenDoc` screens (#104).
 */
data class ScreenRegistrationDiff(
    /** FQNs of screens registered in `NavigationModule.ALL_NODES`. */
    val registeredScreens: List<String>,
    /** FQNs of `@AutoDiscover` / `@ScreenDoc` screens missing from `NavigationModule.provideAllNodes`. */
    val declaredButUnregistered: List<String>,
    /** FQNs of screens in `NavigationModule.provideAllNodes` missing `@ScreenDoc`. */
    val registeredButUndocumented: List<String>,
)

data class BuiltScreenDocGraph(
    val fullGraph: GraphSlice,
    val partitionGraphs: List<GraphSlice>,
    val validation: ValidationReport,
)

object ScreenDocGraphBuilder {

    fun build(input: ScreenDocInput): BuiltScreenDocGraph {
        val sortedScreens = input.screens.sortedBy { it.fqn }
        val screensByFqn = sortedScreens.associateBy { it.fqn }
        val partitionsByFqn = input.partitions.associateBy { it.annotationFqn }

        val rootFqn = resolveRootFqn(input.rootScreenFqn, sortedScreens)

        // Transitive partition closure: if partition A is annotated with @B,
        // any screen in A is also a member of B (e.g. Map -> allPartitions).
        val effectivePartitionsByScreen: Map<String, Set<String>> = sortedScreens.associate { screen ->
            val visited = linkedSetOf<String>()
            val queue = ArrayDeque<String>()
            screen.directPartitionFqns.forEach { if (it in partitionsByFqn) queue.add(it) }
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                if (visited.add(cur)) {
                    partitionsByFqn[cur]?.parentPartitionFqns?.forEach { parent ->
                        if (parent in partitionsByFqn && parent !in visited) queue.add(parent)
                    }
                }
            }
            screen.fqn to visited
        }

        val fullGraph = buildSlice(
            id = "all-screens",
            title = "All Screens",
            description = "Complete navigation graph across all @ScreenDoc-annotated screens",
            globalRootFqn = rootFqn,
            memberScreens = sortedScreens,
            allScreensByFqn = screensByFqn,
        )

        val partitionGraphs = input.partitions
            .sortedBy { it.name.lowercase() }
            .mapNotNull { partition ->
                val members = sortedScreens.filter { screen ->
                    partition.annotationFqn in (effectivePartitionsByScreen[screen.fqn] ?: emptySet())
                }
                if (members.isEmpty()) return@mapNotNull null
                buildSlice(
                    id = "partition-${slugify(partition.name)}",
                    title = "Partition: ${partition.name}",
                    description = partition.description,
                    globalRootFqn = rootFqn,
                    memberScreens = members,
                    allScreensByFqn = screensByFqn,
                )
            }

        val validation = validate(input, sortedScreens, screensByFqn, rootFqn)

        return BuiltScreenDocGraph(
            fullGraph = fullGraph,
            partitionGraphs = partitionGraphs,
            validation = validation,
        )
    }

    private fun buildSlice(
        id: String,
        title: String,
        description: String,
        globalRootFqn: String?,
        memberScreens: List<ScreenNode>,
        allScreensByFqn: Map<String, ScreenNode>,
    ): GraphSlice {
        val memberFqns = memberScreens.map { it.fqn }.toSet()
        val externalTargets = linkedMapOf<String, ExternalTarget>()
        for (screen in memberScreens) {
            for (edge in screen.navigatesTo) {
                if (edge.targetFqn !in memberFqns) {
                    val doc = allScreensByFqn[edge.targetFqn]
                    externalTargets[edge.targetFqn] = ExternalTarget(
                        name = doc?.screenName ?: edge.targetFqn.substringAfterLast('.'),
                        isDocumented = doc != null,
                    )
                }
            }
            val parentFqn = screen.setParentFqn
            if (parentFqn != null && parentFqn !in memberFqns) {
                val doc = allScreensByFqn[parentFqn]
                externalTargets[parentFqn] = ExternalTarget(
                    name = doc?.screenName ?: parentFqn.substringAfterLast('.'),
                    isDocumented = doc != null,
                )
            }
        }

        val rootInSlice = globalRootFqn != null && globalRootFqn in memberFqns
        val externalRoot = if (!rootInSlice && globalRootFqn != null) {
            val rootScreen = allScreensByFqn[globalRootFqn]
            if (rootScreen != null) {
                val incomingFromRoot = rootScreen.navigatesTo.filter { it.targetFqn in memberFqns }
                val hasGoRoot = memberScreens.any { it.allowsGoRoot }
                if (incomingFromRoot.isNotEmpty() || hasGoRoot) {
                    externalTargets.remove(globalRootFqn)
                    RootEntryContext(
                        rootFqn = globalRootFqn,
                        rootName = rootScreen.screenName,
                        incomingEdges = incomingFromRoot,
                        hasGoRootScreens = hasGoRoot,
                    )
                } else null
            } else null
        } else null

        val effectiveRootFqn = when {
            rootInSlice -> globalRootFqn
            externalRoot != null -> externalRoot.rootFqn
            else -> null
        }

        return GraphSlice(
            id = id,
            title = title,
            description = description,
            rootScreenFqn = effectiveRootFqn,
            screens = memberScreens,
            externalTargets = externalTargets.toSortedMap(),
            externalRoot = externalRoot,
        )
    }

    private fun resolveRootFqn(explicit: String?, screens: List<ScreenNode>): String? {
        if (explicit != null && screens.any { it.fqn == explicit }) return explicit
        return screens.firstOrNull { it.simpleName == "BMWMainMenu" }?.fqn
            ?: screens.firstOrNull { it.simpleName == "EmptyMenu" }?.fqn
            ?: screens.firstOrNull()?.fqn
    }

    private fun validate(
        input: ScreenDocInput,
        sortedScreens: List<ScreenNode>,
        screensByFqn: Map<String, ScreenNode>,
        rootFqn: String?,
    ): ValidationReport {
        val undocumented = input.allNavigationNodeFqns
            .filter { it !in screensByFqn }
            .sorted()

        val deadEnds = sortedScreens.filter { s ->
            s.navigatesTo.isEmpty() && !s.allowsGoBack && !s.allowsGoRoot && !s.returnsResult && s.setParentFqn == null
        }

        val resultMissingBack = sortedScreens.filter { s ->
            s.returnsResult && !s.allowsGoBack
        }

        // BFS from root along NavigateTo + reverse SetParent edges
        val reachable = mutableSetOf<String>()
        if (rootFqn != null) {
            val childrenByParent = sortedScreens
                .filter { it.setParentFqn != null }
                .groupBy { it.setParentFqn!! }
            val queue = ArrayDeque<String>()
            queue.add(rootFqn)
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                if (!reachable.add(cur)) continue
                val node = screensByFqn[cur] ?: continue
                node.navigatesTo.forEach { edge ->
                    if (edge.targetFqn in screensByFqn && edge.targetFqn !in reachable) {
                        queue.add(edge.targetFqn)
                    }
                }
                childrenByParent[cur]?.forEach { child ->
                    if (child.fqn !in reachable) queue.add(child.fqn)
                }
            }
        }
        val unreachable = if (rootFqn == null) {
            emptyList()
        } else {
            sortedScreens.filter { it.fqn !in reachable }
        }

        val brokenTargets = buildList {
            for (s in sortedScreens) {
                for (edge in s.navigatesTo) {
                    if (edge.targetFqn !in screensByFqn) {
                        add(s to edge)
                    }
                }
            }
        }

        val brokenSubScreens = buildList {
            for (s in sortedScreens) {
                val declared = s.subScreens.map { it.name }.toSet()
                for (opened in s.opensSubScreens) {
                    if (opened !in declared) add(s to opened)
                }
                for (sub in s.subScreens) {
                    for (target in sub.navigatesToSubscreens) {
                        if (target !in declared) add(s to "${sub.name} -> $target")
                    }
                }
            }
        }

        val unreferencedSubScreens = buildList {
            for (s in sortedScreens) {
                val referenced = buildSet {
                    addAll(s.opensSubScreens)
                    s.subScreens.forEach { addAll(it.navigatesToSubscreens) }
                }
                for (sub in s.subScreens) {
                    if (sub.name !in referenced) add(s to sub.name)
                }
            }
        }

        val duplicates = sortedScreens
            .groupBy { it.screenName }
            .filterValues { it.size > 1 }
            .mapValues { (_, nodes) -> nodes.map { it.fqn } }
            .toSortedMap()

        return ValidationReport(
            totalNavigationNodes = maxOf(input.allNavigationNodeFqns.size, sortedScreens.size),
            documentedScreenCount = sortedScreens.size,
            resultReturningScreenCount = sortedScreens.count { it.returnsResult },
            subScreenCount = sortedScreens.sumOf { it.subScreens.size },
            partitionCount = input.partitions.size,
            undocumentedNavigationNodes = undocumented,
            deadEndScreens = deadEnds,
            unreachableScreens = unreachable,
            resultScreensMissingAllowsGoBack = resultMissingBack,
            brokenNavigateTargets = brokenTargets,
            brokenSubScreenRefs = brokenSubScreens,
            unreferencedSubScreens = unreferencedSubScreens,
            duplicateScreenNames = duplicates,
            requiredParameterScreenCount = sortedScreens.count { it.requiresParameters },
            optionalParameterScreenCount = sortedScreens.count { it.acceptsOptionalParameters && !it.requiresParameters },
        )
    }

    internal fun slugify(text: String): String =
        text.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifEmpty { "unnamed" }

    internal fun nodeId(fqn: String): String =
        "n_" + fqn.replace(Regex("[^A-Za-z0-9_]"), "_")

    internal fun subScreenNodeId(screenFqn: String, subName: String): String =
        nodeId(screenFqn) + "__sub_" + subName.replace(Regex("[^A-Za-z0-9_]"), "_")
}

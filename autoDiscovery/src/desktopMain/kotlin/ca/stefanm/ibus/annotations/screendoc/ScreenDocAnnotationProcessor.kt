package ca.stefanm.ibus.annotations.screendoc

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import java.io.File
import javax.annotation.processing.AbstractProcessor
import javax.annotation.processing.RoundEnvironment
import javax.lang.model.SourceVersion
import javax.lang.model.element.AnnotationMirror
import javax.lang.model.element.AnnotationValue
import javax.lang.model.element.Element
import javax.lang.model.element.ElementKind
import javax.lang.model.element.ExecutableElement
import javax.lang.model.element.Modifier
import javax.lang.model.element.NestingKind
import javax.lang.model.element.TypeElement
import javax.lang.model.type.DeclaredType
import javax.lang.model.type.TypeMirror
import javax.tools.Diagnostic

/**
 * Kapt annotation processor for `@ScreenDoc` (#105).
 *
 * Reads `@ScreenDoc`, `@ScreenDoc.SubScreen`, `@ScreenDoc.GraphPartition` meta-annotations,
 * and concrete `NavigationNode` classes via `javax.lang.model` [AnnotationMirror]s (which
 * avoids kapt's `MirroredTypeException` on `KClass<*>` parameters), feeds the shared
 * [ScreenDocGraphBuilder], and writes Mermaid (`.mmd`), Graphviz (`.dot`), and `report.md`
 * files once processing finishes.
 *
 * Supported kapt options:
 * - `screendoc.outputDir`: directory to write `.mmd`, `.dot`, and `report.md` files into.
 * - `screendoc.showAllEdges`: `"true"` to also draw explicit dashed `AllowsGoBack` /
 *   `AllowsGoRoot` edges (default `"false"`, which renders them as compact node badges).
 */
class ScreenDocAnnotationProcessor : AbstractProcessor() {

    companion object {
        const val OPTION_OUTPUT_DIR = "screendoc.outputDir"
        const val OPTION_SHOW_ALL_EDGES = "screendoc.showAllEdges"

        private const val NAVIGATION_NODE_FQN = "ca.stefanm.ibus.gui.menu.navigator.NavigationNode"
        private val GENERIC_PARAM_NAMES = setOf("Params", "Parameters", "OpenParameters", "ScreenParameters", "OpenMode", "Request", "Level")

        private val SCREEN_DOC_FQN = ScreenDoc::class.java.canonicalName
        private val AUTO_DISCOVER_FQN = AutoDiscover::class.java.canonicalName
        private val GRAPH_PARTITION_FQN = ScreenDoc.GraphPartition::class.java.canonicalName
        private val ALLOWS_GO_BACK_FQN = ScreenDoc.AllowsGoBack::class.java.canonicalName
        private val ALLOWS_GO_ROOT_FQN = ScreenDoc.AllowsGoRoot::class.java.canonicalName
        private val REQUIRES_PARAMETERS_FQN = ScreenDoc.RequiresParameters::class.java.canonicalName
        private val OPTIONAL_PARAMETERS_FQN = ScreenDoc.OptionalParameters::class.java.canonicalName
        private val OPENS_SUBSCREEN_FQN = ScreenDoc.OpensSubScreen::class.java.canonicalName
        private val SUBSCREEN_FQN = ScreenDoc.SubScreen::class.java.canonicalName
        private val ALLOWS_CLOSE_PARENT_FQN = ScreenDoc.SubScreen.AllowsCloseParent::class.java.canonicalName
        private val NAV_TO_SUBSCREEN_FQN = ScreenDoc.SubScreen.NavigateToSubscreen::class.java.canonicalName
        private val SET_PARENT_FQN = ScreenDoc.SubScreen.SetParent::class.java.canonicalName
    }

    private val discoveredScreens = linkedMapOf<String, ScreenNode>()
    private val discoveredPartitions = linkedMapOf<String, PartitionDef>()
    private val discoveredNavigationNodes = linkedSetOf<String>()

    override fun getSupportedAnnotationTypes(): MutableSet<String> = mutableSetOf(
        SCREEN_DOC_FQN,
        GRAPH_PARTITION_FQN,
        "$GRAPH_PARTITION_FQN.Container",
        ALLOWS_GO_BACK_FQN,
        "$ALLOWS_GO_BACK_FQN.Container",
        ALLOWS_GO_ROOT_FQN,
        REQUIRES_PARAMETERS_FQN,
        "$REQUIRES_PARAMETERS_FQN.Container",
        OPTIONAL_PARAMETERS_FQN,
        "$OPTIONAL_PARAMETERS_FQN.Container",
        OPENS_SUBSCREEN_FQN,
        "$OPENS_SUBSCREEN_FQN.Container",
        SUBSCREEN_FQN,
        "$SUBSCREEN_FQN.Container",
        ALLOWS_CLOSE_PARENT_FQN,
        NAV_TO_SUBSCREEN_FQN,
        "$NAV_TO_SUBSCREEN_FQN.Container",
        SET_PARENT_FQN,
    )

    override fun getSupportedOptions(): MutableSet<String> = mutableSetOf(
        OPTION_OUTPUT_DIR,
        OPTION_SHOW_ALL_EDGES,
    )

    override fun getSupportedSourceVersion(): SourceVersion = SourceVersion.latest()

    override fun process(
        annotations: MutableSet<out TypeElement>,
        env: RoundEnvironment,
    ): Boolean {
        if (!env.processingOver()) {
            collectPartitions(env)
            collectScreens(env)
            collectNavigationNodes(env)
        } else if (discoveredScreens.isNotEmpty()) {
            emitOutputs()
        }
        // Return false so no other processor is prevented from seeing these annotations.
        return false
    }

    // --- Collection pass (AnnotationMirror-based, zero MirroredTypeException) ---

    private fun collectPartitions(env: RoundEnvironment) {
        val candidates = linkedSetOf<TypeElement>()
        env.getElementsAnnotatedWith(ScreenDoc.GraphPartition::class.java)
            .filterIsInstance<TypeElement>()
            .forEach { candidates += it }
        // Also check repeatable container if an annotation class carries multiple @GraphPartition annotations
        processingEnv.elementUtils.getTypeElement("$GRAPH_PARTITION_FQN.Container")?.let { containerEl ->
            env.getElementsAnnotatedWith(containerEl)
                .filterIsInstance<TypeElement>()
                .forEach { candidates += it }
        }

        for (typeEl in candidates) {
            val fqn = typeEl.qualifiedName.toString()
            val partitionMirrors = findAnnotations(typeEl, GRAPH_PARTITION_FQN)
            val primary = partitionMirrors.firstOrNull() ?: continue
            val name = primary.stringArg("partitionName")
            val desc = primary.stringArg("description")

            // Any other meta-annotation on this annotation class that itself carries @GraphPartition
            val parentFqns = typeEl.annotationMirrors
                .mapNotNull { it.annotationType.asElement() as? TypeElement }
                .filter { meta ->
                    val metaFqn = meta.qualifiedName.toString()
                    metaFqn != fqn && findAnnotations(meta, GRAPH_PARTITION_FQN).isNotEmpty()
                }
                .map { it.qualifiedName.toString() }
                .toSet()

            discoveredPartitions[fqn] = PartitionDef(
                annotationFqn = fqn,
                name = name,
                description = desc,
                parentPartitionFqns = parentFqns,
            )
        }
    }

    private fun collectScreens(env: RoundEnvironment) {
        for (element in env.getElementsAnnotatedWith(ScreenDoc::class.java)) {
            val typeEl = element as? TypeElement ?: continue
            val fqn = typeEl.qualifiedName.toString()
            val screenDocMirror = findAnnotations(typeEl, SCREEN_DOC_FQN).firstOrNull() ?: continue

            val screenName = screenDocMirror.stringArg("screenName")
            val description = screenDocMirror.stringArg("description")

            val navigatesTo = screenDocMirror.annotationListArg("navigatesTo").mapNotNull { navMirror ->
                val targetFqn = navMirror.classFqnArg("targetClass") ?: return@mapNotNull null
                NavigateEdge(
                    targetFqn = targetFqn,
                    linkDescription = navMirror.stringArg("linkDescription"),
                    targetDescription = navMirror.stringArg("targetDescription"),
                )
            }

            val goBackMirrors = findAnnotations(typeEl, ALLOWS_GO_BACK_FQN)
            val allowsGoBack = goBackMirrors.isNotEmpty()
            val goBackDescriptions = goBackMirrors.flatMap { mirror ->
                mirror.annotationListArg("extraEdgeDescriptions")
                    .map { it.stringArg("description") }
                    .filter { it.isNotBlank() }
            }

            val allowsGoRoot = findAnnotations(typeEl, ALLOWS_GO_ROOT_FQN).isNotEmpty()

            val opensSubScreens = findAnnotations(typeEl, OPENS_SUBSCREEN_FQN)
                .map { it.stringArg("subscreenName") }
                .filter { it.isNotBlank() }

            val subScreens = typeEl.enclosedElements
                .filterIsInstance<ExecutableElement>()
                .flatMap { fn ->
                    val allowsCloseParent = findAnnotations(fn, ALLOWS_CLOSE_PARENT_FQN).isNotEmpty()
                    val navTargets = findAnnotations(fn, NAV_TO_SUBSCREEN_FQN)
                        .map { it.stringArg("screenName") }
                        .filter { it.isNotBlank() }
                    findAnnotations(fn, SUBSCREEN_FQN).map { subMirror ->
                        SubScreenDef(
                            name = subMirror.stringArg("screenName"),
                            paneDescription = subMirror.stringArg("paneDescription"),
                            isDynamic = subMirror.booleanArg("isDynamic"),
                            allowsCloseParent = allowsCloseParent,
                            navigatesToSubscreens = navTargets,
                        )
                    }
                }

            val directPartitions = typeEl.annotationMirrors
                .mapNotNull { it.annotationType.asElement() as? TypeElement }
                .filter { meta -> findAnnotations(meta, GRAPH_PARTITION_FQN).isNotEmpty() }
                .map { it.qualifiedName.toString() }
                .toSet()

            val setParentFqn = findAnnotations(typeEl, SET_PARENT_FQN)
                .firstOrNull()
                ?.classFqnArg("subscreenHolder")

            val resultInfo = extractNavigationResultInfo(typeEl, env)
            val openParameters = extractOpenParameters(typeEl, env)

            discoveredScreens[fqn] = ScreenNode(
                fqn = fqn,
                simpleName = typeEl.simpleName.toString(),
                screenName = screenName,
                description = description,
                navigatesTo = navigatesTo,
                allowsGoBack = allowsGoBack,
                goBackDescriptions = goBackDescriptions,
                allowsGoRoot = allowsGoRoot,
                opensSubScreens = opensSubScreens,
                subScreens = subScreens,
                directPartitionFqns = directPartitions,
                setParentFqn = setParentFqn,
                resultTypeFqn = resultInfo?.fqn,
                resultTypeName = resultInfo?.displayName,
                resultVariants = resultInfo?.variants.orEmpty(),
                openParameters = openParameters,
            )
        }
    }

    private data class NavigationResultInfo(
        val fqn: String,
        val displayName: String,
        val variants: List<String>,
    )

    /**
     * Walks the supertype hierarchy of [typeEl] to find `NavigationNode<R>` and extracts
     * `R` (ignoring `Nothing` / `java.lang.Void`) plus any concrete nested or sealed variants.
     */
    private fun extractNavigationResultInfo(
        typeEl: TypeElement,
        env: RoundEnvironment,
    ): NavigationResultInfo? {
        val navDeclared = findNavigationNodeSuperType(typeEl) ?: return null
        val arg = navDeclared.typeArguments.firstOrNull() as? DeclaredType ?: return null
        val resultEl = arg.asElement() as? TypeElement ?: return null
        val fqn = resultEl.qualifiedName.toString()
        if (fqn == "java.lang.Void" || fqn == "kotlin.Nothing" || fqn == "java.lang.Object") {
            return null
        }

        val simple = resultEl.simpleName.toString()
        val enclosing = resultEl.enclosingElement as? TypeElement
        val displayName = if (simple == "Result" && enclosing != null) {
            "${enclosing.simpleName}.$simple"
        } else {
            simple
        }

        val variants = collectConcreteSubtypes(resultEl, env)
        return NavigationResultInfo(fqn = fqn, displayName = displayName, variants = variants)
    }

    private fun extractOpenParameters(
        typeEl: TypeElement,
        env: RoundEnvironment,
    ): List<OpenParameterDef> {
        fun parse(mirror: AnnotationMirror, required: Boolean): OpenParameterDef? {
            val paramEl = mirror.classTypeElementArg("parameterType") ?: return null
            val paramFqn = paramEl.qualifiedName.toString()
            val simple = paramEl.simpleName.toString()
            val enclosing = paramEl.enclosingElement as? TypeElement
            val displayName = if (enclosing != null && simple in GENERIC_PARAM_NAMES) {
                "${enclosing.simpleName}.$simple"
            } else {
                simple
            }
            return OpenParameterDef(
                parameterTypeFqn = paramFqn,
                parameterTypeName = displayName,
                reason = mirror.stringArg("reason"),
                required = required,
                parameterVariants = collectConcreteSubtypes(paramEl, env),
            )
        }

        val requiredParams = findAnnotations(typeEl, REQUIRES_PARAMETERS_FQN)
            .mapNotNull { parse(it, required = true) }
        val optionalParams = findAnnotations(typeEl, OPTIONAL_PARAMETERS_FQN)
            .mapNotNull { parse(it, required = false) }
        return requiredParams + optionalParams
    }

    private fun findNavigationNodeSuperType(typeEl: TypeElement): DeclaredType? {
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<DeclaredType>()
        (typeEl.asType() as? DeclaredType)?.let { queue.add(it) }

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val el = current.asElement() as? TypeElement ?: continue
            val fqn = el.qualifiedName.toString()
            if (!visited.add(fqn)) continue
            if (fqn == NAVIGATION_NODE_FQN) return current

            for (sup in processingEnv.typeUtils.directSupertypes(current)) {
                if (sup is DeclaredType) queue.add(sup)
            }
        }
        return null
    }

    private fun collectConcreteSubtypes(resultEl: TypeElement, env: RoundEnvironment): List<String> {
        val targetErasure = processingEnv.typeUtils.erasure(resultEl.asType())
        val resultFqn = resultEl.qualifiedName.toString()
        val found = linkedSetOf<String>()
        val seenFqns = mutableSetOf<String>()

        fun consider(candidate: TypeElement) {
            val fqn = candidate.qualifiedName.toString()
            if (!seenFqns.add(fqn)) return
            if (candidate.simpleName.toString() == "Companion") return

            val erasure = processingEnv.typeUtils.erasure(candidate.asType())
            val isSubtype = fqn != resultFqn && processingEnv.typeUtils.isAssignable(erasure, targetErasure)
            if (isSubtype && candidate.kind == ElementKind.CLASS && Modifier.ABSTRACT !in candidate.modifiers) {
                found += candidate.simpleName.toString()
            }

            // Recurse into nested sealed hierarchies (e.g. VideoPlayerScreenResult -> ParameterError -> ...)
            candidate.enclosedElements.filterIsInstance<TypeElement>().forEach(::consider)
            runCatching {
                candidate.permittedSubclasses
                    .filterIsInstance<DeclaredType>()
                    .mapNotNull { it.asElement() as? TypeElement }
                    .forEach(::consider)
            }
        }

        consider(resultEl)

        // Also catch top-level sealed subclasses in the same package
        val pkg = processingEnv.elementUtils.getPackageOf(resultEl)?.qualifiedName?.toString()
        if (pkg != null) {
            for (root in env.rootElements.filterIsInstance<TypeElement>()) {
                if (processingEnv.elementUtils.getPackageOf(root)?.qualifiedName?.toString() == pkg) {
                    val erasure = processingEnv.typeUtils.erasure(root.asType())
                    if (root.qualifiedName.toString() != resultFqn &&
                        processingEnv.typeUtils.isAssignable(erasure, targetErasure)
                    ) {
                        consider(root)
                    }
                }
            }
        }

        return found.sorted()
    }

    private fun collectNavigationNodes(env: RoundEnvironment) {
        val navNodeType = processingEnv.elementUtils.getTypeElement(NAVIGATION_NODE_FQN) ?: return
        val navNodeErasure = processingEnv.typeUtils.erasure(navNodeType.asType())

        fun visit(el: Element) {
            if (el is TypeElement && el.kind == ElementKind.CLASS) {
                if (Modifier.ABSTRACT !in el.modifiers) {
                    val erasure = processingEnv.typeUtils.erasure(el.asType())
                    val fqn = el.qualifiedName.toString()
                    if (fqn != NAVIGATION_NODE_FQN &&
                        processingEnv.typeUtils.isAssignable(erasure, navNodeErasure)
                    ) {
                        discoveredNavigationNodes += fqn
                        // Enforce @AutoDiscover on every public concrete NavigationNode so it
                        // enters AutoDiscoveredNodesRegistry and is verified against NavigationModule.provideAllNodes.
                        // (Private test-fixture classes compile to package-private in kapt stubs and are excluded.)
                        if (Modifier.PUBLIC in el.modifiers &&
                            el.nestingKind != NestingKind.ANONYMOUS &&
                            el.nestingKind != NestingKind.LOCAL &&
                            findAnnotations(el, AUTO_DISCOVER_FQN).isEmpty()
                        ) {
                            processingEnv.messager.printMessage(
                                Diagnostic.Kind.ERROR,
                                "Concrete NavigationNode '$fqn' must be annotated with @AutoDiscover " +
                                    "(so it is included in AutoDiscoveredNodesRegistry and verified against NavigationModule.provideAllNodes).",
                                el,
                            )
                        }
                    }
                }
                el.enclosedElements.forEach(::visit)
            }
        }

        env.rootElements.forEach(::visit)
    }

    // --- Emission ---

    private fun emitOutputs() {
        val outDir = resolveOutputDir() ?: run {
            processingEnv.messager.printMessage(
                Diagnostic.Kind.WARNING,
                "ScreenDocAnnotationProcessor: no output directory available (set -A$OPTION_OUTPUT_DIR=...)"
            )
            return
        }
        outDir.mkdirs()

        val showAllEdges = processingEnv.options[OPTION_SHOW_ALL_EDGES]
            ?.equals("true", ignoreCase = true) == true
        val options = ScreenDocRenderOptions(showAllEdges = showAllEdges)

        val built = ScreenDocGraphBuilder.build(
            ScreenDocInput(
                screens = discoveredScreens.values.toList(),
                partitions = discoveredPartitions.values.toList(),
                allNavigationNodeFqns = discoveredNavigationNodes,
            )
        )

        val allSlices = listOf(built.fullGraph) + built.partitionGraphs
        for (slice in allSlices) {
            File(outDir, "${slice.id}.mmd").writeText(MermaidRenderer.render(slice, options))
            File(outDir, "${slice.id}.dot").writeText(GraphvizRenderer.render(slice, options))
        }
        File(outDir, "report.md").writeText(ValidationReportRenderer.render(built))

        processingEnv.messager.printMessage(
            Diagnostic.Kind.NOTE,
            "ScreenDoc: wrote ${allSlices.size} Mermaid (.mmd) + Graphviz (.dot) graph(s) and report.md " +
                "(showAllEdges=$showAllEdges) to ${outDir.absolutePath}"
        )
    }

    private fun resolveOutputDir(): File? {
        processingEnv.options[OPTION_OUTPUT_DIR]?.takeIf { it.isNotBlank() }?.let { return File(it) }
        val kaptGen = processingEnv.options["kapt.kotlin.generated"]?.takeIf { it.isNotBlank() } ?: return null
        return File(kaptGen).parentFile?.resolve("screendoc")
    }

    // --- AnnotationMirror helpers ---

    private fun findAnnotations(element: Element, canonicalName: String): List<AnnotationMirror> {
        val containerName = "$canonicalName.Container"
        val out = mutableListOf<AnnotationMirror>()
        for (mirror in element.annotationMirrors) {
            val typeEl = mirror.annotationType.asElement() as? TypeElement ?: continue
            val name = typeEl.qualifiedName.toString()
            when (name) {
                canonicalName -> out += mirror
                containerName -> out += mirror.annotationListArg("value")
            }
        }
        return out
    }

    private fun AnnotationMirror.rawArg(name: String): AnnotationValue? {
        val values = processingEnv.elementUtils.getElementValuesWithDefaults(this)
        return values.entries.firstOrNull { it.key.simpleName.toString() == name }?.value
    }

    private fun AnnotationMirror.stringArg(name: String): String =
        rawArg(name)?.value as? String ?: ""

    private fun AnnotationMirror.booleanArg(name: String): Boolean =
        rawArg(name)?.value as? Boolean ?: false

    private fun AnnotationMirror.classTypeElementArg(name: String): TypeElement? {
        val tm = rawArg(name)?.value as? TypeMirror ?: return null
        val declared = tm as? DeclaredType ?: return null
        return declared.asElement() as? TypeElement
    }

    private fun AnnotationMirror.classFqnArg(name: String): String? =
        classTypeElementArg(name)?.qualifiedName?.toString()

    @Suppress("UNCHECKED_CAST")
    private fun AnnotationMirror.annotationListArg(name: String): List<AnnotationMirror> {
        val list = rawArg(name)?.value as? List<AnnotationValue> ?: return emptyList()
        return list.mapNotNull { it.value as? AnnotationMirror }
    }
}

package ca.stefanm.ibus.gui.docs

import ca.stefanm.ibus.annotations.screendoc.BuiltScreenDocGraph
import ca.stefanm.ibus.annotations.screendoc.NavigateEdge
import ca.stefanm.ibus.annotations.screendoc.OpenParameterDef
import ca.stefanm.ibus.annotations.screendoc.PartitionDef
import ca.stefanm.ibus.annotations.screendoc.ScreenDocGraphBuilder
import ca.stefanm.ibus.annotations.screendoc.ScreenDocInput
import ca.stefanm.ibus.annotations.screendoc.ScreenNode
import ca.stefanm.ibus.annotations.screendoc.ScreenRegistrationDiff
import ca.stefanm.ibus.annotations.screendoc.SubScreenDef
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.menu.navigator.NavigationModule
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Provider
import kotlin.reflect.KClass
import kotlin.reflect.full.allSupertypes
import kotlin.reflect.full.declaredFunctions
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.findAnnotations
import kotlin.reflect.full.hasAnnotation
import kotlin.reflect.full.isSubclassOf
import kotlin.reflect.full.valueParameters

/**
 * Result of scanning compiled `NavigationNode` classes at runtime via `kotlin-reflect` (#104).
 */
data class RuntimeScreenDocScanResult(
    val graph: BuiltScreenDocGraph,
    val registrationDiff: ScreenRegistrationDiff,
)

/**
 * Runtime reflection frontend for `@ScreenDoc` (#104).
 *
 * Inspects the live `Set<NavigationNode<*>>` registered in [NavigationModule.ALL_NODES]
 * together with `AutoDiscoveredNodesRegistry` using `kotlin-reflect` (`KClass` /
 * `findAnnotations`), populates the shared [ScreenDocInput], builds [BuiltScreenDocGraph]
 * via [ScreenDocGraphBuilder], and computes a [ScreenRegistrationDiff] catching screens
 * annotated with `@AutoDiscover` / `@ScreenDoc` that were forgotten in
 * `NavigationModule.provideAllNodes`.
 */
@ApplicationScope
class ScreenDocReflectionScanner @Inject constructor(
    @param:Named(NavigationModule.ALL_NODES)
    private val registeredNodesProvider: Provider<Set<NavigationNode<*>>>,
) {
    /**
     * Scans all screens registered in `Navigator` plus all `@AutoDiscover` classes in
     * [AutoDiscoveredNodesRegistry].
     */
    fun scanLive(
        rootScreenFqn: String? = null,
    ): RuntimeScreenDocScanResult {
        val registeredClasses: Set<Class<out NavigationNode<*>>> = registeredNodesProvider.get()
            .map { it.thisClass }
            .toSet()

        @Suppress("UNCHECKED_CAST")
        val autoDiscoveredClasses: Set<Class<out NavigationNode<*>>> =
            AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses()
                .filter { NavigationNode::class.java.isAssignableFrom(it) }
                .map { it as Class<out NavigationNode<*>> }
                .toSet()

        return scanClasses(
            registeredClasses = registeredClasses,
            autoDiscoveredClasses = autoDiscoveredClasses,
            rootScreenFqn = rootScreenFqn,
        )
    }

    companion object {
        private val GENERIC_PARAM_NAMES = setOf(
            "Params",
            "Parameters",
            "OpenParameters",
            "ScreenParameters",
            "OpenMode",
            "Request",
            "Level",
        )

        /**
         * Reflects on [NavigationModule.provideAllNodes] parameter types to determine the exact
         * set of `NavigationNode` classes registered in `Navigator.kt` without instantiating
         * Dagger or HMI platform services (used by headless CLI / Gradle tasks and tests).
         */
        @Suppress("UNCHECKED_CAST")
        fun extractRegisteredClassesFromNavigationModule(): Set<Class<out NavigationNode<*>>> {
            val provideFn = NavigationModule::class.declaredFunctions
                .firstOrNull { it.name == "provideAllNodes" }
                ?: error("NavigationModule.provideAllNodes not found")
            return provideFn.valueParameters
                .mapNotNull { (it.type.classifier as? KClass<*>)?.java }
                .filter { NavigationNode::class.java.isAssignableFrom(it) }
                .map { it as Class<out NavigationNode<*>> }
                .toSet()
        }

        /**
         * Returns all concrete `NavigationNode` classes recorded in [AutoDiscoveredNodesRegistry].
         */
        @Suppress("UNCHECKED_CAST")
        fun loadAutoDiscoveredClasses(): Set<Class<out NavigationNode<*>>> =
            AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses()
                .filter { NavigationNode::class.java.isAssignableFrom(it) }
                .map { it as Class<out NavigationNode<*>> }
                .toSet()

        /**
         * Scans compiled classes using [extractRegisteredClassesFromNavigationModule] and
         * [loadAutoDiscoveredClasses] — zero Dagger/HMI bootstrap required.
         */
        fun scanCompiledModule(
            rootScreenFqn: String? = null,
        ): RuntimeScreenDocScanResult = scanClasses(
            registeredClasses = extractRegisteredClassesFromNavigationModule(),
            autoDiscoveredClasses = loadAutoDiscoveredClasses(),
            rootScreenFqn = rootScreenFqn,
        )

        /**
         * Pure reflection entry point for tests and CLI tools (e.g. Commit 6's
         * `./gradlew generateScreenDocGraphsRuntime` task).
         */
        fun scanClasses(
            registeredClasses: Collection<Class<out NavigationNode<*>>>,
            autoDiscoveredClasses: Collection<Class<out NavigationNode<*>>> = emptyList(),
            extraCandidateClasses: Collection<Class<*>> = emptyList(),
            rootScreenFqn: String? = null,
        ): RuntimeScreenDocScanResult {
            val registeredFqns = registeredClasses
                .mapNotNull { it.kotlin.qualifiedName ?: it.canonicalName }
                .toSet()

            val autoDiscoveredFqns = autoDiscoveredClasses
                .mapNotNull { it.kotlin.qualifiedName ?: it.canonicalName }
                .toSet()

            val allCandidates = linkedMapOf<String, KClass<*>>()
            fun registerCandidate(clazz: Class<*>) {
                val kClass = clazz.kotlin
                val fqn = kClass.qualifiedName ?: clazz.canonicalName ?: return
                allCandidates.putIfAbsent(fqn, kClass)
            }
            registeredClasses.forEach(::registerCandidate)
            autoDiscoveredClasses.forEach(::registerCandidate)
            extraCandidateClasses.forEach(::registerCandidate)

            val partitionsByFqn = linkedMapOf<String, PartitionDef>()
            val screens = mutableListOf<ScreenNode>()
            val allNavNodeFqns = linkedSetOf<String>()

            for ((fqn, kClass) in allCandidates) {
                val isConcreteNavNode = !kClass.isAbstract &&
                    NavigationNode::class.java.isAssignableFrom(kClass.java)
                if (isConcreteNavNode) {
                    allNavNodeFqns += fqn
                }

                val screenDoc = kClass.findAnnotation<ScreenDoc>() ?: continue
                screens += extractScreenNode(
                    fqn = fqn,
                    kClass = kClass,
                    screenDoc = screenDoc,
                    partitionsByFqn = partitionsByFqn,
                )
            }

            val input = ScreenDocInput(
                screens = screens,
                partitions = partitionsByFqn.values.toList(),
                allNavigationNodeFqns = allNavNodeFqns,
                rootScreenFqn = rootScreenFqn,
            )
            val built = ScreenDocGraphBuilder.build(input)

            val documentedFqns = screens.map { it.fqn }.toSet()
            val declaredFqns = autoDiscoveredFqns + documentedFqns
            val diff = ScreenRegistrationDiff(
                registeredScreens = registeredFqns.sorted(),
                declaredButUnregistered = (declaredFqns - registeredFqns).sorted(),
                registeredButUndocumented = (registeredFqns - documentedFqns).sorted(),
            )

            return RuntimeScreenDocScanResult(
                graph = built,
                registrationDiff = diff,
            )
        }

        private fun extractScreenNode(
            fqn: String,
            kClass: KClass<*>,
            screenDoc: ScreenDoc,
            partitionsByFqn: MutableMap<String, PartitionDef>,
        ): ScreenNode {
            val navigatesTo = screenDoc.navigatesTo.mapNotNull { nav ->
                val targetFqn = nav.targetClass.qualifiedName ?: nav.targetClass.java.canonicalName ?: return@mapNotNull null
                NavigateEdge(
                    targetFqn = targetFqn,
                    linkDescription = nav.linkDescription,
                    targetDescription = nav.targetDescription,
                )
            }

            val goBackAnnotations = kClass.findAnnotations<ScreenDoc.AllowsGoBack>()
            val allowsGoBack = goBackAnnotations.isNotEmpty()
            val goBackDescriptions = goBackAnnotations
                .flatMap { ann -> ann.extraEdgeDescriptions.map { it.description } }
                .filter { it.isNotBlank() }

            val allowsGoRoot = kClass.hasAnnotation<ScreenDoc.AllowsGoRoot>()

            val opensSubScreens = kClass.findAnnotations<ScreenDoc.OpensSubScreen>()
                .map { it.subscreenName }
                .filter { it.isNotBlank() }

            val subScreens = extractSubScreens(kClass)

            val directPartitionFqns = collectDirectAndTransitivePartitions(kClass, partitionsByFqn)

            val setParentFqn = kClass.findAnnotation<ScreenDoc.SubScreen.SetParent>()
                ?.subscreenHolder
                ?.let { it.qualifiedName ?: it.java.canonicalName }

            val resultInfo = extractNavigationResultInfo(kClass)
            val openParameters = extractOpenParameters(kClass)

            return ScreenNode(
                fqn = fqn,
                simpleName = kClass.simpleName ?: kClass.java.simpleName,
                screenName = screenDoc.screenName,
                description = screenDoc.description,
                navigatesTo = navigatesTo,
                allowsGoBack = allowsGoBack,
                goBackDescriptions = goBackDescriptions,
                allowsGoRoot = allowsGoRoot,
                opensSubScreens = opensSubScreens,
                subScreens = subScreens,
                directPartitionFqns = directPartitionFqns,
                setParentFqn = setParentFqn,
                resultTypeFqn = resultInfo?.fqn,
                resultTypeName = resultInfo?.displayName,
                resultVariants = resultInfo?.variants.orEmpty(),
                openParameters = openParameters,
            )
        }

        private fun extractSubScreens(kClass: KClass<*>): List<SubScreenDef> {
            val functions = runCatching { kClass.declaredFunctions }.getOrDefault(emptyList())
            return functions.flatMap { fn ->
                val subAnnotations = runCatching { fn.findAnnotations<ScreenDoc.SubScreen>() }.getOrDefault(emptyList())
                if (subAnnotations.isEmpty()) return@flatMap emptyList()

                val allowsCloseParent = runCatching {
                    fn.hasAnnotation<ScreenDoc.SubScreen.AllowsCloseParent>()
                }.getOrDefault(false)
                val navTargets = runCatching {
                    fn.findAnnotations<ScreenDoc.SubScreen.NavigateToSubscreen>()
                        .map { it.screenName }
                        .filter { it.isNotBlank() }
                }.getOrDefault(emptyList())

                subAnnotations.map { sub ->
                    SubScreenDef(
                        name = sub.screenName,
                        paneDescription = sub.paneDescription,
                        isDynamic = sub.isDynamic,
                        allowsCloseParent = allowsCloseParent,
                        navigatesToSubscreens = navTargets,
                    )
                }
            }
        }

        private fun collectDirectAndTransitivePartitions(
            kClass: KClass<*>,
            partitionsByFqn: MutableMap<String, PartitionDef>,
        ): Set<String> {
            val direct = linkedSetOf<String>()
            for (ann in kClass.annotations) {
                val annClass = ann.annotationClass
                if (isPartitionAnnotation(annClass)) {
                    val annFqn = annClass.qualifiedName ?: annClass.java.canonicalName ?: continue
                    direct += annFqn
                    collectPartitionDefRecursive(annClass, partitionsByFqn)
                }
            }
            return direct
        }

        private fun isPartitionAnnotation(annClass: KClass<out Annotation>): Boolean {
            val pkg = annClass.java.name
            if (pkg.startsWith("java.lang.annotation.") || pkg.startsWith("kotlin.")) return false
            return annClass.findAnnotations<ScreenDoc.GraphPartition>().isNotEmpty()
        }

        private fun collectPartitionDefRecursive(
            annClass: KClass<out Annotation>,
            partitionsByFqn: MutableMap<String, PartitionDef>,
        ) {
            val fqn = annClass.qualifiedName ?: annClass.java.canonicalName ?: return
            if (fqn in partitionsByFqn) return

            val primary = annClass.findAnnotations<ScreenDoc.GraphPartition>().firstOrNull() ?: return
            val parentFqns = linkedSetOf<String>()
            for (meta in annClass.annotations) {
                val metaClass = meta.annotationClass
                val metaFqn = metaClass.qualifiedName ?: metaClass.java.canonicalName ?: continue
                if (metaFqn != fqn && isPartitionAnnotation(metaClass)) {
                    parentFqns += metaFqn
                }
            }

            partitionsByFqn[fqn] = PartitionDef(
                annotationFqn = fqn,
                name = primary.partitionName,
                description = primary.description,
                parentPartitionFqns = parentFqns,
            )

            for (meta in annClass.annotations) {
                val metaClass = meta.annotationClass
                val metaFqn = metaClass.qualifiedName ?: metaClass.java.canonicalName ?: continue
                if (metaFqn != fqn && isPartitionAnnotation(metaClass)) {
                    collectPartitionDefRecursive(metaClass, partitionsByFqn)
                }
            }
        }

        private data class NavigationResultInfo(
            val fqn: String,
            val displayName: String,
            val variants: List<String>,
        )

        private fun extractNavigationResultInfo(kClass: KClass<*>): NavigationResultInfo? {
            val navSupertype = runCatching {
                kClass.allSupertypes.firstOrNull { it.classifier == NavigationNode::class }
            }.getOrNull() ?: return null

            val resultClassifier = navSupertype.arguments.firstOrNull()?.type?.classifier as? KClass<*> ?: return null
            val fqn = resultClassifier.qualifiedName ?: resultClassifier.java.canonicalName ?: return null
            if (fqn == "kotlin.Nothing" || fqn == "java.lang.Void" || fqn == "kotlin.Any" || fqn == "java.lang.Object") {
                return null
            }

            val simple = resultClassifier.simpleName ?: resultClassifier.java.simpleName
            val enclosing = resultClassifier.java.enclosingClass?.simpleName
            val displayName = if (simple == "Result" && enclosing != null) {
                "$enclosing.$simple"
            } else {
                simple
            }

            return NavigationResultInfo(
                fqn = fqn,
                displayName = displayName,
                variants = collectConcreteSubtypes(resultClassifier),
            )
        }

        private fun extractOpenParameters(kClass: KClass<*>): List<OpenParameterDef> {
            fun toDef(paramClass: KClass<*>, reason: String, required: Boolean): OpenParameterDef {
                val fqn = paramClass.qualifiedName ?: paramClass.java.canonicalName ?: paramClass.java.name
                val simple = paramClass.simpleName ?: paramClass.java.simpleName
                val enclosing = paramClass.java.enclosingClass?.simpleName
                val displayName = if (enclosing != null && simple in GENERIC_PARAM_NAMES) {
                    "$enclosing.$simple"
                } else {
                    simple
                }
                return OpenParameterDef(
                    parameterTypeFqn = fqn,
                    parameterTypeName = displayName,
                    reason = reason,
                    required = required,
                    parameterVariants = collectConcreteSubtypes(paramClass),
                )
            }

            val requiredParams = kClass.findAnnotations<ScreenDoc.RequiresParameters>()
                .map { toDef(it.parameterType, it.reason, required = true) }
            val optionalParams = kClass.findAnnotations<ScreenDoc.OptionalParameters>()
                .map { toDef(it.parameterType, it.reason, required = false) }
            return requiredParams + optionalParams
        }

        private fun collectConcreteSubtypes(rootClass: KClass<*>): List<String> {
            val found = linkedSetOf<String>()
            val visited = mutableSetOf<KClass<*>>()

            fun visit(candidate: KClass<*>) {
                if (!visited.add(candidate)) return
                if (candidate.isCompanion) return

                val isStrictSubtype = candidate != rootClass &&
                    runCatching { candidate.isSubclassOf(rootClass) }.getOrDefault(false)
                if (isStrictSubtype && !candidate.isAbstract && !candidate.java.isInterface) {
                    (candidate.simpleName ?: candidate.java.simpleName)?.let { found += it }
                }

                runCatching { candidate.sealedSubclasses }.getOrDefault(emptyList()).forEach(::visit)
                runCatching { candidate.nestedClasses }.getOrDefault(emptyList()).forEach(::visit)
            }

            visit(rootClass)
            return found.sorted()
        }
    }
}

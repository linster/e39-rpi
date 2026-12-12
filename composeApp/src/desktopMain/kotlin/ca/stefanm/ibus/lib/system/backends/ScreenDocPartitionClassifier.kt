package ca.stefanm.ibus.lib.system.backends

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import java.util.concurrent.ConcurrentHashMap

/**
 * Classifies HMI `NavigationNode` classes by inspecting their `@ScreenDoc.GraphPartition`
 * meta-annotation hierarchy (`ScreenDocGraphPartitions.kt`), avoiding manual screen lists
 * that can drift as screens are added (linster/e39-rpi-yocto#59).
 *
 * - Any screen in the `"PIM"` partition (including `"Mail"`, `"Calendar"`, `"Contacts"`,
 *   and PIM Accounts) requires [OnDemandBackend.PIM].
 * - Any screen in the `"Navigation"` partition (including `"Map"`, `"POI"`, and
 *   `"Guidance"`) requires [OnDemandBackend.MAPS].
 */
object ScreenDocPartitionClassifier {

    const val PARTITION_PIM = "PIM"
    const val PARTITION_NAVIGATION = "Navigation"

    private val cache = ConcurrentHashMap<Class<*>, Set<String>>()

    /** Collect all `@ScreenDoc.GraphPartition(partitionName = ...)` values reachable from [nodeClass]. */
    fun partitionsOf(nodeClass: Class<*>): Set<String> = cache.computeIfAbsent(nodeClass) { clazz ->
        val found = LinkedHashSet<String>()
        val visited = HashSet<Class<out Annotation>>()
        val queue = ArrayDeque<Annotation>()
        clazz.annotations.forEach { queue.addLast(it) }

        while (queue.isNotEmpty()) {
            val ann = queue.removeFirst()
            if (ann is ScreenDoc.GraphPartition) {
                found.add(ann.partitionName)
                continue
            }
            val annClass = ann.annotationClass.java
            if (!visited.add(annClass)) continue
            // Skip standard java/kotlin meta-annotations to avoid pointless traversal.
            val pkg = annClass.name
            if (pkg.startsWith("java.lang.annotation.") || pkg.startsWith("kotlin.")) continue
            annClass.annotations.forEach { queue.addLast(it) }
        }
        found.toSet()
    }

    /** Which on-demand backend [nodeClass] requires, or `null` if neither PIM nor Maps is needed. */
    fun requiredBackendFor(nodeClass: Class<*>): OnDemandBackend? {
        val partitions = partitionsOf(nodeClass)
        return when {
            PARTITION_PIM in partitions -> OnDemandBackend.PIM
            PARTITION_NAVIGATION in partitions -> OnDemandBackend.MAPS
            else -> null
        }
    }
}

package ca.stefanm.ibus.gui.menu.navigator

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.gui.docs.SENSITIVE_SCREEN_PARTITION
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves all `@ScreenDoc.GraphPartition` names attached to a [NavigationNode] class,
 * walking meta-annotations transitively (e.g. `MailScreen` -> `Mail` -> `PIM` -> `Sensitive`,
 * `allPartitions`) with memoization and cycle protection.
 */
object ScreenPartitionResolver {

    private val cache = ConcurrentHashMap<Class<*>, Set<String>>()

    fun partitionsOf(nodeClass: Class<out NavigationNode<*>>): Set<String> =
        cache.computeIfAbsent(nodeClass) { resolve(it) }

    fun isInPartition(nodeClass: Class<out NavigationNode<*>>, partitionName: String): Boolean =
        partitionName in partitionsOf(nodeClass)

    fun isSensitive(nodeClass: Class<out NavigationNode<*>>): Boolean =
        isInPartition(nodeClass, SENSITIVE_SCREEN_PARTITION)

    private fun resolve(rootClass: Class<*>): Set<String> {
        val result = linkedSetOf<String>()
        val visited = hashSetOf<Class<*>>()
        val queue = ArrayDeque<Class<*>>()
        queue.addLast(rootClass)
        visited.add(rootClass)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (gp in current.getAnnotationsByType(ScreenDoc.GraphPartition::class.java)) {
                if (gp.partitionName.isNotBlank()) {
                    result += gp.partitionName
                }
            }
            for (annotation in current.annotations) {
                val annClass = annotation.annotationClass.java
                val pkg = annClass.packageName
                if (pkg == "java.lang.annotation" || pkg == "kotlin.annotation" || pkg == "kotlin") {
                    continue
                }
                if (visited.add(annClass)) {
                    queue.addLast(annClass)
                }
            }
        }
        return result
    }
}

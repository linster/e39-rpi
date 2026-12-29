package ca.stefanm.ibus.gui.docs

import ca.stefanm.ibus.annotations.screendoc.GraphvizRenderer
import ca.stefanm.ibus.annotations.screendoc.MermaidRenderer
import ca.stefanm.ibus.annotations.screendoc.ScreenDocRenderOptions
import ca.stefanm.ibus.annotations.screendoc.ValidationReportRenderer
import java.io.File

/**
 * Standalone JVM entry point invoked by `./gradlew generateScreenDocGraphsRuntime` (#104).
 *
 * Scans live compiled `@ScreenDoc` annotations using [ScreenDocReflectionScanner]
 * (comparing `NavigationModule.provideAllNodes` against `AutoDiscoveredNodesRegistry`)
 * and emits Mermaid (`.mmd`), Graphviz (`.dot`), and `report.md` into `build/screendoc-runtime/`.
 *
 * Supported CLI arguments:
 * - `--outputDir=<path>` (default: `build/screendoc-runtime`)
 * - `--showAllEdges=true|false` (default: `false`)
 */
object ScreenDocRuntimeGraphGenerator {

    @JvmStatic
    fun main(args: Array<String>) {
        val parsed = args.associate { arg ->
            val trimmed = arg.removePrefix("--")
            val idx = trimmed.indexOf('=')
            if (idx >= 0) trimmed.substring(0, idx) to trimmed.substring(idx + 1)
            else trimmed to "true"
        }

        val outputDir = File(parsed["outputDir"]?.takeIf { it.isNotBlank() } ?: "build/screendoc-runtime")
        val showAllEdges = parsed["showAllEdges"]?.equals("true", ignoreCase = true) == true

        val result = generate(outputDir = outputDir, showAllEdges = showAllEdges)
        val built = result.graph
        val diff = result.registrationDiff
        val totalSlices = 1 + built.partitionGraphs.size

        println(
            "ScreenDoc (runtime): wrote $totalSlices Mermaid (.mmd) + Graphviz (.dot) graph(s) " +
                "and report.md (showAllEdges=$showAllEdges) to ${outputDir.absolutePath}"
        )
        println(
            "  Screens documented: ${built.validation.documentedScreenCount} " +
                "(requiresParams=${built.validation.requiredParameterScreenCount}, " +
                "optionalParams=${built.validation.optionalParameterScreenCount}, " +
                "returnsResult=${built.validation.resultReturningScreenCount})"
        )
        println(
            "  Navigator registration diff: registered=${diff.registeredScreens.size}, " +
                "declaredButUnregistered=${diff.declaredButUnregistered.size}, " +
                "registeredButUndocumented=${diff.registeredButUndocumented.size}"
        )
        if (diff.declaredButUnregistered.isNotEmpty()) {
            println("  WARNING — Declared (@AutoDiscover/@ScreenDoc) but missing from NavigationModule.provideAllNodes:")
            diff.declaredButUnregistered.forEach { println("    - $it") }
        }
        if (diff.registeredButUndocumented.isNotEmpty()) {
            println("  WARNING — Registered in NavigationModule.provideAllNodes but missing @ScreenDoc:")
            diff.registeredButUndocumented.forEach { println("    - $it") }
        }
    }

    fun generate(
        outputDir: File,
        showAllEdges: Boolean = false,
    ): RuntimeScreenDocScanResult {
        val result = ScreenDocReflectionScanner.scanCompiledModule()
        val options = ScreenDocRenderOptions(showAllEdges = showAllEdges)

        outputDir.mkdirs()

        val allSlices = listOf(result.graph.fullGraph) + result.graph.partitionGraphs
        for (slice in allSlices) {
            File(outputDir, "${slice.id}.mmd").writeText(MermaidRenderer.render(slice, options))
            File(outputDir, "${slice.id}.dot").writeText(GraphvizRenderer.render(slice, options))
        }

        File(outputDir, "report.md").writeText(
            ValidationReportRenderer.render(result.graph, result.registrationDiff)
        )

        return result
    }
}

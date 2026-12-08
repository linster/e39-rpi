package ca.stefanm.ibus.annotations.screendoc

/**
 * Renders a Markdown summary & drift/lint report for [BuiltScreenDocGraph].
 */
object ValidationReportRenderer {

    fun render(built: BuiltScreenDocGraph): String = buildString {
        val v = built.validation
        appendLine("# ScreenDoc Navigation Graph Report")
        appendLine()
        appendLine("## Summary")
        appendLine()
        appendLine("| Metric | Count |")
        appendLine("|---|---:|")
        appendLine("| Total concrete `NavigationNode` classes | ${v.totalNavigationNodes} |")
        appendLine("| Documented with `@ScreenDoc` | ${v.documentedScreenCount} |")
        appendLine("| Result-returning screens (`NavigationNode<R>`) | ${v.resultReturningScreenCount} |")
        appendLine("| Undocumented `NavigationNode` classes | ${v.undocumentedNavigationNodes.size} |")
        appendLine("| `@ScreenDoc.SubScreen` panes | ${v.subScreenCount} |")
        appendLine("| `@ScreenDoc.GraphPartition` slices emitted | ${built.partitionGraphs.size} (of ${v.partitionCount} defined) |")
        appendLine("| Result-returning screens missing `@AllowsGoBack` | ${v.resultScreensMissingAllowsGoBack.size} |")
        appendLine("| Dead-end screens | ${v.deadEndScreens.size} |")
        appendLine("| Unreachable screens from root (`${built.fullGraph.rootScreenFqn?.substringAfterLast('.') ?: "none"}`) | ${v.unreachableScreens.size} |")
        appendLine("| `NavigateTo` targets missing `@ScreenDoc` | ${v.brokenNavigateTargets.size} |")
        appendLine("| Broken subscreen references | ${v.brokenSubScreenRefs.size} |")
        appendLine("| Unreferenced `@SubScreen` functions | ${v.unreferencedSubScreens.size} |")
        appendLine("| Duplicate `screenName` values | ${v.duplicateScreenNames.size} |")
        appendLine()

        appendLine("## Generated Graphs")
        appendLine()
        appendLine("- `${built.fullGraph.id}.mmd` / `${built.fullGraph.id}.dot` (${built.fullGraph.screens.size} screens)")
        for (p in built.partitionGraphs) {
            appendLine("- `${p.id}.mmd` / `${p.id}.dot` (${p.screens.size} screens) — ${p.description.replace('\n', ' ')}")
        }
        appendLine()

        val resultScreens = built.fullGraph.screens.filter { it.returnsResult }
        if (resultScreens.isNotEmpty()) {
            appendLine("## Result-Returning Screens (`NavigationNode<R>`)")
            appendLine()
            appendLine("| Screen | Return Type | Sealed Variants |")
            appendLine("|---|---|---|")
            for (s in resultScreens) {
                val variants = if (s.resultVariants.isEmpty()) "—" else s.resultVariants.joinToString(", ") { "`$it`" }
                appendLine("| `${s.screenName}` | `${s.resultTypeName}` | $variants |")
            }
            appendLine()
        }

        if (v.resultScreensMissingAllowsGoBack.isNotEmpty()) {
            appendLine("## Result-Returning Screens Missing `@ScreenDoc.AllowsGoBack`")
            appendLine()
            for (s in v.resultScreensMissingAllowsGoBack) {
                appendLine("- `${s.screenName}` (`NavigationNode<${s.resultTypeName}>`)")
            }
            appendLine()
        }

        if (v.brokenSubScreenRefs.isNotEmpty()) {
            appendLine("## Broken SubScreen References")
            appendLine()
            for ((screen, ref) in v.brokenSubScreenRefs) {
                appendLine("- `${screen.screenName}` (`${screen.fqn}`): references unknown subscreen `$ref`")
            }
            appendLine()
        }

        if (v.unreferencedSubScreens.isNotEmpty()) {
            appendLine("## Unreferenced `@ScreenDoc.SubScreen` Functions")
            appendLine()
            for ((screen, subName) in v.unreferencedSubScreens) {
                appendLine("- `${screen.screenName}` (`${screen.fqn}`): `$subName` is never opened via `@OpensSubScreen` or `@NavigateToSubscreen`")
            }
            appendLine()
        }

        if (v.brokenNavigateTargets.isNotEmpty()) {
            appendLine("## `NavigateTo` Targets Without `@ScreenDoc`")
            appendLine()
            for ((screen, edge) in v.brokenNavigateTargets) {
                appendLine("- `${screen.screenName}` -> `${edge.targetFqn}`")
            }
            appendLine()
        }

        if (v.deadEndScreens.isNotEmpty()) {
            appendLine("## Potential Dead-End Screens")
            appendLine()
            appendLine("Screens with no `navigatesTo`, no `@AllowsGoBack`, and no `@AllowsGoRoot`:")
            appendLine()
            for (s in v.deadEndScreens) {
                appendLine("- `${s.screenName}` (`${s.fqn}`)")
            }
            appendLine()
        }

        if (v.duplicateScreenNames.isNotEmpty()) {
            appendLine("## Duplicate `screenName` Values")
            appendLine()
            for ((name, fqns) in v.duplicateScreenNames) {
                appendLine("- `$name`: ${fqns.joinToString(", ") { "`$it`" }}")
            }
            appendLine()
        }

        if (v.undocumentedNavigationNodes.isNotEmpty()) {
            appendLine("## `NavigationNode` Classes Missing `@ScreenDoc` (${v.undocumentedNavigationNodes.size})")
            appendLine()
            for (fqn in v.undocumentedNavigationNodes) {
                appendLine("- `$fqn`")
            }
            appendLine()
        }

        if (v.unreachableScreens.isNotEmpty()) {
            appendLine("## Screens Unreachable From Root (${v.unreachableScreens.size})")
            appendLine()
            appendLine("Often means the parent menu's `@ScreenDoc(navigatesTo = [...])` hasn't been updated yet:")
            appendLine()
            for (s in v.unreachableScreens) {
                appendLine("- `${s.screenName}` (`${s.fqn}`)")
            }
            appendLine()
        }
    }
}

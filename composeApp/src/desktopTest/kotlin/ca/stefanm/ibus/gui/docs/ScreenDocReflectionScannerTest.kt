package ca.stefanm.ibus.gui.docs

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.annotations.screendoc.GraphvizRenderer
import ca.stefanm.ibus.annotations.screendoc.MermaidRenderer
import ca.stefanm.ibus.annotations.screendoc.ValidationReportRenderer
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextExplorerScreen
import ca.stefanm.ibus.gui.menu.BMWMainMenu
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenDocReflectionScannerTest {

    // --- Synthetic fixture partitions & screens ---

    @ScreenDoc.GraphPartition(
        partitionName = "RootTestPartition",
        description = "Top-level test partition",
    )
    private annotation class RootTestPartition

    @ScreenDoc.GraphPartition(
        partitionName = "ChildTestPartition",
        description = "Child test partition rolling up into RootTestPartition",
    )
    @RootTestPartition
    private annotation class ChildTestPartition

    private sealed interface FixtureParam {
        data class ById(val id: String) : FixtureParam
        data class ByPath(val path: String) : FixtureParam
    }

    private sealed interface FixturePickerResult {
        data class Selected(val value: String) : FixturePickerResult
        data object Cancelled : FixturePickerResult
    }

    @ScreenDoc(
        screenName = "FixtureRoot",
        description = "Synthetic root menu",
        navigatesTo = [
            ScreenDoc.NavigateTo(FixtureParameterizedScreen::class, linkDescription = "Open Detail"),
            ScreenDoc.NavigateTo(FixtureOptionalParamScreen::class, linkDescription = "Open Viewer"),
        ],
    )
    @ScreenDoc.AllowsGoRoot
    @RootTestPartition
    private class FixtureRoot : NavigationNode<Nothing> {
        override val thisClass = FixtureRoot::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @ScreenDoc(
        screenName = "FixtureParameterizedScreen",
        description = "Requires a sealed parameter and returns a sealed result",
    )
    @ScreenDoc.RequiresParameters(
        parameterType = FixtureParam::class,
        reason = "Needs target identifier or path to load content",
    )
    @ScreenDoc.AllowsGoBack([
        ScreenDoc.AllowsGoBack.Description("Selection complete"),
    ])
    @ScreenDoc.OpensSubScreen("infoPane")
    @ChildTestPartition
    private class FixtureParameterizedScreen : NavigationNode<FixturePickerResult> {
        override val thisClass = FixtureParameterizedScreen::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}

        @ScreenDoc.SubScreen(
            screenName = "infoPane",
            paneDescription = "Shows item metadata",
        )
        @ScreenDoc.SubScreen.AllowsCloseParent
        @ScreenDoc.SubScreen.NavigateToSubscreen("confirmPane")
        private fun showInfoPane() {}

        @ScreenDoc.SubScreen(
            screenName = "confirmPane",
            paneDescription = "Confirm action",
            isDynamic = true,
        )
        private fun showConfirmPane() {}
    }

    @ScreenDoc(
        screenName = "FixtureOptionalParamScreen",
        description = "Can open directly or with an optional nested Params",
    )
    @ScreenDoc.OptionalParameters(
        parameterType = FixtureOptionalParamScreen.Params::class,
        reason = "Pre-selects an item if supplied; opens picker otherwise",
    )
    @ScreenDoc.AllowsGoBack
    @ChildTestPartition
    private class FixtureOptionalParamScreen : NavigationNode<Nothing> {
        data class Params(val initialId: String)
        override val thisClass = FixtureOptionalParamScreen::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @ScreenDoc(
        screenName = "FixtureForgottenScreen",
        description = "Annotated with @AutoDiscover + @ScreenDoc but omitted from Navigator",
    )
    @ScreenDoc.AllowsGoBack
    @ChildTestPartition
    private class FixtureForgottenScreen : NavigationNode<Nothing> {
        override val thisClass = FixtureForgottenScreen::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    private class FixtureUndocumentedRegisteredScreen : NavigationNode<Nothing> {
        override val thisClass = FixtureUndocumentedRegisteredScreen::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @Test
    fun scansAllScreenDocAnnotationsParametersResultsPartitionsSubscreensAndRegistrationDiff() {
        val result = ScreenDocReflectionScanner.scanClasses(
            registeredClasses = listOf(
                FixtureRoot::class.java,
                FixtureParameterizedScreen::class.java,
                FixtureOptionalParamScreen::class.java,
                FixtureUndocumentedRegisteredScreen::class.java,
            ),
            autoDiscoveredClasses = listOf(
                FixtureRoot::class.java,
                FixtureParameterizedScreen::class.java,
                FixtureOptionalParamScreen::class.java,
                FixtureForgottenScreen::class.java,
            ),
            rootScreenFqn = FixtureRoot::class.qualifiedName,
        )

        val screensByName = result.graph.fullGraph.screens.associateBy { it.screenName }
        assertEquals(
            setOf("FixtureRoot", "FixtureParameterizedScreen", "FixtureOptionalParamScreen", "FixtureForgottenScreen"),
            screensByName.keys,
        )

        // 1. Root screen & forward edges
        val root = screensByName.getValue("FixtureRoot")
        assertTrue(root.allowsGoRoot)
        assertTrue(root.canOpenWithoutParameters)
        assertEquals(2, root.navigatesTo.size)
        assertEquals("Open Detail", root.navigatesTo[0].linkDescription)

        // 2. @RequiresParameters + sealed variants + NavigationNode<SealedResult> + @SubScreen
        val paramScreen = screensByName.getValue("FixtureParameterizedScreen")
        assertTrue(paramScreen.requiresParameters)
        assertFalse(paramScreen.canOpenWithoutParameters)
        assertEquals(1, paramScreen.openParameters.size)
        val reqParam = paramScreen.openParameters.single()
        assertEquals("FixtureParam", reqParam.parameterTypeName)
        assertEquals("Needs target identifier or path to load content", reqParam.reason)
        assertTrue(reqParam.required)
        assertEquals(listOf("ById", "ByPath"), reqParam.parameterVariants)

        assertTrue(paramScreen.returnsResult)
        assertEquals("FixturePickerResult", paramScreen.resultTypeName)
        assertEquals(listOf("Cancelled", "Selected"), paramScreen.resultVariants)
        assertTrue(paramScreen.allowsGoBack)
        assertEquals(listOf("Selection complete"), paramScreen.goBackDescriptions)
        assertEquals(listOf("infoPane"), paramScreen.opensSubScreens)
        assertEquals(2, paramScreen.subScreens.size)
        val infoPane = paramScreen.subScreens.first { it.name == "infoPane" }
        assertTrue(infoPane.allowsCloseParent)
        assertEquals(listOf("confirmPane"), infoPane.navigatesToSubscreens)
        val confirmPane = paramScreen.subScreens.first { it.name == "confirmPane" }
        assertTrue(confirmPane.isDynamic)

        // 3. @OptionalParameters (nested generic "Params" qualified with enclosing class name)
        val optScreen = screensByName.getValue("FixtureOptionalParamScreen")
        assertFalse(optScreen.requiresParameters)
        assertTrue(optScreen.acceptsOptionalParameters)
        assertTrue(optScreen.canOpenWithoutParameters)
        val optParam = optScreen.openParameters.single()
        assertEquals("FixtureOptionalParamScreen.Params", optParam.parameterTypeName)
        assertFalse(optParam.required)

        // 4. Transitive partition hierarchy: ChildTestPartition rolls up into RootTestPartition
        val partitionsById = result.graph.partitionGraphs.associateBy { it.id }
        val childSlice = partitionsById["partition-childtestpartition"]
        val rootSlice = partitionsById["partition-roottestpartition"]
        assertNotNull(childSlice)
        assertNotNull(rootSlice)
        assertEquals(3, childSlice!!.screens.size)
        assertEquals(4, rootSlice!!.screens.size)

        // 5. Navigator registration diff catches both forgotten & undocumented screens
        assertEquals(listOf(FixtureForgottenScreen::class.qualifiedName), result.registrationDiff.declaredButUnregistered)
        assertEquals(listOf(FixtureUndocumentedRegisteredScreen::class.qualifiedName), result.registrationDiff.registeredButUndocumented)
        assertEquals(4, result.registrationDiff.registeredScreens.size)

        // 6. All three shared renderers produce output cleanly with parameters + registration diff
        val mmd = MermaidRenderer.render(result.graph.fullGraph)
        assertTrue(mmd.contains("[⊕ requires FixtureParam: ById | ByPath]"))
        assertTrue(mmd.contains("[⊕ optional FixtureOptionalParamScreen.Params]"))

        val dot = GraphvizRenderer.render(result.graph.fullGraph)
        assertTrue(dot.contains("[⊕ requires FixtureParam: ById | ByPath]"))
        assertTrue(dot.contains("[⊕ optional FixtureOptionalParamScreen.Params]"))

        val report = ValidationReportRenderer.render(result.graph, result.registrationDiff)
        assertTrue(report.contains("## Parameterized Screens"))
        assertTrue(report.contains("## Navigator Registration Diff"))
        assertTrue(report.contains(FixtureForgottenScreen::class.qualifiedName!!))
        assertTrue(report.contains(FixtureUndocumentedRegisteredScreen::class.qualifiedName!!))
    }

    @Test
    fun liveAutoDiscoveredScreensScanCleanlyWithoutReflectionErrors() {
        @Suppress("UNCHECKED_CAST")
        val discovered = AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses()
            .filter { NavigationNode::class.java.isAssignableFrom(it) }
            .map { it as Class<out NavigationNode<*>> }

        assertTrue("Expected > 100 auto-discovered screens", discovered.size > 100)

        val result = ScreenDocReflectionScanner.scanClasses(
            registeredClasses = discovered,
            autoDiscoveredClasses = discovered,
        )

        assertTrue("Expected > 100 documented screens", result.graph.fullGraph.screens.size > 100)
        assertEquals(BMWMainMenu::class.qualifiedName, result.graph.fullGraph.rootScreenFqn)
        assertTrue(
            "HyperTextExplorerScreen should be present in live scan",
            result.graph.fullGraph.screens.any { it.fqn == HyperTextExplorerScreen::class.qualifiedName },
        )
        assertTrue("Expected multiple graph partitions", result.graph.partitionGraphs.size >= 15)
    }

    @Test
    fun runtimeGraphGeneratorWritesMmdDotAndReportWithRegistrationDiff() {
        val outDir = java.nio.file.Files.createTempDirectory("screendoc-runtime-test").toFile()
        try {
            val result = ScreenDocRuntimeGraphGenerator.generate(outputDir = outDir, showAllEdges = false)

            assertTrue("Expected > 100 registered screens in NavigationModule", result.registrationDiff.registeredScreens.size > 100)
            assertEquals(
                "All @AutoDiscover screens must be registered in NavigationModule.provideAllNodes",
                emptyList<String>(),
                result.registrationDiff.declaredButUnregistered,
            )
            assertEquals(
                "All registered NavigationModule screens must have @ScreenDoc",
                emptyList<String>(),
                result.registrationDiff.registeredButUndocumented,
            )
            assertTrue(
                "Expected annotated required-parameter screens to be discovered",
                result.graph.validation.requiredParameterScreenCount >= 20,
            )
            assertTrue(
                "Expected annotated optional-parameter screens to be discovered",
                result.graph.validation.optionalParameterScreenCount >= 20,
            )

            assertTrue(java.io.File(outDir, "all-screens.mmd").isFile)
            assertTrue(java.io.File(outDir, "all-screens.dot").isFile)
            val reportFile = java.io.File(outDir, "report.md")
            assertTrue(reportFile.isFile)
            val reportText = reportFile.readText()
            assertTrue(reportText.contains("## Parameterized Screens"))
            assertTrue(reportText.contains("## Navigator Registration Diff"))
        } finally {
            outDir.deleteRecursively()
        }
    }
}

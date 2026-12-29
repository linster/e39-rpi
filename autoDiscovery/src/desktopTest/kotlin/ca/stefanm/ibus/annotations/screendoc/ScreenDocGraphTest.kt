package ca.stefanm.ibus.annotations.screendoc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenDocGraphTest {

    private val basePartition = PartitionDef(
        annotationFqn = "test.BasePartition",
        name = "allPartitions",
        description = "Contains all partitions",
    )
    private val mapPartition = PartitionDef(
        annotationFqn = "test.MapPartition",
        name = "Map",
        description = "Map screens",
        parentPartitionFqns = setOf("test.BasePartition"),
    )
    private val guidancePartition = PartitionDef(
        annotationFqn = "test.GuidancePartition",
        name = "Guidance",
        description = "Guidance screens",
        parentPartitionFqns = setOf("test.BasePartition"),
    )

    private val sampleInput = ScreenDocInput(
        screens = listOf(
            ScreenNode(
                fqn = "test.BMWMainMenu",
                simpleName = "BMWMainMenu",
                screenName = "BMWMainMenu",
                description = "Main menu",
                navigatesTo = listOf(
                    NavigateEdge("test.MapScreen", linkDescription = "GPS"),
                    NavigateEdge("test.SettingsScreen"),
                ),
                allowsGoRoot = true,
            ),
            ScreenNode(
                fqn = "test.MapScreen",
                simpleName = "MapScreen",
                screenName = "MapScreen",
                description = "Interactive map",
                navigatesTo = listOf(
                    NavigateEdge("test.GuidanceScreen"),
                    NavigateEdge("test.UndocumentedScreen"),
                ),
                allowsGoBack = true,
                allowsGoRoot = true,
                directPartitionFqns = setOf("test.MapPartition"),
            ),
            ScreenNode(
                fqn = "test.GuidanceScreen",
                simpleName = "GuidanceScreen",
                screenName = "GuidanceScreen",
                description = "Turn-by-turn setup",
                allowsGoBack = true,
                goBackDescriptions = listOf("Route selected", "Cancelled"),
                resultTypeFqn = "test.GuidanceResult",
                resultTypeName = "GuidanceResult",
                resultVariants = listOf("Cancelled", "RouteSelected"),
                opensSubScreens = listOf("confirmPane", "missingPane"),
                subScreens = listOf(
                    SubScreenDef(
                        name = "confirmPane",
                        paneDescription = "Confirm route",
                        allowsCloseParent = true,
                        navigatesToSubscreens = listOf("detailsPane"),
                    ),
                    SubScreenDef(
                        name = "detailsPane",
                        paneDescription = "Route details",
                    ),
                    SubScreenDef(
                        name = "orphanPane",
                        paneDescription = "Never opened",
                    ),
                ),
                directPartitionFqns = setOf("test.GuidancePartition"),
            ),
            ScreenNode(
                fqn = "test.SettingsScreen",
                simpleName = "SettingsScreen",
                screenName = "SettingsScreen",
                description = "Settings",
                allowsGoBack = true,
            ),
            ScreenNode(
                fqn = "test.OrphanDeadEnd",
                simpleName = "OrphanDeadEnd",
                screenName = "OrphanDeadEnd",
                description = "Unreachable dead end",
            ),
        ),
        partitions = listOf(basePartition, mapPartition, guidancePartition),
        allNavigationNodeFqns = setOf(
            "test.BMWMainMenu",
            "test.MapScreen",
            "test.GuidanceScreen",
            "test.SettingsScreen",
            "test.OrphanDeadEnd",
            "test.UndocumentedScreen",
        ),
    )

    @Test
    fun builder_computesPartitionsAndValidation() {
        val built = ScreenDocGraphBuilder.build(sampleInput)

        assertEquals("test.BMWMainMenu", built.fullGraph.rootScreenFqn)
        assertEquals(5, built.fullGraph.screens.size)
        assertEquals(
            mapOf("test.UndocumentedScreen" to ExternalTarget("UndocumentedScreen", isDocumented = false)),
            built.fullGraph.externalTargets
        )

        // Transitive partition closure: Map + Guidance both roll up into allPartitions
        val byId = built.partitionGraphs.associateBy { it.id }
        assertEquals(setOf("partition-allpartitions", "partition-guidance", "partition-map"), byId.keys)
        assertEquals(setOf("test.MapScreen", "test.GuidanceScreen"), byId["partition-allpartitions"]!!.screens.map { it.fqn }.toSet())
        assertEquals(setOf("test.MapScreen"), byId["partition-map"]!!.screens.map { it.fqn }.toSet())
        // Map partition distinguishes cross-partition documented targets from undocumented ones
        assertEquals(
            mapOf(
                "test.GuidanceScreen" to ExternalTarget("GuidanceScreen", isDocumented = true),
                "test.UndocumentedScreen" to ExternalTarget("UndocumentedScreen", isDocumented = false),
            ),
            byId["partition-map"]!!.externalTargets
        )

        val v = built.validation
        assertEquals(listOf("test.UndocumentedScreen"), v.undocumentedNavigationNodes)
        assertEquals(listOf("test.OrphanDeadEnd"), v.deadEndScreens.map { it.fqn })
        assertEquals(listOf("test.OrphanDeadEnd"), v.unreachableScreens.map { it.fqn })
        assertEquals(1, v.brokenNavigateTargets.size)
        assertEquals("test.UndocumentedScreen", v.brokenNavigateTargets.single().second.targetFqn)
        assertEquals(listOf("missingPane"), v.brokenSubScreenRefs.map { it.second })
        assertEquals(listOf("orphanPane"), v.unreferencedSubScreens.map { it.second })
    }

    @Test
    fun mermaidRenderer_defaultUsesBadgesWithoutBackOrRootEdges() {
        val built = ScreenDocGraphBuilder.build(sampleInput)
        val mmd = MermaidRenderer.render(built.fullGraph, ScreenDocRenderOptions(showAllEdges = false))

        assertTrue(mmd.contains("flowchart LR"))
        assertTrue(mmd.contains("[↩ Back]"))
        assertTrue(mmd.contains("[⌂ Root]"))
        assertTrue(mmd.contains("[↩ returns GuidanceResult: Cancelled | RouteSelected]"))
        assertTrue(mmd.contains("n_test_GuidanceScreen[[\"GuidanceScreen<br/>[↩ returns GuidanceResult: Cancelled | RouteSelected]\"]]:::resultScreen"))
        assertTrue(mmd.contains("subgraph n_test_GuidanceScreen_group"))
        assertTrue(mmd.contains("[× Close parent]"))
        assertTrue(mmd.contains("n_test_BMWMainMenu -->|\"GPS\"| n_test_MapScreen"))
        // Default mode must NOT draw dashed back or root arrows
        assertFalse(mmd.contains("-. \"Go Back\" .->"))
        assertFalse(mmd.contains("-. \"returns GuidanceResult"))
        assertFalse(mmd.contains("-. \"Root\" .->"))
    }

    @Test
    fun mermaidRenderer_showAllEdgesEmitsBackAndRootArrows() {
        val built = ScreenDocGraphBuilder.build(sampleInput)
        val mmd = MermaidRenderer.render(built.fullGraph, ScreenDocRenderOptions(showAllEdges = true))

        assertTrue(mmd.contains("n_test_MapScreen -. \"Go Back\" .-> n_test_BMWMainMenu"))
        assertTrue(mmd.contains("n_test_GuidanceScreen -. \"returns GuidanceResult (Cancelled | RouteSelected)\" .-> n_test_MapScreen"))
        assertTrue(mmd.contains("n_test_MapScreen -. \"Root\" .-> n_test_BMWMainMenu"))
        // Root shouldn't draw a self-loop Root arrow to itself
        assertFalse(mmd.contains("n_test_BMWMainMenu -. \"Root\" .-> n_test_BMWMainMenu"))
    }

    @Test
    fun graphvizRenderer_respectsShowAllEdgesOption() {
        val built = ScreenDocGraphBuilder.build(sampleInput)

        val defaultDot = GraphvizRenderer.render(built.fullGraph, ScreenDocRenderOptions(showAllEdges = false))
        assertTrue(defaultDot.startsWith("// All Screens"))
        assertTrue(defaultDot.contains("digraph \"all-screens\""))
        assertTrue(defaultDot.contains("subgraph cluster_n_test_GuidanceScreen"))
        assertTrue(defaultDot.contains("[↩ Back]"))
        assertTrue(defaultDot.contains("[↩ returns GuidanceResult: Cancelled | RouteSelected]"))
        assertTrue(defaultDot.contains("peripheries=2"))
        assertFalse(defaultDot.contains("style=dashed, color=\"#888888\""))
        assertFalse(defaultDot.contains("style=dashed, color=\"#7a5ca8\""))
        assertFalse(defaultDot.contains("style=dotted, color=\"#888888\""))

        val allEdgesDot = GraphvizRenderer.render(built.fullGraph, ScreenDocRenderOptions(showAllEdges = true))
        assertTrue(allEdgesDot.contains("n_test_MapScreen -> n_test_BMWMainMenu [label=\"Go Back\", style=dashed"))
        assertTrue(allEdgesDot.contains("n_test_GuidanceScreen -> n_test_MapScreen [label=\"returns GuidanceResult (Cancelled | RouteSelected)\", style=dashed"))
        assertTrue(allEdgesDot.contains("n_test_MapScreen -> n_test_BMWMainMenu [label=\"Root\", style=dotted"))
    }

    @Test
    fun validationReportRenderer_includesAllSections() {
        val built = ScreenDocGraphBuilder.build(sampleInput)
        val md = ValidationReportRenderer.render(built)

        assertTrue(md.contains("# ScreenDoc Navigation Graph Report"))
        assertTrue(md.contains("## Result-Returning Screens"))
        assertTrue(md.contains("`GuidanceResult`"))
        assertTrue(md.contains("missingPane"))
        assertTrue(md.contains("orphanPane"))
        assertTrue(md.contains("test.UndocumentedScreen"))
        assertTrue(md.contains("test.OrphanDeadEnd"))
    }

    @Test
    fun validation_flagsResultReturningScreenMissingAllowsGoBack() {
        val input = ScreenDocInput(
            screens = listOf(
                ScreenNode(
                    fqn = "test.PickerMissingBack",
                    simpleName = "PickerMissingBack",
                    screenName = "PickerMissingBack",
                    description = "Returns a result without AllowsGoBack",
                    allowsGoBack = false,
                    resultTypeFqn = "test.PickResult",
                    resultTypeName = "PickResult",
                    resultVariants = listOf("Picked", "Cancelled"),
                )
            )
        )
        val built = ScreenDocGraphBuilder.build(input)
        assertEquals(listOf("test.PickerMissingBack"), built.validation.resultScreensMissingAllowsGoBack.map { it.fqn })
        // Not flagged as a dead-end because it returns a result to its caller
        assertTrue(built.validation.deadEndScreens.isEmpty())
    }

    @Test
    fun partitionSlice_drawsExternalRootMenuWhenLinkedFromRootOrAllowsGoRoot() {
        val built = ScreenDocGraphBuilder.build(sampleInput)
        // Map partition: BMWMainMenu -> MapScreen ("GPS"), and MapScreen has allowsGoRoot=true
        val mapSlice = built.partitionGraphs.first { it.id == "partition-map" }
        assertEquals("test.BMWMainMenu", mapSlice.externalRoot?.rootFqn)
        assertEquals(listOf("test.MapScreen"), mapSlice.externalRoot?.incomingEdges?.map { it.targetFqn })

        val mapMmdDefault = MermaidRenderer.render(mapSlice, ScreenDocRenderOptions(showAllEdges = false))
        assertTrue(mapMmdDefault.contains("n_test_BMWMainMenu[\"BMWMainMenu<br/><i>(root menu)</i>\"]:::rootScreen"))
        assertTrue(mapMmdDefault.contains("n_test_BMWMainMenu -->|\"GPS\"| n_test_MapScreen"))
        assertFalse(mapMmdDefault.contains("-. \"Root\" .->"))

        val mapMmdAll = MermaidRenderer.render(mapSlice, ScreenDocRenderOptions(showAllEdges = true))
        assertTrue(mapMmdAll.contains("n_test_MapScreen -. \"Root\" .-> n_test_BMWMainMenu"))
        assertTrue(mapMmdAll.contains("n_test_MapScreen -. \"Go Back\" .-> n_test_BMWMainMenu"))

        val mapDot = GraphvizRenderer.render(mapSlice, ScreenDocRenderOptions(showAllEdges = false))
        assertTrue(mapDot.contains("n_test_BMWMainMenu [label=\"BMWMainMenu\\n(root menu)\""))
        assertTrue(mapDot.contains("n_test_BMWMainMenu -> n_test_MapScreen [label=\"GPS\"];"))

        // Partition with ONLY an @AllowsGoRoot screen (no forward edge from root) still draws root + dotted Root edge
        val goRootOnlyInput = ScreenDocInput(
            screens = listOf(
                ScreenNode(fqn = "test.BMWMainMenu", simpleName = "BMWMainMenu", screenName = "BMWMainMenu", description = "Root", allowsGoRoot = true),
                ScreenNode(fqn = "test.BtMain", simpleName = "BtMain", screenName = "BtMain", description = "BT", allowsGoRoot = true, directPartitionFqns = setOf("test.BtPart")),
                ScreenNode(fqn = "test.Leaf", simpleName = "Leaf", screenName = "Leaf", description = "Leaf", allowsGoBack = true, directPartitionFqns = setOf("test.LeafPart")),
            ),
            partitions = listOf(
                PartitionDef("test.BtPart", "Bt", "BT screens"),
                PartitionDef("test.LeafPart", "Leaf", "Leaf screens"),
            ),
        )
        val built2 = ScreenDocGraphBuilder.build(goRootOnlyInput)
        val btSlice = built2.partitionGraphs.first { it.id == "partition-bt" }
        val btMmd = MermaidRenderer.render(btSlice, ScreenDocRenderOptions(showAllEdges = false))
        assertTrue(btMmd.contains("n_test_BMWMainMenu[\"BMWMainMenu<br/><i>(root menu)</i>\"]:::rootScreen"))
        assertTrue(btMmd.contains("n_test_BtMain -. \"Root\" .-> n_test_BMWMainMenu"))

        // Partition with neither forward link nor AllowsGoRoot omits root
        val leafSlice = built2.partitionGraphs.first { it.id == "partition-leaf" }
        assertEquals(null, leafSlice.externalRoot)
        val leafMmd = MermaidRenderer.render(leafSlice, ScreenDocRenderOptions(showAllEdges = false))
        assertFalse(leafMmd.contains("BMWMainMenu"))
    }

    @Test
    fun openParameters_renderInMermaidGraphvizAndValidationReportWithRegistrationDiff() {
        val input = ScreenDocInput(
            screens = listOf(
                ScreenNode(
                    fqn = "test.PdfScreen",
                    simpleName = "PdfScreen",
                    screenName = "PdfScreen",
                    description = "PDF Viewer",
                    allowsGoRoot = true,
                    openParameters = listOf(
                        OpenParameterDef(
                            parameterTypeFqn = "test.PdfScreen.OpenParameters",
                            parameterTypeName = "PdfScreen.OpenParameters",
                            reason = "Opens a PDF directly; prompts with File Manager if omitted",
                            required = false,
                            parameterVariants = listOf("Bytes", "FileName"),
                        )
                    ),
                ),
                ScreenNode(
                    fqn = "test.ChatRoomScreen",
                    simpleName = "ChatRoomScreen",
                    screenName = "ChatRoomScreen",
                    description = "Matrix Room",
                    allowsGoBack = true,
                    openParameters = listOf(
                        OpenParameterDef(
                            parameterTypeFqn = "test.ChatRoomParams",
                            parameterTypeName = "ChatRoomParams",
                            reason = "Needs the Matrix room ID to load messages",
                            required = true,
                        )
                    ),
                ),
            ),
        )
        val built = ScreenDocGraphBuilder.build(input)

        val pdfNode = built.fullGraph.screens.first { it.screenName == "PdfScreen" }
        val chatNode = built.fullGraph.screens.first { it.screenName == "ChatRoomScreen" }
        assertFalse(pdfNode.requiresParameters)
        assertTrue(pdfNode.acceptsOptionalParameters)
        assertTrue(pdfNode.canOpenWithoutParameters)
        assertTrue(chatNode.requiresParameters)
        assertFalse(chatNode.canOpenWithoutParameters)

        assertEquals(1, built.validation.requiredParameterScreenCount)
        assertEquals(1, built.validation.optionalParameterScreenCount)

        val mmd = MermaidRenderer.render(built.fullGraph)
        assertTrue(mmd.contains("[⊕ optional PdfScreen.OpenParameters: Bytes | FileName]"))
        assertTrue(mmd.contains("[⊕ requires ChatRoomParams]"))

        val dot = GraphvizRenderer.render(built.fullGraph)
        assertTrue(dot.contains("[⊕ optional PdfScreen.OpenParameters: Bytes | FileName]"))
        assertTrue(dot.contains("[⊕ requires ChatRoomParams]"))

        val diff = ScreenRegistrationDiff(
            registeredScreens = listOf("test.PdfScreen", "test.UndocNode"),
            declaredButUnregistered = listOf("test.ChatRoomScreen"),
            registeredButUndocumented = listOf("test.UndocNode"),
        )
        val md = ValidationReportRenderer.render(built, registrationDiff = diff)
        assertTrue(md.contains("## Parameterized Screens"))
        assertTrue(md.contains("| `PdfScreen` | Optional | `PdfScreen.OpenParameters` | `Bytes`, `FileName` | Opens a PDF directly; prompts with File Manager if omitted |"))
        assertTrue(md.contains("| `ChatRoomScreen` | Required | `ChatRoomParams` | — | Needs the Matrix room ID to load messages |"))
        assertTrue(md.contains("## Navigator Registration Diff"))
        assertTrue(md.contains("test.ChatRoomScreen"))
        assertTrue(md.contains("test.UndocNode"))
    }
}

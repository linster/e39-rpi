package ca.stefanm.ibus.gui.menu.widgets.remoteCompose

import androidx.compose.remote.creation.dsl.AndroidX
import androidx.compose.remote.creation.dsl.Modifier as RcModifier
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcContentScale
import androidx.compose.remote.creation.dsl.RcHeaderTag
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.createRcBuffer
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.onClick
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.rcColor
import androidx.compose.remote.creation.dsl.rdp
import androidx.compose.remote.creation.dsl.remoteBitmap
import androidx.compose.remote.creation.dsl.rsp
import androidx.compose.remote.creation.dsl.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import ca.stefanm.ibus.gui.apps.newsreader.MatrixRemoteCardActionDispatcher
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage

/**
 * Unit tests for generic RemoteCompose embedded `BitmapData`/`ImageLayout`, `StateLayout`,
 * and in-document local click action evaluation (`ValueIntegerExpressionChangeActionOperation`) (#229).
 */
class RemoteComposeImagesAndStateTest {

    private fun solidImage(w: Int, h: Int, rgb: Int): BufferedImage {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(rgb)
        g.fillRect(0, 0, w, h)
        g.dispose()
        return img
    }

    private fun buildThreeSlideCarouselRc(): ByteArray = createRcBuffer(
        profile = RcProfile.AndroidX,
        RcHeaderTag.docWidth(400),
        RcHeaderTag.docHeight(234),
        RcHeaderTag.contentDescription("Generic 3-slide carousel"),
    ) {
        val idx = remoteNamedInteger("slide.index", 0)
        val bmp0 = remoteBitmap(solidImage(64, 48, 0xCC3333))
        val bmp1 = remoteBitmap(solidImage(64, 48, 0x33AA55))
        val bmp2 = remoteBitmap(solidImage(64, 48, 0x3366CC))

        Column(
            modifier = RcModifier.fillMaxSize().background(0xFF273C5BL).padding(8f),
            horizontal = RcHorizontalPositioning.Start,
            vertical = RcColumnVerticalPositioning.Top,
        ) {
            StateLayout(
                stateIndex = idx,
                modifier = RcModifier.width(120.rdp).height(90.rdp),
            ) {
                Box(modifier = RcModifier.fillMaxSize()) {
                    Image(image = bmp0, modifier = RcModifier.fillMaxSize(), contentScale = RcContentScale.Crop)
                    Text(text = "Slide 1/3", color = 0xFFFFFFFFL.toInt().rcColor(), fontSize = 12f.rsp)
                }
                Box(modifier = RcModifier.fillMaxSize()) {
                    Image(image = bmp1, modifier = RcModifier.fillMaxSize(), contentScale = RcContentScale.Crop)
                    Text(text = "Slide 2/3", color = 0xFFFFFFFFL.toInt().rcColor(), fontSize = 12f.rsp)
                }
                Box(modifier = RcModifier.fillMaxSize()) {
                    Image(image = bmp2, modifier = RcModifier.fillMaxSize(), contentScale = RcContentScale.Crop)
                    Text(text = "Slide 3/3", color = 0xFFFFFFFFL.toInt().rcColor(), fontSize = 12f.rsp)
                }
            }

            Row(
                modifier = RcModifier.fillMaxWidth(),
                horizontal = RcRowHorizontalPositioning.SpaceBetween,
                vertical = RcVerticalPositioning.Center,
            ) {
                Box(
                    modifier = RcModifier
                        .background(0xFF30486BL)
                        .padding(6f, 3f, 6f, 3f)
                        .onClick { setValue(idx, (idx + 2) % 3) },
                ) {
                    Text(text = "PREV", color = 0xFFFFFFFFL.toInt().rcColor(), fontSize = 10f.rsp)
                }
                Box(
                    modifier = RcModifier
                        .background(0xFF30486BL)
                        .padding(6f, 3f, 6f, 3f)
                        .onClick { setValue(idx, (idx + 1) % 3) },
                ) {
                    Text(text = "NEXT", color = 0xFFFFFFFFL.toInt().rcColor(), fontSize = 10f.rsp)
                }
            }
        }
    }

    private fun collectTexts(node: RcSceneNode): List<String> = when (node) {
        is RcSceneNode.Text -> listOf(node.text)
        is RcSceneNode.Box -> node.children.flatMap(::collectTexts)
        is RcSceneNode.Column -> node.children.flatMap(::collectTexts)
        is RcSceneNode.Row -> node.children.flatMap(::collectTexts)
        is RcSceneNode.Image, is RcSceneNode.Spacer -> emptyList()
    }

    private fun collectImages(node: RcSceneNode): List<RcSceneNode.Image> = when (node) {
        is RcSceneNode.Image -> listOf(node)
        is RcSceneNode.Box -> node.children.flatMap(::collectImages)
        is RcSceneNode.Column -> node.children.flatMap(::collectImages)
        is RcSceneNode.Row -> node.children.flatMap(::collectImages)
        is RcSceneNode.Text, is RcSceneNode.Spacer -> emptyList()
    }

    private fun collectLocalActions(node: RcSceneNode): List<RcSceneModifier.ClickLocalAction> {
        val own = node.modifiers.filterIsInstance<RcSceneModifier.ClickLocalAction>()
        val kids = when (node) {
            is RcSceneNode.Box -> node.children.flatMap(::collectLocalActions)
            is RcSceneNode.Column -> node.children.flatMap(::collectLocalActions)
            is RcSceneNode.Row -> node.children.flatMap(::collectLocalActions)
            is RcSceneNode.Text, is RcSceneNode.Image, is RcSceneNode.Spacer -> emptyList()
        }
        return own + kids
    }

    @Test
    fun decodesEmbeddedBitmapsAndCyclesStateLayoutWithPrevNextWrapAround() {
        val session = RemoteComposeCardDecoder.open(buildThreeSlideCarouselRc())
        val s0 = session.extractScene()

        assertEquals(400, s0.widthPx)
        assertEquals(234, s0.heightPx)
        assertTrue("Slide 1/3" in collectTexts(s0.root))
        assertEquals(1, collectImages(s0.root).size)
        assertEquals(RcContentScaleKind.CROP, collectImages(s0.root).first().contentScale)
        assertTrue(collectImages(s0.root).first().imageBytes.isNotEmpty())

        val actions = collectLocalActions(s0.root)
        assertEquals(2, actions.size)
        val prevActionIdx = actions[0].actionIndex
        val nextActionIdx = actions[1].actionIndex

        // Next: 0 -> 1 -> 2 -> 0
        val s1 = session.invokeLocalAction(nextActionIdx)
        assertEquals(1, session.getNamedInteger("slide.index"))
        assertTrue("Slide 2/3" in collectTexts(s1.root))
        assertTrue("Slide 1/3" !in collectTexts(s1.root))

        val s2 = session.invokeLocalAction(nextActionIdx)
        assertEquals(2, session.getNamedInteger("slide.index"))
        assertTrue("Slide 3/3" in collectTexts(s2.root))

        val s0Again = session.invokeLocalAction(nextActionIdx)
        assertEquals(0, session.getNamedInteger("slide.index"))
        assertTrue("Slide 1/3" in collectTexts(s0Again.root))

        // Prev from 0 wraps cleanly to 2
        val sPrevWrap = session.invokeLocalAction(prevActionIdx)
        assertEquals(2, session.getNamedInteger("slide.index"))
        assertTrue("Slide 3/3" in collectTexts(sPrevWrap.root))
    }

    @Test
    fun rendersBundledSampleRealEstateFixturesAcrossAllProfilesWithoutCrashing() {
        val fixtures = listOf(
            "sample-realestate-cardputer_320x170.rc",
            "sample-realestate-e39_400x234.rc",
            "sample-realestate-surface_rt_1366x768.rc",
        )
        for (name in fixtures) {
            val bytes = javaClass.getResourceAsStream("/newsreader/$name")?.use { it.readBytes() }
            assertNotNull("Missing bundled fixture $name", bytes)

            val session = RemoteComposeCardDecoder.open(bytes!!)
            val s0 = session.extractScene()
            assertTrue("Expected embedded photo in $name", collectImages(s0.root).isNotEmpty())
            assertTrue("Expected 1/3 slide caption in $name", collectTexts(s0.root).any { it.startsWith("1/3") })

            val localActions = collectLocalActions(s0.root)
            assertEquals("Expected Prev and Next local actions in $name", 2, localActions.size)

            val s1 = session.invokeLocalAction(localActions[1].actionIndex)
            assertTrue("Expected 2/3 slide caption after Next in $name", collectTexts(s1.root).any { it.startsWith("2/3") })

            val extractedPoi = MatrixRemoteCardActionDispatcher.extractMapPointFromRcBytes(bytes)
            assertNotNull("Expected map:show_poi HostAction in $name", extractedPoi)
            assertEquals(45.3189, extractedPoi!!.lat!!, 1e-6)
            assertEquals(-75.9156, extractedPoi.lon!!, 1e-6)
            assertEquals("42 Maple Grove Rd", extractedPoi.label)

            // Render both Slide 0 and Slide 1 through ImageComposeScene to verify Skia bitmap decoding
            for (scene in listOf(s0, s1)) {
                val pngBytes = ImageComposeScene(
                    width = scene.widthPx,
                    height = scene.heightPx,
                    density = Density(1f),
                ) {
                    CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme) {
                        RemoteComposeCard(
                            scene = scene,
                            knobState = null,
                            onHostAction = { _, _ -> },
                            modifier = Modifier,
                            useIntrinsicCardSize = true,
                        )
                    }
                }.render().encodeToData(EncodedImageFormat.PNG)?.bytes
                assertNotNull(pngBytes)
                assertTrue(pngBytes!!.size > 500)
            }
        }
    }
}

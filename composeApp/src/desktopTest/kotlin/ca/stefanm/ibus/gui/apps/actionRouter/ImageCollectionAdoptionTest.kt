package ca.stefanm.ibus.gui.apps.actionRouter

import ca.stefanm.ibus.gui.apps.fileManager.impl.views.parts.FolderSidebar
import ca.stefanm.ibus.gui.apps.immich.ImmichPhotoGridScreen
import ca.stefanm.ibus.gui.apps.newsreader.DripfeedMatrixActions
import ca.stefanm.ibus.gui.apps.newsreader.MatrixRemoteCardActionDispatcher
import ca.stefanm.ibus.gui.apps.photoBooth.PhotoBoothScreen
import ca.stefanm.ibus.gui.menu.widgets.remoteCompose.RcSceneDocument
import ca.stefanm.ibus.gui.menu.widgets.remoteCompose.RcSceneModifier
import ca.stefanm.ibus.gui.menu.widgets.remoteCompose.RcSceneNode
import ca.stefanm.ibus.lib.immich.FakeImmichClient
import ca.stefanm.ibus.lib.immich.ImmichAssetSummary
import ca.stefanm.ibus.lib.immich.ImmichAssetType
import ca.stefanm.ibus.lib.immich.ImmichSettings
import ca.stefanm.ibus.lib.immich.ImmichSettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ImageCollectionAdoptionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun folderSidebarBuildsSortedImageCollectionAndIgnoresNonImagesAndHiddenFiles() {
        val emptyDir = tempFolder.newFolder("empty")
        assertNull(FolderSidebar.imageCollectionForFolder(emptyDir))

        val mixed = tempFolder.newFolder("RoadTrip")
        File(mixed, "notes.txt").writeText("hello")
        File(mixed, ".hidden.png").writeBytes(byteArrayOf(1, 2))
        File(mixed, "zebra.JPG").writeBytes(byteArrayOf(1, 2))
        File(mixed, "alpha.png").writeBytes(byteArrayOf(3, 4))
        File(mixed, "middle.webp").writeBytes(byteArrayOf(5, 6))
        File(mixed, "subdir").mkdirs()

        val collection = FolderSidebar.imageCollectionForFolder(mixed, allowModify = false)
        assertNotNull(collection)
        assertEquals("RoadTrip", collection!!.title)
        assertEquals(
            listOf("alpha.png", "middle.webp", "zebra.JPG"),
            collection.items.map { it.displayName },
        )
    }

    @Test
    fun photoBoothBuildsNewestFirstImageCollectionAndDeduplicatesReviewBatch() {
        val dir = tempFolder.newFolder("PhotoBooth")
        assertNull(PhotoBoothScreen.buildPhotoCollection(dir))

        val older = File(dir, "IMG_20261228_100000.jpg").apply {
            writeBytes(byteArrayOf(1, 2))
            setLastModified(1_000_000L)
        }
        val newer = File(dir, "IMG_20261228_100100.jpg").apply {
            writeBytes(byteArrayOf(3, 4))
            setLastModified(2_000_000L)
        }
        File(dir, "ignore.txt").writeText("not a photo")

        val collection = PhotoBoothScreen.buildPhotoCollection(dir, reviewBatchFiles = listOf(older, newer))
        assertNotNull(collection)
        assertEquals("Photo Booth", collection!!.title)
        assertEquals(
            listOf("IMG_20261228_100100.jpg", "IMG_20261228_100000.jpg"),
            collection.items.map { it.displayName },
        )
    }

    @Test
    fun immichBuildsLazySlideshowCollectionAndCachesPreviewFiles() = runBlocking {
        val settingsRepo = ImmichSettingsRepository(
            initial = ImmichSettings(serverUrl = "http://immich.local:2283", apiKey = "demo-key"),
            persist = {},
        )
        val fakeClient = FakeImmichClient(settingsRepo).apply { ensureDemoLibrarySeeded() }
        val page = fakeClient.listRecentAssets(page = 1, pageSize = 5).getOrThrow()
        val videoAsset = ImmichAssetSummary(
            id = "vid-1",
            originalFileName = "clip.mp4",
            type = ImmichAssetType.VIDEO,
        )
        val cacheDir = tempFolder.newFolder("immich-slideshow-cache")

        val collection = ImmichPhotoGridScreen.buildSlideshowCollection(
            title = "Car Meets",
            subtitle = "Immich",
            assets = page.assets.take(2) + videoAsset,
            immichClient = fakeClient,
            cacheDir = cacheDir,
        )
        assertNotNull(collection)
        assertEquals("Car Meets", collection!!.title)
        assertEquals(2, collection.items.size)
        assertEquals(page.assets.take(2).map { it.originalFileName }, collection.items.map { it.displayName })

        // Materializes on demand and caches cleanly with sniffed image extension
        val firstFile = collection.items[0].materializeToFile().getOrThrow()
        assertTrue(firstFile.isFile && firstFile.length() > 0L)
        assertTrue(firstFile.parentFile == cacheDir)
        val cachedAgain = collection.items[0].materializeToFile().getOrThrow()
        assertEquals(firstFile.absolutePath, cachedAgain.absolutePath)
    }

    @Test
    fun newsreaderExtractsBothMxcAndInlineCardImagesWhileSkippingNonImageMxc() {
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val scene = RcSceneDocument(
            widthPx = 400,
            heightPx = 234,
            root = RcSceneNode.Column(
                children = listOf(
                    RcSceneNode.Box(
                        modifiers = listOf(
                            RcSceneModifier.ClickHostAction(
                                actionName = DripfeedMatrixActions.MATRIX_OPEN_MXC,
                                payload = """{"mxc":"mxc://example.org/photo1","filename":"e39.jpg","mimeType":"image/jpeg"}""",
                            ),
                        ),
                    ),
                    RcSceneNode.Box(
                        modifiers = listOf(
                            RcSceneModifier.ClickHostAction(
                                actionName = DripfeedMatrixActions.MATRIX_OPEN_MXC,
                                payload = """{"mxc":"mxc://example.org/doc1","filename":"article.pdf","mimeType":"application/pdf"}""",
                            ),
                        ),
                    ),
                    RcSceneNode.Image(
                        bitmapId = 7,
                        imageBytes = pngBytes,
                        contentDescription = "Hero photo",
                    ),
                    // Duplicate bitmapId should be deduplicated
                    RcSceneNode.Image(
                        bitmapId = 7,
                        imageBytes = pngBytes,
                        contentDescription = "Hero photo duplicate",
                    ),
                ),
            ),
        )

        val extracted = MatrixRemoteCardActionDispatcher.extractImagesFromScene(scene)
        assertEquals(2, extracted.size)
        val mxc = extracted[0] as MatrixRemoteCardActionDispatcher.ExtractedCardImage.MxcImage
        assertEquals("mxc://example.org/photo1", mxc.mxcUri)
        assertEquals("e39.jpg", mxc.filename)
        val inline = extracted[1] as MatrixRemoteCardActionDispatcher.ExtractedCardImage.InlineBitmap
        assertEquals(7, inline.bitmapId)
        assertEquals("Hero photo", inline.label)
    }
}

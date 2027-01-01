package ca.stefanm.ibus.gui.apps.actionRouter

import ca.stefanm.ibus.gui.apps.fileManager.impl.views.parts.FolderSidebar
import ca.stefanm.ibus.gui.apps.gallery.impl.ImageCollectionSlideLoader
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
    fun immichAllPhotosSlideshowPlaysAcrossAllPagesFromPage1AndPage2() = runBlocking {
        val settingsRepo = ImmichSettingsRepository(
            initial = ImmichSettings(serverUrl = "http://immich.local:2283", apiKey = "demo-key"),
            persist = {},
        )
        val fakeClient = FakeImmichClient(settingsRepo)
        // Seed 55 assets (50 images + 5 videos) -> 3 pages at DEFAULT_PAGE_SIZE (24)
        val seeded = (1..55).map { idx ->
            ImmichAssetSummary(
                id = "lib-$idx",
                originalFileName = if (idx % 11 == 0) "clip_$idx.mp4" else "photo_$idx.jpg",
                type = if (idx % 11 == 0) ImmichAssetType.VIDEO else ImmichAssetType.IMAGE,
            )
        }
        fakeClient.addAssets(seeded)

        val cacheDir = tempFolder.newFolder("immich-all-photos-cache")

        // 1. Invoked from page 1 -> shows full library count (55), seeds page 1, lazily plays all 50 images across 3 pages
        val page1 = fakeClient.listRecentAssets(page = 1, pageSize = ImmichPhotoGridScreen.DEFAULT_PAGE_SIZE).getOrThrow()
        val fromPage1 = ImmichPhotoGridScreen.buildAllPhotosSlideshowCollection(
            initialAssets = page1.assets,
            currentPage = page1.page,
            nextPage = page1.nextPage,
            totalAssets = page1.total,
            immichClient = fakeClient,
            gridPageSize = ImmichPhotoGridScreen.DEFAULT_PAGE_SIZE,
            cacheDir = cacheDir,
        )!!
        assertEquals("Immich Photos", fromPage1.title)
        assertEquals("55", fromPage1.displayCountLabel)
        assertNotNull(fromPage1.loadNextPage)

        val loader1 = ImageCollectionSlideLoader(fromPage1)
        val visited1 = mutableListOf<String>()
        var currentIdx = -1
        repeat(50) {
            val target = if (currentIdx < 0) 0 else loader1.nextTargetIndex(currentIdx)
            val slide = loader1.resolveFirstAvailable(target)!!
            visited1 += slide.displayName
            currentIdx = slide.index
        }
        assertEquals(50, visited1.size)
        assertEquals(50, visited1.toSet().size)
        assertEquals("photo_1.jpg", visited1.first())
        assertEquals("photo_54.jpg", visited1.last())
        // Wraps cleanly back to slide 0 with exact image total 50
        val wrapped = loader1.resolveFirstAvailable(loader1.nextTargetIndex(currentIdx))!!
        assertEquals(0, wrapped.index)
        assertEquals("1 / 50", wrapped.counterText)

        // 2. Invoked while browsing page 2 -> still plays all 50 images starting from page 1
        val page2 = fakeClient.listRecentAssets(page = 2, pageSize = ImmichPhotoGridScreen.DEFAULT_PAGE_SIZE).getOrThrow()
        val fromPage2 = ImmichPhotoGridScreen.buildAllPhotosSlideshowCollection(
            initialAssets = page2.assets,
            currentPage = page2.page,
            nextPage = page2.nextPage,
            totalAssets = page2.total,
            immichClient = fakeClient,
            gridPageSize = ImmichPhotoGridScreen.DEFAULT_PAGE_SIZE,
            slideshowPageSize = 30,
            cacheDir = cacheDir,
        )!!
        assertEquals("55", fromPage2.displayCountLabel)
        assertTrue(fromPage2.isNotEmpty)
        val loader2 = ImageCollectionSlideLoader(fromPage2)
        val visited2 = mutableListOf<String>()
        var idx2 = -1
        repeat(50) {
            val target = if (idx2 < 0) 0 else loader2.nextTargetIndex(idx2)
            val slide = loader2.resolveFirstAvailable(target)!!
            visited2 += slide.displayName
            idx2 = slide.index
        }
        assertEquals(visited1, visited2)
    }

    @Test
    fun immichLargeAlbumSlideshowStreamsPast500AssetsAndBoundsDiskCache() = runBlocking {
        val settingsRepo = ImmichSettingsRepository(
            initial = ImmichSettings(serverUrl = "http://immich.local:2283", apiKey = "demo-key"),
            persist = {},
        )
        val fakeClient = FakeImmichClient(settingsRepo)
        val albumAssets = (1..530).map { idx ->
            ImmichAssetSummary(
                id = "alb-asset-$idx",
                originalFileName = "album_$idx.jpg",
                type = ImmichAssetType.IMAGE,
            )
        }
        fakeClient.addAssets(albumAssets, albumId = "alb-huge", albumName = "Mega Road Trip")

        val cacheDir = tempFolder.newFolder("immich-album-large-cache")
        // Simulate getAlbum returning the first 500 assets (5 pages of 100) + nextAssetsPage = 6
        val collection = ImmichPhotoGridScreen.buildAlbumSlideshowCollection(
            albumId = "alb-huge",
            albumName = "Mega Road Trip",
            initialAssets = albumAssets.take(500),
            nextAssetsPage = 6,
            totalAssets = 530,
            albumOrder = "asc",
            assetsPageSize = 100,
            immichClient = fakeClient,
            cacheDir = cacheDir,
        )!!
        assertEquals("530", collection.displayCountLabel)
        assertEquals(500, collection.items.size)

        val loader = ImageCollectionSlideLoader(collection)
        // Jumping across the 500 boundary lazily fetches page 6 via listAlbumAssets
        val slide501 = loader.resolveFirstAvailable(500)!!
        assertEquals(500, slide501.index)
        assertEquals("album_501.jpg", slide501.displayName)
        assertEquals("501 / 530", slide501.counterText)

        val slide530 = loader.resolveFirstAvailable(529)!!
        assertEquals(529, slide530.index)
        assertEquals("album_530.jpg", slide530.displayName)
        assertEquals("530 / 530", slide530.counterText)
        assertEquals(0, loader.nextTargetIndex(529))

        // Verify disk cache pruning keeps preview cache bounded
        val pruneDir = tempFolder.newFolder("immich-prune-cache")
        for (i in 0 until 6) {
            ImmichPhotoGridScreen.materializeImmichAssetPreview(
                asset = albumAssets[i],
                immichClient = fakeClient,
                cacheDir = pruneDir,
                maxCachedFiles = 3,
            ).getOrThrow()
        }
        val remaining = pruneDir.listFiles()?.filter { it.isFile }.orEmpty()
        assertEquals(3, remaining.size)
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

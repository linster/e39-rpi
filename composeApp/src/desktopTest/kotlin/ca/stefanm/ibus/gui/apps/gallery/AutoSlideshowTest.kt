package ca.stefanm.ibus.gui.apps.gallery

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.gallery.impl.AutoSlideshowController
import ca.stefanm.ibus.gui.apps.gallery.impl.AutoSlideshowSettings
import ca.stefanm.ibus.gui.apps.gallery.impl.ImageCollectionSlideLoader
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowMediaFilter
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowMediaItem
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowMediaScanner
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowPlaylistCursor
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowSettingsRepository
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowSortMode
import ca.stefanm.ibus.gui.apps.gallery.impl.SlideshowTriggerMode
import ca.stefanm.ibus.gui.docs.AppsScreenDocPartition
import ca.stefanm.ibus.lib.logging.StdOutLogger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

class AutoSlideshowTest {

    @Test
    fun `SlideshowMediaScanner scans recursively, filters media, sorts, and tolerates missing folders`() {
        val root = Files.createTempDirectory("e39rpi-slideshow-scan").toFile()
        try {
            val sub = File(root, "vacation").apply { mkdirs() }
            val imgB = File(root, "b_sunset.jpg").apply { writeText("imgB") }
            val imgA = File(sub, "a_alpine.png").apply { writeText("imgA") }
            val vid = File(sub, "c_drive.mp4").apply { writeText("vid") }
            File(root, "notes.txt").apply { writeText("ignore me") }
            File(root, ".hidden.jpg").apply { writeText("ignore hidden") }

            val missingPath = File(root, "does-not-exist").absolutePath

            // Recursive, images only, alphabetic
            val resImages = SlideshowMediaScanner.scan(
                rootFolders = listOf(root.absolutePath, missingPath),
                recursive = true,
                mediaFilter = SlideshowMediaFilter.IMAGES_ONLY,
                sortMode = SlideshowSortMode.ALPHABETIC,
            )
            assertEquals(1, resImages.existingFolderCount)
            assertEquals(listOf(missingPath), resImages.missingFolders)
            assertEquals(listOf("a_alpine.png", "b_sunset.jpg"), resImages.items.map { it.file.name })
            assertTrue(resImages.items.all { it.type == FileType.Picture })

            // Recursive, images + video, reverse alphabetic
            val resAll = SlideshowMediaScanner.scan(
                rootFolders = listOf(root.absolutePath),
                recursive = true,
                mediaFilter = SlideshowMediaFilter.IMAGES_AND_VIDEO,
                sortMode = SlideshowSortMode.ALPHABETIC_INV,
            )
            assertEquals(listOf("c_drive.mp4", "b_sunset.jpg", "a_alpine.png"), resAll.items.map { it.file.name })
            assertEquals(FileType.Movie, resAll.items.first().type)

            // Non-recursive only sees top-level files
            val resFlat = SlideshowMediaScanner.scan(
                rootFolders = listOf(root.absolutePath),
                recursive = false,
                mediaFilter = SlideshowMediaFilter.IMAGES_AND_VIDEO,
                sortMode = SlideshowSortMode.ALPHABETIC,
            )
            assertEquals(listOf("b_sunset.jpg"), resFlat.items.map { it.file.name })

            // Deterministic shuffle preserves all items
            val resShuffled = SlideshowMediaScanner.scan(
                rootFolders = listOf(root.absolutePath),
                recursive = true,
                mediaFilter = SlideshowMediaFilter.IMAGES_AND_VIDEO,
                sortMode = SlideshowSortMode.SHUFFLE,
                random = Random(42),
            )
            assertEquals(setOf(imgA.name, imgB.name, vid.name), resShuffled.items.map { it.file.name }.toSet())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `SlideshowPlaylistCursor preserves active slide across rescans, wraps continuously, and skips vanished files`() {
        val dir = Files.createTempDirectory("e39rpi-slideshow-cursor").toFile()
        try {
            val f1 = File(dir, "1.jpg").apply { writeText("1") }
            val f2 = File(dir, "2.jpg").apply { writeText("2") }
            val f3 = File(dir, "3.jpg").apply { writeText("3") }
            val f4 = File(dir, "4.jpg").apply { writeText("4") }

            val cursor = SlideshowPlaylistCursor()
            cursor.updateItems(listOf(f1, f2, f3).map { SlideshowMediaItem(it, FileType.Picture) })
            assertEquals(f1, cursor.current()?.file)
            assertEquals(f2, cursor.next()?.file)

            // Rescan prepends f4 and reorders — cursor stays on f2!
            cursor.updateItems(listOf(f4, f1, f2, f3).map { SlideshowMediaItem(it, FileType.Picture) })
            assertEquals(f2, cursor.current()?.file)
            assertEquals(2, cursor.index)

            // Vanished file f3 is skipped seamlessly, wrapping around to f4
            assertTrue(f3.delete())
            assertEquals(f4, cursor.next()?.file)
            // Previous skips vanished f3 backwards to f2
            assertEquals(f2, cursor.previous()?.file)

            // Empty playlist returns null cleanly
            cursor.updateItems(emptyList())
            assertTrue(cursor.isEmpty)
            assertNull(cursor.current())
            assertNull(cursor.next())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `SlideshowSettingsRepository clamps bounds and persists cleanly`() {
        var persisted: AutoSlideshowSettings? = null
        val repo = SlideshowSettingsRepository(
            initial = AutoSlideshowSettings(
                rootFolders = listOf("/home/hmi/media"),
                slideDurationSeconds = 1, // below min 2
                idleTimeoutMinutes = 999, // above max 240
                rescanIntervalSeconds = 2, // below min 10
            ),
            persist = { persisted = it },
        )
        assertEquals(AutoSlideshowSettings.MIN_SLIDE_SECONDS, repo.settings.value.slideDurationSeconds)
        assertEquals(AutoSlideshowSettings.MAX_IDLE_MINUTES, repo.settings.value.idleTimeoutMinutes)
        assertEquals(AutoSlideshowSettings.MIN_RESCAN_SECONDS, repo.settings.value.rescanIntervalSeconds)

        assertTrue(repo.addFolder("/mnt/nas/family"))
        assertFalse(repo.addFolder("/mnt/nas/family"))
        assertEquals(listOf("/home/hmi/media", "/mnt/nas/family"), persisted?.rootFolders)

        assertTrue(repo.removeFolder("/home/hmi/media"))
        assertEquals(listOf("/mnt/nas/family"), repo.settings.value.rootFolders)

        repo.update { it.copy(triggerMode = SlideshowTriggerMode.AUTO_START_AND_IDLE, keepScreenAwake = false) }
        assertTrue(repo.settings.value.triggerMode.autoStartOnLaunch)
        assertTrue(repo.settings.value.triggerMode.idleScreensaverEnabled)
        assertFalse(repo.settings.value.keepScreenAwake)
    }

    @Test
    fun `AutoSlideshowController triggers idle screensaver after timeout and resets on input activity`() = runBlocking {
        val repo = SlideshowSettingsRepository(
            initial = AutoSlideshowSettings(triggerMode = SlideshowTriggerMode.IDLE_SCREENSAVER, idleTimeoutMinutes = 1),
            persist = {},
        )
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 8)
        val controller = AutoSlideshowController(
            settingsRepository = repo,
            inputEvents = inputFlow,
            logger = StdOutLogger(),
            idleTimeoutMsProvider = { 120L },
        )

        var triggerCount = 0
        val job = launch {
            controller.runIdleLoop(
                canLaunchScreensaver = { true },
                onTriggerScreensaver = { triggerCount++ },
            )
        }

        // Send input before 120ms to reset the timer
        delay(60L)
        inputFlow.emit(InputEvent.NavKnobPressed)
        delay(70L)
        assertEquals("Input activity should have delayed screensaver trigger", 0, triggerCount)

        // Wait past the new 120ms window without input -> triggers once
        delay(100L)
        assertEquals(1, triggerCount)

        job.cancel()
    }

    @Test
    fun `ImageCollectionSlideLoader materializes lazily, caches, skips broken slides, and prefetches next`() = runBlocking {
        val dir = Files.createTempDirectory("e39-lazy-slideshow").toFile()
        try {
            val f0 = File(dir, "0_cached.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val f2 = File(dir, "2_cached.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
            val calls = mutableMapOf<Int, Int>()

            fun fakeItem(idx: Int, name: String, file: File?): ActionSubject.ActionFile =
                object : ActionSubject.ActionFile {
                    override val displayName: String = name
                    override val mimeTypeHint: String = "image/png"
                    override val sizeBytes: Long? = file?.length()
                    override suspend fun materializeToFile(): Result<File> {
                        calls[idx] = (calls[idx] ?: 0) + 1
                        return if (file != null) Result.success(file)
                        else Result.failure(IllegalStateException("offline"))
                    }
                }

            val collection = ActionSubject.ImageCollection(
                title = "Road Trip",
                items = listOf(
                    fakeItem(0, "alps.png", f0),
                    fakeItem(1, "corrupt.png", null),
                    fakeItem(2, "lake.jpg", f2),
                ),
            )
            val loader = ImageCollectionSlideLoader(collection)

            // Loading slide 0 only materializes slide 0 (not 1 or 2)
            val s0 = loader.resolveFirstAvailable(0)
            assertNotNull(s0)
            assertEquals(0, s0!!.index)
            assertEquals("1 / 3", s0.counterText)
            assertEquals("alps.png", s0.displayName)
            assertEquals(mapOf(0 to 1), calls)

            // Second load hits cache without calling materializeToFile again
            val s0Cached = loader.loadAt(0).getOrThrow()
            assertEquals(f0, s0Cached.media.file)
            assertEquals(1, calls[0])

            // Stepping to broken slide 1 skips gracefully to slide 2
            val sNext = loader.resolveFirstAvailable(1, step = 1)
            assertNotNull(sNext)
            assertEquals(2, sNext!!.index)
            assertEquals("3 / 3", sNext.counterText)
            assertEquals("lake.jpg", sNext.displayName)

            // Negative index wraps cleanly to the end
            assertEquals(2, loader.normalizeIndex(-1))

            // Prefetch warms slide 2 on a fresh loader
            val freshCalls = mutableMapOf<Int, Int>()
            val freshLoader = ImageCollectionSlideLoader(
                ActionSubject.ImageCollection(
                    title = "Prefetch",
                    items = listOf(
                        fakeItem(0, "first.png", f0),
                        object : ActionSubject.ActionFile {
                            override val displayName = "second.jpg"
                            override val mimeTypeHint = "image/jpeg"
                            override val sizeBytes = f2.length()
                            override suspend fun materializeToFile(): Result<File> {
                                freshCalls[1] = (freshCalls[1] ?: 0) + 1
                                return Result.success(f2)
                            }
                        },
                    ),
                )
            )
            freshLoader.prefetch(this, 1)
            repeat(40) {
                if (freshLoader.getCachedFile(1) != null) return@repeat
                delay(10L)
            }
            assertEquals(f2, freshLoader.getCachedFile(1))
            assertEquals(1, freshCalls[1])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `ImageCollectionSlideLoader lazily pages across page boundaries, skips empty pages, bounds cache, and wraps`() = runBlocking {
        val dir = Files.createTempDirectory("e39-paged-slideshow").toFile()
        try {
            val files = (0 until 4).map { i ->
                File(dir, "slide_$i.png").apply { writeBytes(byteArrayOf(i.toByte(), 1, 2, 3)) }
            }
            fun itemFor(idx: Int): ActionSubject.ActionFile = object : ActionSubject.ActionFile {
                override val displayName: String = "slide_$idx.png"
                override val mimeTypeHint: String = "image/png"
                override val sizeBytes: Long = files[idx].length()
                override suspend fun materializeToFile(): Result<File> = Result.success(files[idx])
            }

            var pageFetches = 0
            val collection = ActionSubject.ImageCollection(
                title = "Big Library",
                items = listOf(itemFor(0), itemFor(1)),
                totalCountHint = 5,
                loadNextPage = {
                    pageFetches++
                    when (pageFetches) {
                        // Simulate a page that contained only videos (0 images after filtering)
                        1 -> Result.success(
                            ActionSubject.ImageCollectionPage(items = emptyList(), hasMore = true, totalCountHint = 5)
                        )
                        2 -> Result.success(
                            ActionSubject.ImageCollectionPage(items = listOf(itemFor(2), itemFor(3)), hasMore = false, totalCountHint = 5)
                        )
                        else -> Result.success(
                            ActionSubject.ImageCollectionPage(items = emptyList(), hasMore = false)
                        )
                    }
                },
            )
            val loader = ImageCollectionSlideLoader(collection, maxCachedFileRefs = 2)

            // Slide 0 and 1 come from page 1 without fetching additional pages
            val s0 = loader.resolveFirstAvailable(0)!!
            assertEquals(0, s0.index)
            assertEquals("1 / 5", s0.counterText)
            assertEquals(0, pageFetches)

            val s1 = loader.resolveFirstAvailable(loader.nextTargetIndex(s0.index))!!
            assertEquals(1, s1.index)
            assertEquals("2 / 5", s1.counterText)
            assertEquals(0, pageFetches)

            // Advancing past slide 1 must NOT wrap while hasMore is true; it skips the empty page and loads page 3
            val nextIdx = loader.nextTargetIndex(s1.index)
            assertEquals(2, nextIdx)
            val s2 = loader.resolveFirstAvailable(nextIdx)!!
            assertEquals(2, s2.index)
            assertEquals("3 / 4", s2.counterText) // exact count now known after hasMore = false
            assertEquals(2, pageFetches)
            assertFalse(loader.hasMore)

            // Slide 3 loads, and in-memory LRU cache stays bounded at maxCachedFileRefs = 2 (slide 0 evicted)
            val s3 = loader.resolveFirstAvailable(loader.nextTargetIndex(s2.index))!!
            assertEquals(3, s3.index)
            assertEquals("4 / 4", s3.counterText)
            assertNull(loader.getCachedFile(0))
            assertNotNull(loader.getCachedFile(2))
            assertNotNull(loader.getCachedFile(3))

            // Advancing past the final slide wraps cleanly back to slide 0
            assertEquals(0, loader.nextTargetIndex(s3.index))
            val wrapped = loader.resolveFirstAvailable(loader.nextTargetIndex(s3.index))!!
            assertEquals(0, wrapped.index)
            assertEquals("1 / 4", wrapped.counterText)

            // Collection without totalCountHint displays "N+" while paging and exact total once finished
            var approxFetched = false
            val approxLoader = ImageCollectionSlideLoader(
                ActionSubject.ImageCollection(
                    title = "Unknown Total",
                    items = listOf(itemFor(0), itemFor(1)),
                    totalCountHint = null,
                    loadNextPage = {
                        approxFetched = true
                        Result.success(ActionSubject.ImageCollectionPage(items = listOf(itemFor(2)), hasMore = false))
                    },
                )
            )
            val a0 = approxLoader.resolveFirstAvailable(0)!!
            assertEquals("1 / 2+", a0.counterText)
            assertFalse(approxFetched)
            val a2 = approxLoader.resolveFirstAvailable(2)!!
            assertEquals("3 / 3", a2.counterText)
            assertTrue(approxFetched)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `all slideshow screens carry ScreenDoc partition and AutoDiscover registration`() {
        val discovered = AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses()
        listOf(
            SlideShowAppHomeScreen::class.java,
            AutoSlideshowScreen::class.java,
            AutoSlideshowSettingsScreen::class.java,
            PhotoCollectionGridScreen::class.java,
        ).forEach { clazz ->
            assertNotNull("Missing @ScreenDoc on ${clazz.simpleName}", clazz.getAnnotation(ScreenDoc::class.java))
            assertNotNull("Missing @AppsScreenDocPartition on ${clazz.simpleName}", clazz.getAnnotation(AppsScreenDocPartition::class.java))
            assertTrue("${clazz.simpleName} missing from AutoDiscoveredNodesRegistry", clazz in discovered)
        }
    }
}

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

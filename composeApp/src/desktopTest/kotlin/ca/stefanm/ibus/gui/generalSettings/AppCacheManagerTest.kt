package ca.stefanm.ibus.gui.generalSettings

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.lib.immich.FakeImmichClient
import ca.stefanm.ibus.lib.immich.ImmichSettings
import ca.stefanm.ibus.lib.immich.ImmichSettingsRepository
import ca.stefanm.ibus.lib.immich.ImmichThumbnailCache
import ca.stefanm.ibus.lib.logging.SilentLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppCacheManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newManager(): AppCacheManager {
        val settingsRepo = ImmichSettingsRepository(
            initial = ImmichSettings(serverUrl = "http://immich.local:2283", apiKey = "demo-key"),
            persist = {},
        )
        val thumbCache = ImmichThumbnailCache(FakeImmichClient(settingsRepo), SilentLogger)
        return AppCacheManager(thumbCache)
    }

    @Test
    fun resolveCacheFolderFollowsPrecedenceOrder() {
        assertEquals(
            File("/custom/cache"),
            ConfigurationStorage.resolveCacheFolder(
                env = { key ->
                    when (key) {
                        "E39_CACHE_DIR" -> "/custom/cache"
                        "XDG_CACHE_HOME" -> "/xdg"
                        else -> null
                    }
                },
                userHome = "/home/user",
            ),
        )
        assertEquals(
            File("/xdg/e39"),
            ConfigurationStorage.resolveCacheFolder(
                env = { key -> if (key == "XDG_CACHE_HOME") "/xdg" else null },
                userHome = "/home/user",
            ),
        )
        assertEquals(
            File("/home/user/.cache/e39"),
            ConfigurationStorage.resolveCacheFolder(
                env = { null },
                userHome = "/home/user",
            ),
        )
        assertEquals(
            File("/var/cache/e39"),
            ConfigurationStorage.resolveCacheFolder(
                env = { null },
                userHome = "",
            ),
        )
    }

    @Test
    fun inspectAndClearBucketsSeparatelyAndTogether() {
        val root = tempFolder.newFolder("e39-cache")
        val immichFile = File(root, "immich/slideshow/a.jpg").apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(1500) { 1 })
        }
        val matrixFile = File(root, "matrix/card-images/b.png").apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(2048) { 2 })
        }
        val mailFile = File(root, "mail/attachments/m1/policy.pdf").apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(512) { 3 })
        }

        val manager = newManager()
        val initial = manager.inspectAll(root).associateBy { it.bucket }
        assertEquals(1, initial[AppCacheManager.CacheBucket.IMMICH]!!.fileCount)
        assertEquals(1500L, initial[AppCacheManager.CacheBucket.IMMICH]!!.totalBytes)
        assertEquals(1, initial[AppCacheManager.CacheBucket.MATRIX]!!.fileCount)
        assertEquals(2048L, initial[AppCacheManager.CacheBucket.MATRIX]!!.totalBytes)
        assertEquals(1, initial[AppCacheManager.CacheBucket.MAIL]!!.fileCount)
        assertEquals(512L, initial[AppCacheManager.CacheBucket.MAIL]!!.totalBytes)

        // Clearing IMMICH leaves MATRIX and MAIL untouched
        val clearedImmich = manager.clearBucket(AppCacheManager.CacheBucket.IMMICH, root)
        assertEquals(1, clearedImmich.filesDeleted)
        assertEquals(1500L, clearedImmich.bytesFreed)
        assertFalse(immichFile.exists())
        assertTrue(matrixFile.exists())
        assertTrue(mailFile.exists())

        // Clearing ALL removes remaining MATRIX + MAIL files
        val clearedAll = manager.clearAll(root)
        assertEquals(2, clearedAll.filesDeleted)
        assertEquals(2560L, clearedAll.bytesFreed)
        assertFalse(matrixFile.exists())
        assertFalse(mailFile.exists())
        assertTrue(manager.inspectAll(root).all { it.fileCount == 0 && it.totalBytes == 0L })
    }

    @Test
    fun formatBytesAndScreenRegistration() {
        assertEquals("0 B", AppCacheManager.formatBytes(0L))
        assertEquals("512 B", AppCacheManager.formatBytes(512L))
        assertEquals("2.0 KB", AppCacheManager.formatBytes(2048L))
        assertEquals("1.5 MB", AppCacheManager.formatBytes(1572864L))

        val clazz = CacheSettingsScreen::class.java
        assertNotNull(clazz.getAnnotation(ScreenDoc::class.java))
        assertNotNull(clazz.getAnnotation(SettingsScreenDocPartition::class.java))
        assertTrue(clazz in AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses())
    }
}

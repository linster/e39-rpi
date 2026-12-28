package ca.stefanm.ibus.gui.apps.actionRouter

import ca.stefanm.ibus.gui.apps.fileManager.impl.views.parts.FolderSidebar
import ca.stefanm.ibus.gui.apps.photoBooth.PhotoBoothScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
}

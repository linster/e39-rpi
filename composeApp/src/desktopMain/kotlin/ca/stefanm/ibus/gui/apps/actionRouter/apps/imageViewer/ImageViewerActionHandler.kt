package ca.stefanm.ibus.gui.apps.actionRouter.apps.imageViewer

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowScreen
import ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen
import ca.stefanm.ibus.gui.apps.gallery.PhotoCollectionGridScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

class ImageViewActionHandler @Inject constructor(
    private val mimeTools: MimeTools,
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {

    override val id: String = "imageViewer.view"
    override val verb: ActionVerb = ActionVerb.VIEW
    override val recipient: ActionRecipient = ActionRecipient.IMAGE_VIEWER
    override val priority: Int = 100

    override fun canHandleTyped(subject: ActionSubject.ActionFile): Boolean =
        ActionFileTypes.resolve(subject, mimeTools) == FileType.Picture

    override fun labelTyped(subject: ActionSubject.ActionFile): String = "Open..."

    override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult =
        subject.materializeToFile().fold(
            onSuccess = { file ->
                ImageViewerScreen.openForBrowse(navigationNodeTraverser, file)
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not open image", err)
            },
        )
}

/** Opens any [ActionSubject.ImageCollection] in [PhotoCollectionGridScreen] (#242). */
class ImageCollectionGridActionHandler @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.ImageCollection>(ActionSubject.ImageCollection::class.java) {

    override val id: String = "imageViewer.viewGrid"
    override val verb: ActionVerb = ActionVerb.VIEW
    override val recipient: ActionRecipient = ActionRecipient.IMAGE_VIEWER
    override val priority: Int = 100

    override fun canHandleTyped(subject: ActionSubject.ImageCollection): Boolean =
        subject.items.isNotEmpty()

    override fun labelTyped(subject: ActionSubject.ImageCollection): String =
        "View Pictures (${subject.items.size})..."

    override suspend fun handleTyped(subject: ActionSubject.ImageCollection): ActionResult {
        PhotoCollectionGridScreen.open(navigationNodeTraverser, subject)
        return ActionResult.Handled
    }
}

/** Materializes all images in an [ActionSubject.ImageCollection] and plays them in [AutoSlideshowScreen] (#242). */
class ImageCollectionSlideshowActionHandler @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.ImageCollection>(ActionSubject.ImageCollection::class.java) {

    override val id: String = "slideshow.playCollection"
    override val verb: ActionVerb = ActionVerb.VIEW
    override val recipient: ActionRecipient = ActionRecipient.SLIDESHOW
    override val priority: Int = 95

    override fun canHandleTyped(subject: ActionSubject.ImageCollection): Boolean =
        subject.items.isNotEmpty()

    override fun labelTyped(subject: ActionSubject.ImageCollection): String =
        "Play Slideshow (${subject.items.size})..."

    override suspend fun handleTyped(subject: ActionSubject.ImageCollection): ActionResult {
        val files = mutableListOf<File>()
        var firstFailure: Throwable? = null
        withContext(Dispatchers.IO) {
            for (item in subject.items) {
                item.materializeToFile().fold(
                    onSuccess = { files += it },
                    onFailure = { if (firstFailure == null) firstFailure = it },
                )
            }
        }
        if (files.isEmpty()) {
            return ActionResult.Failed(
                firstFailure?.message ?: "Could not load pictures for slideshow",
                firstFailure,
            )
        }
        AutoSlideshowScreen.openWithFiles(navigationNodeTraverser, files, title = subject.title)
        return ActionResult.Handled
    }
}

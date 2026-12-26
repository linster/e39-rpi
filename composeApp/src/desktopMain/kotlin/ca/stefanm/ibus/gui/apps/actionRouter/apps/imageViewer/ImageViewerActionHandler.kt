package ca.stefanm.ibus.gui.apps.actionRouter.apps.imageViewer

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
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

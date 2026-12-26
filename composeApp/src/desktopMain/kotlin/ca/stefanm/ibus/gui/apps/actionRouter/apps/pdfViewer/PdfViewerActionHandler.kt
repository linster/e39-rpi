package ca.stefanm.ibus.gui.apps.actionRouter.apps.pdfViewer

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.pdfViewer.PdfViewerScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import javax.inject.Inject

class PdfViewActionHandler @Inject constructor(
    private val mimeTools: MimeTools,
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {

    override val id: String = "pdfViewer.view"
    override val verb: ActionVerb = ActionVerb.VIEW
    override val recipient: ActionRecipient = ActionRecipient.PDF_VIEWER
    override val priority: Int = 100

    override fun canHandleTyped(subject: ActionSubject.ActionFile): Boolean =
        ActionFileTypes.resolve(subject, mimeTools) == FileType.PDF

    override fun labelTyped(subject: ActionSubject.ActionFile): String = "Open..."

    override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult =
        subject.materializeToFile().fold(
            onSuccess = { file ->
                PdfViewerScreen.openWithFilename(navigationNodeTraverser, filename = file)
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not open PDF", err)
            },
        )
}

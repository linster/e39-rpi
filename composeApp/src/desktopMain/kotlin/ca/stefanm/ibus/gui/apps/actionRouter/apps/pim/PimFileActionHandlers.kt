package ca.stefanm.ibus.gui.apps.actionRouter.apps.pim

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.actions.awaitSidePaneSelection
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.pim.email.repo.MailRepository
import ca.stefanm.ibus.gui.pim.email.repo.api.MailComposeRepo
import ca.stefanm.ibus.gui.pim.email.repo.api.MailFormat
import ca.stefanm.ibus.gui.pim.email.views.MailComposeScreen
import java.io.File
import javax.inject.Inject

/**
 * Attaches any [ActionSubject.ActionFile] (File Manager, Matrix Chat, Immich, or received email
 * attachment) to an outgoing email draft in [MailComposeScreen] (#242).
 *
 * If a draft is already in progress in [MailComposeRepo], prompts whether to add the file to the
 * current draft or start a new draft instead of silently discarding unsent text.
 */
class EmailAttachFileActionHandler @Inject constructor(
    private val mailComposeRepo: MailComposeRepo,
    private val modalMenuService: ModalMenuService,
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {

    private enum class DraftChoice { ADD_TO_CURRENT, NEW_DRAFT }

    override val id: String = "pim.email.attachFile"
    override val verb: ActionVerb = ActionVerb.ATTACH
    override val recipient: ActionRecipient = ActionRecipient.EMAIL
    override val priority: Int = 60

    override fun canHandleTyped(subject: ActionSubject.ActionFile): Boolean {
        val size = subject.sizeBytes
        return size == null || size <= MailRepository.MAX_TOTAL_ATTACHMENT_BYTES
    }

    override fun labelTyped(subject: ActionSubject.ActionFile): String = "Attach to Email..."

    override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult =
        subject.materializeToFile().fold(
            onSuccess = { file ->
                val size = file.length()
                if (size > MailRepository.MAX_TOTAL_ATTACHMENT_BYTES) {
                    return ActionResult.Failed(
                        "File is too large for email (${MailFormat.size(size)}, max 25 MB)"
                    )
                }
                val displayName = subject.displayName.ifBlank { file.name }
                val mimeHint = subject.mimeTypeHint
                if (mailComposeRepo.draft.value != null) {
                    promptAndAttach(file, displayName, mimeHint)
                } else {
                    attachToNewDraftAndOpen(file, displayName, mimeHint)
                }
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not load file to attach", err)
            },
        )

    private fun attachToNewDraftAndOpen(file: File, displayName: String, mimeHint: String?): ActionResult {
        mailComposeRepo.startNew()
        return mailComposeRepo.addAttachment(file, displayName = displayName, mimeType = mimeHint).fold(
            onSuccess = {
                MailComposeScreen.open(navigationNodeTraverser)
                ActionResult.Handled
            },
            onFailure = { err ->
                mailComposeRepo.discard()
                ActionResult.Failed(err.message ?: "Could not attach $displayName", err)
            },
        )
    }

    private suspend fun promptAndAttach(file: File, displayName: String, mimeHint: String?): ActionResult {
        val existingSubject = mailComposeRepo.draft.value?.subject?.ifBlank { "(no subject)" } ?: "(no subject)"
        val choice = awaitSidePaneSelection<DraftChoice>(modalMenuService) { onSelected, onCancelled ->
            @Composable {
                SidePanelMenu.SidePanelMenu(
                    title = "Attach to Email",
                    text = @Composable {
                        InfoLabel(displayName)
                        InfoLabel("Open draft: $existingSubject")
                    },
                    buttons = listOf(
                        TextMenuItem(
                            title = "Add to Draft",
                            onClicked = { onSelected(DraftChoice.ADD_TO_CURRENT) },
                        ),
                        TextMenuItem(
                            title = "New Draft",
                            onClicked = { onSelected(DraftChoice.NEW_DRAFT) },
                        ),
                        TextMenuItem(
                            title = "Cancel",
                            onClicked = onCancelled,
                        ),
                    ),
                )
            }
        } ?: return ActionResult.Cancelled()

        return when (choice) {
            DraftChoice.ADD_TO_CURRENT ->
                mailComposeRepo.addAttachment(file, displayName = displayName, mimeType = mimeHint).fold(
                    onSuccess = {
                        MailComposeScreen.open(navigationNodeTraverser)
                        ActionResult.Handled
                    },
                    onFailure = { err ->
                        ActionResult.Failed(err.message ?: "Could not attach $displayName", err)
                    },
                )

            DraftChoice.NEW_DRAFT -> attachToNewDraftAndOpen(file, displayName, mimeHint)
        }
    }
}

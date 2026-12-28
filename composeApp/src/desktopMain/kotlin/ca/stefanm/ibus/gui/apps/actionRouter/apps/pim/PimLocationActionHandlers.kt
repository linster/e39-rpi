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
import ca.stefanm.ibus.gui.pim.calendar.views.editor.CalendarEventEditScreen
import ca.stefanm.ibus.gui.pim.calendar.views.editor.TodoItemEditorScreen
import ca.stefanm.ibus.gui.pim.email.repo.api.MailComposeRepo
import ca.stefanm.ibus.gui.pim.email.views.MailComposeScreen
import com.javadocmd.simplelatlng.LatLng
import java.util.Locale
import javax.inject.Inject

/** Shared formatting helpers for sharing [ActionSubject.LocationSubject] into PIM apps (#241). */
object PimLocationFormatter {

    fun formatCoordinates(location: LatLng): String =
        String.format(Locale.US, "%.5f, %.5f", location.latitude, location.longitude)

    fun formatGeoUri(location: LatLng): String =
        String.format(Locale.US, "geo:%.6f,%.6f", location.latitude, location.longitude)

    /** Concise single-line location value suitable for a calendar event `LOCATION` field. */
    fun formatLocationField(subject: ActionSubject.LocationSubject, location: LatLng): String {
        val address = subject.address?.trim()?.takeIf { it.isNotEmpty() }
        if (address != null) return address
        val coords = formatCoordinates(location)
        val name = subject.displayName.trim()
        return if (name.isEmpty() || name == coords) coords else "$name ($coords)"
    }

    /** Multi-line plain text block suitable for an email body, calendar notes, or to-do description. */
    fun formatBodyText(subject: ActionSubject.LocationSubject, location: LatLng): String =
        buildList {
            val name = subject.displayName.trim()
            if (name.isNotEmpty()) add(name)
            subject.subtitle?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            subject.address?.trim()?.takeIf {
                it.isNotEmpty() && !it.equals(name, ignoreCase = true)
            }?.let { add(it) }
            add("Coordinates: ${formatCoordinates(location)}")
            add(formatGeoUri(location))
        }.joinToString("\n")
}

/**
 * Shares any [ActionSubject.LocationSubject] into [MailComposeScreen] (#241).
 *
 * If an email draft is already open in [MailComposeRepo], prompts whether to append the location
 * to the current draft or start a new draft instead of silently overwriting unsent text.
 */
class EmailSendLocationActionHandler @Inject constructor(
    private val mailComposeRepo: MailComposeRepo,
    private val modalMenuService: ModalMenuService,
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.LocationSubject>(ActionSubject.LocationSubject::class.java) {

    override val id: String = "pim.email.sendLocation"
    override val verb: ActionVerb = ActionVerb.SEND
    override val recipient: ActionRecipient = ActionRecipient.EMAIL
    override val priority: Int = 70

    override fun canHandleTyped(subject: ActionSubject.LocationSubject): Boolean = true

    override fun labelTyped(subject: ActionSubject.LocationSubject): String = "Send via Email..."

    private enum class DraftChoice { APPEND, NEW_DRAFT }

    override suspend fun handleTyped(subject: ActionSubject.LocationSubject): ActionResult =
        subject.resolveLocation().fold(
            onSuccess = { location ->
                val bodyBlock = PimLocationFormatter.formatBodyText(subject, location)
                val existingDraft = mailComposeRepo.draft.value
                if (existingDraft != null) {
                    showDraftChoicePrompt(subject.displayName, bodyBlock)
                } else {
                    startNewDraftAndOpen(subject.displayName, bodyBlock)
                    ActionResult.Handled
                }
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not resolve location", err)
            },
        )

    private fun startNewDraftAndOpen(subjectLine: String, bodyBlock: String) {
        mailComposeRepo.startNew()
        mailComposeRepo.setSubject(subjectLine)
        mailComposeRepo.setText(bodyBlock)
        MailComposeScreen.open(navigationNodeTraverser)
    }

    private fun appendToCurrentDraftAndOpen(subjectLine: String, bodyBlock: String) {
        val current = mailComposeRepo.draft.value
        if (current == null) {
            startNewDraftAndOpen(subjectLine, bodyBlock)
            return
        }
        if (current.subject.isBlank()) {
            mailComposeRepo.setSubject(subjectLine)
        }
        val combined = if (current.text.isBlank()) {
            bodyBlock
        } else {
            "${current.text.trimEnd()}\n\n$bodyBlock"
        }
        mailComposeRepo.setText(combined)
        MailComposeScreen.open(navigationNodeTraverser)
    }

    private suspend fun showDraftChoicePrompt(subjectLine: String, bodyBlock: String): ActionResult {
        val choice = awaitSidePaneSelection<DraftChoice>(modalMenuService) { onSelected, onCancelled ->
            @Composable {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = "Email Location",
                    tag = "EmailSendLocationActionHandler:draftChoice",
                    onGoBack = onCancelled,
                    text = @Composable {
                        InfoLabel(subjectLine)
                        InfoLabel("A draft is already open.")
                    },
                    buttons = listOf(
                        TextMenuItem(
                            title = "Append to Current Draft",
                            onClicked = { onSelected(DraftChoice.APPEND) },
                        ),
                        TextMenuItem(
                            title = "Start New Draft",
                            onClicked = { onSelected(DraftChoice.NEW_DRAFT) },
                        ),
                    ),
                )
            }
        } ?: return ActionResult.Cancelled()

        when (choice) {
            DraftChoice.APPEND -> appendToCurrentDraftAndOpen(subjectLine, bodyBlock)
            DraftChoice.NEW_DRAFT -> startNewDraftAndOpen(subjectLine, bodyBlock)
        }
        return ActionResult.Handled
    }
}

/**
 * Opens [CalendarEventEditScreen] prefilled with a [ActionSubject.LocationSubject]'s name,
 * location field, and formatted address/coordinates notes (#241).
 */
class CalendarAttachLocationActionHandler @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.LocationSubject>(ActionSubject.LocationSubject::class.java) {

    override val id: String = "pim.calendar.createEvent"
    override val verb: ActionVerb = ActionVerb.ATTACH
    override val recipient: ActionRecipient = ActionRecipient.CALENDAR
    override val priority: Int = 65

    override fun canHandleTyped(subject: ActionSubject.LocationSubject): Boolean = true

    override fun labelTyped(subject: ActionSubject.LocationSubject): String = "Add to Calendar..."

    override suspend fun handleTyped(subject: ActionSubject.LocationSubject): ActionResult =
        subject.resolveLocation().fold(
            onSuccess = { location ->
                CalendarEventEditScreen.createPrefilledEvent(
                    navigationNodeTraverser = navigationNodeTraverser,
                    summary = subject.displayName,
                    location = PimLocationFormatter.formatLocationField(subject, location),
                    description = PimLocationFormatter.formatBodyText(subject, location),
                )
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not resolve location", err)
            },
        )
}

/**
 * Opens [TodoItemEditorScreen] prefilled with a [ActionSubject.LocationSubject]'s name and
 * address/coordinates notes (#241).
 */
class TodoCreateFromLocationActionHandler @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.LocationSubject>(ActionSubject.LocationSubject::class.java) {

    override val id: String = "pim.todo.createFromLocation"
    override val verb: ActionVerb = ActionVerb.ATTACH
    override val recipient: ActionRecipient = ActionRecipient.TODO
    override val priority: Int = 60

    override fun canHandleTyped(subject: ActionSubject.LocationSubject): Boolean = true

    override fun labelTyped(subject: ActionSubject.LocationSubject): String = "Add to To-do List..."

    override suspend fun handleTyped(subject: ActionSubject.LocationSubject): ActionResult =
        subject.resolveLocation().fold(
            onSuccess = { location ->
                TodoItemEditorScreen.createPrefilledTodo(
                    navigationNodeTraverser = navigationNodeTraverser,
                    summary = subject.displayName,
                    description = PimLocationFormatter.formatBodyText(subject, location),
                )
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not resolve location", err)
            },
        )
}

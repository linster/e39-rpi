package ca.stefanm.ibus.gui.apps.actionRouter.apps.pim

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.actions.awaitSidePaneSelection
import ca.stefanm.ibus.gui.generalSettings.AppCacheManager
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarAttachmentBackend
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarAttachmentLimits
import ca.stefanm.ibus.gui.pim.calendar.repo.api.EventScope
import ca.stefanm.ibus.gui.pim.calendar.views.editor.CalendarEventEditScreen
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.AgendaCalendarEventData
import ca.stefanm.ibus.gui.pim.email.repo.MailRepository
import ca.stefanm.ibus.gui.pim.email.repo.api.MailComposeRepo
import ca.stefanm.ibus.gui.pim.email.repo.api.MailFormat
import ca.stefanm.ibus.gui.pim.email.views.MailComposeScreen
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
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

/**
 * Attaches any [ActionSubject.ActionFile] (File Manager, Photo Booth, Matrix Chat, Immich, or
 * email attachment) to a new or existing upcoming calendar event, gated synchronously on at least
 * one writable calendar reporting `supportsAttachments == true` (#243).
 */
class CalendarAttachFileActionHandler @Inject constructor(
    private val calendarBackend: CalendarAttachmentBackend,
    private val modalMenuService: ModalMenuService,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val notificationHub: NotificationHub,
) : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {

    private enum class AttachTarget { CREATE_NEW, ATTACH_EXISTING }

    override val id: String = "pim.calendar.attachFile"
    override val verb: ActionVerb = ActionVerb.ATTACH
    override val recipient: ActionRecipient = ActionRecipient.CALENDAR
    override val priority: Int = 55

    override fun canHandleTyped(subject: ActionSubject.ActionFile): Boolean {
        if (!calendarBackend.hasWritableAttachmentCalendar()) return false
        val size = subject.sizeBytes
        return size == null || size <= CalendarAttachmentLimits.MAX_SINGLE_ATTACHMENT_BYTES
    }

    override fun labelTyped(subject: ActionSubject.ActionFile): String = "Attach to Calendar Event..."

    override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult {
        val file = subject.materializeToFile().getOrElse { err ->
            return ActionResult.Failed(err.message ?: "Could not load file to attach", err)
        }
        val displayName = subject.displayName.ifBlank { file.name }
        val pending = CalendarAttachmentBackend.readLocalAttachment(
            file = file,
            displayName = displayName,
            mimeTypeHint = subject.mimeTypeHint,
        ).getOrElse { err ->
            return ActionResult.Failed(err.message ?: "Cannot attach $displayName", err)
        }

        val choice = awaitSidePaneSelection<AttachTarget>(modalMenuService) { onSelected, onCancelled ->
            @Composable {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = "Attach to Calendar",
                    tag = "CalendarAttachFileActionHandler:target",
                    onGoBack = onCancelled,
                    text = @Composable {
                        InfoLabel(pending.displayName)
                        InfoLabel(AppCacheManager.formatBytes(pending.sizeBytes))
                    },
                    buttons = listOf(
                        TextMenuItem(
                            title = "Create New Event...",
                            onClicked = { onSelected(AttachTarget.CREATE_NEW) },
                        ),
                        TextMenuItem(
                            title = "Attach to Existing Event...",
                            onClicked = { onSelected(AttachTarget.ATTACH_EXISTING) },
                        ),
                    ),
                )
            }
        } ?: return ActionResult.Cancelled()

        return when (choice) {
            AttachTarget.CREATE_NEW -> {
                CalendarEventEditScreen.createPrefilledEvent(
                    navigationNodeTraverser = navigationNodeTraverser,
                    initialAttachments = listOf(pending),
                )
                ActionResult.Handled
            }

            AttachTarget.ATTACH_EXISTING -> attachToUpcomingEvent(pending)
        }
    }

    private suspend fun attachToUpcomingEvent(
        pending: ca.stefanm.ibus.gui.pim.calendar.repo.api.PendingCalendarAttachment,
    ): ActionResult {
        val events = calendarBackend.upcomingAttachmentEvents().getOrElse { err ->
            return ActionResult.Failed(err.message ?: "Could not load upcoming calendar events", err)
        }
        if (events.isEmpty()) {
            return ActionResult.Failed("No upcoming events in attachment-capable calendars")
        }
        val zone = TimeZone.currentSystemDefault()
        val chosen = awaitSidePaneSelection<AgendaCalendarEventData>(modalMenuService) { onSelected, onCancelled ->
            @Composable {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = "Choose Event",
                    tag = "CalendarAttachFileActionHandler:pickEvent",
                    onGoBack = onCancelled,
                    text = @Composable {
                        InfoLabel(pending.displayName)
                    },
                    buttons = events.map { ev ->
                        TextMenuItem(
                            title = formatEventPickerLabel(ev, zone),
                            onClicked = { onSelected(ev) },
                        )
                    },
                )
            }
        } ?: return ActionResult.Cancelled()

        val ref = chosen.eventRef
            ?: return ActionResult.Failed("Selected event cannot be modified")
        return calendarBackend.addAttachmentToEvent(
            ref = ref,
            scope = EventScope.THIS_OCCURRENCE,
            file = pending.file,
            displayName = pending.displayName,
            mimeTypeHint = pending.mimeType,
        ).fold(
            onSuccess = {
                notificationHub.postNotificationBackground(
                    Notification(
                        Notification.NotificationImage.MESSAGE_CIRCLE,
                        "Attached to event",
                        "${pending.displayName} → ${chosen.headerText}",
                    )
                )
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not attach to ${chosen.headerText}", err)
            },
        )
    }

    companion object {
        internal fun formatEventPickerLabel(event: AgendaCalendarEventData, zone: TimeZone): String {
            val ldt = event.start.toLocalDateTime(zone)
            val month = ldt.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
            val whenText = if (event.allDayEvent) {
                "${ldt.day} $month"
            } else {
                "%d %s %02d:%02d".format(ldt.day, month, ldt.hour, ldt.minute)
            }
            return "${event.headerText} ($whenText)"
        }
    }
}

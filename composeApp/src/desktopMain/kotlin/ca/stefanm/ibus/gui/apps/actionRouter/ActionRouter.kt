package ca.stefanm.ibus.gui.apps.actionRouter

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ResolvedAction
import ca.stefanm.ibus.gui.apps.actionRouter.actions.awaitSidePaneSelection
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Domain-agnostic Intent-style router (#236).
 *
 * Apps contribute [ActionHandler] implementations via Dagger `@IntoSet` in [ActionRouterModule];
 * callers query [availableActions] to build sidebars/menus or invoke [dispatch] / [launch] to
 * route `(subject, verb, recipient?)` without coupling to individual target apps.
 */
class ActionRouter @Inject constructor(
    private val notificationHub: NotificationHub,
    private val coroutineScope: CoroutineScope,
    private val logger: Logger,
    private val handlers: Set<@JvmSuppressWildcards ActionHandler>,
    private val modalMenuService: ModalMenuService,
) {

    companion object {
        private const val TAG = "ActionRouter"
    }

    /**
     * Queries all registered [ActionHandler]s that can handle [subject], optionally filtered
     * by [verb] and/or [recipient], sorted deterministically for sidebars and chooser menus.
     */
    fun availableActions(
        subject: ActionSubject,
        verb: ActionVerb? = null,
        recipient: ActionRecipient? = null,
    ): List<ResolvedAction> = matchingHandlers(subject, verb, recipient).map { handler ->
        val label = handler.label(subject)
        ResolvedAction(
            id = handler.id,
            verb = handler.verb,
            recipient = handler.recipient,
            label = label,
            invoke = {
                coroutineScope.launch(Dispatchers.IO) {
                    executeHandler(handler, subject, postNotification = true)
                }
            },
        )
    }

    /** Non-suspend fire-and-forget entry point for UI `onClicked` callbacks. */
    fun launch(
        subject: ActionSubject,
        verb: ActionVerb,
        recipient: ActionRecipient? = null,
        postNotification: Boolean = true,
    ) {
        coroutineScope.launch(Dispatchers.IO) {
            dispatch(subject, verb, recipient, postNotification)
        }
    }

    /**
     * Dispatches `(subject, verb, recipient)` to a matching registered [ActionHandler]:
     * - 0 matches: notifies unsupported (if [postNotification]) and returns [ActionResult.Failed].
     * - 1 match: runs the handler directly.
     * - >1 matches: opens a chooser side pane via [modalMenuService], suspends until the user picks
     *   a handler or cancels, and returns the chosen handler's [ActionResult] (or
     *   [ActionResult.Cancelled] if dismissed).
     */
    suspend fun dispatch(
        subject: ActionSubject,
        verb: ActionVerb,
        recipient: ActionRecipient? = null,
        postNotification: Boolean = true,
    ): ActionResult {
        val matches = matchingHandlers(subject, verb, recipient)
        return when (matches.size) {
            0 -> {
                val targetName = recipient?.displayName ?: verb.name.lowercase()
                val msg = "No handler available to $targetName"
                if (postNotification) {
                    notificationHub.postNotificationBackground(
                        Notification(
                            recipient?.notificationIcon ?: Notification.NotificationImage.ALERT_TRIANGLE,
                            "Action unavailable",
                            msg,
                        )
                    )
                }
                ActionResult.Failed(msg)
            }

            1 -> executeHandler(matches.single(), subject, postNotification)

            else -> showHandlerChooser(verb, subject, matches, postNotification)
        }
    }

    private fun matchingHandlers(
        subject: ActionSubject,
        verb: ActionVerb?,
        recipient: ActionRecipient?,
    ): List<ActionHandler> = handlers
        .asSequence()
        .filter { verb == null || it.verb == verb }
        .filter { recipient == null || it.recipient == recipient }
        .filter { handler ->
            runCatching { handler.canHandle(subject) }.getOrElse { err ->
                logger.w(TAG, "Handler '${handler.id}'.canHandle threw: ${err.message}")
                false
            }
        }
        .sortedWith(
            compareBy<ActionHandler> { it.verb.ordinal }
                .thenByDescending { it.priority }
                .thenBy { it.label(subject).lowercase() }
                .thenBy { it.id }
        )
        .toList()

    private suspend fun executeHandler(
        handler: ActionHandler,
        subject: ActionSubject,
        postNotification: Boolean,
    ): ActionResult {
        val result = try {
            handler.handle(subject)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.w(TAG, "Handler '${handler.id}' failed: ${e.message}")
            ActionResult.Failed(e.message ?: "Action failed", e)
        }

        if (postNotification) {
            when (result) {
                ActionResult.Handled -> Unit
                is ActionResult.Cancelled -> result.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                    notificationHub.postNotificationBackground(
                        Notification(
                            handler.recipient.notificationIcon,
                            handler.recipient.displayName,
                            reason,
                        )
                    )
                }
                is ActionResult.Failed -> notificationHub.postNotificationBackground(
                    Notification(
                        Notification.NotificationImage.ALERT_TRIANGLE,
                        handler.recipient.displayName,
                        result.message,
                    )
                )
            }
        }
        return result
    }

    private suspend fun showHandlerChooser(
        verb: ActionVerb,
        subject: ActionSubject,
        matches: List<ActionHandler>,
        postNotification: Boolean,
    ): ActionResult {
        val title = "${verb.name.lowercase().replaceFirstChar { it.uppercase() }} with..."
        val subjectLabel = when (subject) {
            is ActionSubject.ActionFile -> subject.displayName
            is ActionSubject.ImageCollection -> {
                val count = subject.displayCountLabel
                if (count.isNotEmpty()) "${subject.title} ($count)" else subject.title
            }
            is ActionSubject.FolderSubject -> subject.displayName
            is ActionSubject.LocationSubject -> subject.displayName
        }
        val chosen = awaitSidePaneSelection<ActionHandler>(modalMenuService) { onSelected, onCancelled ->
            @Composable {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = title,
                    tag = "$TAG:Chooser:${verb.name}",
                    onGoBack = onCancelled,
                    text = @Composable {
                        InfoLabel(subjectLabel)
                    },
                    buttons = matches.map { handler ->
                        TextMenuItem(
                            title = handler.label(subject),
                            onClicked = { onSelected(handler) },
                        )
                    },
                )
            }
        } ?: return ActionResult.Cancelled()

        return executeHandler(chosen, subject, postNotification)
    }
}

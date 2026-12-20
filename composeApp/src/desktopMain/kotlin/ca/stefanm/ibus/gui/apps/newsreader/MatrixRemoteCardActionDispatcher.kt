package ca.stefanm.ibus.gui.apps.newsreader

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.apps.pdfViewer.PdfViewerScreen
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.lib.logging.Logger
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import javax.inject.Inject

/**
 * Outcome of dispatching a RemoteCompose card HostAction through Matrix (#203).
 */
sealed class RemoteCardActionResult {
    data class Dispatched(val summary: String) : RemoteCardActionResult()
    data class OpenDetails(val eventId: EventId, val payload: String?) : RemoteCardActionResult()
    data class OpenedMxcFile(val file: File) : RemoteCardActionResult()
    data class Failed(val message: String) : RemoteCardActionResult()
}

/**
 * Reusable generic Matrix HostAction dispatcher for RemoteCompose cards (#203).
 *
 * Bridges RemoteCompose `HostNamedActionOperation` callbacks directly onto [MatrixNewsreaderRepository]
 * (Trixnity + H2 outbox + `OkioMediaStore`), making the same renderer usable inside both the
 * standalone Newsreader app and Matrix Chat (`#187`):
 *  - `matrix:react` (payload: emoji key like `"✅"`, `"🔖"`) → `m.reaction` via Trixnity outbox
 *  - `matrix:redact` → `m.room.redaction`
 *  - `matrix:rpc` (payload: JSON `{"op":"...","args":{...}}` or bare op string) → `dev.esquilax.card.rpc`
 *  - `matrix:open_mxc` (payload: `mxc://...`) → download via `OkioMediaStore` & open in `PdfViewerScreen`
 *  - `dripfeed:view_more` / `dripfeed:open` → returns [RemoteCardActionResult.OpenDetails]
 *  - Legacy `dripfeed:dismiss` / `dripfeed:bookmark` → mapped to `matrix:react` (`✅` / `🔖`)
 */
@ApplicationScope
class MatrixRemoteCardActionDispatcher @Inject constructor(
    private val repository: MatrixNewsreaderRepository,
    private val notificationHub: NotificationHub,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val logger: Logger,
) {
    companion object {
        private const val TAG = "MatrixCardActionDisp"
        private val json = Json { ignoreUnknownKeys = true }
    }

    suspend fun dispatch(
        accountId: MatrixAccountId,
        roomId: RoomId,
        eventId: EventId,
        actionName: String,
        payload: String?,
        postNotification: Boolean = true,
        onViewMore: (() -> Unit)? = null,
    ): RemoteCardActionResult {
        val result: RemoteCardActionResult = when (actionName.trim()) {
            DripfeedMatrixActions.MATRIX_REACT -> {
                val key = payload?.trim()?.takeIf { it.isNotEmpty() } ?: DripfeedMatrixActions.REACT_DISMISS
                repository.sendReaction(accountId, roomId, eventId, key).fold(
                    onSuccess = { RemoteCardActionResult.Dispatched("Sent reaction $key") },
                    onFailure = { RemoteCardActionResult.Failed("Reaction $key failed: ${it.message}") },
                )
            }

            DripfeedMatrixActions.DRIPFEED_DISMISS -> {
                repository.sendReaction(accountId, roomId, eventId, DripfeedMatrixActions.REACT_DISMISS).fold(
                    onSuccess = { RemoteCardActionResult.Dispatched("Dismissed article") },
                    onFailure = { RemoteCardActionResult.Failed("Dismiss failed: ${it.message}") },
                )
            }

            DripfeedMatrixActions.DRIPFEED_BOOKMARK -> {
                repository.sendReaction(accountId, roomId, eventId, DripfeedMatrixActions.REACT_BOOKMARK).fold(
                    onSuccess = { RemoteCardActionResult.Dispatched("Saved article") },
                    onFailure = { RemoteCardActionResult.Failed("Save failed: ${it.message}") },
                )
            }

            DripfeedMatrixActions.MATRIX_REDACT -> {
                repository.redactEvent(accountId, roomId, eventId).fold(
                    onSuccess = { RemoteCardActionResult.Dispatched("Redacted event") },
                    onFailure = { RemoteCardActionResult.Failed("Redact failed: ${it.message}") },
                )
            }

            DripfeedMatrixActions.MATRIX_RPC -> {
                val (op, args) = parseRpcPayload(payload)
                if (op == null) {
                    RemoteCardActionResult.Failed("Invalid matrix:rpc payload")
                } else {
                    repository.sendCardRpc(
                        accountId = accountId,
                        roomId = roomId,
                        op = op,
                        targetEventId = eventId,
                        args = args,
                    ).fold(
                        onSuccess = { reqId -> RemoteCardActionResult.Dispatched("Sent RPC '$op' ($reqId)") },
                        onFailure = { RemoteCardActionResult.Failed("RPC '$op' failed: ${it.message}") },
                    )
                }
            }

            DripfeedMatrixActions.MATRIX_OPEN_MXC -> {
                val mxc = payload?.trim().orEmpty()
                if (!mxc.startsWith("mxc://")) {
                    RemoteCardActionResult.Failed("Invalid mxc:// URI")
                } else {
                    val cacheDir = File(ConfigurationStorage.e39BaseFolder, "matrix/mxc-pdf-cache")
                    val safeName = mxc.removePrefix("mxc://").replace(Regex("[^a-zA-Z0-9._-]+"), "_") + ".pdf"
                    val targetFile = File(cacheDir, safeName)
                    val fileResult = if (targetFile.isFile && targetFile.length() > 0L) {
                        Result.success(targetFile)
                    } else {
                        repository.downloadMxcToFile(accountId, mxc, targetFile)
                    }
                    fileResult.fold(
                        onSuccess = { file ->
                            PdfViewerScreen.openWithFilename(navigationNodeTraverser, filename = file)
                            RemoteCardActionResult.OpenedMxcFile(file)
                        },
                        onFailure = { RemoteCardActionResult.Failed("Could not open PDF: ${it.message}") },
                    )
                }
            }

            DripfeedMatrixActions.DRIPFEED_VIEW_MORE,
            DripfeedMatrixActions.DRIPFEED_OPEN -> {
                onViewMore?.invoke()
                RemoteCardActionResult.OpenDetails(eventId = eventId, payload = payload)
            }

            else -> {
                logger.w(TAG, "Unhandled RemoteCompose HostAction '$actionName' (payload=$payload)")
                RemoteCardActionResult.Failed("Unknown card action '$actionName'")
            }
        }

        if (postNotification) {
            when (result) {
                is RemoteCardActionResult.Dispatched -> notificationHub.postNotificationBackground(
                    Notification(Notification.NotificationImage.MESSAGE_CIRCLE, "Newsreader", result.summary)
                )
                is RemoteCardActionResult.Failed -> notificationHub.postNotificationBackground(
                    Notification(Notification.NotificationImage.ALERT_TRIANGLE, "Newsreader", result.message)
                )
                is RemoteCardActionResult.OpenDetails,
                is RemoteCardActionResult.OpenedMxcFile -> Unit
            }
        }

        return result
    }

    internal fun parseRpcPayload(payload: String?): Pair<String?, Map<String, JsonElement>> {
        val trimmed = payload?.trim().orEmpty()
        if (trimmed.isEmpty()) return null to emptyMap()
        if (trimmed.startsWith("{")) {
            val obj = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
                ?: return null to emptyMap()
            val op = obj["op"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val args = (obj["args"] as? JsonObject)?.toMap()
                ?: obj.filterKeys { it != "op" }
            return op to args
        }
        return trimmed to emptyMap()
    }
}

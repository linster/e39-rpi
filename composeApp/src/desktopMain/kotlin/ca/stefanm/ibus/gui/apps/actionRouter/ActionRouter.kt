package ca.stefanm.ibus.gui.apps.actionRouter

import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen
import ca.stefanm.ibus.gui.apps.pdfViewer.PdfViewerScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import java.io.File
import javax.inject.Inject

/**
 * Domain-agnostic request to show a geographic location on the map (#234, #236).
 *
 * Callers (such as RemoteCompose cards via `map:show_poi`, Calendar events, or Contacts) may
 * provide direct `(lat, lon)` coordinates for instant offline display and/or an [address] string
 * for optional geocoding fallback.
 */
data class MapPointRequest(
    val lat: Double? = null,
    val lon: Double? = null,
    val label: String? = null,
    val subtitle: String? = null,
    val address: String? = null,
) {
    val hasCoordinates: Boolean
        get() = lat != null && lon != null &&
            lat.isFinite() && lon.isFinite() &&
            lat in -90.0..90.0 && lon in -180.0..180.0

    val hasAddress: Boolean
        get() = !address.isNullOrBlank()

    val isValid: Boolean
        get() = hasCoordinates || hasAddress

    val displayLabel: String
        get() = label?.trim()?.takeIf { it.isNotEmpty() }
            ?: address?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (hasCoordinates) "%.5f, %.5f".format(lat, lon) else "Map Point"
}

class ActionRouter @Inject constructor(
    private val mimeTools: MimeTools,
    private val notificationHub: NotificationHub,
    private val navigationNodeTraverser: NavigationNodeTraverser
) {

    // TODO(#236, #198): Replace hardcoded FileAction.VIEW dispatch with a central queryable
    //  handler registry (`availableFileActions` / `availableFolderActions`) so FileSidebar,
    //  FolderSidebar, and cross-app intents all resolve actions through one Intent-style API.
    fun handleFileAction(file : File, action: FileAction) {
        if (action == FileAction.VIEW) {
            viewFile(file, mimeTools.getFileTypeForFile(file))
        }
    }

    /**
     * Stub entry point for "open a map point" cross-app intents (e.g. RemoteCompose `map:show_poi`
     * HostActions from #234, Calendar event locations, or Contact addresses).
     *
     * TODO(#234, #236): Implement real map-point routing once the unified ActionRouter and
     *  `MapScreen` ad-hoc temporary POI support land:
     *  1. If `request.hasCoordinates`, navigate to `MapScreen` centered on `(lat, lon)` at
     *     street/neighbourhood zoom with a temporary labeled POI marker (`label` + `subtitle`)
     *     that does not pollute the saved POI database unless the user selects "Save as POI"
     *     or "Navigate Here".
     *  2. If only `request.address` is set, resolve coordinates via `e39-rpi-maps` gRPC
     *     geocoding before opening `MapScreen`.
     *  3. Preserve clean Go Back navigation to the calling screen (e.g. `NewsreaderHomeScreen` /
     *     `DripFeedCardDetailsScreen`).
     */
    fun openMapPoint(request: MapPointRequest) {
        val detail = buildString {
            append(request.displayLabel)
            if (request.hasCoordinates) {
                append(" (%.4f, %.4f)".format(request.lat, request.lon))
            }
            request.subtitle?.trim()?.takeIf { it.isNotEmpty() }?.let { sub ->
                append(" · ")
                append(sub)
            }
        }
        notificationHub.postNotificationBackground(
            Notification(
                Notification.NotificationImage.MAP_WAYPOINT,
                "Open Map Point (Pending #236)",
                detail,
            )
        )
    }

    private fun viewFile(file: File, fileType: FileType) {
        when (fileType) {
            FileType.Archive -> notifyActionUnsupported()
            FileType.Audio -> notifyActionUnsupported()
            FileType.Movie -> viewMovie(file)
            FileType.Other -> notifyActionUnsupported()
            FileType.PDF -> viewPdf(file)
            FileType.Picture -> viewPicture(file)
            FileType.TextFile -> notifyActionUnsupported()
            FileType.Unknown -> notifyActionUnsupported()
        }
    }
    private fun notifyActionUnsupported() {
        notificationHub.postNotificationBackground(Notification(
            Notification.NotificationImage.ALERT_TRIANGLE,
            "Action unsupported for filetype."
        ))
    }
    private fun viewPdf(file: File) {
        PdfViewerScreen.openWithFilename(navigationNodeTraverser, filename = file)
    }
    private fun viewMovie(file: File) {
        VideoPlayerScreen.openWithFile(navigationNodeTraverser, VideoPlayerScreen.VideoPlayerScreenParams(
            file, callOnPlaybackEnd = { navigationNodeTraverser.goBack() }
        ))
    }

    private fun viewPicture(file: File) {
        ImageViewerScreen.openForBrowse(navigationNodeTraverser, file)
    }
}
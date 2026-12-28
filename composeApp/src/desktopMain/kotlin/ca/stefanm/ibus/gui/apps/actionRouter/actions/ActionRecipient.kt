package ca.stefanm.ibus.gui.apps.actionRouter.actions

import ca.stefanm.ibus.gui.menu.Notification

/**
 * Which app or tool receives an action.
 *
 * Recipients are intentionally just identifiers + display metadata; any interactive
 * choices (which Matrix room, which Immich album, which folder to save into, etc.)
 * are prompted by the recipient's own handler screen.
 */
enum class ActionRecipient(
    val displayName: String,
    val notificationIcon: Notification.NotificationImage = Notification.NotificationImage.NONE,
) {
    /** Built-in PDF reader. */
    PDF_VIEWER("PDF Viewer"),

    /** Built-in image viewer. */
    IMAGE_VIEWER("Image Viewer"),

    /** Built-in photo slideshow player. */
    SLIDESHOW("Slideshow"),

    /** Built-in video player. */
    VIDEO_PLAYER("Video Player"),

    /** Saved video playlists (`.m3u`). */
    VIDEO_PLAYLIST("Video Playlist"),

    /** Video transcoding / shrinking tool. */
    VIDEO_TRANSCODER("Video Shrinker"),

    /** Extracts zip/tar/bz2 archives. */
    ARCHIVE_EXTRACTOR("Archive Extractor"),

    /** Compresses files or folders into an archive. */
    ARCHIVE_COMPRESSOR("Archive Compressor"),

    /** File manager (e.g. picking a folder to save a remote file into). */
    FILE_MANAGER("File Manager"),

    /** Map screen (displaying a location pin). */
    MAP("Map", Notification.NotificationImage.MAP_GENERAL),

    /** Turn-by-turn guidance (setting a route start/end point). */
    GUIDANCE("Guidance", Notification.NotificationImage.MAP_WAYPOINT),

    /** Saved POI address book. */
    POI_ADDRESS_BOOK("POI Address Book", Notification.NotificationImage.MAP_WAYPOINT),

    /** Matrix chat client (picking a room to send a file or location to). */
    MATRIX_CHAT("Matrix Chat", Notification.NotificationImage.MESSAGE_CIRCLE),

    /** Email client (composing a message with an attachment or location). */
    EMAIL("Email", Notification.NotificationImage.MESSAGE_SQUARE),

    /** Calendar app (creating or attaching to an event). */
    CALENDAR("Calendar"),

    /** Todo list app. */
    TODO("Todo List"),

    /** Immich photo/video server (uploading files or syncing a folder). */
    IMMICH("Immich"),
}

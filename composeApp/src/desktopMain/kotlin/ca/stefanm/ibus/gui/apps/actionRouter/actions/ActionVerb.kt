package ca.stefanm.ibus.gui.apps.actionRouter.actions

/** What we want to do with an [ActionSubject]. */
enum class ActionVerb {

    /** Open or show the subject on the device (image viewer, video player, PDF, map, etc.). */
    VIEW,

    /** Set a location as a guidance point or start navigating to it. */
    NAVIGATE,

    /** Make something new locally from the subject (shrink a video, compress or extract an archive). */
    TRANSFORM,

    /** One-way push of a file or photo up to a remote collection (e.g. Immich). */
    UPLOAD,

    /** Keep a local collection and a remote collection in sync (e.g. a photo folder with Immich). */
    SYNC,

    /** Send the subject to someone (Matrix chat, email, etc.). */
    SEND,

    /** Stick the subject onto a PIM item, like a calendar event or a todo. */
    ATTACH,

    /** Keep a transient subject around locally (save a map point as a POI, save a remote file to disk). */
    SAVE,
}

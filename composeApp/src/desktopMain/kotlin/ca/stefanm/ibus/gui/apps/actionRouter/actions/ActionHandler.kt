package ca.stefanm.ibus.gui.apps.actionRouter.actions

/** Outcome of running an [ActionHandler]. */
sealed interface ActionResult {
    object Handled : ActionResult
    data class Cancelled(val reason: String? = null) : ActionResult
    data class Failed(val message: String, val cause: Throwable? = null) : ActionResult
}

/**
 * A single resolved menu entry returned by `ActionRouter.availableActions(...)`,
 * ready to render in a sidebar or chooser menu.
 */
data class ResolvedAction(
    val id: String,
    val verb: ActionVerb,
    val recipient: ActionRecipient,
    val label: String,
    val invoke: () -> Unit,
)

/**
 * Handles one `(ActionSubject, ActionVerb, ActionRecipient)` capability contributed by an app.
 *
 * Implementations live in `actionRouter/apps/` and are bound into `Set<ActionHandler>` via
 * Dagger `@IntoSet` so `ActionRouter` and sidebars stay decoupled from individual apps.
 */
interface ActionHandler {
    /** Stable identifier for logging and diagnostics (e.g. "archive.extract", "video.transcode"). */
    val id: String

    val verb: ActionVerb

    val recipient: ActionRecipient

    /** Higher priority sorts earlier among handlers sharing the same [verb]. */
    val priority: Int
        get() = 0

    /**
     * Fast, synchronous check used when building sidebars/menus.
     * Check subject subtype, MIME/file type, write permissions, and cached config here — no I/O.
     */
    fun canHandle(subject: ActionSubject): Boolean

    /** Label shown in sidebars or chooser menus (e.g. "Open...", "Shrink Video..."). */
    fun label(subject: ActionSubject): String

    /**
     * Runs the action (may suspend for `materializeToFile()`, `resolveLocation()`,
     * downloads, uploads, or precondition checks).
     */
    suspend fun handle(subject: ActionSubject): ActionResult
}

/**
 * Convenience base class for handlers that only operate on a single [ActionSubject] subtype.
 */
abstract class TypedActionHandler<S : ActionSubject>(
    private val subjectClass: Class<S>,
) : ActionHandler {

    protected abstract fun canHandleTyped(subject: S): Boolean

    protected abstract fun labelTyped(subject: S): String

    protected abstract suspend fun handleTyped(subject: S): ActionResult

    final override fun canHandle(subject: ActionSubject): Boolean =
        subjectClass.isInstance(subject) && canHandleTyped(subjectClass.cast(subject))

    final override fun label(subject: ActionSubject): String =
        labelTyped(subjectClass.cast(subject))

    final override suspend fun handle(subject: ActionSubject): ActionResult =
        if (!subjectClass.isInstance(subject)) {
            ActionResult.Failed("Unsupported subject ${subject::class.simpleName} for $id")
        } else {
            handleTyped(subjectClass.cast(subject))
        }
}

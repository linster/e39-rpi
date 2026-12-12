package ca.stefanm.ibus.lib.system.backends

/** Heavy OS backends managed on demand with mutual exclusion on memory-constrained devices (e39-rpi-yocto#59). */
enum class OnDemandBackend(val displayName: String, val shortLabel: String) {
    PIM("PIM (Calendar / Mail / Contacts)", "PIM"),
    MAPS("Maps & Guidance", "MAP"),
}

/** Observed lifecycle state of an on-demand OS backend. */
enum class BackendRunState(val label: String) {
    RUNNING("Running"),
    STARTING("Starting…"),
    STOPPING("Stopping…"),
    PAUSED("Paused"),
    UNAVAILABLE("Unavailable"),
    FAILED("Failed");

    companion object {
        fun fromWire(raw: String?): BackendRunState = when (raw?.trim()?.lowercase()) {
            "running", "active" -> RUNNING
            "starting", "activating" -> STARTING
            "stopping", "deactivating" -> STOPPING
            "paused", "stopped", "inactive" -> PAUSED
            "failed" -> FAILED
            "unavailable" -> UNAVAILABLE
            else -> PAUSED
        }
    }
}

/** Snapshot of both on-demand backends reported by `e39rpi-backends`. */
data class OnDemandBackendsStatus(
    val pim: BackendRunState = BackendRunState.PAUSED,
    val maps: BackendRunState = BackendRunState.PAUSED,
    val busy: Boolean = false,
    val lastError: String? = null,
) {
    fun stateOf(backend: OnDemandBackend): BackendRunState = when (backend) {
        OnDemandBackend.PIM -> pim
        OnDemandBackend.MAPS -> maps
    }
}

/** User-configurable settings for on-demand PIM/Maps management and status chips. */
data class OnDemandBackendsSettings(
    val enabled: Boolean = true,
    val showPimStatusChip: Boolean = false,
    val showMapsStatusChip: Boolean = false,
)

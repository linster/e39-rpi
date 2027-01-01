package ca.stefanm.ibus.lib.hardwareDrivers.backlight

import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID
import javax.inject.Inject

/**
 * Reactive settings store for [SurfaceRtBlankingPolicy].
 *
 * Persists settings into [E39Config.SurfaceRtBlankingConfig] (`config.conf`) and atomically
 * exports a bridge-friendly JSON snapshot to:
 * - `$E39_CONFIG_DIR/surface-rt-blanking-policy.json` (always)
 * - `/run/e39rpi-power/blanking-policy.json` (when the Surface RT container's shared IPC directory exists)
 *
 * so `surface-bridge-server` can sync policy changes straight to the Surface RT thin client's
 * `idle-backlight.sh` daemon.
 */
@ApplicationScope
class SurfaceRtBlankingPolicyRepository internal constructor(
    initial: SurfaceRtBlankingPolicy,
    private val persist: (SurfaceRtBlankingPolicy) -> Unit,
    private val exportTargets: () -> List<File>,
    private val logger: Logger,
) {
    @Inject
    constructor(
        configurationStorage: ConfigurationStorage,
        logger: Logger,
    ) : this(
        initial = readFromConfig(configurationStorage),
        persist = { next -> writeToConfig(configurationStorage, next) },
        exportTargets = { defaultExportTargets() },
        logger = logger,
    )

    companion object {
        const val TAG = "SurfaceRtBlankingPolicyRepo"
        const val CONFIG_EXPORT_FILENAME = "surface-rt-blanking-policy.json"
        val RUNTIME_BRIDGE_EXPORT_FILE = File("/run/e39rpi-power/blanking-policy.json")

        internal fun readFromConfig(configurationStorage: ConfigurationStorage): SurfaceRtBlankingPolicy {
            val cfg = configurationStorage.config
            return SurfaceRtBlankingPolicy(
                activeBrightnessPct = cfg[E39Config.SurfaceRtBlankingConfig.activeBrightnessPct],
                dimBrightnessPct = cfg[E39Config.SurfaceRtBlankingConfig.dimBrightnessPct],
                batteryDimAfterSec = cfg[E39Config.SurfaceRtBlankingConfig.batteryDimAfterSec],
                batteryBlankAfterSec = cfg[E39Config.SurfaceRtBlankingConfig.batteryBlankAfterSec],
                acDimAfterSec = cfg[E39Config.SurfaceRtBlankingConfig.acDimAfterSec],
                acBlankAfterSec = cfg[E39Config.SurfaceRtBlankingConfig.acBlankAfterSec],
                acAlwaysOn = cfg[E39Config.SurfaceRtBlankingConfig.acAlwaysOn],
                acKeepAwakeWindows = SurfaceRtBlankingPolicy.decodeWindowsJson(
                    cfg[E39Config.SurfaceRtBlankingConfig.acKeepAwakeWindowsJson]
                ),
            ).normalized()
        }

        internal fun writeToConfig(configurationStorage: ConfigurationStorage, policy: SurfaceRtBlankingPolicy) {
            val cfg = configurationStorage.config
            cfg[E39Config.SurfaceRtBlankingConfig.activeBrightnessPct] = policy.activeBrightnessPct
            cfg[E39Config.SurfaceRtBlankingConfig.dimBrightnessPct] = policy.dimBrightnessPct
            cfg[E39Config.SurfaceRtBlankingConfig.batteryDimAfterSec] = policy.batteryDimAfterSec
            cfg[E39Config.SurfaceRtBlankingConfig.batteryBlankAfterSec] = policy.batteryBlankAfterSec
            cfg[E39Config.SurfaceRtBlankingConfig.acDimAfterSec] = policy.acDimAfterSec
            cfg[E39Config.SurfaceRtBlankingConfig.acBlankAfterSec] = policy.acBlankAfterSec
            cfg[E39Config.SurfaceRtBlankingConfig.acAlwaysOn] = policy.acAlwaysOn
            cfg[E39Config.SurfaceRtBlankingConfig.acKeepAwakeWindowsJson] =
                SurfaceRtBlankingPolicy.encodeWindowsJson(policy.acKeepAwakeWindows)
        }

        private fun defaultExportTargets(): List<File> = buildList {
            add(File(ConfigurationStorage.e39BaseFolder, CONFIG_EXPORT_FILENAME))
            val runtimeDir = RUNTIME_BRIDGE_EXPORT_FILE.parentFile
            if (runtimeDir != null && runtimeDir.isDirectory && runtimeDir.canWrite()) {
                add(RUNTIME_BRIDGE_EXPORT_FILE)
            }
        }
    }

    private val _policy = MutableStateFlow(initial.normalized())
    val policy: StateFlow<SurfaceRtBlankingPolicy> = _policy.asStateFlow()

    init {
        exportBridgeJson(_policy.value)
    }

    fun update(transform: (SurfaceRtBlankingPolicy) -> SurfaceRtBlankingPolicy): SurfaceRtBlankingPolicy {
        val next = transform(_policy.value).normalized()
        _policy.value = next
        persist(next)
        exportBridgeJson(next)
        return next
    }

    fun setActiveBrightnessPct(percent: Int) = update { it.copy(activeBrightnessPct = percent) }

    fun setDimBrightnessPct(percent: Int) = update { it.copy(dimBrightnessPct = percent) }

    fun setBatteryDimAfterSec(seconds: Int) = update { current ->
        val safeDim = seconds.coerceAtLeast(0)
        val adjustedBlank = if (safeDim > 0 && current.batteryBlankAfterSec > 0 && safeDim >= current.batteryBlankAfterSec) {
            nextLargerTimeout(safeDim)
        } else {
            current.batteryBlankAfterSec
        }
        current.copy(batteryDimAfterSec = safeDim, batteryBlankAfterSec = adjustedBlank)
    }

    fun setBatteryBlankAfterSec(seconds: Int) = update { it.copy(batteryBlankAfterSec = seconds) }

    fun setAcDimAfterSec(seconds: Int) = update { current ->
        val safeDim = seconds.coerceAtLeast(0)
        val adjustedBlank = if (safeDim > 0 && current.acBlankAfterSec > 0 && safeDim >= current.acBlankAfterSec) {
            nextLargerTimeout(safeDim)
        } else {
            current.acBlankAfterSec
        }
        current.copy(acDimAfterSec = safeDim, acBlankAfterSec = adjustedBlank)
    }

    fun setAcBlankAfterSec(seconds: Int) = update { it.copy(acBlankAfterSec = seconds) }

    fun setAcAlwaysOn(alwaysOn: Boolean) = update { it.copy(acAlwaysOn = alwaysOn) }

    fun toggleWindowEnabled(id: String) = update { current ->
        current.copy(
            acKeepAwakeWindows = current.acKeepAwakeWindows.map { w ->
                if (w.id == id) w.copy(enabled = !w.enabled) else w
            }
        )
    }

    fun updateWindow(
        id: String,
        label: String? = null,
        startMinutes: Int? = null,
        endMinutes: Int? = null,
        enabled: Boolean? = null,
    ) = update { current ->
        current.copy(
            acKeepAwakeWindows = current.acKeepAwakeWindows.map { w ->
                if (w.id == id) {
                    w.copy(
                        label = label ?: w.label,
                        startMinutes = startMinutes ?: w.startMinutes,
                        endMinutes = endMinutes ?: w.endMinutes,
                        enabled = enabled ?: w.enabled,
                    )
                } else {
                    w
                }
            }
        )
    }

    fun addWindow(
        label: String,
        startMinutes: Int,
        endMinutes: Int,
        enabled: Boolean = true,
    ): KeepAwakeWindow {
        val created = KeepAwakeWindow(
            id = "win-${UUID.randomUUID().toString().take(8)}",
            label = label,
            startMinutes = startMinutes,
            endMinutes = endMinutes,
            enabled = enabled,
        ).normalized()
        update { current ->
            current.copy(acKeepAwakeWindows = current.acKeepAwakeWindows + created)
        }
        return created
    }

    fun removeWindow(id: String) = update { current ->
        current.copy(acKeepAwakeWindows = current.acKeepAwakeWindows.filterNot { it.id == id })
    }

    fun resetDefaults() = update { SurfaceRtBlankingPolicy() }

    private fun nextLargerTimeout(dimSec: Int): Int =
        BlankingTimeoutPreset.entries
            .map { it.seconds }
            .firstOrNull { it > dimSec }
            ?: 0

    private fun exportBridgeJson(policy: SurfaceRtBlankingPolicy) {
        val json = policy.toBridgeJson()
        for (target in exportTargets()) {
            runCatching {
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "${target.name}.tmp")
                tmp.writeText(json)
                if (!tmp.renameTo(target)) {
                    target.writeText(json)
                    tmp.delete()
                }
            }.onFailure { err ->
                logger.w(TAG, "Failed exporting Surface RT blanking policy to $target: ${err.message}")
            }
        }
    }
}

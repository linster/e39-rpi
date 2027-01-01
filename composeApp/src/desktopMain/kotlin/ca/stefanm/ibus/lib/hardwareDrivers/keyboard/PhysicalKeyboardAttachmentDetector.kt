package ca.stefanm.ibus.lib.hardwareDrivers.keyboard

import java.io.File

/**
 * Detects whether a detachable physical keyboard (such as the Microsoft Surface RT
 * Type Cover / Touch Cover, `hid-over-i2c 045E:07A9`) is currently attached (#280).
 *
 * Detection priority:
 * 1. Bridge state file ([attachedStateFile], default `/run/e39rpi-keyboard/attached`,
 *    configurable via `E39_KEYBOARD_ATTACHED_FILE`). When the file exists — or its dedicated
 *    bridge directory exists (e.g. inside the `e39-rpi-surface-rt` Podman/xrdp container where
 *    `surface-bridge-server` owns this path) — the bridge signal is authoritative and defaults
 *    to `false` if missing, empty, or unparseable.
 * 2. Native Linux `/sys/class/input` scan ([inputSysfsRoot], default `/sys/class/input`,
 *    configurable via `E39_INPUT_SYSFS_ROOT`). Automatically skipped when running inside a
 *    container or `xrdp` session (unless `E39_INPUT_SYSFS_ROOT` was explicitly configured)
 *    so the host server's `/sys/class/input` is never mistaken for a remote tablet's Type Cover.
 * 3. Safe fallback: `false` (show on-screen knob/touch keyboard).
 */
class PhysicalKeyboardAttachmentDetector internal constructor(
    private val attachedStateFile: File,
    private val inputSysfsRoot: File,
    private val explicitSysfsRoot: Boolean,
    private val isRemoteContainer: () -> Boolean,
) {
    constructor() : this(
        attachedStateFile = defaultAttachedStateFile(),
        inputSysfsRoot = defaultInputSysfsRoot(),
        explicitSysfsRoot = !System.getenv(INPUT_SYSFS_ROOT_ENV).isNullOrBlank(),
        isRemoteContainer = { defaultIsRemoteContainer() },
    )

    companion object {
        const val ATTACHED_FILE_ENV = "E39_KEYBOARD_ATTACHED_FILE"
        const val INPUT_SYSFS_ROOT_ENV = "E39_INPUT_SYSFS_ROOT"
        val DEFAULT_ATTACHED_FILE = File("/run/e39rpi-keyboard/attached")
        val DEFAULT_INPUT_SYSFS_ROOT = File("/sys/class/input")

        // Linux EV_KEY bit (bit 1 in capabilities/ev).
        private val EV_KEY_MASK = 0x2UL

        // Full alphanumeric keyboard keybits within the lowest 32 bits of capabilities/key
        // (identical on both 32-bit armv7l Surface RT kernels and 64-bit kernels):
        //   KEY_1..KEY_0 (bits 2..11)  = 0x0000_0FFC
        //   KEY_Q..KEY_P (bits 16..25) = 0x03FF_0000
        //   KEY_A (30), KEY_S (31)     = 0xC000_0000
        private val REQUIRED_LOW32_KEY_MASK = 0xC3FF_0FFCUL

        private val NON_DEDICATED_PARENT_NAMES = setOf("tmp", "run", "var", "")

        fun defaultAttachedStateFile(env: (String) -> String? = { System.getenv(it) }): File {
            val fromEnv = env(ATTACHED_FILE_ENV)?.trim()?.takeIf { it.isNotEmpty() }
            return File(fromEnv ?: DEFAULT_ATTACHED_FILE.path)
        }

        fun defaultInputSysfsRoot(env: (String) -> String? = { System.getenv(it) }): File {
            val fromEnv = env(INPUT_SYSFS_ROOT_ENV)?.trim()?.takeIf { it.isNotEmpty() }
            return File(fromEnv ?: DEFAULT_INPUT_SYSFS_ROOT.path)
        }

        internal fun defaultIsRemoteContainer(
            env: (String) -> String? = { System.getenv(it) },
            containerMarkers: List<File> = listOf(File("/run/.containerenv"), File("/.dockerenv")),
        ): Boolean {
            if (!env("XRDP_SESSION").isNullOrBlank()) return true
            return containerMarkers.any { it.exists() }
        }

        internal fun parseAttachedState(raw: String?): Boolean {
            val token = raw?.trim()?.lowercase() ?: return false
            return when (token) {
                "1", "true", "yes", "attached", "connected", "on" -> true
                else -> false
            }
        }

        internal fun hasFullKeyboardCapabilities(evRaw: String?, keyRaw: String?): Boolean {
            val evWord = evRaw?.trim()?.split(Regex("\\s+"))?.lastOrNull()?.toULongOrNull(16) ?: return false
            if ((evWord and EV_KEY_MASK) == 0UL) return false

            val keyLowWord = keyRaw?.trim()?.split(Regex("\\s+"))?.lastOrNull()?.toULongOrNull(16) ?: return false
            val low32 = keyLowWord and 0xFFFF_FFFFUL
            return (low32 and REQUIRED_LOW32_KEY_MASK) == REQUIRED_LOW32_KEY_MASK
        }
    }

    fun isAttached(): Boolean {
        val hasBridgeFile = attachedStateFile.isFile
        val parent = attachedStateFile.parentFile
        val hasDedicatedBridgeDir = parent != null &&
            parent.isDirectory &&
            parent.name !in NON_DEDICATED_PARENT_NAMES

        if (hasBridgeFile || hasDedicatedBridgeDir) {
            if (!hasBridgeFile || !attachedStateFile.canRead()) return false
            val raw = runCatching { attachedStateFile.readText() }.getOrNull()
            return parseAttachedState(raw)
        }

        if (!explicitSysfsRoot && isRemoteContainer()) {
            return false
        }

        return scanInputSysfs(inputSysfsRoot)
    }

    private fun scanInputSysfs(root: File): Boolean {
        if (!root.isDirectory) return false
        val entries = root.listFiles()?.filter { it.isDirectory && it.name.startsWith("input") } ?: return false
        return entries.any { dir ->
            val capDir = File(dir, "capabilities")
            val ev = runCatching { File(capDir, "ev").readText() }.getOrNull()
            val key = runCatching { File(capDir, "key").readText() }.getOrNull()
            hasFullKeyboardCapabilities(ev, key)
        }
    }
}

package ca.stefanm.ibus.gui.apps.photoBooth.repo

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Pure Linux V4L2 camera enumeration, best-effort auto-focus / auto-exposure configuration
 * via `v4l2-ctl`, and Photo Booth filename helpers (#231).
 */
object V4l2CameraTools {

    private val VIDEO_NODE_REGEX = Regex("""^video(\d+)$""")
    private val PHOTO_NAME_FMT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

    /**
     * Enumerates real Linux V4L2 capture devices without opening them:
     * reads `/sys/class/video4linux/video*` sorted numerically, filtering out companion
     * metadata nodes (`index != 0` such as `/dev/video1`, `/dev/video3` on UVC webcams).
     */
    fun enumerateCaptureDevices(
        sysVideoDir: File = File("/sys/class/video4linux"),
        devDir: File = File("/dev"),
    ): List<CameraDeviceInfo> {
        if (!sysVideoDir.isDirectory) return emptyList()

        val nodes = sysVideoDir.listFiles()
            ?.mapNotNull { entry ->
                val match = VIDEO_NODE_REGEX.matchEntire(entry.name) ?: return@mapNotNull null
                val num = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                num to entry
            }
            ?.sortedBy { it.first }
            .orEmpty()

        val primary = mutableListOf<CameraDeviceInfo>()
        val fallback = mutableListOf<CameraDeviceInfo>()

        for ((num, sysEntry) in nodes) {
            val devNode = File(devDir, "video$num")
            if (!devNode.exists()) continue

            val rawName = runCatching { File(sysEntry, "name").readText().trim() }
                .getOrDefault("")
                .ifEmpty { "Camera $num" }
            val index = runCatching { File(sysEntry, "index").readText().trim().toInt() }
                .getOrDefault(0)

            val info = CameraDeviceInfo(
                path = devNode.absolutePath,
                name = cleanDeviceName(rawName, num),
                index = index,
            )
            if (index == 0) {
                primary.add(info)
            } else {
                fallback.add(info)
            }
        }

        return if (primary.isNotEmpty()) primary else fallback
    }

    internal fun cleanDeviceName(rawName: String, videoNumber: Int): String {
        val collapsed = rawName.trim().replace(Regex("""\s+"""), " ")
        if (collapsed.isEmpty()) return "Camera $videoNumber"
        // Many UVC drivers duplicate the prefix (e.g. "Integrated Camera: Integrated C").
        val colonIdx = collapsed.indexOf(':')
        if (colonIdx > 0) {
            val left = collapsed.substring(0, colonIdx).trim()
            val right = collapsed.substring(colonIdx + 1).trim()
            if (right.isNotEmpty() && left.startsWith(right.take(6), ignoreCase = true)) {
                return if (videoNumber == 0) left else "$left (video$videoNumber)"
            }
        }
        return collapsed
    }

    /** Resolves the Photo Booth save directory, falling back to `~/Pictures/PhotoBooth`. */
    fun resolveSaveDirectory(configuredPath: String): File {
        val trimmed = configuredPath.trim()
        return if (trimmed.isNotEmpty()) {
            File(trimmed)
        } else {
            File(File(System.getProperty("user.home"), "Pictures"), "PhotoBooth")
        }
    }

    /** Generates a collision-free timestamped JPEG file path inside [directory]. */
    fun generatePhotoFile(
        directory: File,
        now: LocalDateTime = LocalDateTime.now(),
        burstIndex: Int? = null,
    ): File {
        val stamp = PHOTO_NAME_FMT.format(now)
        val suffix = if (burstIndex != null) "_$burstIndex" else ""
        val baseCandidate = File(directory, "IMG_${stamp}$suffix.jpg")
        if (!baseCandidate.exists()) return baseCandidate
        for (counter in 2..999) {
            val numbered = File(directory, "IMG_${stamp}${suffix}_$counter.jpg")
            if (!numbered.exists()) return numbered
        }
        return File(directory, "IMG_${stamp}${suffix}_${System.currentTimeMillis()}.jpg")
    }

    /** Lists all captured photos inside [directory], newest first. */
    fun listPhotosInDirectory(directory: File): List<File> {
        if (!directory.isDirectory) return emptyList()
        return directory.listFiles()
            ?.filter { it.isFile && it.canRead() && it.extension.lowercase() in IMAGE_EXTENSIONS }
            ?.sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
            .orEmpty()
    }

    /** Returns the most recently modified photo inside [directory], or null if none exist. */
    fun latestPhotoInDirectory(directory: File): File? = listPhotosInDirectory(directory).firstOrNull()

    /**
     * Best-effort enables continuous Auto-Focus (AF), Auto-Exposure (AE), and Auto-White-Balance
     * (AWB) via `v4l2-ctl` when present. Never throws if `v4l2-ctl` is missing or a sensor does
     * not expose a control (e.g. fixed-focus webcams).
     */
    fun applyAutoFocusAndExposure(
        devicePath: String,
        commandRunner: (List<String>) -> Int = ::runV4l2Ctl,
    ): V4l2AutoControlResult {
        if (devicePath.isBlank()) {
            return V4l2AutoControlResult(false, false, false, false)
        }
        val probe = commandRunner(listOf("v4l2-ctl", "--version"))
        if (probe < 0) {
            return V4l2AutoControlResult(false, false, false, false)
        }

        val afOk = tryControlVariants(
            devicePath = devicePath,
            variants = listOf("focus_automatic_continuous=1", "focus_auto=1"),
            commandRunner = commandRunner,
        )
        // V4L2_EXPOSURE_APERTURE_PRIORITY = 3 (standard auto-exposure), fallback 0 (V4L2_EXPOSURE_AUTO)
        val aeOk = tryControlVariants(
            devicePath = devicePath,
            variants = listOf("auto_exposure=3", "exposure_auto=3", "auto_exposure=0", "exposure_auto=0"),
            commandRunner = commandRunner,
        )
        val awbOk = tryControlVariants(
            devicePath = devicePath,
            variants = listOf("white_balance_automatic=1", "white_balance_temperature_auto=1"),
            commandRunner = commandRunner,
        )
        return V4l2AutoControlResult(
            toolAvailable = true,
            autoFocusApplied = afOk,
            autoExposureApplied = aeOk,
            autoWhiteBalanceApplied = awbOk,
        )
    }

    /** Best-effort triggers an autofocus cycle & re-enables auto-exposure on [devicePath]. */
    fun triggerRefocus(
        devicePath: String,
        commandRunner: (List<String>) -> Int = ::runV4l2Ctl,
    ): Boolean {
        if (devicePath.isBlank()) return false
        if (commandRunner(listOf("v4l2-ctl", "--version")) < 0) return false
        // Try one-shot AF trigger first, otherwise toggle continuous AF off -> on.
        if (commandRunner(listOf("v4l2-ctl", "-d", devicePath, "--set-ctrl=auto_focus_start=1")) == 0) {
            return true
        }
        tryControlVariants(devicePath, listOf("focus_automatic_continuous=0", "focus_auto=0"), commandRunner)
        return tryControlVariants(devicePath, listOf("focus_automatic_continuous=1", "focus_auto=1"), commandRunner)
    }

    private fun tryControlVariants(
        devicePath: String,
        variants: List<String>,
        commandRunner: (List<String>) -> Int,
    ): Boolean {
        for (ctrl in variants) {
            if (commandRunner(listOf("v4l2-ctl", "-d", devicePath, "--set-ctrl=$ctrl")) == 0) {
                return true
            }
        }
        return false
    }

    /** Returns process exit code, or `-1` if binary is missing or timed out. */
    private fun runV4l2Ctl(command: List<String>): Int = try {
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .start()
        process.inputStream.use { it.readBytes() }
        if (!process.waitFor(2, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            -1
        } else {
            process.exitValue()
        }
    } catch (_: Exception) {
        -1
    }
}

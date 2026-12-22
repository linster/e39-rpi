package ca.stefanm.ibus.gui.apps.photoBooth.repo

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.imageio.ImageIO
import javax.inject.Inject

/**
 * Simulated [CameraRepository] emitting crisp synthetic viewfinder frames and real JPEG captures
 * for desktop dev without a webcam, QEMU, and headless `uitest` (#231).
 */
@ApplicationScope
class FakeCameraRepository @Inject constructor(
    private val logger: Logger,
) : CameraRepository {

    companion object {
        const val TAG = "FakeCameraRepository"

        val FAKE_MAIN_CAMERA = CameraDeviceInfo(
            path = "/dev/video0",
            name = "Simulated Cardputer Cam",
            index = 0,
        )
        val FAKE_USB_WEBCAM = CameraDeviceInfo(
            path = "/dev/video2",
            name = "Simulated USB Webcam",
            index = 0,
        )
        val SAMPLE_DEVICES = listOf(FAKE_MAIN_CAMERA, FAKE_USB_WEBCAM)
    }

    override val isFake: Boolean = true

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _sessionState = MutableStateFlow<CameraSessionState>(CameraSessionState.Idle)
    override val sessionState: StateFlow<CameraSessionState> = _sessionState.asStateFlow()

    private val _previewFrame = MutableStateFlow<ImageBitmap?>(null)
    override val previewFrame: StateFlow<ImageBitmap?> = _previewFrame.asStateFlow()

    private val _activeDevice = MutableStateFlow<CameraDeviceInfo?>(FAKE_MAIN_CAMERA)
    override val activeDevice: StateFlow<CameraDeviceInfo?> = _activeDevice.asStateFlow()

    private val _resolution = MutableStateFlow(CameraResolutionPreset.SD_640X480)
    override val resolution: StateFlow<CameraResolutionPreset> = _resolution.asStateFlow()

    private val _mirrorPreview = MutableStateFlow(false)
    override val mirrorPreview: StateFlow<Boolean> = _mirrorPreview.asStateFlow()

    @Volatile
    var simulatedNoCamera: Boolean = false

    private val frameCounter = AtomicInteger(0)
    private val latestBuffered = AtomicReference<BufferedImage?>(null)
    private var generatorJob: Job? = null

    override fun listDevices(): List<CameraDeviceInfo> =
        if (simulatedNoCamera) emptyList() else SAMPLE_DEVICES

    override fun hasAnyCamera(): Boolean = !simulatedNoCamera

    override suspend fun startPreview(
        devicePath: String?,
        resolution: CameraResolutionPreset?,
        mirror: Boolean?,
    ) = mutex.withLock {
        stopPreviewLocked()
        val res = resolution ?: _resolution.value
        val mir = mirror ?: _mirrorPreview.value
        _resolution.value = res
        _mirrorPreview.value = mir

        if (simulatedNoCamera) {
            _activeDevice.value = null
            _sessionState.value = CameraSessionState.NoCamera("No camera detected (simulated)")
            return
        }

        val device = SAMPLE_DEVICES.firstOrNull { it.path == devicePath } ?: SAMPLE_DEVICES.first()
        _activeDevice.value = device
        _sessionState.value = CameraSessionState.Streaming(
            device = device,
            resolution = res,
            autoFocusEnabled = true,
            autoExposureEnabled = true,
        )

        // Render first frame synchronously so viewfinder is immediately ready on frame 1.
        val first = renderSyntheticFrame(device, res, frameCounter.incrementAndGet(), mir)
        latestBuffered.set(first)
        _previewFrame.value = first.toComposeImageBitmap()

        generatorJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                val img = renderSyntheticFrame(device, res, frameCounter.incrementAndGet(), mir)
                latestBuffered.set(img)
                _previewFrame.value = img.toComposeImageBitmap()
            }
        }
    }

    override suspend fun stopPreview() = mutex.withLock {
        stopPreviewLocked()
    }

    private suspend fun stopPreviewLocked() {
        generatorJob?.cancelAndJoin()
        generatorJob = null
        latestBuffered.set(null)
        _previewFrame.value = null
        if (_sessionState.value is CameraSessionState.Streaming) {
            _sessionState.value = CameraSessionState.Idle
        }
    }

    override suspend fun capturePhoto(targetFile: File): Result<File> = withContext(Dispatchers.IO) {
        val device = _activeDevice.value ?: FAKE_MAIN_CAMERA
        val img = latestBuffered.get() ?: renderSyntheticFrame(
            device,
            _resolution.value,
            frameCounter.incrementAndGet(),
            _mirrorPreview.value,
        )
        runCatching {
            targetFile.parentFile?.mkdirs()
            check(ImageIO.write(img, "jpg", targetFile)) { "Failed to encode synthetic JPEG" }
            logger.d(TAG, "Captured simulated photo: ${targetFile.absolutePath}")
            targetFile
        }
    }

    override suspend fun triggerRefocus(): Result<String> =
        Result.success("Auto-focus & auto-exposure locked (simulated)")

    private fun renderSyntheticFrame(
        device: CameraDeviceInfo,
        res: CameraResolutionPreset,
        tick: Int,
        mirrored: Boolean,
    ): BufferedImage {
        val w = res.width
        val h = res.height
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

            // Studio gradient backdrop with subtle BMW-themed palette
            val bars = listOf(
                Color(0x1B, 0x35, 0x54),
                Color(0x28, 0x4E, 0x7A),
                Color(0x3B, 0x6E, 0x9C),
                Color(0x4E, 0x8A, 0xB8),
                Color(0x2C, 0x52, 0x6E),
                Color(0x1E, 0x3B, 0x52),
            )
            val barW = (w + bars.size - 1) / bars.size
            bars.forEachIndexed { i, color ->
                val idx = if (mirrored) bars.lastIndex - i else i
                g.color = bars[idx]
                g.fillRect(i * barW, 0, barW, h)
            }

            // Soft animated target orb + rule-of-thirds viewfinder grid
            val cx = w / 2 + ((tick % 20) - 10) * 3
            val cy = h / 2
            g.color = Color(0xF0, 0xBD, 0xB0, 180)
            g.fillOval(cx - h / 7, cy - h / 7, (h / 7) * 2, (h / 7) * 2)

            g.color = Color(255, 255, 255, 110)
            g.stroke = BasicStroke(1.5f)
            g.drawLine(w / 3, 0, w / 3, h)
            g.drawLine((w * 2) / 3, 0, (w * 2) / 3, h)
            g.drawLine(0, h / 3, w, h / 3)
            g.drawLine(0, (h * 2) / 3, w, (h * 2) / 3)

            // Center AF focus bracket
            val boxSize = h / 4
            g.color = Color(0x79, 0xE8, 0x9A)
            g.stroke = BasicStroke(3f)
            g.drawRect(w / 2 - boxSize / 2, h / 2 - boxSize / 2, boxSize, boxSize)

            // Clean camera telemetry stamp
            g.color = Color.WHITE
            g.font = Font(Font.SANS_SERIF, Font.BOLD, (h / 20).coerceAtLeast(16))
            val tag = if (mirrored) "${device.shortLabel} [MIRROR]" else device.shortLabel
            g.drawString(tag, 20, h - 42)
            g.font = Font(Font.MONOSPACED, Font.PLAIN, (h / 24).coerceAtLeast(14))
            g.drawString("${res.label} · AE/AF ON · FRAME #$tick", 20, h - 18)
        } finally {
            g.dispose()
        }
        return img
    }
}

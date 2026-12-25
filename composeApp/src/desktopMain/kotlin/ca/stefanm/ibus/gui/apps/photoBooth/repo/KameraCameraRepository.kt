package ca.stefanm.ibus.gui.apps.photoBooth.repo

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.lib.logging.Logger
import com.kashif.cameraK.controller.CameraController
import com.kashif.cameraK.enums.Directory
import com.kashif.cameraK.enums.ImageFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.Frame
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicReference
import javax.imageio.ImageIO
import javax.inject.Inject

/**
 * Live [CameraRepository] backed by Kotlin Kamera (`io.github.kashif-mehmood-km:camerak:1.2`)
 * and Linux V4L2 (`FFmpegFrameGrabber` with `format = "video4linux2"`), enabling continuous
 * auto-focus and auto-exposure on open (#231).
 */
@ApplicationScope
class KameraCameraRepository internal constructor(
    initialResolution: CameraResolutionPreset,
    initialMirror: Boolean,
    private val preferredDevicePathProvider: () -> String,
    private val logger: Logger,
) : CameraRepository {

    @Inject
    constructor(
        configurationStorage: ConfigurationStorage,
        logger: Logger,
    ) : this(
        initialResolution = if (
            configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType] == MachineType.CARDPUTER_ZERO
        ) {
            CameraResolutionPreset.SD_640X480
        } else {
            CameraResolutionPreset.HD_1280X720
        },
        initialMirror = configurationStorage.config[E39Config.PhotoBoothConfig.mirrorPreview],
        preferredDevicePathProvider = {
            configurationStorage.config[E39Config.PhotoBoothConfig.preferredDevicePath]
        },
        logger = logger,
    )

    companion object {
        const val TAG = "KameraCameraRepository"
        /** Throttle Compose preview bitmap conversion (~20 fps) to stay light on 512 MB CM0. */
        private const val MIN_PREVIEW_FRAME_INTERVAL_MS = 50L
    }

    override val isFake: Boolean = false

    private val mutex = Mutex()
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _sessionState = MutableStateFlow<CameraSessionState>(CameraSessionState.Idle)
    override val sessionState: StateFlow<CameraSessionState> = _sessionState.asStateFlow()

    private val _previewFrame = MutableStateFlow<ImageBitmap?>(null)
    override val previewFrame: StateFlow<ImageBitmap?> = _previewFrame.asStateFlow()

    private val _activeDevice = MutableStateFlow<CameraDeviceInfo?>(null)
    override val activeDevice: StateFlow<CameraDeviceInfo?> = _activeDevice.asStateFlow()

    private val _resolution = MutableStateFlow(initialResolution)
    override val resolution: StateFlow<CameraResolutionPreset> = _resolution.asStateFlow()

    private val _mirrorPreview = MutableStateFlow(initialMirror)
    override val mirrorPreview: StateFlow<Boolean> = _mirrorPreview.asStateFlow()

    private val latestBufferedFrame = AtomicReference<BufferedImage?>(null)
    private var activeController: CameraController? = null
    private var collectorJob: Job? = null

    override fun listDevices(): List<CameraDeviceInfo> = V4l2CameraTools.enumerateCaptureDevices()

    override fun hasAnyCamera(): Boolean = listDevices().isNotEmpty()

    override suspend fun startPreview(
        devicePath: String?,
        resolution: CameraResolutionPreset?,
        mirror: Boolean?,
    ) = mutex.withLock {
        stopPreviewLocked()

        val targetRes = resolution ?: _resolution.value
        val targetMirror = mirror ?: _mirrorPreview.value
        _resolution.value = targetRes
        _mirrorPreview.value = targetMirror

        val devices = withContext(Dispatchers.IO) { listDevices() }
        if (devices.isEmpty()) {
            _activeDevice.value = null
            _sessionState.value = CameraSessionState.NoCamera(
                "No V4L2 camera found (/dev/video*). Connect a webcam or enable camera driver."
            )
            return
        }

        val preferred = devicePath?.takeIf { it.isNotBlank() }
            ?: preferredDevicePathProvider().takeIf { it.isNotBlank() }
        val chosen = devices.firstOrNull { it.path == preferred } ?: devices.first()
        _activeDevice.value = chosen
        _sessionState.value = CameraSessionState.Starting(chosen)

        val autoResult = withContext(Dispatchers.IO) {
            V4l2CameraTools.applyAutoFocusAndExposure(chosen.path)
        }
        logger.i(
            TAG,
            "Opening camera ${chosen.name} (${chosen.path}) at ${targetRes.label} " +
                "(v4l2-ctl=${autoResult.toolAvailable}, AF=${autoResult.autoFocusApplied}, AE=${autoResult.autoExposureApplied})"
        )

        val controller = try {
            withContext(Dispatchers.IO) {
                val grabber = SafeV4l2FrameGrabber(chosen.path).apply {
                    format = "video4linux2"
                    frameRate = 30.0
                    imageWidth = targetRes.width
                    imageHeight = targetRes.height
                }
                CameraController(
                    imageFormat = ImageFormat.JPEG,
                    directory = Directory.PICTURES,
                    horizontalFlip = targetMirror,
                    customGrabber = grabber,
                    targetResolution = targetRes.width to targetRes.height,
                ).also { ctrl ->
                    ctrl.startSession()
                }
            }
        } catch (e: Throwable) {
            logger.e(TAG, "Failed to open camera ${chosen.path}: ${e.message}", e)
            _sessionState.value = CameraSessionState.Error(
                "Cannot open ${chosen.shortLabel}: ${e.message ?: e::class.simpleName}"
            )
            return
        }

        activeController = controller
        _sessionState.value = CameraSessionState.Streaming(
            device = chosen,
            resolution = targetRes,
            autoFocusEnabled = autoResult.autoFocusApplied || !autoResult.toolAvailable,
            autoExposureEnabled = autoResult.autoExposureApplied || !autoResult.toolAvailable,
        )

        collectorJob = repoScope.launch {
            var lastUiPushMs = 0L
            controller.frameFlow.collect { buffered ->
                latestBufferedFrame.set(buffered)
                val now = System.currentTimeMillis()
                if (now - lastUiPushMs >= MIN_PREVIEW_FRAME_INTERVAL_MS) {
                    lastUiPushMs = now
                    runCatching { buffered.toComposeImageBitmap() }
                        .onSuccess { _previewFrame.value = it }
                }
            }
        }
    }

    override suspend fun stopPreview() = mutex.withLock {
        stopPreviewLocked()
    }

    private suspend fun stopPreviewLocked() {
        collectorJob?.cancelAndJoin()
        collectorJob = null
        val ctrl = activeController
        activeController = null
        if (ctrl != null) {
            withContext(Dispatchers.IO) {
                runCatching { ctrl.stopSession() }
                    .onFailure { logger.w(TAG, "Error stopping Kamera session: ${it.message}") }
            }
        }
        latestBufferedFrame.set(null)
        _previewFrame.value = null
        if (_sessionState.value is CameraSessionState.Streaming || _sessionState.value is CameraSessionState.Starting) {
            _sessionState.value = CameraSessionState.Idle
        }
    }

    override suspend fun capturePhoto(targetFile: File): Result<File> = withContext(Dispatchers.IO) {
        val frame = latestBufferedFrame.get()
            ?: return@withContext Result.failure(IllegalStateException("Camera is still warming up — no frame ready yet"))

        runCatching {
            writeBufferedImageAsJpegAtomically(frame, targetFile)
            logger.i(TAG, "Saved photo: ${targetFile.absolutePath} (${targetFile.length()} bytes)")
            targetFile
        }.onFailure { err ->
            logger.e(TAG, "Failed saving photo to ${targetFile.absolutePath}: ${err.message}", err)
        }
    }

    override suspend fun triggerRefocus(): Result<String> = withContext(Dispatchers.IO) {
        val device = _activeDevice.value
            ?: return@withContext Result.failure(IllegalStateException("No active camera"))
        val afKicked = V4l2CameraTools.triggerRefocus(device.path)
        val aeRes = V4l2CameraTools.applyAutoFocusAndExposure(device.path)
        val msg = when {
            afKicked -> "Auto-focus & auto-exposure refreshed"
            !aeRes.toolAvailable -> "Hardware AE/AF active (v4l2-ctl not installed)"
            else -> "Camera auto-exposure refreshed (fixed-focus lens)"
        }
        Result.success(msg)
    }

    private fun writeBufferedImageAsJpegAtomically(source: BufferedImage, targetFile: File) {
        targetFile.parentFile?.mkdirs()
        // ImageIO JPEG writer requires an opaque 3-channel RGB image (no alpha channel).
        val rgbImage = if (source.type == BufferedImage.TYPE_INT_RGB) {
            source
        } else {
            BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_RGB).also { out ->
                val g = out.createGraphics()
                try {
                    g.color = Color.BLACK
                    g.fillRect(0, 0, source.width, source.height)
                    g.drawImage(source, 0, 0, null)
                } finally {
                    g.dispose()
                }
            }
        }

        val tmp = File(targetFile.parentFile, ".${targetFile.name}.part")
        try {
            val wrote = ImageIO.write(rgbImage, "jpg", tmp)
            check(wrote && tmp.length() > 0L) { "JPEG encoder produced an empty file" }
            try {
                Files.move(
                    tmp.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tmp.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } catch (t: Throwable) {
            runCatching { if (tmp.exists()) tmp.delete() }
            throw t
        }
    }
}

/**
 * Thread-safe [FFmpegFrameGrabber] wrapper for Linux V4L2 cameras.
 *
 * Kamera 1.2's `CameraGrabber.stop()` cancels its capture coroutine without joining it and
 * immediately calls `grabber.stop()` + `grabber.release()`. If `Java2DFrameConverter` is still
 * reading FFmpeg's native direct [ByteBuffer] when `stop()` frees it, the JVM crashes with
 * `SIGSEGV`. Serializing `grab()` against `stop()`/`release()` and copying each frame's pixel
 * buffer into a JVM heap [ByteBuffer] eliminates that native use-after-free completely.
 */
private class SafeV4l2FrameGrabber(devicePath: String) : FFmpegFrameGrabber(devicePath) {
    private val nativeLock = Any()

    @Volatile
    private var closed = false

    override fun start() {
        synchronized(nativeLock) {
            closed = false
            super.start()
        }
    }

    override fun grab(): Frame? = synchronized(nativeLock) {
        if (closed) return null
        val nativeFrame = super.grab() ?: return null
        val planes = nativeFrame.image ?: return null
        val copiedPlanes = Array<Buffer>(planes.size) { idx ->
            when (val buf = planes[idx]) {
                is ByteBuffer -> {
                    val dup = buf.duplicate()
                    dup.rewind()
                    val bytes = ByteArray(dup.remaining())
                    dup.get(bytes)
                    ByteBuffer.wrap(bytes)
                }
                else -> buf
            }
        }
        Frame().apply {
            imageWidth = nativeFrame.imageWidth
            imageHeight = nativeFrame.imageHeight
            imageDepth = nativeFrame.imageDepth
            imageChannels = nativeFrame.imageChannels
            imageStride = nativeFrame.imageStride
            image = copiedPlanes
            timestamp = nativeFrame.timestamp
            keyFrame = nativeFrame.keyFrame
            pictType = nativeFrame.pictType
        }
    }

    override fun stop() {
        synchronized(nativeLock) {
            if (closed) return
            closed = true
            super.stop()
        }
    }

    override fun release() {
        synchronized(nativeLock) {
            closed = true
            super.release()
        }
    }
}

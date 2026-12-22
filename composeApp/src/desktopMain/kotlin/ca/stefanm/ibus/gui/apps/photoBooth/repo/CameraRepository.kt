package ca.stefanm.ibus.gui.apps.photoBooth.repo

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Layered camera facade decoupling live Kamera / V4L2 capture ([KameraCameraRepository])
 * from simulated frames ([FakeCameraRepository]) for desktop dev, QEMU, and headless `uitest` (#231).
 */
interface CameraRepository {
    val isFake: Boolean
    val sessionState: StateFlow<CameraSessionState>
    val previewFrame: StateFlow<ImageBitmap?>
    val activeDevice: StateFlow<CameraDeviceInfo?>
    val resolution: StateFlow<CameraResolutionPreset>
    val mirrorPreview: StateFlow<Boolean>

    fun listDevices(): List<CameraDeviceInfo>
    fun hasAnyCamera(): Boolean

    suspend fun startPreview(
        devicePath: String? = null,
        resolution: CameraResolutionPreset? = null,
        mirror: Boolean? = null,
    )

    suspend fun stopPreview()

    suspend fun capturePhoto(targetFile: File): Result<File>

    suspend fun triggerRefocus(): Result<String>
}

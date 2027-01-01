package ca.stefanm.ibus.lib.immich

import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

/**
 * Coordinates opening an Immich `VIDEO` asset in [VideoPlayerScreen] via [ImmichVideoLoopbackProxy] (#285).
 *
 * Shows a cancellable loading dialog while probing `/api/assets/{id}/video/playback` (with automatic
 * fallback to `/api/assets/{id}/original`), trims full-size preview bitmaps from [ImmichThumbnailCache]
 * on low-memory devices (`MachineType.CARDPUTER_ZERO`), registers a scoped loopback token, and opens
 * [VideoPlayerScreen.openWithUri] with automatic token revocation on exit.
 */
@ApplicationScope
class ImmichVideoLauncher @Inject constructor(
    private val immichClient: ImmichClient,
    private val videoProxy: ImmichVideoLoopbackProxy,
    private val thumbnailCache: ImmichThumbnailCache,
    private val bufferProfile: ImmichVideoBufferProfile,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val logger: Logger,
) {
    companion object {
        const val TAG = "ImmichVideoLauncher"
    }

    private val launcherScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val launching = AtomicBoolean(false)

    fun launch(
        asset: ImmichAssetSummary,
        scope: CoroutineScope = launcherScope,
        onPlaybackEnd: (() -> Unit)? = null,
    ): Job? {
        if (!launching.compareAndSet(false, true)) {
            logger.d(TAG, "Ignoring duplicate launch while already preparing ${asset.originalFileName}")
            return null
        }

        if (bufferProfile.trimPreviewCacheOnVideoLaunch) {
            thumbnailCache.trimPreviews()
        }

        var job: Job? = null
        modalMenuService.showModalWaitDialog(
            throbber = true,
            headerText = "Loading ${asset.originalFileName}...",
            autoCloseTimeout = 30.seconds,
            isCancellable = true,
            onCancel = {
                job?.cancel()
            },
        )

        job = scope.launch {
            try {
                val resolved = immichClient.resolveVideoStream(asset.id).getOrThrow()
                val registered = videoProxy.registerStream(resolved)
                modalMenuService.closeModalMenu()
                VideoPlayerScreen.openWithUri(
                    navigationNodeTraverser = navigationNodeTraverser,
                    streamUri = registered.url,
                    displayTitle = asset.originalFileName,
                    endButonGoesBack = true,
                    callOnPlaybackEnd = onPlaybackEnd ?: { navigationNodeTraverser.goBack() },
                    onDisposeCleanup = { videoProxy.unregisterStream(registered.token) },
                )
            } catch (ce: CancellationException) {
                modalMenuService.closeModalMenu()
                throw ce
            } catch (err: Throwable) {
                modalMenuService.closeModalMenu()
                val message = err.message ?: "Failed to load video"
                logger.w(TAG, "Could not play Immich video ${asset.id} (${asset.originalFileName}): $message")
                notificationHub.postNotificationBackground(
                    Notification(
                        Notification.NotificationImage.ALERT_TRIANGLE,
                        "Immich Video",
                        message,
                    )
                )
            } finally {
                launching.set(false)
            }
        }
        return job
    }
}

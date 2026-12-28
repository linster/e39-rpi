package ca.stefanm.ibus.gui.apps.actionRouter.apps.video

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.configuration.E39Config
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.actions.awaitSidePaneSelection
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoTranscodeScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.M3uPlaylistCodec
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.VideoPlaylistRepository
import ca.stefanm.ibus.gui.apps.videoPlayer.playlist.VideoPlaylistResumeStore
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.PlayabilityAdvice
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.PlayabilityVerdict
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoPlayabilityAdvisor
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoProbe
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoProbeOutcome
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoProbeResult
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoTranscodeFormatting
import ca.stefanm.ibus.gui.apps.videoPlayer.transcode.VideoTranscodePaths
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import javax.inject.Inject

/** Decision made by [VideoViewActionHandler] before opening [VideoPlayerScreen] (#198 Phase 3). */
sealed interface VideoPlaybackOffer {
    /** Play [file] right away without prompting. */
    data class PlayDirectly(val file: File) : VideoPlaybackOffer

    /** An adjacent `<basename>.small.mp4` already exists: offer it vs. [original]. */
    data class OfferExistingShrunkCopy(
        val original: File,
        val shrunkCopy: File,
    ) : VideoPlaybackOffer

    /** Probed video exceeds comfortable USB/device thresholds and can be shrunk adjacently. */
    data class OfferShrinkAndPlay(
        val original: File,
        val probe: VideoProbeResult,
        val advice: PlayabilityAdvice,
    ) : VideoPlaybackOffer
}

/**
 * Opens video files in [VideoPlayerScreen], proactively offering an existing adjacent
 * `<basename>.small.mp4` copy or a one-click `"Shrink Copy & Play"` prompt when a writable
 * local video exceeds smooth USB playback thresholds (#198 Phase 3).
 */
class VideoViewActionHandler internal constructor(
    private val mimeTools: MimeTools,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val probeVideo: suspend (File) -> VideoProbeOutcome,
    private val preferCompactDisplay: () -> Boolean,
) : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {

    @Inject constructor(
        mimeTools: MimeTools,
        navigationNodeTraverser: NavigationNodeTraverser,
        modalMenuService: ModalMenuService,
        videoProbe: VideoProbe,
        configurationStorage: ConfigurationStorage,
    ) : this(
        mimeTools = mimeTools,
        navigationNodeTraverser = navigationNodeTraverser,
        modalMenuService = modalMenuService,
        probeVideo = { file -> videoProbe.probe(file) },
        preferCompactDisplay = {
            configurationStorage.config[E39Config.CarPlatformConfigSpec._machineType] == MachineType.CARDPUTER_ZERO
        },
    )

    companion object {
        /**
         * Pure preflight evaluation for [VideoViewActionHandler] (#198 Phase 3):
         * 1. Already-shrunk files (`*.small.mp4`) always play directly.
         * 2. If an adjacent readable non-empty `<basename>.small.mp4` exists, offer it immediately
         *    without running `ffprobe` (works even on read-only mounts).
         * 3. If [allowShrink] is true and `ffprobe` reports a heavy video, offer `"Shrink Copy & Play"`.
         * 4. Otherwise (lightweight video, missing `ffprobe`, or read-only media) play directly.
         */
        suspend fun evaluatePlaybackOffer(
            file: File,
            allowShrink: Boolean,
            probeVideo: suspend (File) -> VideoProbeOutcome,
            preferCompactDisplay: Boolean = false,
        ): VideoPlaybackOffer {
            if (VideoTranscodePaths.isAlreadyShrunkName(file)) {
                return VideoPlaybackOffer.PlayDirectly(file)
            }

            val adjacentShrunk = VideoTranscodePaths.defaultAdjacentOutputFile(file)
            if (adjacentShrunk.isFile && adjacentShrunk.canRead() && adjacentShrunk.length() > 0L) {
                return VideoPlaybackOffer.OfferExistingShrunkCopy(
                    original = file,
                    shrunkCopy = adjacentShrunk,
                )
            }

            if (!allowShrink) {
                return VideoPlaybackOffer.PlayDirectly(file)
            }

            val outcome = probeVideo(file)
            val probe = (outcome as? VideoProbeOutcome.Success)?.result
                ?: return VideoPlaybackOffer.PlayDirectly(file)

            val advice = VideoPlayabilityAdvisor.advise(
                probe = probe,
                preferCompactDisplay = preferCompactDisplay,
            )
            return if (advice.verdict == PlayabilityVerdict.RECOMMEND_SHRINK) {
                VideoPlaybackOffer.OfferShrinkAndPlay(
                    original = file,
                    probe = probe,
                    advice = advice,
                )
            } else {
                VideoPlaybackOffer.PlayDirectly(file)
            }
        }
    }

    override val id: String = "video.view"
    override val verb: ActionVerb = ActionVerb.VIEW
    override val recipient: ActionRecipient = ActionRecipient.VIDEO_PLAYER
    override val priority: Int = 100

    override fun canHandleTyped(subject: ActionSubject.ActionFile): Boolean =
        ActionFileTypes.resolve(subject, mimeTools) == FileType.Movie

    override fun labelTyped(subject: ActionSubject.ActionFile): String = "Open..."

    private enum class ExistingShrunkChoice { PLAY_SHRUNK, PLAY_ORIGINAL }
    private enum class HeavyVideoChoice { SHRINK_AND_PLAY, PLAY_ORIGINAL }

    override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult =
        subject.materializeToFile().fold(
            onSuccess = { file ->
                val allowShrink = subject is ActionSubject.FileManagerFile &&
                    file.parentFile?.canWrite() == true

                when (
                    val offer = evaluatePlaybackOffer(
                        file = file,
                        allowShrink = allowShrink,
                        probeVideo = probeVideo,
                        preferCompactDisplay = preferCompactDisplay(),
                    )
                ) {
                    is VideoPlaybackOffer.PlayDirectly -> {
                        openVideoPlayer(offer.file)
                        ActionResult.Handled
                    }
                    is VideoPlaybackOffer.OfferExistingShrunkCopy -> showExistingShrunkCopyPrompt(offer)
                    is VideoPlaybackOffer.OfferShrinkAndPlay -> showHeavyVideoPrompt(offer)
                }
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not open video", err)
            },
        )

    private fun openVideoPlayer(file: File) {
        VideoPlayerScreen.openWithFile(
            navigationNodeTraverser,
            VideoPlayerScreen.VideoPlayerScreenParams(
                file = file,
                callOnPlaybackEnd = { navigationNodeTraverser.goBack() },
            ),
        )
    }

    private suspend fun showExistingShrunkCopyPrompt(offer: VideoPlaybackOffer.OfferExistingShrunkCopy): ActionResult {
        val shrunkSize = VideoTranscodeFormatting.formatBytes(offer.shrunkCopy.length())
        val choice = awaitSidePaneSelection<ExistingShrunkChoice>(modalMenuService) { onSelected, onCancelled ->
            @Composable {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = "Shrunk Copy Found",
                    tag = "VideoViewActionHandler:existingShrunk",
                    onGoBack = onCancelled,
                    text = @Composable {
                        InfoLabel(offer.original.name)
                        InfoLabel("Found ${offer.shrunkCopy.name} ($shrunkSize)")
                    },
                    buttons = listOf(
                        TextMenuItem(
                            title = "Play Shrunk Copy",
                            onClicked = { onSelected(ExistingShrunkChoice.PLAY_SHRUNK) },
                        ),
                        TextMenuItem(
                            title = "Play Original",
                            onClicked = { onSelected(ExistingShrunkChoice.PLAY_ORIGINAL) },
                        ),
                    ),
                )
            }
        } ?: return ActionResult.Cancelled()

        when (choice) {
            ExistingShrunkChoice.PLAY_SHRUNK -> openVideoPlayer(offer.shrunkCopy)
            ExistingShrunkChoice.PLAY_ORIGINAL -> openVideoPlayer(offer.original)
        }
        return ActionResult.Handled
    }

    private suspend fun showHeavyVideoPrompt(offer: VideoPlaybackOffer.OfferShrinkAndPlay): ActionResult {
        val sourceSummary = VideoTranscodeFormatting.formatSourceSummary(offer.probe)
        val primaryReason = offer.advice.reasons.firstOrNull()
        val choice = awaitSidePaneSelection<HeavyVideoChoice>(modalMenuService) { onSelected, onCancelled ->
            @Composable {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = "Large Video",
                    tag = "VideoViewActionHandler:heavyVideo",
                    onGoBack = onCancelled,
                    text = @Composable {
                        InfoLabel(offer.original.name)
                        InfoLabel(sourceSummary)
                        if (primaryReason != null) {
                            InfoLabel(primaryReason)
                        }
                    },
                    buttons = listOf(
                        TextMenuItem(
                            title = "Shrink Copy & Play",
                            onClicked = { onSelected(HeavyVideoChoice.SHRINK_AND_PLAY) },
                        ),
                        TextMenuItem(
                            title = "Play Original Anyway",
                            onClicked = { onSelected(HeavyVideoChoice.PLAY_ORIGINAL) },
                        ),
                    ),
                )
            }
        } ?: return ActionResult.Cancelled()

        when (choice) {
            HeavyVideoChoice.SHRINK_AND_PLAY -> VideoTranscodeScreen.openForFile(
                navigationNodeTraverser,
                VideoTranscodeScreen.VideoTranscodeScreenParams(
                    sourceFile = offer.original,
                    playOnComplete = true,
                    initialPreset = offer.advice.suggestedPreset,
                ),
            )
            HeavyVideoChoice.PLAY_ORIGINAL -> openVideoPlayer(offer.original)
        }
        return ActionResult.Handled
    }
}

/**
 * Offers to shrink/transcode a writable local video file to an adjacent device-friendly copy (#198).
 */
class VideoTranscodeActionHandler @Inject constructor(
    private val mimeTools: MimeTools,
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.FileManagerFile>(ActionSubject.FileManagerFile::class.java) {

    override val id: String = "video.transcode"
    override val verb: ActionVerb = ActionVerb.TRANSFORM
    override val recipient: ActionRecipient = ActionRecipient.VIDEO_TRANSCODER
    override val priority: Int = 90

    override fun canHandleTyped(subject: ActionSubject.FileManagerFile): Boolean {
        val parent = subject.file.parentFile ?: return false
        if (!parent.canWrite()) return false
        return ActionFileTypes.resolve(subject, mimeTools) == FileType.Movie
    }

    override fun labelTyped(subject: ActionSubject.FileManagerFile): String = "Shrink Video..."

    override suspend fun handleTyped(subject: ActionSubject.FileManagerFile): ActionResult =
        subject.materializeToFile().fold(
            onSuccess = { file ->
                VideoTranscodeScreen.openForFile(
                    navigationNodeTraverser,
                    VideoTranscodeScreen.VideoTranscodeScreenParams(sourceFile = file),
                )
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not open video transcoder", err)
            },
        )
}

/**
 * Opens local `.m3u` / `.m3u8` playlist files directly in [VideoPlayerScreen] (#8).
 */
class VideoPlaylistViewActionHandler @Inject constructor(
    private val mimeTools: MimeTools,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val resumeStore: VideoPlaylistResumeStore,
) : TypedActionHandler<ActionSubject.FileManagerFile>(ActionSubject.FileManagerFile::class.java) {

    override val id: String = "video.playlist.view"
    override val verb: ActionVerb = ActionVerb.VIEW
    override val recipient: ActionRecipient = ActionRecipient.VIDEO_PLAYER
    override val priority: Int = 100

    override fun canHandleTyped(subject: ActionSubject.FileManagerFile): Boolean =
        ActionFileTypes.resolve(subject, mimeTools) == FileType.Playlist

    override fun labelTyped(subject: ActionSubject.FileManagerFile): String = "Open Playlist..."

    override suspend fun handleTyped(subject: ActionSubject.FileManagerFile): ActionResult =
        subject.materializeToFile().fold(
            onSuccess = { file ->
                val playlist = runCatching {
                    M3uPlaylistCodec.parseFile(file, skipMissingFiles = true)
                }.getOrElse { err ->
                    return ActionResult.Failed(err.message ?: "Could not read playlist", err)
                }
                if (playlist.items.isEmpty()) {
                    return ActionResult.Failed("Playlist contains no playable video files")
                }
                val (resumedPlaylist, initialSliderPos) = resumeStore.applyResume(playlist)
                VideoPlayerScreen.openWithPlaylist(
                    navigationNodeTraverser = navigationNodeTraverser,
                    playlist = resumedPlaylist,
                    initialSliderPos = initialSliderPos,
                )
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not open playlist", err)
            },
        )
}

/**
 * Appends a local video file to an existing or newly created saved video playlist (#8).
 */
class VideoAddToPlaylistActionHandler @Inject constructor(
    private val mimeTools: MimeTools,
    private val playlistRepository: VideoPlaylistRepository,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
) : TypedActionHandler<ActionSubject.FileManagerFile>(ActionSubject.FileManagerFile::class.java) {

    override val id: String = "video.playlist.add"
    override val verb: ActionVerb = ActionVerb.SAVE
    override val recipient: ActionRecipient = ActionRecipient.VIDEO_PLAYLIST
    override val priority: Int = 80

    override fun canHandleTyped(subject: ActionSubject.FileManagerFile): Boolean =
        ActionFileTypes.resolve(subject, mimeTools) == FileType.Movie

    override fun labelTyped(subject: ActionSubject.FileManagerFile): String = "Add to Video Playlist..."

    private sealed interface PlaylistPick {
        data object NewPlaylist : PlaylistPick
        data class Existing(val file: File) : PlaylistPick
    }

    override suspend fun handleTyped(subject: ActionSubject.FileManagerFile): ActionResult =
        subject.materializeToFile().fold(
            onSuccess = { videoFile ->
                val savedPlaylists = playlistRepository.listPlaylists()
                val choice = awaitSidePaneSelection<PlaylistPick>(modalMenuService) { onSelected, onCancelled ->
                    @Composable {
                        SidePanelMenu.SmoothScrollSidePanelMenu(
                            title = "Add to Playlist",
                            tag = "VideoAddToPlaylistActionHandler",
                            onGoBack = onCancelled,
                            text = {
                                InfoLabel(videoFile.name)
                            },
                            buttons = buildList {
                                add(
                                    TextMenuItem(
                                        title = "New Playlist...",
                                        onClicked = { onSelected(PlaylistPick.NewPlaylist) },
                                    )
                                )
                                savedPlaylists.forEach { playlistFile ->
                                    add(
                                        TextMenuItem(
                                            title = playlistFile.nameWithoutExtension,
                                            onClicked = { onSelected(PlaylistPick.Existing(playlistFile)) },
                                        )
                                    )
                                }
                            },
                        )
                    }
                } ?: return ActionResult.Cancelled()

                when (choice) {
                    is PlaylistPick.Existing -> {
                        playlistRepository.appendToPlaylist(choice.file, videoFile)
                        notificationHub.postNotificationBackground(
                            Notification(
                                image = Notification.NotificationImage.NONE,
                                topText = "Added to Playlist",
                                contentText = "${videoFile.name} → ${choice.file.nameWithoutExtension}",
                            )
                        )
                        ActionResult.Handled
                    }
                    PlaylistPick.NewPlaylist -> {
                        val enteredName = promptForPlaylistName()
                            ?: return ActionResult.Cancelled()
                        val created = playlistRepository.createPlaylist(
                            name = enteredName,
                            initialItems = listOf(videoFile),
                        )
                        notificationHub.postNotificationBackground(
                            Notification(
                                image = Notification.NotificationImage.NONE,
                                topText = "Playlist Created",
                                contentText = "${videoFile.name} → ${created.nameWithoutExtension}",
                            )
                        )
                        ActionResult.Handled
                    }
                }
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not add video to playlist", err)
            },
        )

    private suspend fun promptForPlaylistName(): String? {
        val deferred = CompletableDeferred<String?>()
        modalMenuService.showKeyboard(
            type = Keyboard.KeyboardType.FULL,
            prompt = "New Playlist Name",
            onCloseWithoutEntry = {
                modalMenuService.closeModalMenu()
                deferred.complete(null)
            },
            onTextEntered = { text ->
                deferred.complete(text.trim().takeIf { it.isNotEmpty() })
            },
        )
        return deferred.await()
    }
}

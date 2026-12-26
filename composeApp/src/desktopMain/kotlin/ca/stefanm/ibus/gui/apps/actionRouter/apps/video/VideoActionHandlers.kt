package ca.stefanm.ibus.gui.apps.actionRouter.apps.video

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionFileTypes
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.FileType
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoTranscodeScreen
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import javax.inject.Inject

class VideoViewActionHandler @Inject constructor(
    private val mimeTools: MimeTools,
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.ActionFile>(ActionSubject.ActionFile::class.java) {

    override val id: String = "video.view"
    override val verb: ActionVerb = ActionVerb.VIEW
    override val recipient: ActionRecipient = ActionRecipient.VIDEO_PLAYER
    override val priority: Int = 100

    override fun canHandleTyped(subject: ActionSubject.ActionFile): Boolean =
        ActionFileTypes.resolve(subject, mimeTools) == FileType.Movie

    override fun labelTyped(subject: ActionSubject.ActionFile): String = "Open..."

    override suspend fun handleTyped(subject: ActionSubject.ActionFile): ActionResult =
        subject.materializeToFile().fold(
            onSuccess = { file ->
                VideoPlayerScreen.openWithFile(
                    navigationNodeTraverser,
                    VideoPlayerScreen.VideoPlayerScreenParams(
                        file = file,
                        callOnPlaybackEnd = { navigationNodeTraverser.goBack() },
                    ),
                )
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not open video", err)
            },
        )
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
        if (!subject.allowModify) return false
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

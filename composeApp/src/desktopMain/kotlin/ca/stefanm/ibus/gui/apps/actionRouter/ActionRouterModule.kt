package ca.stefanm.ibus.gui.apps.actionRouter

import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.archive.ArchiveCompressFileActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.archive.ArchiveCompressFolderActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.archive.ArchiveExtractActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.archive.ArchiveInspectActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.fileManager.FileManagerSaveActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.imageViewer.ImageCollectionGridActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.imageViewer.ImageCollectionSlideshowActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.imageViewer.ImageViewActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.immich.ImmichUploadActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.maps.GuidanceNavigateActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.maps.MapViewActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.maps.PoiSaveActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.matrixChat.MatrixSendFileActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.matrixChat.MatrixSendLocationActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pdfViewer.PdfViewActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pim.CalendarAttachFileActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pim.CalendarAttachLocationActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pim.EmailAttachFileActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pim.EmailSendLocationActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pim.TodoCreateFromLocationActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.video.VideoAddToPlaylistActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.video.VideoPlaylistViewActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.video.VideoTranscodeActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.video.VideoViewActionHandler
import dagger.Binds
import dagger.Module
import dagger.multibindings.IntoSet
import dagger.multibindings.Multibinds

/**
 * Dagger multibinding registry for [ActionHandler] implementations contributed by apps.
 */
@Module
abstract class ActionRouterModule {

    @Multibinds
    abstract fun actionHandlers(): Set<ActionHandler>

    @Binds
    @IntoSet
    abstract fun bindPdfView(handler: PdfViewActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindImageView(handler: ImageViewActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindImageCollectionGrid(handler: ImageCollectionGridActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindImageCollectionSlideshow(handler: ImageCollectionSlideshowActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindVideoView(handler: VideoViewActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindVideoTranscode(handler: VideoTranscodeActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindVideoPlaylistView(handler: VideoPlaylistViewActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindVideoAddToPlaylist(handler: VideoAddToPlaylistActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindMapView(handler: MapViewActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindGuidanceNavigate(handler: GuidanceNavigateActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindPoiSave(handler: PoiSaveActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindMatrixSendFile(handler: MatrixSendFileActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindMatrixSendLocation(handler: MatrixSendLocationActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindFileManagerSave(handler: FileManagerSaveActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindImmichUpload(handler: ImmichUploadActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindEmailSendLocation(handler: EmailSendLocationActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindEmailAttachFile(handler: EmailAttachFileActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindCalendarAttachLocation(handler: CalendarAttachLocationActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindCalendarAttachFile(handler: CalendarAttachFileActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindTodoCreateFromLocation(handler: TodoCreateFromLocationActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindArchiveInspect(handler: ArchiveInspectActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindArchiveExtract(handler: ArchiveExtractActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindArchiveCompressFile(handler: ArchiveCompressFileActionHandler): ActionHandler

    @Binds
    @IntoSet
    abstract fun bindArchiveCompressFolder(handler: ArchiveCompressFolderActionHandler): ActionHandler
}

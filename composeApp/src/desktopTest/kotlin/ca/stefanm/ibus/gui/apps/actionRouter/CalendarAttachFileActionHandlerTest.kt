@file:OptIn(
    kotlinx.coroutines.ExperimentalCoroutinesApi::class,
    kotlin.time.ExperimentalTime::class,
    kotlin.uuid.ExperimentalUuidApi::class,
)

package ca.stefanm.ibus.gui.apps.actionRouter

import androidx.compose.ui.graphics.Color
import ca.stefanm.e39pim.v1.calendar
import ca.stefanm.e39pim.v1.eventAttachment
import ca.stefanm.e39pim.v1.eventOccurrence
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pim.CalendarAttachFileActionHandler
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.generalSettings.AppCacheManager
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarAttachmentBackend
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarAttachmentLimits
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarEventRef
import ca.stefanm.ibus.gui.pim.calendar.repo.api.CalendarInfo
import ca.stefanm.ibus.gui.pim.calendar.repo.api.EventAttachmentInfo
import ca.stefanm.ibus.gui.pim.calendar.repo.api.EventScope
import ca.stefanm.ibus.gui.pim.calendar.repo.api.OutgoingEventAttachment
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.toAgendaEvent
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.toAttachmentInfo
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.toCalendarInfo
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.toDownloadedEventAttachment
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.toProtoAttachmentData
import ca.stefanm.ibus.gui.pim.calendar.repo.backend.toTimestamp
import ca.stefanm.ibus.gui.pim.calendar.views.editor.CalendarEventEditScreen
import ca.stefanm.ibus.gui.pim.calendar.views.parts.agenda.AgendaCalendarEventData
import ca.stefanm.ibus.lib.immich.FakeImmichClient
import ca.stefanm.ibus.lib.immich.ImmichAssetSummary
import ca.stefanm.ibus.lib.immich.ImmichSettings
import ca.stefanm.ibus.lib.immich.ImmichSettingsRepository
import ca.stefanm.ibus.lib.immich.ImmichThumbnailCache
import ca.stefanm.ibus.lib.logging.SilentLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import javax.inject.Provider
import kotlin.time.Instant

class CalendarAttachFileActionHandlerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeCalendarAttachmentBackend(
        initialCalendars: List<CalendarInfo> = emptyList(),
        var upcomingEvents: List<AgendaCalendarEventData> = emptyList(),
        var attachmentBytes: Map<Pair<String, Int>, ByteArray> = emptyMap(),
    ) : CalendarAttachmentBackend {
        val calendarsFlow = MutableStateFlow(initialCalendars)
        override val cachedCalendars: StateFlow<List<CalendarInfo>> = calendarsFlow
        val attachedCalls = mutableListOf<Triple<CalendarEventRef, String, File>>()

        override fun hasWritableAttachmentCalendar(): Boolean =
            calendarsFlow.value.any { it.canAcceptAttachments }

        override fun calendarSupportsAttachments(calendarId: String): Boolean =
            calendarsFlow.value.firstOrNull { it.id == calendarId }?.canAcceptAttachments == true

        override suspend fun calendars(): Result<List<CalendarInfo>> = Result.success(calendarsFlow.value)

        override suspend fun defaultAttachmentCalendar(): Result<CalendarInfo> =
            calendarsFlow.value.firstOrNull { it.canAcceptAttachments }
                ?.let { Result.success(it) }
                ?: Result.failure(IllegalStateException("No writable attachment-capable calendar"))

        override suspend fun upcomingAttachmentEvents(horizonDays: Int): Result<List<AgendaCalendarEventData>> =
            Result.success(upcomingEvents)

        override suspend fun getEventAttachments(ref: CalendarEventRef): Result<List<EventAttachmentInfo>> =
            Result.success(emptyList())

        override suspend fun downloadEventAttachmentToFile(
            ref: CalendarEventRef,
            attachment: EventAttachmentInfo,
            cacheRoot: File,
        ): Result<File> = runCatching {
            val bytes = attachmentBytes[ref.eventId to attachment.index]
                ?: error("Missing attachment ${attachment.index}")
            cacheRoot.mkdirs()
            File(cacheRoot, "${attachment.index}_${attachment.filename}").apply { writeBytes(bytes) }
        }

        override suspend fun addAttachmentToEvent(
            ref: CalendarEventRef,
            scope: EventScope,
            file: File,
            displayName: String,
            mimeTypeHint: String?,
        ): Result<AgendaCalendarEventData> {
            attachedCalls += Triple(ref, displayName, file)
            return Result.success(
                AgendaCalendarEventData(
                    headerText = "Updated",
                    start = Instant.fromEpochSeconds(1_800_000_000L),
                    end = Instant.fromEpochSeconds(1_800_003_600L),
                    color = Color.Blue,
                    eventRef = ref,
                )
            )
        }
    }

    private fun <R> dummyScreen(clazz: Class<out NavigationNode<R>>) = object : NavigationNode<R> {
        override val thisClass: Class<out NavigationNode<R>> = clazz
        override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
    }

    @Test
    fun canHandleGatesOnWritableAttachmentCapableCalendarsAndSizeCap() = runBlocking {
        val dummyRoot = object : NavigationNode<Nothing> {
            override val thisClass = this::class.java
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }
        val nav = Navigator(dummyRoot, SilentLogger)
        val traverser = NavigationNodeTraverser(
            Provider { nav },
            Provider { setOf(dummyRoot, dummyScreen(CalendarEventEditScreen::class.java)) },
            SilentLogger,
        )
        val hub = NotificationHub()
        val menu = createTestModalMenuService(hub)
        val backend = FakeCalendarAttachmentBackend()
        val handler = CalendarAttachFileActionHandler(backend, menu, traverser, hub)
        val router = ActionRouter(
            notificationHub = hub,
            coroutineScope = CoroutineScope(Dispatchers.Unconfined),
            logger = SilentLogger,
            handlers = setOf(handler),
            modalMenuService = menu,
        )

        val flyer = tempFolder.newFile("flyer.pdf").apply { writeBytes("%PDF-1.4\ncar meet".toByteArray()) }
        val localFile = ActionSubject.FileManagerFile(flyer, allowModify = false)
        val matrixFile = ActionSubject.MatrixFile(
            accountId = MatrixAccountId("a1"),
            mxcUri = "mxc://ex/1",
            displayName = "photo.jpg",
            mimeTypeHint = "image/jpeg",
            sizeBytes = 1024L,
            downloadToFile = { Result.success(flyer) },
        )
        val immichFile = ActionSubject.ImmichAssetFile(
            asset = ImmichAssetSummary(id = "img-1", originalFileName = "e39.jpg"),
            mimeTypeHint = "image/jpeg",
            sizeBytes = 2048L,
            downloadToFile = { Result.success(flyer) },
        )
        val oversized = ActionSubject.MailAttachmentFile(
            messageId = "m1",
            attachmentIndex = 0,
            displayName = "huge.mp4",
            mimeTypeHint = "video/mp4",
            sizeBytes = CalendarAttachmentLimits.MAX_SINGLE_ATTACHMENT_BYTES + 1,
            downloadToFile = { _, _ -> Result.success(flyer) },
        )

        // 1. No calendars -> hidden
        assertFalse(handler.canHandle(localFile))
        assertEquals(emptyList<String>(), router.availableActions(localFile).map { it.label })

        // 2. Only Google Calendar (supportsAttachments = false) and read-only CalDAV -> still hidden!
        backend.calendarsFlow.value = listOf(
            CalendarInfo("gcal", "Google", "gmail", Color.Red, readOnly = false, hasEvents = true, hasTodos = false, supportsAttachments = false),
            CalendarInfo("ro-dav", "Holidays", "caldav", Color.Gray, readOnly = true, hasEvents = true, hasTodos = false, supportsAttachments = true),
            CalendarInfo("todo-only", "Tasks", "caldav", Color.Green, readOnly = false, hasEvents = false, hasTodos = true, supportsAttachments = true),
        )
        assertFalse(handler.canHandle(localFile))
        assertFalse(handler.canHandle(matrixFile))
        assertFalse(handler.canHandle(immichFile))

        // 3. Add a writable CalDAV calendar with supportsAttachments = true -> enabled for <= 5 MiB files
        backend.calendarsFlow.value = backend.calendarsFlow.value + CalendarInfo(
            id = "nextcloud",
            name = "Personal",
            accountName = "Nextcloud",
            color = Color.Blue,
            readOnly = false,
            hasEvents = true,
            hasTodos = false,
            supportsAttachments = true,
        )
        assertTrue(handler.canHandle(localFile))
        assertTrue(handler.canHandle(matrixFile))
        assertTrue(handler.canHandle(immichFile))
        assertFalse(handler.canHandle(oversized))
        assertEquals(listOf("Attach to Calendar Event..."), router.availableActions(localFile).map { it.label })

        // 4. Dismissing the Attach to Calendar prompt returns ActionResult.Cancelled
        val pending = async {
            router.dispatch(localFile, ActionVerb.ATTACH, ActionRecipient.CALENDAR, postNotification = false)
        }
        yield()
        assertNotNull("Expected Attach to Calendar side pane", menu.sidePaneOverlay.value.ui)
        menu.closeSidePaneOverlay(true)
        assertTrue(pending.await() is ActionResult.Cancelled)
        assertEquals(dummyRoot.thisClass, nav.mainContentScreen.value.node.thisClass)

        // 5. Materialized file exceeding 5 MiB fails cleanly even when sizeBytes hint was null
        val bigFile = tempFolder.newFile("too_big.bin").apply {
            writeBytes(ByteArray((CalendarAttachmentLimits.MAX_SINGLE_ATTACHMENT_BYTES + 16).toInt()))
        }
        val unknownSizeSubject = ActionSubject.MailAttachmentFile(
            messageId = "m2",
            attachmentIndex = 0,
            displayName = "too_big.bin",
            sizeBytes = null,
            downloadToFile = { _, _ -> Result.success(bigFile) },
        )
        assertTrue(handler.canHandle(unknownSizeSubject))
        val failRes = router.dispatch(unknownSizeSubject, ActionVerb.ATTACH, ActionRecipient.CALENDAR, postNotification = false)
        assertTrue("Expected Failed for >5 MiB file", failRes is ActionResult.Failed)
    }

    @Test
    fun protoMappersImageCollectionAndCalendarCacheBucketWorkEndToEnd() = runBlocking {
        // Proto mappers preserve supportsAttachments, hasAttachments, EventAttachment, and AttachmentData
        val calInfo = calendar {
            id = "cal-1"
            name = "Work"
            accountName = "Radicale"
            readOnly = false
            hasEvents = true
            supportsAttachments = true
        }.toCalendarInfo()
        assertTrue(calInfo.supportsAttachments)
        assertTrue(calInfo.canAcceptAttachments)

        val start = Instant.fromEpochSeconds(1_800_000_000L)
        val end = Instant.fromEpochSeconds(1_800_003_600L)
        val agendaEv = eventOccurrence {
            eventId = "ev-42"
            calendarId = "cal-1"
            summary = "Car Show"
            this.start = start.toTimestamp()
            this.end = end.toTimestamp()
            hasAttachments = true
        }.toAgendaEvent(TimeZone.UTC)
        assertTrue(agendaEv.eventRef!!.hasAttachments)

        val attInfo = eventAttachment {
            index = 0
            filename = "lineup.png"
            mimeType = "image/png"
            sizeBytes = 1234L
            isInline = true
        }.toAttachmentInfo()
        assertEquals("lineup.png", attInfo.filename)
        assertTrue(attInfo.isInline)

        val outgoing = OutgoingEventAttachment("flyer.pdf", "application/pdf", byteArrayOf(1, 2, 3, 4))
        val roundTripped = outgoing.toProtoAttachmentData().toDownloadedEventAttachment()
        assertEquals("flyer.pdf", roundTripped.filename)
        assertEquals("application/pdf", roundTripped.mimeType)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), roundTripped.bytes)

        // ImageCollection builder includes inline images + pending local images, skipping PDFs & external URIs
        val backend = FakeCalendarAttachmentBackend(
            attachmentBytes = mapOf(("ev-42" to 0) to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
        )
        val localPng = tempFolder.newFile("extra.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) }
        val pendingPng = CalendarAttachmentBackend.readLocalAttachment(localPng).getOrThrow()
        assertEquals("image/png", pendingPng.mimeType)

        val collection = CalendarAttachmentBackend.imageCollectionForEvent(
            backend = backend,
            eventTitle = "Car Show",
            ref = agendaEv.eventRef,
            existing = listOf(
                attInfo,
                EventAttachmentInfo(1, "rules.pdf", "application/pdf", 500L, isInline = true),
                EventAttachmentInfo(2, "remote.jpg", "image/jpeg", 0L, isInline = false, uri = "https://example.org/a.jpg"),
            ),
            pendingAdditions = listOf(pendingPng),
            cacheRoot = tempFolder.newFolder("cal-cache-test"),
        )
        assertNotNull(collection)
        assertEquals(listOf("lineup.png", "extra.png"), collection!!.items.map { it.displayName })

        // AppCacheManager CALENDAR bucket inspects and clears e39CacheFolder/calendar independently
        val cacheRoot = tempFolder.newFolder("e39-cache-root")
        val calFile = File(cacheRoot, "calendar/attachments/ev/0_flyer.pdf").apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(1024) { 7 })
        }
        val mailFile = File(cacheRoot, "mail/attachments/m/0_doc.pdf").apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(512) { 8 })
        }
        val settingsRepo = ImmichSettingsRepository(
            initial = ImmichSettings(serverUrl = "http://immich.local:2283", apiKey = "k"),
            persist = {},
        )
        val cacheManager = AppCacheManager(ImmichThumbnailCache(FakeImmichClient(settingsRepo), SilentLogger))
        val calStats = cacheManager.inspectBucket(AppCacheManager.CacheBucket.CALENDAR, cacheRoot)
        assertEquals(1, calStats.fileCount)
        assertEquals(1024L, calStats.totalBytes)

        val cleared = cacheManager.clearBucket(AppCacheManager.CacheBucket.CALENDAR, cacheRoot)
        assertEquals(1, cleared.filesDeleted)
        assertEquals(1024L, cleared.bytesFreed)
        assertFalse(calFile.exists())
        assertTrue(mailFile.exists())
        assertNull(
            CalendarAttachmentBackend.imageCollectionForEvent(
                backend = backend,
                eventTitle = "No Pics",
                ref = agendaEv.eventRef,
                existing = listOf(EventAttachmentInfo(0, "doc.pdf", "application/pdf", 100L, isInline = true)),
            )
        )
    }
}

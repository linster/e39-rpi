package ca.stefanm.ibus.gui.menu.widgets.remoteCompose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.remote.creation.dsl.AndroidX
import androidx.compose.remote.creation.dsl.Modifier as RcModifier
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcFontWeight
import androidx.compose.remote.creation.dsl.RcHeaderTag
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextOverflow
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.border
import androidx.compose.remote.creation.dsl.createRcBuffer
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.onClick
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.rcColor
import androidx.compose.remote.creation.dsl.rdp
import androidx.compose.remote.creation.dsl.rsp
import androidx.compose.remote.creation.dsl.verticalWeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouter
import ca.stefanm.ibus.gui.apps.actionRouter.apps.imageViewer.ImageViewActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.maps.LocationSubjectFactory
import ca.stefanm.ibus.gui.apps.actionRouter.apps.maps.MapViewActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.apps.pdfViewer.PdfViewActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.createTestModalMenuService
import ca.stefanm.ibus.gui.apps.fileManager.impl.fileType.MimeTools
import ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen
import ca.stefanm.ibus.gui.apps.pdfViewer.PdfViewerScreen
import ca.stefanm.ibus.gui.apps.newsreader.DripfeedMatrixActions
import ca.stefanm.ibus.gui.apps.newsreader.DripfeedMatrixArticle
import ca.stefanm.ibus.gui.apps.newsreader.DripfeedRpcResult
import ca.stefanm.ibus.gui.apps.newsreader.MatrixNewsreaderRepository
import ca.stefanm.ibus.gui.apps.newsreader.MatrixRemoteCardActionDispatcher
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderConnectionState
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderRoomSummary
import ca.stefanm.ibus.gui.apps.newsreader.RemoteCardActionResult
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.map.mapScreen.MapScreenParameters
import ca.stefanm.ibus.gui.map.mapScreen.MapScreenResult
import ca.stefanm.ibus.gui.map.repo.FakeGeocodeRepository
import ca.stefanm.ibus.gui.map.widget.MapScale
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerServiceIdentifier
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.SilentLogger
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.overviewproject.mime_types.MimeTypeDetector
import java.io.File
import javax.inject.Provider

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
class RemoteComposeCardRendererTest {

    private fun buildSampleDripfeedRcBytes(
        widthPx: Int = 400,
        heightPx: Int = 234,
        source: String = "LWN",
        headline: String = "Linux 7.1 CAN/IBus zero-copy telemetry",
        summary: String = "Streamlined ring buffer for automotive HMI displays.",
        articlePayload: String = "\$ev_42",
    ): ByteArray = createRcBuffer(
        profile = RcProfile.AndroidX,
        RcHeaderTag.docWidth(widthPx),
        RcHeaderTag.docHeight(heightPx),
        RcHeaderTag.contentDescription("Dripfeed Card: $headline"),
    ) {
        val sourceVar = remoteNamedText("dripfeed.source", source)
        val headlineVar = remoteNamedText("dripfeed.headline", headline)
        val summaryVar = remoteNamedText("dripfeed.summary", summary)
        val payloadVar = remoteNamedText("dripfeed.payload", articlePayload)
        val urlVar = remoteNamedText("dripfeed.url", "https://lwn.net/Articles/42")
        val dismissKeyVar = remoteNamedText("matrix.react.dismiss", DripfeedMatrixActions.REACT_DISMISS)
        val bookmarkKeyVar = remoteNamedText("matrix.react.bookmark", DripfeedMatrixActions.REACT_BOOKMARK)

        Box(
            modifier = RcModifier.fillMaxSize().background(0xFF30486BL).padding(4f),
        ) {
            Column(
                modifier = RcModifier
                    .fillMaxSize()
                    .background(0xFF273C5BL)
                    .border(1.5f, 0f, 0xFF3D70B0L)
                    .onClick { hostAction(DripfeedMatrixActions.DRIPFEED_OPEN, urlVar) },
                horizontal = RcHorizontalPositioning.Start,
                vertical = RcColumnVerticalPositioning.Top,
            ) {
                Box(modifier = RcModifier.fillMaxWidth().height(3.rdp).background(0xFF568BBFL)) {}
                Column(
                    modifier = RcModifier.fillMaxSize().padding(8f),
                    horizontal = RcHorizontalPositioning.Start,
                    vertical = RcColumnVerticalPositioning.Top,
                ) {
                    Box(modifier = RcModifier.background(0xFF79B5DCL).padding(6f, 2f, 6f, 2f)) {
                        Text(
                            text = sourceVar,
                            color = 0xFF1C2D46L.toInt().rcColor(),
                            fontSize = 10f.rsp,
                            fontWeight = RcFontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = headlineVar,
                        modifier = RcModifier.fillMaxWidth(),
                        color = 0xFFFFFFFFL.toInt().rcColor(),
                        fontSize = 15f.rsp,
                        fontWeight = RcFontWeight.Bold,
                        maxLines = 2,
                        overflow = RcTextOverflow.Ellipsis,
                    )
                    Text(
                        text = summaryVar,
                        modifier = RcModifier.fillMaxWidth().verticalWeight(1f),
                        color = 0xFFBCD6ECL.toInt().rcColor(),
                        fontSize = 11f.rsp,
                        maxLines = 2,
                        overflow = RcTextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = RcModifier.fillMaxWidth(),
                        horizontal = RcRowHorizontalPositioning.SpaceBetween,
                        vertical = RcVerticalPositioning.Center,
                    ) {
                        Box(
                            modifier = RcModifier
                                .background(0xFF30486BL)
                                .border(1f, 0f, 0xFF568BBFL)
                                .padding(8f, 4f, 8f, 4f)
                                .onClick { hostAction(DripfeedMatrixActions.MATRIX_REACT, dismissKeyVar) },
                        ) {
                            Text(text = "DONE / DISMISS", color = 0xFFE5FFFFL.toInt().rcColor(), fontSize = 10f.rsp)
                        }
                        Box(
                            modifier = RcModifier
                                .background(0xFF3D70B0L)
                                .border(1f, 0f, 0xFFF0BDB0L)
                                .padding(8f, 4f, 8f, 4f)
                                .onClick { hostAction(DripfeedMatrixActions.DRIPFEED_VIEW_MORE, payloadVar) },
                        ) {
                            Text(text = "VIEW MORE", color = 0xFFF0BDB0L.toInt().rcColor(), fontSize = 10f.rsp)
                        }
                        Box(
                            modifier = RcModifier
                                .background(0xFF30486BL)
                                .border(1f, 0f, 0xFF3D70B0L)
                                .padding(8f, 4f, 8f, 4f)
                                .onClick { hostAction(DripfeedMatrixActions.MATRIX_REACT, bookmarkKeyVar) },
                        ) {
                            Text(text = "SAVE", color = 0xFFFFFFFFL.toInt().rcColor(), fontSize = 10f.rsp)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun decodesRealBinaryRcCardAndParsesSceneJson() {
        val rcBytes = buildSampleDripfeedRcBytes(widthPx = 400, heightPx = 234)
        val scene = RemoteComposeCardDecoder.decode(rcBytes)

        assertEquals(400, scene.widthPx)
        assertEquals(234, scene.heightPx)

        val texts = mutableListOf<String>()
        val actions = mutableListOf<Pair<String, String?>>()
        fun walk(node: RcSceneNode) {
            node.modifiers.filterIsInstance<RcSceneModifier.ClickHostAction>().forEach {
                actions += it.actionName to it.payload
            }
            when (node) {
                is RcSceneNode.Text -> texts += node.text
                is RcSceneNode.Box -> node.children.forEach(::walk)
                is RcSceneNode.Column -> node.children.forEach(::walk)
                is RcSceneNode.Row -> node.children.forEach(::walk)
                is RcSceneNode.Image, is RcSceneNode.Spacer -> Unit
            }
        }
        walk(scene.root)

        assertTrue("Expected LWN source badge in $texts", "LWN" in texts)
        assertTrue("Expected headline in $texts", texts.any { it.contains("Linux 7.1") })
        assertTrue((DripfeedMatrixActions.MATRIX_REACT to "✅") in actions)
        assertTrue((DripfeedMatrixActions.DRIPFEED_VIEW_MORE to "\$ev_42") in actions)
        assertTrue((DripfeedMatrixActions.MATRIX_REACT to "🔖") in actions)

        // Verify RcSceneJsonParser also parses pre-extracted JSON scenes cleanly
        val jsonScene = RcSceneJsonParser.parse(
            """
            {
              "widthPx": 320,
              "heightPx": 170,
              "root": {
                "type": "column",
                "modifiers": [
                  { "type": "background", "argb": -13612949 },
                  { "type": "padding", "left": 4, "top": 4, "right": 4, "bottom": 4 }
                ],
                "children": [
                  {
                    "type": "text",
                    "text": "JSON Scene Headline",
                    "colorArgb": -1,
                    "fontSizeSp": 13,
                    "modifiers": [
                      { "type": "click_host_action", "actionName": "dripfeed:view_more", "payload": "article:7" }
                    ]
                  }
                ]
              }
            }
            """.trimIndent()
        )
        assertEquals(320, jsonScene.widthPx)
        assertEquals(170, jsonScene.heightPx)
        val col = jsonScene.root as RcSceneNode.Column
        val txt = col.children.single() as RcSceneNode.Text
        assertEquals("JSON Scene Headline", txt.text)
        assertEquals(
            RcSceneModifier.ClickHostAction("dripfeed:view_more", "article:7"),
            txt.modifiers.single(),
        )
    }

    @Test
    fun themeMapperAdaptsDripfeedChromeToActiveHmiThemeAndPreservesCustomColors() {
        val orange = Themes.RevolutionOrange.theme
        val green = Themes.GooseGreen.theme

        val orangeBg = RemoteComposeThemeMapper.resolveColor(0xFF30486B.toInt(), orange, applyHmiTheme = true)
        val greenBg = RemoteComposeThemeMapper.resolveColor(0xFF30486B.toInt(), green, applyHmiTheme = true)
        assertEquals(orange.colors.menuBackground, orangeBg)
        assertEquals(green.colors.menuBackground, greenBg)
        assertNotEquals(orangeBg, greenBg)

        // Custom unrecognized color passes through untouched
        val customPurple = 0xFF8A2BE2.toInt()
        assertEquals(
            Color(customPurple),
            RemoteComposeThemeMapper.resolveColor(customPurple, orange, applyHmiTheme = true),
        )
        // Disabled theme mapping preserves original .rc color
        assertEquals(
            Color(0xFF30486B.toInt()),
            RemoteComposeThemeMapper.resolveColor(0xFF30486B.toInt(), orange, applyHmiTheme = false),
        )
    }

    @Test
    fun knobObserverNavigatesCardButtonsAndCleansUpIndicesWhenCardIsDismissed() = runComposeUiTest {
        val inputFlow = MutableSharedFlow<InputEvent>(extraBufferCapacity = 32)
        lateinit var knobService: KnobListenerService
        val identifier = KnobListenerServiceIdentifier(
            Provider { knobService },
            Provider { knobService },
            Provider { knobService },
        )
        knobService = KnobListenerService(inputFlow, identifier, SilentLogger)

        val card1 = "card-1" to RemoteComposeCardDecoder.decode(
            buildSampleDripfeedRcBytes(headline = "Card One", articlePayload = "\$ev_1")
        )
        val card2 = "card-2" to RemoteComposeCardDecoder.decode(
            buildSampleDripfeedRcBytes(headline = "Card Two", articlePayload = "\$ev_2")
        )

        val activeCards = mutableStateOf(listOf(card1, card2))
        val dispatched = mutableListOf<Triple<String, String, String?>>()

        setContent {
            CompositionLocalProvider(ThemeWrapper.ThemeHandle provides Themes.BmwBlue.theme) {
                val knobState = KnobObserverBuilderState.setupListener(
                    knobListenerService = knobService,
                    logger = SilentLogger,
                    tag = "rcCardTest",
                )
                Column {
                    for ((id, scene) in activeCards.value) {
                        key(id) {
                            RemoteComposeCard(
                                scene = scene,
                                knobState = knobState,
                                modifier = Modifier.fillMaxWidth().height(234.dp),
                                onHostAction = { actionName, payload ->
                                    dispatched += Triple(id, actionName, payload)
                                    if (actionName == DripfeedMatrixActions.MATRIX_REACT && payload == "✅") {
                                        activeCards.value = activeCards.value.filterNot { it.first == id }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        waitForIdle()

        // Rotate to VIEW MORE (index 1) on Card 1 and press
        inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(listOf(Triple("card-1", DripfeedMatrixActions.DRIPFEED_VIEW_MORE, "\$ev_1")), dispatched)

        // Rotate to SAVE (index 2) on Card 1 and press
        inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.RIGHT))
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(Triple("card-1", DripfeedMatrixActions.MATRIX_REACT, "🔖"), dispatched.last())

        // Rotate back twice to DONE / DISMISS (index 0) on Card 1 and press -> removes Card 1!
        inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.LEFT))
        inputFlow.tryEmit(InputEvent.NavKnobTurned(1, InputEvent.NavKnobTurned.Direction.LEFT))
        waitForIdle()
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(Triple("card-1", DripfeedMatrixActions.MATRIX_REACT, "✅"), dispatched.last())
        assertEquals(listOf("card-2"), activeCards.value.map { it.first })

        // Knob focus must land cleanly on Card 2's first button (no dead index!): pressing dismisses Card 2!
        inputFlow.tryEmit(InputEvent.NavKnobPressed)
        waitForIdle()
        assertEquals(Triple("card-2", DripfeedMatrixActions.MATRIX_REACT, "✅"), dispatched.last())
        assertTrue(activeCards.value.isEmpty())
    }

    @Test
    fun rendersNativeRemoteComposeCardHeadlesslyAtE39AndCardputerSizes() {
        val e39Bytes = buildSampleDripfeedRcBytes(widthPx = 400, heightPx = 234)
        val cpBytes = buildSampleDripfeedRcBytes(widthPx = 320, heightPx = 170)

        for ((size, bytes, theme) in listOf(
            Triple(400 to 234, e39Bytes, Themes.BmwBlue.theme),
            Triple(320 to 170, cpBytes, Themes.RevolutionOrange.theme),
        )) {
            val png = ImageComposeScene(width = size.first, height = size.second, density = Density(1f)) {
                CompositionLocalProvider(ThemeWrapper.ThemeHandle provides theme) {
                    RemoteComposeBinaryCard(
                        rcBytes = bytes,
                        knobState = null,
                        onHostAction = { _, _ -> },
                        useIntrinsicCardSize = true,
                    )
                }
            }.use { scene ->
                scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
            }
            assertTrue("Expected non-empty PNG render for ${size.first}x${size.second}", png.size > 500)
        }
    }

    @Test
    fun genericMatrixActionDispatcherRoutesReactRedactRpcAndViewMore() = runBlocking {
        val reactions = mutableListOf<Pair<EventId, String>>()
        val redactions = mutableListOf<EventId>()
        val rpcs = mutableListOf<Triple<String, EventId?, Map<String, JsonElement>>>()

        val fakeRepo = object : MatrixNewsreaderRepository {
            override fun observeConnectionState(): Flow<NewsreaderConnectionState> = flowOf(NewsreaderConnectionState.NoAccount)
            override fun observeAvailableRooms(): Flow<List<NewsreaderRoomSummary>> = flowOf(emptyList())
            override fun observeUnreadArticles(maxEventsPerRoom: Int): Flow<List<DripfeedMatrixArticle>> = flowOf(emptyList())
            override fun observeRpcResults(
                accountId: MatrixAccountId,
                roomId: RoomId,
                targetEventId: EventId,
                maxEvents: Int,
            ): Flow<List<DripfeedRpcResult>> = flowOf(emptyList())

            override suspend fun sendReaction(
                accountId: MatrixAccountId,
                roomId: RoomId,
                eventId: EventId,
                key: String,
            ): Result<String> {
                reactions += eventId to key
                return Result.success("txn_react")
            }

            override suspend fun redactEvent(
                accountId: MatrixAccountId,
                roomId: RoomId,
                eventId: EventId,
                reason: String,
            ): Result<EventId> {
                redactions += eventId
                return Result.success(EventId("\$redacted"))
            }

            override suspend fun sendCardRpc(
                accountId: MatrixAccountId,
                roomId: RoomId,
                op: String,
                targetEventId: EventId?,
                args: Map<String, JsonElement>,
            ): Result<String> {
                rpcs += Triple(op, targetEventId, args)
                return Result.success("req-test-1")
            }

            override suspend fun downloadMxcToFile(
                accountId: MatrixAccountId,
                mxcUri: String,
                targetFile: File,
            ): Result<File> {
                targetFile.parentFile?.mkdirs()
                targetFile.writeBytes("%PDF-1.4\n".toByteArray())
                return Result.success(targetFile)
            }

            override suspend fun retryConnection(): Boolean = true
        }

        val dummyRoot = object : NavigationNode<Nothing> {
            override val thisClass = this::class.java
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }
        val dummyMapNode = object : NavigationNode<MapScreenResult> {
            override val thisClass: Class<out NavigationNode<MapScreenResult>> = MapScreen::class.java
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }
        val dummyPdfNode = object : NavigationNode<Nothing> {
            override val thisClass: Class<out NavigationNode<Nothing>> = PdfViewerScreen::class.java
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }
        val dummyImageNode = object : NavigationNode<Nothing> {
            override val thisClass: Class<out NavigationNode<Nothing>> = ImageViewerScreen::class.java
            override fun provideMainContent() = @androidx.compose.runtime.Composable { _: Navigator.IncomingResult? -> }
        }
        val dummyNav = Navigator(dummyRoot, SilentLogger)
        val notificationHub = NotificationHub()
        val traverser = NavigationNodeTraverser(
            Provider { dummyNav },
            Provider { setOf(dummyRoot, dummyMapNode, dummyPdfNode, dummyImageNode) },
            SilentLogger,
        )
        val mimeTools = MimeTools(SilentLogger, MimeTypeDetector())
        val fakeGeocoder = FakeGeocodeRepository()
        val locationSubjectFactory = LocationSubjectFactory(
            geocodeRepository = fakeGeocoder,
            currentLocationProvider = { null },
            logger = SilentLogger,
        )
        val actionRouter = ActionRouter(
            notificationHub = notificationHub,
            coroutineScope = CoroutineScope(Dispatchers.Unconfined),
            logger = SilentLogger,
            handlers = setOf(
                MapViewActionHandler(traverser),
                PdfViewActionHandler(mimeTools, traverser),
                ImageViewActionHandler(mimeTools, traverser),
            ),
            modalMenuService = createTestModalMenuService(notificationHub),
        )
        val dispatcher = MatrixRemoteCardActionDispatcher(
            repository = fakeRepo,
            actionRouter = actionRouter,
            locationSubjectFactory = locationSubjectFactory,
            notificationHub = notificationHub,
            logger = SilentLogger,
        )

        val accountId = MatrixAccountId("stefan_home")
        val roomId = RoomId("!news:home")
        val eventId = EventId("\$ev_42")

        assertTrue(
            dispatcher.dispatch(accountId, roomId, eventId, DripfeedMatrixActions.MATRIX_REACT, "✅", postNotification = false)
                is RemoteCardActionResult.Dispatched
        )
        assertTrue(
            dispatcher.dispatch(accountId, roomId, eventId, DripfeedMatrixActions.DRIPFEED_BOOKMARK, null, postNotification = false)
                is RemoteCardActionResult.Dispatched
        )
        assertTrue(
            dispatcher.dispatch(accountId, roomId, eventId, DripfeedMatrixActions.MATRIX_REDACT, null, postNotification = false)
                is RemoteCardActionResult.Dispatched
        )
        assertTrue(
            dispatcher.dispatch(
                accountId,
                roomId,
                eventId,
                DripfeedMatrixActions.MATRIX_RPC,
                """{"op":"pdf","args":{"layout":"compact"}}""",
                postNotification = false,
            ) is RemoteCardActionResult.Dispatched
        )

        var openedDetails = false
        val detailsRes = dispatcher.dispatch(
            accountId,
            roomId,
            eventId,
            DripfeedMatrixActions.DRIPFEED_VIEW_MORE,
            "\$ev_42",
            postNotification = false,
            onViewMore = { openedDetails = true },
        )
        assertTrue(detailsRes is RemoteCardActionResult.OpenDetails)
        assertTrue(openedDetails)

        assertEquals(listOf(eventId to "✅", eventId to "🔖"), reactions)
        assertEquals(listOf(eventId), redactions)
        assertEquals(listOf(Triple("pdf", eventId, mapOf<String, JsonElement>("layout" to JsonPrimitive("compact")))), rpcs)

        // map:show_poi JSON payload (#234): opens MapScreen directly offline in AdHocPoi mode
        val jsonPoiRes = dispatcher.dispatch(
            accountId = accountId,
            roomId = roomId,
            eventId = eventId,
            actionName = DripfeedMatrixActions.MAP_SHOW_POI,
            payload = """{"lat":45.3189,"lon":-75.9156,"label":"42 Maple Grove Rd","subtitle":"$789,900","address":"42 Maple Grove Rd, Kanata, ON"}""",
            postNotification = false,
        )
        assertTrue(jsonPoiRes is RemoteCardActionResult.OpenedMapPoint)
        val jsonPoi = (jsonPoiRes as RemoteCardActionResult.OpenedMapPoint).request
        assertEquals(45.3189, jsonPoi.lat!!, 1e-6)
        assertEquals(-75.9156, jsonPoi.lon!!, 1e-6)
        assertEquals("42 Maple Grove Rd", jsonPoi.label)
        assertEquals("\$789,900", jsonPoi.subtitle)
        assertEquals("42 Maple Grove Rd, Kanata, ON", jsonPoi.address)
        assertEquals(MapScreen::class.java, dummyNav.mainContentScreen.value.node.thisClass)
        val mapParams = dummyNav.mainContentScreen.value.incomingResult?.requestParameters as MapScreenParameters
        val browserMode = mapParams.openMode as MapScreenParameters.MapScreenOpenMode.PoiBrowser
        assertEquals(MapScreenParameters.MapScreenOpenMode.PoiBrowser.PoiMode.BrowseOfferNavigation, browserMode.poiMode)
        assertEquals(45.3189, browserMode.center.latitude, 1e-6)
        assertEquals(-75.9156, browserMode.center.longitude, 1e-6)
        assertEquals(MapScale.METERS_400, browserMode.initialScale)
        assertEquals(1, browserMode.poiById.size)
        val singlePoi = browserMode.poiById.values.single()
        assertEquals("42 Maple Grove Rd", singlePoi.name)
        assertEquals("\$789,900", singlePoi.details["subtitle"])
        assertEquals("42 Maple Grove Rd, Kanata, ON", singlePoi.details["address"])
        assertFalse(mapParams.persistUiStateOnClose)
        assertFalse(mapParams.usePersistedStateOnOpen)
        // Go Back returns cleanly to calling screen
        traverser.goBack()
        assertEquals(dummyRoot.thisClass, dummyNav.mainContentScreen.value.node.thisClass)

        // map:show_poi with RFC 5870 geo: URI payload
        val geoPayloadRes = dispatcher.dispatch(
            accountId = accountId,
            roomId = roomId,
            eventId = eventId,
            actionName = DripfeedMatrixActions.MAP_SHOW_POI,
            payload = "geo:45.4215,-75.6972;u=15?q=45.4215,-75.6972(Parliament+Hill)",
            postNotification = false,
        )
        assertTrue(geoPayloadRes is RemoteCardActionResult.OpenedMapPoint)
        val geoPoi = (geoPayloadRes as RemoteCardActionResult.OpenedMapPoint).request
        assertEquals(45.4215, geoPoi.lat!!, 1e-6)
        assertEquals(-75.6972, geoPoi.lon!!, 1e-6)
        assertEquals("Parliament Hill", geoPoi.label)
        assertEquals(MapScreen::class.java, dummyNav.mainContentScreen.value.node.thisClass)
        traverser.goBack()

        // Direct geo: URI as actionName
        val bareGeoRes = dispatcher.dispatch(
            accountId = accountId,
            roomId = roomId,
            eventId = eventId,
            actionName = "geo:45.3189,-75.9156?q=Kanata+Lakes",
            payload = null,
            postNotification = false,
        )
        assertTrue(bareGeoRes is RemoteCardActionResult.OpenedMapPoint)
        assertEquals("Kanata Lakes", (bareGeoRes as RemoteCardActionResult.OpenedMapPoint).request.label)
        assertEquals(MapScreen::class.java, dummyNav.mainContentScreen.value.node.thisClass)
        traverser.goBack()

        // Address-only JSON payload resolved via configured GeocodeRepository (FakeGeocodeRepository)
        val addrRes = dispatcher.dispatch(
            accountId = accountId,
            roomId = roomId,
            eventId = eventId,
            actionName = DripfeedMatrixActions.MAP_SHOW_POI,
            payload = """{"address":"240 McLeod St, Ottawa ON K2P 2R1, Canada","label":"Museum of Nature"}""",
            postNotification = false,
        )
        assertTrue(addrRes is RemoteCardActionResult.OpenedMapPoint)
        val addrPoi = (addrRes as RemoteCardActionResult.OpenedMapPoint).request
        assertTrue(addrPoi.hasCoordinates)
        assertEquals(45.41279, addrPoi.lat!!, 1e-4)
        assertEquals(-75.68874, addrPoi.lon!!, 1e-4)
        assertEquals("Museum of Nature", addrPoi.displayLabel)
        assertEquals(MapScreen::class.java, dummyNav.mainContentScreen.value.node.thisClass)
        traverser.goBack()

        // Unresolvable address-only payload fails cleanly without navigating
        val missingAddrRes = dispatcher.dispatch(
            accountId = accountId,
            roomId = roomId,
            eventId = eventId,
            actionName = DripfeedMatrixActions.MAP_SHOW_POI,
            payload = """{"address":"99999 Nowhere Blvd, Atlantis"}""",
            postNotification = false,
        )
        assertTrue(missingAddrRes is RemoteCardActionResult.Failed)
        assertEquals(dummyRoot.thisClass, dummyNav.mainContentScreen.value.node.thisClass)

        // Invalid / out-of-range coordinates rejected cleanly
        assertTrue(
            dispatcher.dispatch(
                accountId, roomId, eventId, DripfeedMatrixActions.MAP_SHOW_POI,
                """{"lat":99.0,"lon":-75.0}""",
                postNotification = false,
            ) is RemoteCardActionResult.Failed
        )
        assertTrue(
            dispatcher.dispatch(
                accountId, roomId, eventId, DripfeedMatrixActions.MAP_SHOW_POI,
                "",
                postNotification = false,
            ) is RemoteCardActionResult.Failed
        )

        // matrix:open_mxc routes through ActionRouter (#236): bare mxc:// -> PDF viewer, typed JSON -> Image viewer
        val mxcPdfRes = dispatcher.dispatch(
            accountId = accountId,
            roomId = roomId,
            eventId = eventId,
            actionName = DripfeedMatrixActions.MATRIX_OPEN_MXC,
            payload = "mxc://home/unit_test_article_42",
            postNotification = false,
        )
        assertTrue(mxcPdfRes is RemoteCardActionResult.OpenedMxcFile)
        val mxcPdfFile = (mxcPdfRes as RemoteCardActionResult.OpenedMxcFile).file
        try {
            assertEquals(PdfViewerScreen::class.java, dummyNav.mainContentScreen.value.node.thisClass)
            traverser.goBack()
        } finally {
            mxcPdfFile.delete()
        }

        val mxcImgRes = dispatcher.dispatch(
            accountId = accountId,
            roomId = roomId,
            eventId = eventId,
            actionName = DripfeedMatrixActions.MATRIX_OPEN_MXC,
            payload = """{"mxc":"mxc://home/unit_test_photo_99","filename":"e39.jpg","mimeType":"image/jpeg"}""",
            postNotification = false,
        )
        assertTrue(mxcImgRes is RemoteCardActionResult.OpenedMxcFile)
        val mxcImgFile = (mxcImgRes as RemoteCardActionResult.OpenedMxcFile).file
        try {
            assertEquals(ImageViewerScreen::class.java, dummyNav.mainContentScreen.value.node.thisClass)
            traverser.goBack()
        } finally {
            mxcImgFile.delete()
        }
    }
}

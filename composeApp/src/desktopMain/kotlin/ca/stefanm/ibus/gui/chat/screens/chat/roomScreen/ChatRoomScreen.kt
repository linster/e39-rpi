package ca.stefanm.ibus.gui.chat.screens.chat.roomScreen

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.ImageMessageView
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.MessageFetcher
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.TextMessageView
import ca.stefanm.ibus.gui.chat.service.AccountRoomRef
import ca.stefanm.ibus.gui.chat.service.MatrixAccountFormatting
import ca.stefanm.ibus.gui.chat.service.MatrixAccountId
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.MatrixChatScreenDocPartition
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.apps.actionRouter.ActionRouter
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.apps.matrixChat.MatrixMediaTransfer
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenOpenParameters
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerScreenResult
import ca.stefanm.ibus.gui.apps.fileManager.impl.OpenMode
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.ChatMessage
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.MessageAuthor
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.MessageMetadata
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.ItemChipOrientation
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.HalfScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import com.ginsberg.cirkle.circular
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.time.Instant
import de.connect2x.trixnity.client.room
import de.connect2x.trixnity.client.room.message.text
import de.connect2x.trixnity.client.room.toFlowList
import de.connect2x.trixnity.client.roomEventEncryptionServices
import de.connect2x.trixnity.client.store.eventId
import de.connect2x.trixnity.client.store.isEncrypted
import de.connect2x.trixnity.client.user
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.events.*
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent
import javax.inject.Inject
import javax.inject.Named

@ScreenDoc(
    screenName = "ChatRoomScreen",
    description = "Show the chat log for a room",
    navigatesTo = [
        ScreenDoc.NavigateTo(RoomUploadsList::class, linkDescription = "Room Uploads List"),
        ScreenDoc.NavigateTo(RoomMembersListScreen::class, linkDescription = "Room Members List"),
    ]
)
@ScreenDoc.RequiresParameters(
    parameterType = ChatRoomScreen.ChatRoomScreenInputParameters::class,
    reason = "Needs the Matrix roomId (and optional accountId) to load and stream the room timeline",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.OpensSubScreen("roomPopupMenu")
@ScreenDoc.OpensSubScreen("pollVoter")
@MatrixChatScreenDocPartition
@AutoDiscover
class ChatRoomScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val notificationHub: NotificationHub,
    private val modalMenuService: ModalMenuService,
    private val matrixService: MatrixService,
    private val actionRouter: ActionRouter,
    private val matrixMediaTransfer: MatrixMediaTransfer,
    private val coroutineScope: CoroutineScope,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerService: KnobListenerService,
    private val logger: Logger
) : NavigationNode<Nothing>{

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = ChatRoomScreen::class.java

    companion object {
        const val TAG = "ChatRoomScreen"

        fun openForRoom(
            navigationNodeTraverser: NavigationNodeTraverser,
            ref: AccountRoomRef,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                ChatRoomScreen::class.java,
                ChatRoomScreenInputParameters(
                    roomId = ref.roomId,
                    accountId = ref.accountId,
                )
            )
        }

        fun openForRoomId(
            navigationNodeTraverser: NavigationNodeTraverser,
            roomId : RoomId,
            accountId: MatrixAccountId? = null,
        ) {
            navigationNodeTraverser.navigateToNodeWithParameters(
                ChatRoomScreen::class.java,
                ChatRoomScreenInputParameters(
                    roomId = roomId,
                    accountId = accountId,
                )
            )
        }
    }

    data class ChatRoomScreenInputParameters(
        val roomId : RoomId,
        val accountId: MatrixAccountId? = null,
    )

    var roomId : RoomId? = null
    var accountId : MatrixAccountId? = null

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = content@ { param ->

        val input = param?.requestParameters as? ChatRoomScreenInputParameters
        roomId = input?.roomId
        val resolvedAccountId = input?.accountId ?: matrixService.primaryAccountId()
        accountId = resolvedAccountId

        if (roomId == null) {
            logger.w(TAG, "RoomId not provided")
            return@content
        }

        val matrixClient = resolvedAccountId?.let { matrixService.getMatrixClient(it) }
            ?: matrixService.getMatrixClient()
        if (matrixClient == null) {
            logger.w(TAG, "Could not get matrix client for account=$resolvedAccountId, going back")
            navigationNodeTraverser.goBack()
            return@content
        }

        val accounts by matrixService.accounts.collectAsState()
        val serverBadge = resolvedAccountId?.let { matrixService.getAccountSummary(it)?.serverBadge }
        val multiAccount = accounts.count { it.isLoggedIn } > 1

        val currentRoomId = roomId!!
        val roomFlow = remember(matrixClient, currentRoomId) {
            matrixClient.room.getById(currentRoomId)
        }
        val room = roomFlow.collectAsState(null)

        val roomName = room.value?.name?.explicitName ?: "No Room name"

        DisposableEffect(currentRoomId, resolvedAccountId) {
            roomScrollMode.value = RoomScrollMode.None
            onDispose {
                roomScrollMode.value = RoomScrollMode.None
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {

            BmwSingleLineHeader(
                MatrixAccountFormatting.formatRoomHeader(
                    roomName = roomName,
                    serverBadge = serverBadge,
                    multiAccount = multiAccount,
                )
            )
            ChatClientScreenHolder(currentRoomId, matrixClient)
        }
    }

    @Composable
    private fun DebugMenu() {
        FullScreenMenu.OneColumn(listOf(
            TextMenuItem(
                "Open Message Writer",
                onClicked = { openMessageWriter() }
            ),
//            TextMenuItem(
//                "Open Poll Voter",
//                onClicked = { openPollVoter(
//                    ChatMessage.PollMessage(
//                        "What day",
//                        listOf(
//                            ChatMessage.PollMessage.PollItem("Tuesday", 0),
//                            ChatMessage.PollMessage.PollItem("Wednesday", 1)),
//                        MessageAuthor(),
//                        MessageMetadata(time = Clock.System.now())
//                    )
//                )}
//            ),
            TextMenuItem("Room Settings", onClicked = {
                openRoomSettingsPanel()
            }),
            TextMenuItem("Open Popup Menu", onClicked = {
                openPopupMenu()
            })
        ))
    }



    private var roomScrollMode = MutableStateFlow(RoomScrollMode.None)

    enum class RoomScrollMode {
        /** Ignore all knob inputs */
        None,
        /** Modal menu is visible */
        ModalMenu,
        /** Rotation moves the virtual scroll bar */
        Scroll,
        /** Rotation goes through each message, does not move the virtual scroll bar */
        ScrollSelect,
        /** Just always keep the scroll bar pinned to the max / bottom */
        AutoScrollToBottom
    }

    @Composable
    fun ChatClientScreenHolder(
        roomId : RoomId?,
        matrixClient: de.connect2x.trixnity.client.MatrixClient,
    ) {

        var messages by remember(roomId, matrixClient) { mutableStateOf<List<ChatMessage>>(emptyList()) }
        var hasLoaded by remember(roomId, matrixClient) { mutableStateOf(false) }

        LaunchedEffect(roomId, matrixClient) {
            roomId?.let { room ->
                MessageFetcher(room, matrixClient, logger) { incoming ->
                    messages = incoming.filterNot { it is ChatMessage.EmptyMessage }
                    hasLoaded = true
                }
            }
        }

        if (messages.isNotEmpty()) {
            ChatClientScreen(messages, matrixClient)
        } else {
            FullScreenMenu.OneColumn(
                listOf(
                    TextMenuItem(
                        title = if (hasLoaded) "No messages in room" else "Loading Chats...",
                        isSelectable = false,
                        onClicked = {}
                    ),
                    TextMenuItem(
                        "Go Back",
                        onClicked = { navigationNodeTraverser.goBack() }
                    )
                )
            )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Composable
    fun ChatClientScreen(
        messages : List<ChatMessage>,
        matrixClient: de.connect2x.trixnity.client.MatrixClient,
    ) {
        val selectedIndex = remember { mutableStateOf(messages.lastIndex.coerceAtLeast(0)) }
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = messages.lastIndex.coerceAtLeast(0))
        val roomScrollModeFlow = roomScrollMode.collectAsState(RoomScrollMode.None)
        val latestMessages = rememberUpdatedState(messages)

        LaunchedEffect(Unit) {
            knobListenerService.knobTurnEvents().collect { event ->
                when (roomScrollMode.value) {
                    RoomScrollMode.ModalMenu -> {
                        // Modal/side-pane owns input; ignore stray events.
                    }
                    RoomScrollMode.None -> {
                        if (event is InputEvent.NavKnobPressed) {
                            openPopupMenu()
                        }
                    }
                    RoomScrollMode.Scroll -> {
                        when (event) {
                            is InputEvent.NavKnobPressed -> openPopupMenu()
                            is InputEvent.NavKnobTurned -> {
                                val delta = when (event.direction) {
                                    InputEvent.NavKnobTurned.Direction.LEFT -> -30F
                                    InputEvent.NavKnobTurned.Direction.RIGHT -> 30F
                                }
                                listState.scrollBy(delta)
                            }
                            else -> {}
                        }
                    }
                    RoomScrollMode.ScrollSelect -> {
                        val currentMessages = latestMessages.value
                        if (currentMessages.isEmpty()) {
                            if (event is InputEvent.NavKnobPressed) {
                                openPopupMenu()
                            }
                        } else {
                            when (event) {
                                is InputEvent.NavKnobPressed -> {
                                    roomScrollMode.value = RoomScrollMode.None
                                    val idx = Math.floorMod(selectedIndex.value, currentMessages.size)
                                    openChatMessagePopup(currentMessages[idx])
                                }
                                is InputEvent.NavKnobTurned -> {
                                    val step = when (event.direction) {
                                        InputEvent.NavKnobTurned.Direction.LEFT -> -1
                                        InputEvent.NavKnobTurned.Direction.RIGHT -> 1
                                    }
                                    val nextIdx = Math.floorMod(
                                        selectedIndex.value + step,
                                        currentMessages.size
                                    )
                                    selectedIndex.value = nextIdx
                                    listState.scrollToItem(nextIdx)
                                }
                                else -> {}
                            }
                        }
                    }
                    RoomScrollMode.AutoScrollToBottom -> {
                        if (event is InputEvent.NavKnobPressed) {
                            openPopupMenu()
                        }
                    }
                }
            }
        }

        LaunchedEffect(roomScrollModeFlow.value) {
            if (roomScrollModeFlow.value == RoomScrollMode.AutoScrollToBottom) {
                if (latestMessages.value.isNotEmpty()) {
                    listState.scrollToItem(latestMessages.value.lastIndex)
                }
                roomScrollMode.value = RoomScrollMode.None
            }
        }

        val clampedSelectedIndex = if (messages.isEmpty()) {
            -1
        } else {
            Math.floorMod(selectedIndex.value, messages.size)
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(
                    items = messages,
                    key = { _, message -> message.metadata.eventId.full },
                ) { index, message ->
                    val isSelected = index == clampedSelectedIndex

                    when (message) {
                        is ChatMessage.EmptyMessage -> {}
                        is ChatMessage.GeoLocation -> {
                            GeoLocationMessageView(message, isSelected) { openChatMessagePopup(message) }
                        }
                        is ChatMessage.PollMessage -> {}
                        is ChatMessage.TextChat -> {
                            TextMessageView(message, isSelected) { openTextMessagePopup(message) }
                        }

                        is ChatMessage.ImageMessage -> {
                            ImageMessageView(matrixClient, message, isSelected, logger) { openImageMessagePopup(message) }
                        }

                        is ChatMessage.MediaMessage -> {
                            MediaMessageView(message, isSelected) { openMediaMessagePopup(message) }
                        }
                    }
                }
            }
        }
    }


    private suspend fun sendMessageToRoom(textMessage : String) {
        val currentClient = accountId?.let { matrixService.getMatrixClient(it) }
            ?: matrixService.getMatrixClient()
        roomId?.let {
            currentClient?.room?.sendMessage(it) {
                text(textMessage)
            }
        }
    }

    private suspend fun voteInPoll(pollMessage: ChatMessage.PollMessage, itemToVoteFor : ChatMessage.PollMessage.PollItem) {

    }


    @ScreenDoc.SubScreen(
        screenName = "roomPopupMenu",
        paneDescription = "Modal popup menu for scroll mode, message writer, room settings, or closing the room"
    )
    @ScreenDoc.SubScreen.AllowsCloseParent
    @ScreenDoc.SubScreen.NavigateToSubscreen("writeMessage")
    @ScreenDoc.SubScreen.NavigateToSubscreen("roomSettings")
    @OptIn(ExperimentalCoroutinesApi::class)
    fun openPopupMenu() {
        roomScrollMode.value = RoomScrollMode.ModalMenu
        modalMenuService.showModalMenu(
            dimensions = ModalMenuService.PixelDoubledModalMenuDimensions(
                menuTopLeft = IntOffset(32, 32),
                menuWidth = 512
            ).toNormalModalMenuDimensions(),
            autoCloseOnSelect = false,
            menuData = ModalMenu(
                chipOrientation = ItemChipOrientation.W,
                onClose = { roomScrollMode.value = RoomScrollMode.None },
                items = listOf(
                    ModalMenu.ModalMenuItem(
                        title = "Close Menu",
                        onClicked = {
                            roomScrollMode.value = RoomScrollMode.None
                            modalMenuService.closeModalMenu()
                        }
                    ),
                    ModalMenu.ModalMenuItem(
                        title = "Close Screen",
                        onClicked = {
                            roomScrollMode.value = RoomScrollMode.None
                            modalMenuService.closeModalMenu()
                            navigationNodeTraverser.goBack()
                        }
                    ),
                    ModalMenu.ModalMenuItem(
                        title = "Scroll",
                        onClicked = {
                            roomScrollMode.value = RoomScrollMode.Scroll
                            modalMenuService.closeModalMenu()
                        }
                    ),
                    ModalMenu.ModalMenuItem(
                        title = "Scroll-select",
                        onClicked = {

                            roomScrollMode.value = RoomScrollMode.ScrollSelect
                            modalMenuService.closeModalMenu()
                        }
                    ),
                    ModalMenu.ModalMenuItem(
                        title = "Scroll to bottom",
                        onClicked = {
                            roomScrollMode.value = RoomScrollMode.AutoScrollToBottom
                            modalMenuService.closeModalMenu()
                        }
                    ),
                    ModalMenu.ModalMenuItem(
                        title = "Write message",
                        onClicked = {
                            modalMenuService.closeModalMenu()
                            openMessageWriter()
                        }
                    ),
                    ModalMenu.ModalMenuItem(
                        title = "Send File / Photo...",
                        onClicked = {
                            roomScrollMode.value = RoomScrollMode.None
                            modalMenuService.closeModalMenu()
                            openSendFilePickerForCurrentRoom()
                        }
                    ),
                    ModalMenu.ModalMenuItem(
                        title = "Room Properties...",
                        onClicked = {
                            modalMenuService.closeModalMenu()
                            openRoomSettingsPanel()
                        }
                    )
            ))
        )
    }


    private var inProgressMessage = ""

    //Need a side-pane for message building
    @ScreenDoc.SubScreen(
        screenName = "writeMessage",
        paneDescription = "Side pane to compose, edit via keyboard, clear, and send a room message"
    )
    fun openMessageWriter() {
//        modalMenuService.closeModalMenu()
//        roomScrollMode.value = RoomScrollMode.None
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            val scope = rememberCoroutineScope()
            val text = remember { mutableStateOf(inProgressMessage) }
            LaunchedEffect(text) {
                inProgressMessage = text.value
            }
            SidePanelMenu.SidePanelMenu(
                title = "Write Message",
                @Composable {
                    SidePanelMenu.InfoLabel("Contents:")
                    SidePanelMenu.InfoLabel(text.value)
                },
                listOf(
                    TextMenuItem("Clear", onClicked = {
                        text.value = ""
                        inProgressMessage = ""
                    }),
                    TextMenuItem("Edit", onClicked = {
                        modalMenuService.closeSidePaneOverlay(false)
                        modalMenuService.showKeyboard(
                            Keyboard.KeyboardType.FULL,
                            prefilled = text.value,
                            onTextEntered = { newText ->
                                text.value = newText
                                inProgressMessage = newText
                                openMessageWriter()
                            },
                            onCloseWithoutEntry = { modalMenuService.closeModalMenu() ; openMessageWriter() }
                        )
                    }),
                    TextMenuItem("Send", onClicked = {
                        notificationHub.postNotificationBackground(Notification(
                            Notification.NotificationImage.MESSAGE_SQUARE,
                            "Sending Message",
                            text.value
                        ))

                        scope.launch {
                            sendMessageToRoom(text.value)
                            modalMenuService.closeSidePaneOverlay(true)
                            roomScrollMode.value = RoomScrollMode.None
                        }
                    }),
                    TextMenuItem("Go Back", onClicked = {
                        modalMenuService.closeSidePaneOverlay(true)
                        roomScrollMode.value = RoomScrollMode.None
                    })
                )
            )
        }
    }


    // Need a side-pane for voting in polls
    @ScreenDoc.SubScreen(
        screenName = "pollVoter",
        paneDescription = "Side pane to vote on a Matrix poll message"
    )
    fun openPollVoter(pollMessage: ChatMessage.PollMessage) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            val scope = rememberCoroutineScope()
            SidePanelMenu.SidePanelMenu(
                title = "Vote in Poll",
                @Composable {
                    SidePanelMenu.InfoLabel("Question:")
                    SidePanelMenu.InfoLabel(pollMessage.question)
                },
                pollMessage.pollItems.map {
                    TextMenuItem(
                        "${it.votes}: ${it.title}",
                        onClicked = {
                            scope.launch {
                                voteInPoll(pollMessage, it)
                                roomScrollMode.value = RoomScrollMode.None
                                modalMenuService.closeSidePaneOverlay(true)
                            }
                        }
                    )
                } +
                TextMenuItem("Go Back", onClicked = {
                    roomScrollMode.value = RoomScrollMode.None
                    modalMenuService.closeSidePaneOverlay(true)
                })

            )
        }


    }


    @ScreenDoc.SubScreen(
        screenName = "roomSettings",
        paneDescription = "Room settings side pane with links to Room Members List and Room Uploads List"
    )
    fun openRoomSettingsPanel() {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Room Settings",
                @Composable {
//                    SidePanelMenu.InfoLabel("Room Name: Bob Wat")
//                    SidePanelMenu.InfoLabel("Room Id: foo")
                    //TODO room picture, centered, not too big.
                },
                listOf(
                    TextMenuItem("Room Members List", onClicked = {
                        roomScrollMode.value = RoomScrollMode.None
                        modalMenuService.closeSidePaneOverlay(true)
                        roomId?.let {
                            RoomMembersListScreen.openForRoomId(navigationNodeTraverser, it, accountId)
                        }
                    }),
                    TextMenuItem("Room Uploads List", onClicked = {
                        roomScrollMode.value = RoomScrollMode.None
                        modalMenuService.closeSidePaneOverlay(true)
                        roomId?.let {
                            RoomUploadsList.openForRoomId(navigationNodeTraverser, it, accountId)
                        }
                    }),
                    TextMenuItem("Go Back", onClicked = {
                        roomScrollMode.value = RoomScrollMode.None
                        modalMenuService.closeSidePaneOverlay(true)
                    }),
                )
            )
        }
    }



    //TODO Need a side-pane for Room Outbox (messages not yet sent), so that they can be canceled or retried
    //TODO put it in as a screen accessible from the RoomProperties pane

    private fun openSendFilePickerForCurrentRoom() {
        val targetAccount = accountId ?: matrixService.primaryAccountId() ?: return
        val targetRoom = roomId ?: return
        navigationNodeTraverser.navigateToNodeWithParameters(
            FileManagerScreen::class.java,
            FileManagerScreenOpenParameters(
                openMode = OpenMode.SELECT_FILE,
                onResult = { result ->
                    val selectedFile = (result as? FileManagerScreenResult.FileManagerScreenResultForSelectFile.FileSelected)?.file
                        ?: return@FileManagerScreenOpenParameters
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.MESSAGE_CIRCLE,
                            "Matrix Chat",
                            "Sending ${selectedFile.name}...",
                        )
                    )
                    coroutineScope.launch(Dispatchers.IO) {
                        matrixMediaTransfer.sendFileToRoom(
                            accountId = targetAccount,
                            roomId = targetRoom,
                            file = selectedFile,
                        ).fold(
                            onSuccess = {
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.MESSAGE_CIRCLE,
                                        "Sent to Matrix Chat",
                                        selectedFile.name,
                                    )
                                )
                            },
                            onFailure = { err ->
                                notificationHub.postNotificationBackground(
                                    Notification(
                                        Notification.NotificationImage.ALERT_TRIANGLE,
                                        "Matrix Send Failed",
                                        err.message ?: "Could not send ${selectedFile.name}",
                                    )
                                )
                            },
                        )
                    }
                },
            ),
        )
    }

    fun openChatMessagePopup(message: ChatMessage) {
        when (message) {
            is ChatMessage.ImageMessage -> openImageMessagePopup(message)
            is ChatMessage.MediaMessage -> openMediaMessagePopup(message)
            is ChatMessage.GeoLocation -> openLocationMessagePopup(message)
            is ChatMessage.PollMessage -> openPollVoter(message)
            is ChatMessage.TextChat -> openTextMessagePopup(message)
            is ChatMessage.EmptyMessage -> Unit
        }
    }

    fun openTextMessagePopup(message : ChatMessage.TextChat) {
        //TODO Maybe have a side menu to select a reaction?
    }

    fun openImageMessagePopup(message : ChatMessage.ImageMessage) {
        val resolvedAccount = accountId ?: matrixService.primaryAccountId() ?: return
        val subject = ActionSubject.MatrixFile(
            accountId = resolvedAccount,
            mxcUri = message.mxcUri,
            displayName = message.displayName,
            mimeTypeHint = message.mimeType ?: "image/jpeg",
            sizeBytes = message.imageFileSize?.takeIf { it > 0L },
            downloadToFile = {
                matrixMediaTransfer.downloadMediaToCache(
                    accountId = resolvedAccount,
                    eventId = message.metadata.eventId,
                    displayName = message.displayName,
                    encryptedFile = message.image,
                    mxcUrl = message.url,
                    mimeTypeHint = message.mimeType ?: "image/jpeg",
                    maxSize = message.imageFileSize,
                    isEncrypted = message.metadata.isEncrypted,
                )
            },
        )
        openSubjectActionsSidePane(
            title = "Image Actions",
            subtitle = message.displayName,
            author = message.author.name ?: message.author.userId.full,
            subject = subject,
        )
    }

    fun openMediaMessagePopup(message: ChatMessage.MediaMessage) {
        val resolvedAccount = accountId ?: matrixService.primaryAccountId() ?: return
        val subject = ActionSubject.MatrixFile(
            accountId = resolvedAccount,
            mxcUri = message.mxcUri,
            displayName = message.displayName,
            mimeTypeHint = message.mimeType,
            sizeBytes = message.fileSize?.takeIf { it > 0L },
            downloadToFile = {
                matrixMediaTransfer.downloadMediaToCache(
                    accountId = resolvedAccount,
                    eventId = message.metadata.eventId,
                    displayName = message.displayName,
                    encryptedFile = message.encryptedFile,
                    mxcUrl = message.url,
                    mimeTypeHint = message.mimeType,
                    maxSize = message.fileSize,
                    isEncrypted = message.metadata.isEncrypted,
                )
            },
        )
        openSubjectActionsSidePane(
            title = if (message.isVideo) "Video Actions" else "File Actions",
            subtitle = message.displayName,
            author = message.author.name ?: message.author.userId.full,
            subject = subject,
        )
    }

    private fun openLocationMessagePopup(message: ChatMessage.GeoLocation) {
        val subject = ActionSubject.LocationWithName(
            location = message.latLng,
            name = message.label,
        )
        openSubjectActionsSidePane(
            title = "Location Actions",
            subtitle = message.label,
            author = message.author.name ?: message.author.userId.full,
            subject = subject,
        )
    }

    private fun openSubjectActionsSidePane(
        title: String,
        subtitle: String,
        author: String,
        subject: ActionSubject,
    ) {
        val actions = actionRouter.availableActions(subject)
        roomScrollMode.value = RoomScrollMode.ModalMenu
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = title,
                tag = "$TAG:MessageActions",
                onGoBack = {
                    roomScrollMode.value = RoomScrollMode.None
                    modalMenuService.closeSidePaneOverlay(true)
                },
                text = @Composable {
                    SidePanelMenu.InfoLabel(subtitle)
                    SidePanelMenu.InfoLabel("From: $author")
                },
                buttons = actions.map { action ->
                    TextMenuItem(
                        title = action.label,
                        onClicked = {
                            roomScrollMode.value = RoomScrollMode.None
                            modalMenuService.closeSidePaneOverlay(true)
                            action.invoke()
                        },
                    )
                },
            )
        }
    }

}
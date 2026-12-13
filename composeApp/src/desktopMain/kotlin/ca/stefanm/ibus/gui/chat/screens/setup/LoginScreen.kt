package ca.stefanm.ibus.gui.chat.screens.setup

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.chat.service.MatrixLoginResult
import ca.stefanm.ibus.gui.chat.service.MatrixService
import ca.stefanm.ibus.gui.docs.MatrixChatScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenPrompts
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.resources.*
import com.ginsberg.cirkle.circular
import de.connect2x.trixnity.client.MatrixClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import javax.inject.Inject

/// Prompt the user for a server url, username, password
// Skip through this screen if logged in
@ScreenDoc(
    screenName = "LoginScreen",
    description = "Prompt the user for a server url, username, password. Skip through this screen if logged in",
    navigatesTo = [
        ScreenDoc.NavigateTo(ChatSetupMenuRoot::class, linkDescription = "Login failed -> Matrix Settings")
    ]
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@MatrixChatScreenDocPartition
@AutoDiscover
class LoginScreen @Inject constructor(
    private val logger: Logger,
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val matrixService: MatrixService,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
) : NavigationNode<LoginScreen.LoginScreenResult> {

    sealed class LoginScreenResult {
        object Success : LoginScreenResult()
    }

    override val thisClass: Class<out NavigationNode<LoginScreenResult>>
        get() = LoginScreen::class.java

    private companion object {
        /**
         * How long a stored login may take to restore on startup.
         * Cold H2 + Exposed schema introspection across ~27 tables plus TLS
         * `/account/whoami` routinely takes 15–20 s on Raspberry Pi CM0.
         */
        const val LOGIN_STATE_TIMEOUT_MS = 60_000L
    }

    enum class ScreenState {
        CHECKING_STORED,
        PROMPT_CREDENTIALS,
        LOGGING_IN,
        SUCCESS,
        FAILED
    }

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = @Composable {
        var screenState by remember { mutableStateOf(ScreenState.CHECKING_STORED) }
        var serverUrl by remember { mutableStateOf("https://matrix.org") }
        var username by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var failureReason by remember { mutableStateOf<String?>(null) }

        when (screenState) {
            ScreenState.CHECKING_STORED -> {
                LoadingScreen(
                    header = "Checking Matrix session...",
                    onCancel = {
                        matrixService.stop()
                        navigationNodeTraverser.navigateToRoot()
                    },
                )
                LaunchedEffect(Unit) {
                    val state = withTimeoutOrNull(LOGIN_STATE_TIMEOUT_MS) {
                        matrixService.ensureStarted()
                    }
                    when (state) {
                        MatrixClient.LoginState.LOGGED_IN -> screenState = ScreenState.SUCCESS
                        MatrixClient.LoginState.LOCKED -> {
                            failureReason = "Could not login, account is locked."
                            notificationHub.postNotification(
                                Notification(
                                    Notification.NotificationImage.MESSAGE_CIRCLE,
                                    "Matrix Service",
                                    "Could not login, account is locked.",
                                    Notification.NotificationDuration.LONG,
                                )
                            )
                            screenState = ScreenState.FAILED
                        }
                        MatrixClient.LoginState.LOGGED_OUT_SOFT,
                        MatrixClient.LoginState.LOGGED_OUT,
                        null -> screenState = ScreenState.PROMPT_CREDENTIALS
                    }
                }
            }

            ScreenState.PROMPT_CREDENTIALS -> {
                PromptUserCredentialScreen(
                    serverUrl = serverUrl,
                    username = username,
                    password = password,
                    onServerUrlChange = { serverUrl = it },
                    onUsernameChange = { username = it },
                    onPasswordChange = { password = it },
                    onSubmitLogin = {
                        failureReason = null
                        screenState = ScreenState.LOGGING_IN
                    },
                )
            }

            ScreenState.LOGGING_IN -> {
                LoadingScreen(
                    header = "Logging in...",
                    onCancel = {
                        matrixService.stop()
                        screenState = ScreenState.PROMPT_CREDENTIALS
                    },
                )
                LaunchedEffect(serverUrl, username, password) {
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.MESSAGE_CIRCLE,
                            "Matrix Service",
                            "Logging in to $serverUrl...",
                            Notification.NotificationDuration.SHORT,
                        )
                    )
                    when (val result = matrixService.loginSuspending(serverUrl, username, password)) {
                        MatrixLoginResult.Success -> {
                            screenState = ScreenState.SUCCESS
                        }
                        is MatrixLoginResult.Failure -> {
                            failureReason = result.message
                            screenState = ScreenState.FAILED
                        }
                    }
                }
            }

            ScreenState.FAILED -> {
                LoginFailedMessage(
                    reason = failureReason,
                    onTryAgain = { screenState = ScreenState.PROMPT_CREDENTIALS },
                )
            }

            ScreenState.SUCCESS -> {
                LoginSuccess()
            }
        }
    }

    // A story in 8 pictures
    enum class LoadingPictures(val drawableResource: DrawableResource) {
        MAIL(Res.drawable.matrix_login_phone_mail),
        BLUE_BOOK(Res.drawable.matrix_login_phone_blue_book),
        NEWSPAPER(Res.drawable.matrix_login_phone_newspaper),
        SCIENCE(Res.drawable.matrix_login_phone_science),
        BRIEFCASE(Res.drawable.matrix_login_phone_briefcase),
        UMBRELLA_OPEN(Res.drawable.matrix_login_phone_umbrella_open),
        GORBACHEV(Res.drawable.matrix_login_phone_gorbachev),
        NUKE(Res.drawable.matrix_login_phone_nuke),
    }

    @Composable
    fun LoadingScreen(
        header: String,
        onCancel: () -> Unit,
    ) {
        val pictureList = remember { LoadingPictures.entries.circular() }
        var pictureIndex by remember { mutableStateOf(0) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(500)
                pictureIndex += 1
            }
        }

        FullScreenPrompts.OptionPrompt(
            header = header,
            options = listOf(
                TextMenuItem(
                    "Cancel Login",
                    onClicked = onCancel,
                )
            )
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
            ) {
                key(pictureIndex) {
                    Image(
                        painter = painterResource(pictureList[pictureIndex].drawableResource),
                        contentDescription = pictureList[pictureIndex].name,
                        contentScale = ContentScale.FillHeight,
                        modifier = Modifier.height(128.dp)
                    )
                }
            }
        }
    }

    @Composable
    fun PromptUserCredentialScreen(
        serverUrl: String,
        username: String,
        password: String,
        onServerUrlChange: (String) -> Unit,
        onUsernameChange: (String) -> Unit,
        onPasswordChange: (String) -> Unit,
        onSubmitLogin: () -> Unit,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            BmwSingleLineHeader("Matrix Login")

            FullScreenMenu.OneColumn(listOf(
                TextMenuItem("Go Back", onClicked = { navigationNodeTraverser.goBack() }),
                TextMenuItem("Server URL: $serverUrl", onClicked = {
                    modalMenuService.showKeyboard(
                        Keyboard.KeyboardType.FULL,
                        prefilled = serverUrl,
                        onTextEntered = onServerUrlChange,
                    )
                }),
                TextMenuItem("Username: $username", onClicked = {
                    modalMenuService.showKeyboard(
                        Keyboard.KeyboardType.FULL,
                        prefilled = username,
                        onTextEntered = onUsernameChange,
                    )
                }),
                TextMenuItem("Password: ${if (password.isEmpty()) "[blank]" else "[entered]"}", onClicked = {
                    modalMenuService.showKeyboard(
                        Keyboard.KeyboardType.FULL,
                        prefilled = "",
                        onTextEntered = onPasswordChange,
                    )
                }),
                TextMenuItem("Login", onClicked = onSubmitLogin),
            ))
        }
    }

    @Composable
    fun LoginFailedMessage(
        reason: String?,
        onTryAgain: () -> Unit,
    ) {
        FullScreenPrompts.OptionPrompt(
            header = "Matrix Chat -> Login -> Login Failed",
            options = listOf(
                TextMenuItem(
                    "Try Again",
                    onClicked = onTryAgain,
                ),
                TextMenuItem(
                    "Go to Matrix Settings",
                    onClicked = {
                        navigationNodeTraverser.navigateToRoot()
                        navigationNodeTraverser.navigateToNode(ChatSetupMenuRoot::class.java)
                    }
                ),
                TextMenuItem(
                    "Go to Main Menu",
                    onClicked = {
                        navigationNodeTraverser.navigateToRoot()
                    }
                )
            )
        ) {
            Column(
                modifier = Modifier
                    .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
                    .padding(8.dp)
            ) {
                Text("Login Failed.", color = Color.White, fontSize = 18.sp)
                if (!reason.isNullOrBlank()) {
                    Text(reason, color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }

    @Composable
    fun LoginSuccess() {
        LaunchedEffect(Unit) {
            navigationNodeTraverser.setResultAndGoBack(this@LoginScreen, LoginScreenResult.Success)
        }
    }
}

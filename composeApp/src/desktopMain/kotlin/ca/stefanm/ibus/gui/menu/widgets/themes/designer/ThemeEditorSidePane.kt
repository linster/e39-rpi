package ca.stefanm.ibus.gui.menu.widgets.themes.designer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.ArbitraryContentsMenuItem
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.toDynamicLambda
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.widgets.themes.Theme
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeConfigurationStorage
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeRepository
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.gui.menu.widgets.themes.Themes
import ca.stefanm.ibus.lib.logging.Logger
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * On-device Theme Creator & Editor hosted in a [ModalMenuService] side pane
 * (`darkenBackground = false`) so the live HMI screen behind serves as the un-dimmed
 * full-size preview (#87).
 */
class ThemeEditorSidePane @Inject constructor(
    private val modalMenuService: ModalMenuService,
    private val themeConfigurationStorage: ThemeConfigurationStorage,
    private val themeRepository: ThemeRepository,
    private val notificationHub: NotificationHub,
    private val logger: Logger,
) {
    companion object {
        private const val TAG = "ThemeEditorSidePane"

        private val TEXT_ROLES_ON_MENU_BG: Set<ThemeColorRole> = setOf(
            ThemeColorRole.TEXT_MENU_COLOR_ACCENT,
            ThemeColorRole.TEXT_WHITE,
            ThemeColorRole.TEXT_BLUE_LIGHT,
            ThemeColorRole.TEXT_BLUE_DARK,
            ThemeColorRole.TEXT_RED,
        )
    }

    private sealed interface ActiveView {
        data object Main : ActiveView
        data object AdjustLightness : ActiveView
        data class PickBase(val original: Color) : ActiveView
        data class PickRole(val role: ThemeColorRole, val original: Color) : ActiveView
        data class ConfirmDelete(val configFileName: String, val friendlyName: String, val isBuiltInOverride: Boolean) : ActiveView
    }

    private class Session(
        val state: ThemeDesignerState,
        val existingConfigFileName: String?,
    ) {
        var activeView by mutableStateOf<ActiveView>(ActiveView.Main)
        var suspendedForKeyboard: Boolean = false
    }

    private var currentSession: Session? = null

    /** Opens the Theme Designer side pane for a fresh custom theme seeded from [startingTheme]. */
    fun openNewTheme(startingTheme: Theme) {
        val state = ThemeDesignerState(startingTheme).apply {
            friendlyName = "Custom Theme"
        }
        val session = Session(state = state, existingConfigFileName = null)
        currentSession = session
        showSidePaneFor(session)
    }

    /** Opens the Theme Designer side pane loaded with [theme]. */
    fun openEditTheme(theme: Theme) {
        val state = ThemeDesignerState(theme).apply {
            friendlyName = theme.friendlyName
        }
        val session = Session(state = state, existingConfigFileName = theme.configFileName)
        currentSession = session
        showSidePaneFor(session)
    }

    private fun openKeyboardForSession(
        session: Session,
        prompt: String,
        prefilled: String,
        onEntered: (String) -> Unit,
    ) {
        // Temporarily hide the side pane so the full-width keyboard is unclipped and owns the knob,
        // keeping the live preview active, then restore the exact session state on close.
        session.suspendedForKeyboard = true
        modalMenuService.closeSidePaneOverlay(false)
        modalMenuService.showKeyboard(
            type = Keyboard.KeyboardType.FULL,
            prefilled = prefilled,
            prompt = prompt,
            onTextEntered = { entered ->
                onEntered(entered)
                session.suspendedForKeyboard = false
                showSidePaneFor(session)
            },
            onCloseWithoutEntry = {
                modalMenuService.closeModalMenu()
                session.suspendedForKeyboard = false
                showSidePaneFor(session)
            },
        )
    }

    private fun closeSession() {
        currentSession = null
        themeConfigurationStorage.setPreviewTheme(null)
        modalMenuService.closeSidePaneOverlay(true)
    }

    private fun showSidePaneFor(session: Session) {
        modalMenuService.showSidePaneOverlay(darkenBackground = false) {
            val state = session.state

            // Live-preview every change on the actual HMI behind the side pane without saving.
            val preview = state.theme()
            LaunchedEffect(preview) {
                themeConfigurationStorage.setPreviewTheme(preview)
            }
            DisposableEffect(session) {
                onDispose {
                    if (!session.suspendedForKeyboard) {
                        themeConfigurationStorage.setPreviewTheme(null)
                    }
                }
            }

            when (val view = session.activeView) {
                ActiveView.Main -> MainDesignerPane(
                    state = state,
                    existingConfigFileName = session.existingConfigFileName,
                    onClose = { closeSession() },
                    onSave = { saveAndClose(state) },
                    onEditName = {
                        openKeyboardForSession(
                            session = session,
                            prompt = "Theme Name",
                            prefilled = state.friendlyName,
                            onEntered = { entered -> state.friendlyName = entered.trim() },
                        )
                    },
                    onAdjustLightness = { session.activeView = ActiveView.AdjustLightness },
                    onPickBase = { session.activeView = ActiveView.PickBase(state.base) },
                    onPickRole = { role ->
                        session.activeView = ActiveView.PickRole(role, state.colors.getValue(role))
                    },
                    onRequestDelete = { configName, friendly, isBuiltIn ->
                        session.activeView = ActiveView.ConfirmDelete(configName, friendly, isBuiltIn)
                    },
                )

                ActiveView.AdjustLightness -> LightnessAdjustPane(
                    state = state,
                    onDone = { session.activeView = ActiveView.Main },
                )

                is ActiveView.PickBase -> HsvColorPickerPane(
                    title = "Base Color",
                    initialColor = view.original,
                    currentColor = state.base,
                    onColorChanged = { state.changeBase(it) },
                    onRequestHexKeyboard = { hex, onParsed ->
                        openKeyboardForSession(
                            session = session,
                            prompt = "Hex (#RRGGBB or #RRGGBBAA)",
                            prefilled = hex,
                            onEntered = { entered ->
                                val parsed = ThemeColorMath.parseHex(entered)
                                if (parsed != null) {
                                    onParsed(parsed)
                                } else {
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            Notification.NotificationImage.ALERT_TRIANGLE,
                                            "Invalid Hex Color",
                                            "Expected #RRGGBB or #RRGGBBAA",
                                        )
                                    )
                                }
                            },
                        )
                    },
                    onDone = { session.activeView = ActiveView.Main },
                )

                is ActiveView.PickRole -> {
                    val contrastBg = if (view.role in TEXT_ROLES_ON_MENU_BG) {
                        state.colors.getValue(ThemeColorRole.MENU_BACKGROUND)
                    } else {
                        null
                    }
                    HsvColorPickerPane(
                        title = view.role.description,
                        initialColor = view.original,
                        currentColor = state.colors.getValue(view.role),
                        onColorChanged = { state.setColor(view.role, it) },
                        onRequestHexKeyboard = { hex, onParsed ->
                            openKeyboardForSession(
                                session = session,
                                prompt = "Hex (#RRGGBB or #RRGGBBAA)",
                                prefilled = hex,
                                onEntered = { entered ->
                                    val parsed = ThemeColorMath.parseHex(entered)
                                    if (parsed != null) {
                                        onParsed(parsed)
                                    } else {
                                        notificationHub.postNotificationBackground(
                                            Notification(
                                                Notification.NotificationImage.ALERT_TRIANGLE,
                                                "Invalid Hex Color",
                                                "Expected #RRGGBB or #RRGGBBAA",
                                            )
                                        )
                                    }
                                },
                            )
                        },
                        onDone = { session.activeView = ActiveView.Main },
                        contrastBackground = contrastBg,
                        isLocked = view.role in state.locked,
                        onLockChanged = { locked -> state.setLocked(view.role, locked) },
                    )
                }

                is ActiveView.ConfirmDelete -> SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = if (view.isBuiltInOverride) "Reset Built-in?" else "Delete Theme?",
                    tag = "$TAG:ConfirmDelete",
                    onGoBack = { session.activeView = ActiveView.Main },
                    text = {
                        InfoLabel(view.friendlyName)
                        InfoLabel(
                            if (view.isBuiltInOverride) {
                                "Removes custom override file and restores built-in colors."
                            } else {
                                "Removes ${view.configFileName}.conf permanently."
                            }
                        )
                    },
                    buttons = listOf(
                        TextMenuItem(
                            title = if (view.isBuiltInOverride) "Reset to Built-in" else "Delete Theme",
                            onClicked = {
                                val deleted = themeRepository.deleteCustomFile(view.configFileName)
                                closeSession()
                                if (deleted) {
                                    notificationHub.postNotificationBackground(
                                        Notification(
                                            Notification.NotificationImage.NONE,
                                            "Theme Designer",
                                            if (view.isBuiltInOverride) "Restored ${view.friendlyName}" else "Deleted ${view.friendlyName}",
                                        )
                                    )
                                }
                            },
                        ),
                    ),
                )
            }
        }
    }

    @Composable
    private fun LightnessAdjustPane(
        state: ThemeDesignerState,
        onDone: () -> Unit,
    ) {
        val knob = MenuWindow.MenuWindowKnobListener.current
        LaunchedEffect(Unit) {
            knob.knobTurnEvents().collect { event ->
                when (event) {
                    is InputEvent.NavKnobTurned -> {
                        val dir = if (event.direction == InputEvent.NavKnobTurned.Direction.RIGHT) 1 else -1
                        val next = (state.lightnessShift + dir * 0.05F).coerceIn(-0.40F, 0.40F)
                        state.changeLightnessShift(next)
                    }
                    is InputEvent.NavKnobPressed,
                    is InputEvent.BMBTMenuPressed -> onDone()
                    else -> Unit
                }
            }
        }

        val shiftPct = (state.lightnessShift * 100F).roundToInt()
        val shiftLabel = if (shiftPct > 0) "+$shiftPct%" else "$shiftPct%"
        val fraction = ((state.lightnessShift + 0.40F) / 0.80F).coerceIn(0F, 1F)

        SidePanelMenu.SidePanelMenu(title = "Lightness Shift") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                InfoLabel("Shift: $shiftLabel", FontWeight.Bold)
                Text(
                    text = "Turn knob · Press to finish",
                    color = ThemeWrapper.ThemeHandle.current.colors.textMenuColorAccent,
                    fontSize = 8.sp,
                )
                GradientStrip(
                    colors = listOf(Color.Black, state.base, Color.White),
                    fraction = fraction,
                    borderColor = ThemeWrapper.ThemeHandle.current.colors.selectedColor,
                    borderWidthDp = 2F,
                )
            }
        }
    }

    @Composable
    private fun MainDesignerPane(
        state: ThemeDesignerState,
        existingConfigFileName: String?,
        onClose: () -> Unit,
        onSave: () -> Unit,
        onEditName: () -> Unit,
        onAdjustLightness: () -> Unit,
        onPickBase: () -> Unit,
        onPickRole: (ThemeColorRole) -> Unit,
        onRequestDelete: (configName: String, friendly: String, isBuiltIn: Boolean) -> Unit,
    ) {
        val shiftPct = (state.lightnessShift * 100F).roundToInt()
        val shiftLabel = if (shiftPct > 0) "+$shiftPct%" else "$shiftPct%"
        val isBuiltIn = existingConfigFileName != null &&
            Themes.builtInSchemes.any { it.name == existingConfigFileName }

        SidePanelMenu.SidePanelMenu(title = "Theme Designer") {
            val menuBg = state.colors.getValue(ThemeColorRole.MENU_BACKGROUND)
            val items: List<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit> = buildList {
                add(
                    TextMenuItem(
                        title = "Go Back (Discard)",
                        onClicked = onClose,
                    ).toDynamicLambda()
                )
                add(
                    TextMenuItem(
                        title = "Save Theme",
                        onClicked = onSave,
                    ).toDynamicLambda()
                )
                add(
                    TextMenuItem(
                        title = "Name: ${state.friendlyName.ifBlank { "(set name)" }}",
                        onClicked = onEditName,
                    ).toDynamicLambda()
                )
                add(
                    TextMenuItem(
                        title = "Preset: ${state.preset.name}",
                        onClicked = {
                            val presets = ThemeGenerator.presets
                            val nextIdx = (presets.indexOf(state.preset) + 1) % presets.size
                            state.changePreset(presets[nextIdx])
                        },
                    ).toDynamicLambda()
                )
                add(
                    TextMenuItem(
                        title = "Lightness: $shiftLabel",
                        onClicked = onAdjustLightness,
                    ).toDynamicLambda()
                )
                add { allocatedIndex, currentIndex ->
                    RoleSwatchMenuRow(
                        label = "Base Color (${ThemeColorMath.toHex(state.base).take(7)})",
                        swatch = state.base,
                        isSelected = allocatedIndex == currentIndex,
                        lowContrast = false,
                        onClicked = CallWhen(currentIndexIs = allocatedIndex) { onPickBase() },
                    )
                }
                add(
                    TextMenuItem(
                        title = "Regenerate Unlocked",
                        onClicked = { state.generate() },
                    ).toDynamicLambda()
                )
                val deletableName = existingConfigFileName?.takeIf { themeRepository.hasCustomFile(it) }
                if (deletableName != null) {
                    add(
                        TextMenuItem(
                            title = if (isBuiltIn) "Reset Built-in..." else "Delete Theme...",
                            onClicked = {
                                onRequestDelete(deletableName, state.friendlyName, isBuiltIn)
                            },
                        ).toDynamicLambda()
                    )
                }
                ThemeColorRole.entries.forEach { role ->
                    val color = state.colors.getValue(role)
                    val lockedPrefix = if (role in state.locked) "[L] " else ""
                    val lowContrast = role in TEXT_ROLES_ON_MENU_BG &&
                        ThemeColorMath.contrast(color, menuBg) < ThemeColorMath.MIN_CONTRAST
                    add { allocatedIndex, currentIndex ->
                        RoleSwatchMenuRow(
                            label = "$lockedPrefix${role.description}",
                            swatch = color,
                            isSelected = allocatedIndex == currentIndex,
                            lowContrast = lowContrast,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) { onPickRole(role) },
                        )
                    }
                }
            }

            SmoothScroll.SmoothScroll(
                modifier = Modifier.fillMaxWidth(),
                knobListenerService = MenuWindow.MenuWindowKnobListener.current,
                tag = "$TAG:Main",
                logger = MenuWindow.MenuWindowLogger.current,
                prependGoBackEntry = false,
                items = items,
            )
        }
    }

    private fun saveAndClose(state: ThemeDesignerState) {
        val scheme = state.scheme(themeRepository.schemes.value)
        if (scheme == null) {
            notificationHub.postNotificationBackground(
                Notification(
                    Notification.NotificationImage.ALERT_TRIANGLE,
                    "Theme Designer",
                    "Enter a theme name with letters or numbers first.",
                )
            )
            return
        }
        runCatching {
            themeRepository.save(scheme)
            themeRepository.find(scheme.name)?.let { savedTheme ->
                themeConfigurationStorage.setTheme(savedTheme)
            }
        }.fold(
            onSuccess = {
                closeSession()
                notificationHub.postNotificationBackground(
                    Notification(
                        Notification.NotificationImage.NONE,
                        "Theme Saved",
                        scheme.friendlyName,
                    )
                )
            },
            onFailure = { err ->
                logger.e(TAG, "Could not save theme '${scheme.name}'", err)
                notificationHub.postNotificationBackground(
                    Notification(
                        Notification.NotificationImage.ALERT_TRIANGLE,
                        "Save Failed",
                        err.message ?: "Could not save theme",
                    )
                )
            },
        )
    }
}

@Composable
private fun RoleSwatchMenuRow(
    label: String,
    swatch: Color,
    isSelected: Boolean,
    lowContrast: Boolean,
    onClicked: () -> Unit,
) {
    ArbitraryContentsMenuItem(
        isSelected = isSelected,
        onClicked = onClicked,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .background(swatch)
                    .border(1.dp, Color.White),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = if (lowContrast) "! $label" else label,
                color = if (lowContrast) {
                    ThemeWrapper.ThemeHandle.current.colors.TEXT_RED
                } else {
                    ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE
                },
                fontSize = 10.sp,
                maxLines = 1,
            )
        }
    }
}

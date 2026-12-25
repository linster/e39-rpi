package ca.stefanm.ibus.gui.menu.widgets.modalMenu

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.Slider
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.stefanm.ibus.car.bordmonitor.input.InputEvent
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.map.guidance.GuidanceIcons
import ca.stefanm.ibus.gui.map.poi.PoiRepository
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeWrapper
import ca.stefanm.ibus.di.ApplicationScope
import ca.stefanm.ibus.gui.chat.screens.setup.LoginScreen.LoadingPictures
import ca.stefanm.ibus.gui.map.Extents
import ca.stefanm.ibus.gui.map.MapViewer
import ca.stefanm.ibus.gui.map.OverlayProperties
import ca.stefanm.ibus.gui.map.PoiOverlay
import ca.stefanm.ibus.gui.map.widget.MapScale
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.*
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilder
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderScope
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.KnobObserverBuilderState.Companion.setupListener
import ca.stefanm.ibus.gui.menu.widgets.knobListener.dynamic.toDynamicLambda
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard.KeyboardType
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.KeyboardViews
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.parseFlexibleTime
import ca.stefanm.ibus.lib.hardwareDrivers.keyboard.HardwareKeyboardRepository
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.HalfScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.gui.menu.MenuWindow
import ca.stefanm.ibus.lib.logging.Logger
import ca.stefanm.ibus.resources.Res
import ca.stefanm.ibus.resources.notification_alert_circle
import ca.stefanm.ibus.resources.notification_alert_octagon
import ca.stefanm.ibus.resources.notification_alert_triangle
import ca.stefanm.ibus.resources.notification_bluetooth
import ca.stefanm.ibus.resources.notification_map
import ca.stefanm.ibus.resources.notification_map_pin
import ca.stefanm.ibus.resources.notification_message_circle
import ca.stefanm.ibus.resources.notification_message_square
import ca.stefanm.ibus.resources.notification_music
import ca.stefanm.ibus.resources.notification_navigation
import ca.stefanm.ibus.resources.notification_phone
import ca.stefanm.ibus.resources.notification_phone_incoming
import ca.stefanm.ibus.resources.notification_phone_missed
import ca.stefanm.ibus.resources.notification_voicemail
import com.ginsberg.cirkle.circular
import com.kizitonwose.calendar.compose.HorizontalCalendar
import com.kizitonwose.calendar.compose.rememberCalendarState
import com.kizitonwose.calendar.core.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.datetime.*
import kotlinx.datetime.format.Padding
import kotlinx.datetime.format.char
import org.jetbrains.compose.resources.painterResource
import java.time.DateTimeException
import java.time.format.TextStyle
import java.util.*
import javax.inject.Inject
import javax.inject.Named
import kotlin.time.Clock
import kotlin.time.Duration

object SidePanelMenu {
    @Composable
    fun SidePanelMenu(
        title : String? = null,
        text : @Composable () -> Unit,
        buttons : List<MenuItem>
    ) {

        SidePanelMenu(title) {
            Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.padding(horizontal = 5.dp, vertical = 5.dp)) {
                    text()
                }
                HalfScreenMenu.OneColumn(
                    alignment = Alignment.End,
                    fullWidth = true,
                    items = buttons
                )
            }
        }
    }

    /**
     * Like [SidePanelMenu] with text and buttons, but for panes whose buttons
     * don't fit: [text] stays above, and the buttons scroll with the knob
     * ([SmoothScroll]) below it. A Go Back entry comes first so the pane can
     * always be left without picking an action.
     *
     * Uses the knob listener of where it's shown ([MenuWindow.MenuWindowKnobListener],
     * the modal one in a side pane).
     */
    @Composable
    fun SmoothScrollSidePanelMenu(
        title : String? = null,
        tag : String? = null,
        onGoBack : () -> Unit,
        text : @Composable () -> Unit,
        buttons : List<MenuItem>
    ) {
        SidePanelMenu(title) {
            Column(Modifier.padding(horizontal = 5.dp, vertical = 5.dp)) {
                text()
            }
            SmoothScroll.SmoothScroll(
                modifier = Modifier.fillMaxWidth(),
                knobListenerService = MenuWindow.MenuWindowKnobListener.current,
                tag = tag,
                logger = MenuWindow.MenuWindowLogger.current,
                prependGoBackEntry = false,
                items = listOf(TextMenuItem("Go Back", onClicked = onGoBack).toDynamicLambda()) +
                        buttons.map { it.toDynamicLambda() }
            )
        }
    }

    /**
     * Like [SmoothScrollSidePanelMenu], but accepts custom [SmoothScroll] views so action rows
     * (`ItemChipOrientation.W`) can be mixed cleanly with chip-free read-only sections and dividers.
     */
    @Composable
    fun SmoothScrollSidePanelMenuCustomViews(
        title: String? = null,
        tag: String? = null,
        onGoBack: () -> Unit,
        useSmallGoBack: Boolean = true,
        text: @Composable () -> Unit,
        items: List<@Composable KnobObserverBuilderScope.(allocatedIndex: Int, currentIndex: Int) -> Unit>,
    ) {
        SidePanelMenu(title) {
            Column(Modifier.padding(horizontal = 5.dp, vertical = 4.dp)) {
                text()
            }
            SmoothScroll.SmoothScroll(
                modifier = Modifier.fillMaxWidth(),
                knobListenerService = MenuWindow.MenuWindowKnobListener.current,
                tag = tag,
                logger = MenuWindow.MenuWindowLogger.current,
                prependGoBackEntry = false,
                items = listOf<@Composable KnobObserverBuilderScope.(Int, Int) -> Unit>(
                    { allocatedIndex, currentIndex ->
                        MenuItem(
                            label = "Go Back",
                            chipOrientation = ItemChipOrientation.W,
                            isSelected = allocatedIndex == currentIndex,
                            isSmallSize = useSmallGoBack,
                            onClicked = CallWhen(currentIndexIs = allocatedIndex) { onGoBack() },
                        )
                    }
                ) + items,
            )
        }
    }

    @Composable
    fun SidePanelMenu(title : String? = null, contents : @Composable () -> Unit) {
        Column(
            Modifier
                .fillMaxSize()
                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
                .border(width = 2.dp, color = ThemeWrapper.ThemeHandle.current.colors.sideMenuBorder)
                .shadow(2.dp, RectangleShape)
        ) {
            if (title != null) {
                BmwSingleLineHeader(title)
            }
            contents()
        }
    }

    @Composable
    fun InfoLabel(text : String, weight : FontWeight = FontWeight.Normal) {
        Text(
            text = text,
            color = ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE,
            fontSize = 9.sp,
            fontWeight = weight
        )
    }

    /**
     * A place on a small map, with [buttons] below it in a [SmoothScroll]
     * (the knob listener of where it's shown, as [SmoothScrollSidePanelMenu]),
     * so every button can be reached however many there are.
     */
    @Composable
    fun LatLngDetailSidePanelMenu(
        title: String?,
        poi : PoiRepository.Poi,
        centerCrossHairsVisible : Boolean = true,
        mapScale : MapScale = MapScale.METERS_400,
        buttons : List<MenuItem>,
        text: (@Composable ColumnScope.() -> Unit)? = null,
    ) {
        SidePanelMenu(title) {
            if (text == null) {
                Column(Modifier.padding(horizontal = 5.dp, vertical = 5.dp)) {
                    Box(Modifier.fillMaxWidth(0.66F).aspectRatio(1F), contentAlignment = Alignment.TopCenter) {
                        MapViewer(
                            overlayProperties = OverlayProperties(
                                centerCrossHairsVisible = centerCrossHairsVisible,
                                mapScaleVisible = false,
                                gpsReceptionIconVisible = false,
                                gpsReceptionOverlayState = null,
                                route = null,
                                poiOverlay = PoiOverlay(listOf())
                            ),
                            extents = Extents(
                                center = poi.location,
                                mapScale = mapScale
                            ),
                            onCenterPositionUpdated = {}
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.38F)
                            .aspectRatio(1F)
                            .border(1.dp, ThemeWrapper.ThemeHandle.current.colors.sideMenuBorder),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        MapViewer(
                            overlayProperties = OverlayProperties(
                                centerCrossHairsVisible = centerCrossHairsVisible,
                                mapScaleVisible = false,
                                gpsReceptionIconVisible = false,
                                gpsReceptionOverlayState = null,
                                route = null,
                                poiOverlay = PoiOverlay(listOf())
                            ),
                            extents = Extents(
                                center = poi.location,
                                mapScale = mapScale
                            ),
                            onCenterPositionUpdated = {}
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1F),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        text()
                    }
                }
            }
            SmoothScroll.SmoothScroll(
                modifier = Modifier.fillMaxWidth(),
                knobListenerService = MenuWindow.MenuWindowKnobListener.current,
                tag = "LatLngDetailSidePanelMenu $title",
                logger = MenuWindow.MenuWindowLogger.current,
                prependGoBackEntry = false,
                items = buttons.map { it.toDynamicLambda() }
            )
        }
    }
}


/** Inject this anywhere you want to show a modal menu */
@ExperimentalCoroutinesApi
@ApplicationScope
class ModalMenuService @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    @Named(ApplicationModule.KNOB_LISTENER_MODAL)
    private val knobListenerServiceModal: KnobListenerService,
    private val logger: Logger,
    private val notificationHub: NotificationHub,
    private val hardwareKeyboardRepository: HardwareKeyboardRepository,
) {
    private val _modalMenuOverlay = MutableStateFlow<(@Composable () -> Unit)?>(null)
    val modalMenuOverlay = _modalMenuOverlay.asStateFlow()

    data class SidePaneOverlay(
        val ui : (@Composable () -> Unit)? = null,
        val darkenBackground : Boolean = false,
        /** Who showed it, for [closeSidePaneOverlayIfTagged]; null for the usual (menu) panes. */
        val tag : Any? = null,
    )

    private val _sidePaneOverlay = MutableStateFlow(SidePaneOverlay())
    val sidePaneOverlay = _sidePaneOverlay.asStateFlow()

    val isKeyboardShowing = MutableStateFlow(false)

    /**
     * True ONLY while a text-entry keyboard overlay ([showKeyboard]) is open.
     * Knob-driven bottom overlays ([showIntSlider], [showDayPicker],
     * [showArbitraryToolbar]) still set [isKeyboardShowing] for layout, but
     * keep [isTextKeyboardShowing] false so CardputerZero physical thumb/arrow
     * keys continue emitting knob [InputEvent]s instead of locking the user out.
     */
    val isTextKeyboardShowing = MutableStateFlow(false)

    interface ModalMenuDimensions {
        val menuTopLeft: IntOffset
        val menuWidth: Int
    }
    data class PixelDoubledModalMenuDimensions(
        override val menuTopLeft: IntOffset,
        override val menuWidth: Int
    ) : ModalMenuDimensions {
        fun toNormalModalMenuDimensions() = NormalModalMenuDimensions(
            menuTopLeft = menuTopLeft.let {
                IntOffset(it.x / 2, it.y / 2)
            },
            menuWidth = menuWidth / 2
        )
    }

    data class NormalModalMenuDimensions(
        override val menuTopLeft: IntOffset,
        override val menuWidth: Int
    ) : ModalMenuDimensions

    fun showModalMenu(
        dimensions: NormalModalMenuDimensions,
        menuData : ModalMenu,
        autoCloseOnSelect : Boolean = true
    ) {
        _modalMenuOverlay.value = @Composable {
            LaunchedEffect(Unit) {
                knobListenerServiceMain.disableListener()
            }
            DisposableEffect(Unit) {
                onDispose {
                    knobListenerServiceMain.enableListener()
                }
            }
            ModalChipMenuWindowOverlay(
                menuTopLeft = dimensions.menuTopLeft,
                menuWidth = dimensions.menuWidth,
                menuData = menuData.copy(
                    items = menuData.items
                        .reduceUpdateOnClick { existingOnClick ->
                            if (autoCloseOnSelect) {
                                closeModalMenu()
                            }
                            existingOnClick()
                        }.let {
                            knobListenerServiceModal
                                .listenForKnob(it,
                                    onSelectAdapter = { item, isNowSelected ->
                                        item.copy(isSelected = isNowSelected)
                                    },
                                    isSelectableAdapter = { item -> item.isSelectable },
                                    onItemClickAdapter = { item -> item.onClicked() }
                                ).value
                    }
                )
            )
        }
    }

    //This is a mix of `reduce` and `copy` that allows the caller to update
    //the onClick lambda in place.
    private fun List<ModalMenu.ModalMenuItem>.reduceUpdateOnClick(
        newOnclick : (existingOnClick : () -> Unit) -> Unit
    ) : List<ModalMenu.ModalMenuItem> {
        return this.map { item ->
            item.copy(onClicked = { newOnclick(item.onClicked) })
        }
    }

    fun closeModalMenu() {
        isKeyboardShowing.value = false
        isTextKeyboardShowing.value = false
        _modalMenuOverlay.value = null
        knobListenerServiceMain.enableListener()
    }

    fun showKeyboard(
        type : Keyboard.KeyboardType,
        prefilled : String = "",
        onCloseWithoutEntry : () -> Unit = this::closeModalMenu,
        prompt : String? = null,
        multiline : Boolean = false,
        onTextEntered : (entered : String) -> Unit,
    ) {
        isKeyboardShowing.value = true
        isTextKeyboardShowing.value = true
        _modalMenuOverlay.value = {
            LaunchedEffect(Unit) {
                knobListenerServiceMain.disableListener()
            }
            DisposableEffect(Unit) {
                onDispose {
                    knobListenerServiceMain.enableListener()
                }
            }
            Keyboard.showKeyboard(
                type = type,
                prefilled = prefilled,
                knobListenerService = knobListenerServiceModal,
                onTextEntered = {
                    isKeyboardShowing.value = false
                    isTextKeyboardShowing.value = false
                    onTextEntered(it)
                    closeModalMenu()
                },
                closeWithoutEntry = {
                    isKeyboardShowing.value = false
                    isTextKeyboardShowing.value = false
                    onCloseWithoutEntry()
                },
                prompt = prompt,
                multiline = multiline,
                hardwareKeyboardRepository = hardwareKeyboardRepository,
            )()
        }
    }

    fun showSidePaneOverlay(
        darkenBackground : Boolean = false,
        contents : @Composable () -> Unit
    ) {
        _sidePaneOverlay.value = SidePaneOverlay(
            ui = @Composable {
                LaunchedEffect(Unit) {
                    knobListenerServiceMain.disableListener()
                }
                DisposableEffect(Unit) {
                    onDispose {
                        knobListenerServiceMain.enableListener()
                    }
                }
                contents()
            },
            darkenBackground = darkenBackground
        )
    }
    fun showSidePaneOverlayWithKnobListener(
        darkenBackground : Boolean = false,
        contents : @Composable (knobListenerServiceModal : KnobListenerService) -> Unit
    ) {
        _sidePaneOverlay.value = SidePaneOverlay(
            ui = @Composable {
                LaunchedEffect(Unit) {
                    knobListenerServiceMain.disableListener()
                }
                DisposableEffect(Unit) {
                    onDispose {
                        knobListenerServiceMain.enableListener()
                    }
                }
                contents(knobListenerServiceModal)
            },
            darkenBackground = darkenBackground
        )
    }

    /**
     * A side pane that only shows something (e.g. the next guidance
     * instruction while driving): the knob stays with the main content, and
     * the background isn't darkened. It doesn't replace a side pane the user
     * opened (returns false then). Close it with [closeSidePaneOverlayIfTagged].
     */
    fun showPassiveSidePaneOverlay(tag : Any, contents : @Composable () -> Unit) : Boolean {
        val current = _sidePaneOverlay.value
        if (current.ui != null && current.tag != tag) {
            return false
        }
        _sidePaneOverlay.value = SidePaneOverlay(ui = contents, darkenBackground = false, tag = tag)
        return true
    }

    /** Closes the side pane if it's still the one shown with [tag]. */
    fun closeSidePaneOverlayIfTagged(tag : Any) {
        if (_sidePaneOverlay.value.ui != null && _sidePaneOverlay.value.tag == tag) {
            _sidePaneOverlay.value = SidePaneOverlay()
        }
    }

    fun isSidePaneOverlayTagged(tag : Any) : Boolean =
        _sidePaneOverlay.value.ui != null && _sidePaneOverlay.value.tag == tag

    fun closeSidePaneOverlay(clearDarkening : Boolean = false) {
        _sidePaneOverlay.value = _sidePaneOverlay.value.copy(
            ui = null,
            darkenBackground = !clearDarkening
        )
    }


    fun showDayPicker(
        startMonthAt : YearMonth = YearMonth.now(),
        onDayPicked : (date : LocalDate) -> Unit
    ) {
        isKeyboardShowing.value = true
        _modalMenuOverlay.value = @Composable {

            LaunchedEffect(Unit) {
                logger.d("DayPicker", "Disabling main listener.")
                knobListenerServiceMain.disableListener()
            }
            DisposableEffect(Unit) {
                onDispose {
                    logger.d("DayPicker", "Re-enabling main listener.")
                    knobListenerServiceMain.enableListener()
                }
            }

            KeyboardViews.KeyboardPane {

                val knobState = setupListener(
                    knobListenerServiceModal,
                    logger,
                    "dayPicker"
                )

                val currentMonth = remember { mutableStateOf(startMonthAt) }
                val startMonth = remember(currentMonth) { currentMonth.value.minusMonths(20) }
                val endMonth = remember(currentMonth) { currentMonth.value.plusMonths(20) }

                val daysOfTheWeek = remember { daysOfWeek() }

                val state = rememberCalendarState(
                    startMonth = startMonth,
                    endMonth = endMonth,
                    firstVisibleMonth = currentMonth.value,
                    firstDayOfWeek = daysOfTheWeek.first(),

                    )

                Column(Modifier
                    .fillMaxHeight(),
                    //.aspectRatio(1F)
                    //.border(4.dp, Color.Red),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {

                    Row(Modifier.fillMaxHeight()) {

                        Column(Modifier.weight(0.5F)) {
                            Row(
                                modifier = Modifier
                                    .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
                                    .fillMaxWidth()
                            ) {
                                for (day in daysOfTheWeek) {
                                    MenuItem(
                                        boxModifier = Modifier.weight(1f),
                                        label = day.toJavaDayOfWeek()
                                            .getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                                        isSmallSize = true,
                                        onClicked = {}
                                    )
                                }
                            }
                            HorizontalCalendar(
                                modifier = Modifier.fillMaxWidth(),
                                state = state,
                                userScrollEnabled = true,
                                calendarScrollPaged = false,
                                dayContent = @Composable { day ->

                                    KnobObserverBuilder(knobState) { allocatedIndex: Int, currentIndex: Int ->
                                        val isSelected = allocatedIndex == currentIndex


                                        val isToday: Boolean = day.date.toJavaLocalDate().dayOfYear ==
                                                Clock.System.now()
                                                    .toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault())
                                                    .dayOfYear

                                        CallWhen(currentIndexIs = allocatedIndex) {
                                            closeModalMenu()
                                            onDayPicked(day.date)
                                        }

                                        Box(
                                            modifier = Modifier
                                                .background(ThemeWrapper.ThemeHandle.current.colors.menuBackground)
                                                .fillMaxWidth()
                                                .border(
                                                    1.5.dp,
                                                    if (!isSelected) Color.White else ThemeWrapper.ThemeHandle.current.colors.selectedColor
                                                )
                                                .clickable {
                                                    closeModalMenu()
                                                    onDayPicked(day.date)
                                                }
                                                .wrapContentHeight(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Row {

                                                Text(
                                                    text = day.date.dayOfMonth.toString(),
                                                    color = if (isSelected) {
                                                        ThemeWrapper.ThemeHandle.current.colors.selectedColor
                                                    } else if (isToday) {
                                                        Color.Red
                                                    } else {
                                                        ThemeWrapper.ThemeHandle.current.colors.TEXT_WHITE
                                                    },
                                                    fontSize = 9.sp,
                                                    modifier = Modifier
                                                        .padding(
                                                            top = 2.5.dp,
                                                            bottom = 2.5.dp,
                                                            start = 12.5.dp
                                                        )
                                                )
                                            }
                                        }
                                    }
                                }
                            )
                        }
                        Column(Modifier.weight(0.5F)) {
                            MenuItem(
                                boxModifier = Modifier.fillMaxWidth(),
                                label = "${currentMonth.value.month.toJavaMonth().getDisplayName(TextStyle.SHORT, Locale.CANADA)} ${currentMonth.value.year}",
                                chipOrientation = ItemChipOrientation.NONE,
                                isSelected = false,
                                isSmallSize = true,
                                onClicked = {}
                            )
                            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                                MenuItem(
                                    boxModifier = Modifier.fillMaxWidth(),
                                    label = "Scroll to prev month",
                                    chipOrientation = ItemChipOrientation.E,
                                    isSelected = currentIndex == allocatedIndex,
                                    isSmallSize = true,
                                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                        currentMonth.value = currentMonth.value.minusMonth()
                                    }
                                )
                            }
                            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                                MenuItem(
                                    boxModifier = Modifier.fillMaxWidth(),
                                    label = "Scroll to next month",
                                    chipOrientation = ItemChipOrientation.E,
                                    isSelected = currentIndex == allocatedIndex,
                                    isSmallSize = true,
                                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                        currentMonth.value = currentMonth.value.plusMonth()
                                    }
                                )
                            }

                            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                                MenuItem(
                                    boxModifier = Modifier.fillMaxWidth(),
                                    label = "Scroll to today's month",
                                    chipOrientation = ItemChipOrientation.E,
                                    isSelected = currentIndex == allocatedIndex,
                                    isSmallSize = true,
                                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                        currentMonth.value = YearMonth.now()
                                    }
                                )
                            }

                            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                                MenuItem(
                                    boxModifier = Modifier.fillMaxWidth(),
                                    label = "Close without selection",
                                    chipOrientation = ItemChipOrientation.E,
                                    isSelected = currentIndex == allocatedIndex,
                                    isSmallSize = true,
                                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                        closeModalMenu()
                                    }
                                )
                            }
                        }

                    }
                }
            }
        }
    }

    fun showTimePicker(
        startTime : LocalTime,
        onLocalTimePicked : (LocalTime) -> Unit
    ) {

        //This thing should actually check that the format returned from the keyboard is okay
        //before returning it.

        val prefilledText = startTime.format(LocalTime.Format {
            hour() ; char(':') ; minute()
        })

        showKeyboard(
            type = KeyboardType.TIME_PICKER,
            prefilled = prefilledText,
            prompt = "Enter Time (12h or 24h)",
            onTextEntered = { entered ->
                val parsed = parseFlexibleTime(entered)
                if (parsed != null) {
                    onLocalTimePicked(parsed)
                } else {
                    logger.e("TimePicker", "Could not parse LocalTime from '$entered'")
                    notificationHub.postNotificationBackground(
                        Notification(
                            Notification.NotificationImage.ALERT_TRIANGLE,
                            "Invalid time",
                            "Time should be HH:MM or HH:MM AM/PM",
                        )
                    )
                }
            }
        )
    }

    fun showModalWaitDialog(
        image : Notification.NotificationImage = Notification.NotificationImage.NONE,
        throbber : Boolean = false,
        headerText : String,
        bodyText : String = "",
        titleText : String? = null,
        autoCloseTimeout : Duration?,
        isCancellable : Boolean = false,
        onCancel : () -> Unit = {},
        onTimeout : () -> Unit = {}
    ) {
        _modalMenuOverlay.value = @Composable {

            LaunchedEffect(Unit) {
                logger.d("ModalWaitDialog", "Disabling main listener.")
                knobListenerServiceMain.disableListener()
            }
            DisposableEffect(Unit) {
                onDispose {
                    logger.d("ModalWaitDialog", "Re-enabling main listener.")
                    knobListenerServiceMain.enableListener()
                }
            }

            val scope = rememberCoroutineScope()
            if (autoCloseTimeout != null) {
                scope.launch {
                    delay(autoCloseTimeout)
                    closeModalMenu()
                    onTimeout()
                }
            }
            Box(Modifier
                .fillMaxSize()
                //.background(Color.Yellow)
                , contentAlignment = Alignment.Center) {
                Box(Modifier
                    .border(
                        width = 2.dp,
                        color = ThemeWrapper.ThemeHandle.current.colors.menuBackground
                    )
                    .shadow(
                        10.dp, spotColor = Color.White
                    )
                    .background(
                        Brush.horizontalGradient(
                            ThemeWrapper.ThemeHandle.current.centerGradientWithEdgeHighlight.backgroundGradientColorList
                        )
                    )
                    //.wrapContentHeight()
                    .fillMaxWidth(0.75F)
                    .aspectRatio(3F, matchHeightConstraintsFirst = false)

                ) {
                    Column(Modifier
                        .fillMaxHeight()
                        .fillMaxWidth()
                        .border(2.dp, Color.Magenta)
                        ,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (titleText != null) {
                            BmwSingleLineHeader(titleText)
                        }

                        Row(
                            modifier = Modifier.padding(4.dp)
                        ) {
                            Box(
                                Modifier
                                    .fillMaxHeight(0.7F)
                                    .aspectRatio(1F)
                                //    .background(Color.Green)
                                ,
                                contentAlignment = Alignment.Center
                            ) {

                                if (!throbber) {
                                    if (image == Notification.NotificationImage.NONE) {
                                        Spacer(
                                            Modifier
                                                .fillMaxSize(0.9F)
                                                //.fillMaxSize(0.75F)
                                                //.border(2.dp, Color.Red)
                                                .aspectRatio(1.0F)
                                        )
                                    } else {
                                        val resource = painterResource(
                                            when (image) {
                                                Notification.NotificationImage.NONE -> error("Invalid")
                                                Notification.NotificationImage.ALERT_CIRCLE -> Res.drawable.notification_alert_circle
                                                Notification.NotificationImage.ALERT_OCTAGON -> Res.drawable.notification_alert_octagon
                                                Notification.NotificationImage.ALERT_TRIANGLE -> Res.drawable.notification_alert_triangle
                                                Notification.NotificationImage.BLUETOOTH -> Res.drawable.notification_bluetooth
                                                Notification.NotificationImage.MESSAGE_CIRCLE -> Res.drawable.notification_message_circle
                                                Notification.NotificationImage.MESSAGE_SQUARE -> Res.drawable.notification_message_square
                                                Notification.NotificationImage.MUSIC -> Res.drawable.notification_music
                                                Notification.NotificationImage.PHONE -> Res.drawable.notification_phone
                                                Notification.NotificationImage.PHONE_INCOMING -> Res.drawable.notification_phone_incoming
                                                Notification.NotificationImage.PHONE_MISSED -> Res.drawable.notification_phone_missed
                                                Notification.NotificationImage.VOICE_MAIL -> Res.drawable.notification_voicemail
                                                Notification.NotificationImage.MAP_GENERAL -> Res.drawable.notification_map
                                                Notification.NotificationImage.MAP_INSTRUCTION -> Res.drawable.notification_navigation
                                                Notification.NotificationImage.MAP_WAYPOINT -> Res.drawable.notification_map_pin
                                                else -> GuidanceIcons.drawable(image) ?: error("No drawable for $image")
                                            }
                                        )
                                        Image(
                                            painter = resource,
                                            contentDescription = image.toString(),
                                            modifier = Modifier
                                                .fillMaxSize(0.9F)
                                                //.fillMaxSize(0.75F)
                                                //.border(2.dp, Color.Red)
                                                .aspectRatio(1.0F)
                                        )
                                    }
                                } else {
                                    val pictureScope = rememberCoroutineScope()
                                    val pictureList = LoadingPictures.values().asList().circular()
                                    val pictureIndex = remember { mutableStateOf(0) }
                                    LaunchedEffect(Unit) {
                                        while (isActive) {
                                            delay(1500)
                                            pictureIndex.value += 1
                                        }
                                    }
                                    key(pictureIndex.value) {
                                        Image(
                                            painter = painterResource(pictureList[pictureIndex.value].drawableResource),
                                            contentDescription = pictureList[pictureIndex.value].name,
                                            contentScale = ContentScale.FillHeight,
                                            modifier = Modifier.fillMaxSize(0.9F).aspectRatio(1F)
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier.weight(3F, true).align(Alignment.CenterVertically).padding(4.dp),
                                verticalArrangement = Arrangement.Center
                            ) {
                                if (headerText.isNotBlank()) {
                                    Text(
                                        text = headerText,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                                if (bodyText.isNotBlank()) {
                                    Text(
                                        text = bodyText,
                                        fontSize = 13.sp,
                                        color = Color.White
                                    )
                                }
                            }
                        }

                        if (isCancellable) {
                            val knobState = setupListener(
                                knobListenerServiceModal,
                                logger,
                                "ModalWaitDialog"
                            )



                            KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                                MenuItem(
                                    boxModifier = Modifier
                                        .align(Alignment.End)
                                        .fillMaxWidth(0.5F)
                                    ,
                                    label = "Cancel",
                                    chipOrientation = ItemChipOrientation.E,
                                    isSelected = currentIndex == allocatedIndex,
                                    isSmallSize = true,
                                    onClicked = CallWhen(currentIndexIs = allocatedIndex) {
                                        onCancel()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

    }

    /** Allow the user to play with a zoom slider without having to exit the modal dialog
     *  and re-enter it to see what every step looks like.
     */

    fun showFloatSlider(
        initialValue: Float,
        validItems : ClosedRange<Float>,
        step : Float,
        precision : Int = 1000,
        onCurrentValueChanged : (Float) -> Unit,
        hintText : String? = null,
        onClose : () -> Unit = {}
    ) {
        showIntSlider(
            initialValue = (initialValue * precision).toInt(),
            validItems = ((validItems.start * precision).toInt()) .. ((validItems.endInclusive * precision).toInt()) step ((step * precision).toInt()),
            onCurrentValueChanged = { newInt ->
                onCurrentValueChanged(newInt.div(precision.toFloat()))
            },
            hintText = hintText,
            onClose = onClose
        )
    }

    fun showDoubleSlider(
        initialValue: Double,
        validItems : ClosedRange<Double>,
        step : Double,
        precision : Int = 1000,
        onCurrentValueChanged : (Double) -> Unit,
        hintText : String? = null,
        onClose : () -> Unit = {}
    ) {
        showIntSlider(
            initialValue = (initialValue * precision).toInt(),
            validItems = ((validItems.start * precision).toInt()) .. ((validItems.endInclusive * precision).toInt()) step ((step * precision).toInt()),
            onCurrentValueChanged = { newInt ->
                onCurrentValueChanged(newInt.div(precision.toDouble()))
            },
            hintText = hintText,
            onClose = onClose
        )
    }
    fun showIntSlider(
        initialValue : Int,
        validItems : IntProgression,
        onCurrentValueChanged : (Int) -> Unit,
        hintText : String? = null,
        onClose : () -> Unit = {}
    ) {
        isKeyboardShowing.value = true
        _modalMenuOverlay.value = @Composable {

            LaunchedEffect(Unit) {
                logger.d("IntSlider", "Disabling main listener.")
                knobListenerServiceMain.disableListener()
            }
            DisposableEffect(Unit) {
                onDispose {
                    logger.d("IntSlider", "Re-enabling main listener.")
                    knobListenerServiceMain.enableListener()
                    onClose()
                }
            }

            val sliderState = remember { mutableStateOf(initialValue) }

            LaunchedEffect(Unit) {
                snapshotFlow { sliderState.value }
                    .distinctUntilChanged()
                    .collect {
                        onCurrentValueChanged(it)
                    }
            }

            val scrollOnLeftPane = remember { mutableStateOf(true) }

            //TODO maybe there should be a ModalAux listener too...
            val knobState = setupListener(
                knobListenerServiceModal,
                logger,
                "intSlider"
            )

            LaunchedEffect(Unit) {
                knobListenerServiceModal.knobTurnEvents().collect {
                    if (it is InputEvent.BMBTMenuPressed) {
                        closeModalMenu()
                    }
                }
            }

            LaunchedEffect(scrollOnLeftPane.value) {
                if (scrollOnLeftPane.value) {
                    knobListenerServiceModal.knobTurnEvents().collect {
                        if (it is InputEvent.NavKnobPressed) {
                            scrollOnLeftPane.value = false
                        }
                        if (it is InputEvent.NavKnobTurned) {
                            val directionSign = if (it.direction == InputEvent.NavKnobTurned.Direction.RIGHT) { 1 } else { -1 }
                            sliderState.value = (sliderState.value + (validItems.step * directionSign)).coerceIn(validItems.first, validItems.last)
                        }
                    }
                } else {
                    knobState.resetIndexToStart()
                }
            }

            KeyboardViews.KeyboardPane {
                Row(
                    Modifier.padding(
                        top = ThemeWrapper.ThemeHandle.current.hmiHeaderFooter.headerPadding.top,
                    )
                ) {

                    MenuItem(
                        label = (hintText ?: "").uppercase() ,
                        boxModifier = Modifier.weight(0.7F),
                        isSmallSize = true,
                        labelColor = ThemeWrapper.ThemeHandle.current.colors.textMenuColorAccent,
                        chipOrientation = ItemChipOrientation.NONE,
                        onClicked = {
                            //Trap door for debugging.
                            scrollOnLeftPane.value = !scrollOnLeftPane.value
                        }
                    )


                    Box(
                        Modifier.weight(1F)
                    ) {
                        if (scrollOnLeftPane.value) {
                            val strokeWidth = ThemeWrapper.ThemeHandle.current.smallItem.highlightWidth
                            val selectedColor = ThemeWrapper.ThemeHandle.current.colors.selectedColor
                            Canvas(
                                Modifier.fillMaxSize()
                            ) {
                                drawRect(
                                    selectedColor,
                                    size = size.copy(
                                        width = size.width - strokeWidth,
                                        height = size.height - strokeWidth
                                    ),
                                    style = Stroke(
                                        width = strokeWidth
                                    )
                                )
                            }
                        }

                        Slider(
                            value = sliderState.value.toFloat(),
                            onValueChange = {
                                sliderState.value = it.toInt()
                                onCurrentValueChanged(it.toInt())
                                logger.d("WAT SLIDER", "value; ${it.toInt()}")
                            },
                            modifier = Modifier
                                .padding(
                                    start = ThemeWrapper.ThemeHandle.current.smallItem.chipWidth.dp,
                                    end = ThemeWrapper.ThemeHandle.current.smallItem.chipWidth.dp
                                ),
                            enabled = true,
                            valueRange = validItems.first.toFloat()..validItems.last.toFloat(),
                            steps = (validItems.last - validItems.first).div(validItems.step),
                            onValueChangeFinished = null,
                            //colors =

                        )
                    }

                    Row (
                        Modifier.weight(2F)
                    ) {
                         KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                label = "Select-scroll",
                                boxModifier = Modifier,
                                isSmallSize = true,
                                isSelected = (allocatedIndex == currentIndex) && !(scrollOnLeftPane.value),
                                chipOrientation = if (scrollOnLeftPane.value) {
                                    ItemChipOrientation.NONE
                                } else {
                                    ItemChipOrientation.S
                                },
                                onClicked = CallWhen(currentIndexIs = allocatedIndex){
                                    if (!scrollOnLeftPane.value) {
                                        knobState.resetIndexToStart()
                                        scrollOnLeftPane.value = true
                                    }
                                }
                            )
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                label = "Use value",
                                boxModifier = Modifier,
                                isSmallSize = true,
                                isSelected = (allocatedIndex == currentIndex) && !(scrollOnLeftPane.value),
                                chipOrientation = if (scrollOnLeftPane.value) {
                                    ItemChipOrientation.NONE
                                } else {
                                    ItemChipOrientation.S
                                },
                                onClicked = CallWhen(currentIndexIs = allocatedIndex){
                                    if (!scrollOnLeftPane.value) {
                                        closeModalMenu()
                                    }
                                }
                            )
                        }
                        KnobObserverBuilder(knobState) { allocatedIndex, currentIndex ->
                            MenuItem(
                                label = "Reset",
                                boxModifier = Modifier,
                                isSmallSize = true,
                                isSelected = (allocatedIndex == currentIndex) && !(scrollOnLeftPane.value),
                                chipOrientation = if (scrollOnLeftPane.value) {
                                    ItemChipOrientation.NONE
                                } else {
                                    ItemChipOrientation.S
                                },
                                onClicked = CallWhen(currentIndexIs = allocatedIndex){
                                    if (!scrollOnLeftPane.value) {
                                        sliderState.value = initialValue
                                    }
                                }
                            )
                        }

                    }
                }

            }
        }
    }


    fun showArbitraryToolbar(
        tag : String,
        contents: @Composable (
            knobListenerServiceModal : KnobListenerService,
            logger : Logger,
        ) -> Unit
    ) {
        isKeyboardShowing.value = true
        _modalMenuOverlay.value = @Composable {
            LaunchedEffect(Unit) {
                logger.d(tag, "Disabling main listener.")
                knobListenerServiceMain.disableListener()
            }
            DisposableEffect(Unit) {
                onDispose {
                    logger.d(tag, "Re-enabling main listener.")
                    knobListenerServiceMain.enableListener()
                }
            }
            contents(
                knobListenerServiceModal,
                logger,
            )
        }
    }

}
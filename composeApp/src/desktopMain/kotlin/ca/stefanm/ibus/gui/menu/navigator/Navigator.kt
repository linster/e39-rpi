package ca.stefanm.ibus.gui.menu.navigator

import androidx.compose.runtime.*
import ca.stefanm.ibus.gui.apps.weather.impl.views.MultiCityListEditorScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.MultiCityWeatherListScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherSevenDayForecastScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherAppSettingsScreen
import ca.stefanm.ibus.gui.debug.hmiScreens.SmoothScrollToolbarTest
import ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerSettingsScreen
import ca.stefanm.ibus.gui.apps.fileManager.impl.debug.screens.FilePaneDebugScreen
import ca.stefanm.ibus.gui.apps.fileManager.impl.operation.DeleteFileScreen
import ca.stefanm.ibus.gui.apps.fileManager.impl.operation.MultiStepOperationProgressScreen
import ca.stefanm.ibus.gui.apps.fileManager.impl.operation.PermissionsModifierScreen
import ca.stefanm.ibus.gui.apps.fileManager.impl.operation.RenameFileScreen
import ca.stefanm.ibus.gui.apps.archiver.ArchiveCompressScreen
import ca.stefanm.ibus.gui.apps.archiver.ArchiveExtractScreen
import ca.stefanm.ibus.gui.apps.archiver.ArchiveInspectScreen
import ca.stefanm.ibus.gui.apps.archiver.ArchiverHomeScreen
import ca.stefanm.ibus.gui.apps.pdfViewer.impl.PdfPageSelectorScreen
import ca.stefanm.ibus.gui.apps.pdfViewer.PdfViewerScreen
import ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextExplorerScreen
import ca.stefanm.ibus.gui.docs.explorer.ScreenDocPartitionExplorerScreen
import ca.stefanm.ibus.gui.generalSettings.AppSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.HelpScreen
import ca.stefanm.ibus.gui.apps.music.views.MusicLibraryScreen
import ca.stefanm.ibus.gui.apps.music.views.MusicPlayerScreen
import ca.stefanm.ibus.gui.apps.music.views.MusicQueueScreen
import ca.stefanm.ibus.gui.apps.music.views.MusicSettingsScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerAppHomeScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlaylistEditorScreen
import ca.stefanm.ibus.gui.apps.videoPlayer.VideoTranscodeScreen
import ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.PromptSecretScreen
import ca.stefanm.ibus.gui.generalSettings.GriffinPowermateConfigScreen
import ca.stefanm.ibus.gui.generalSettings.BacklightSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.SurfaceRtBlankingPolicyScreen
import ca.stefanm.ibus.gui.generalSettings.BatteryDiagnosticsScreen
import ca.stefanm.ibus.gui.generalSettings.CardputerKeyboardSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.ExpansionPortsSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.ExternalDisplaySettingsScreen
import ca.stefanm.ibus.gui.generalSettings.CacheSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.OnDemandBackendsSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeBackendsScreen
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeCompleteScreen
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeDripfeedSetupScreen
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeMatrixSetupScreen
import ca.stefanm.ibus.gui.generalSettings.oobe.OobePimSetupScreen
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeThemeScreen
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeTimezoneScreen
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeWelcomeScreen
import ca.stefanm.ibus.gui.generalSettings.oobe.OobeWifiScreen
import ca.stefanm.ibus.gui.generalSettings.PowerMenuScreen
import ca.stefanm.ibus.gui.generalSettings.UsbModeSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.DateTimeScreen
import ca.stefanm.ibus.gui.generalSettings.AudioSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.AudioOutputsScreen
import ca.stefanm.ibus.gui.networkSetup.NetworkSetupMenu
import ca.stefanm.ibus.gui.networkSetup.radio.RadioPowerScreen
import ca.stefanm.ibus.gui.networkSetup.editConnection.screens.ConnectionEditorScreen
import ca.stefanm.ibus.gui.networkSetup.editConnection.screens.ConnectionIpConfigScreen
import ca.stefanm.ibus.gui.networkSetup.editConnection.screens.ConnectionStaticRoutesScreen
import ca.stefanm.ibus.gui.networkSetup.editConnection.screens.EditConnectionScreen
import ca.stefanm.ibus.gui.networkSetup.debug.ui.DummyConnectionListScreen
import ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.ActivateConnectionScreen
import ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.FilterConnectionsListForDevicesUseCaseDebugScreen
import ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.GetDevicesUseCaseDebugScreen
import ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.GetActiveConnectionsUseCaseDebugScreen
import ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.GetConnectionListUseCaseDebugScreen
import ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.GetConnectionsForApsUseCaseDebugScreen
import ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.GetConnectionsUseCaseDebugScreen
import ca.stefanm.ibus.gui.networkSetup.debug.ui.NetworkManagerDebugLaunchpad
import ca.stefanm.ibus.gui.networkSetup.ui.SetHostnameScreen
import ca.stefanm.ibus.gui.pim.calendar.views.editor.TodoItemEditorScreen
import ca.stefanm.ibus.gui.pim.calendar.CalendarScreen
import ca.stefanm.ibus.gui.pim.contacts.picker.ContactPickerScreen
import ca.stefanm.ibus.gui.pim.contacts.views.ContactDetailsScreen
import ca.stefanm.ibus.gui.pim.contacts.views.ContactEditScreen
import ca.stefanm.ibus.gui.pim.contacts.views.ContactsScreen
import ca.stefanm.ibus.gui.pim.email.views.MailComposeScreen
import ca.stefanm.ibus.gui.pim.email.views.MailScreen
import ca.stefanm.ibus.gui.pim.email.views.settings.MailMuteScreen
import ca.stefanm.ibus.gui.pim.email.views.settings.MailSettingsScreen
import ca.stefanm.ibus.gui.pim.email.views.settings.QuickRepliesScreen
import ca.stefanm.ibus.gui.pim.email.views.MessageListScreen
import ca.stefanm.ibus.gui.pim.email.views.MessageReaderScreen
import ca.stefanm.ibus.gui.chat.screens.setup.LoginScreen
import ca.stefanm.ibus.gui.chat.screens.setup.MatrixAccountsScreen
import ca.stefanm.ibus.gui.chat.screens.setup.NotificationPreferencesScreen
import ca.stefanm.ibus.gui.chat.screens.setup.VerificationSetupScreen
import ca.stefanm.ibus.gui.audio.NowPlayingMenu
import ca.stefanm.ibus.gui.bluetoothPairing.ui.CurrentDeviceViewer
import ca.stefanm.ibus.gui.bluetoothPairing.ui.MainBtMenu
import ca.stefanm.ibus.gui.chat.screens.ChatAppHomeScreen
import ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.*
import ca.stefanm.ibus.gui.chat.screens.setup.ChatSetupMenuRoot
import ca.stefanm.ibus.gui.debug.hmiScreens.*
import ca.stefanm.ibus.gui.debug.hmiScreens.ReorderableListTestScreen
import ca.stefanm.ibus.gui.debug.hmiScreens.SmoothScrollTest
import ca.stefanm.ibus.gui.generalSettings.BrightnessCompensationScreen
import ca.stefanm.ibus.gui.generalSettings.CarPlatformConfigScreen
import ca.stefanm.ibus.gui.generalSettings.pico.PicoSettingsHomeScreen
import ca.stefanm.ibus.gui.generalSettings.pico.IBusLogOutputEnabledSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.pico.AlwaysTurnOnRpiOnStartupSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.pico.AlwaysTurnScreenOnIbusActivitySettingsScreen
import ca.stefanm.ibus.gui.generalSettings.pico.VideoSourceOnBootSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.pico.IBusLogLevelSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.pico.PrintfLogLevelSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.pico.ScanProgramOnBootSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.pico.SendBMBTEncodingPacketOnBootupSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.pico.VideoEncodingSettingsScreen
import ca.stefanm.ibus.gui.generalSettings.pico.AspectRatioSettingsScreen
import ca.stefanm.ibus.gui.map.guidance.setupScreens.GuidanceSetupScreen
import ca.stefanm.ibus.gui.map.guidance.setupScreens.InGuidanceSubScreen
import ca.stefanm.ibus.gui.map.guidance.setupScreens.RouteTerminatedSubScreen
import ca.stefanm.ibus.gui.map.guidance.setupScreens.SetupRouteSubScreen
import ca.stefanm.ibus.gui.map.poi.CreateOrEditPoiScreen
import ca.stefanm.ibus.gui.map.poi.PoiManagerScreen
import ca.stefanm.ibus.gui.map.places.PlacesListScreen
import ca.stefanm.ibus.gui.map.places.PlacesNearbyScreen
import ca.stefanm.ibus.gui.map.settings.GuidanceInstructionSettingsScreen
import ca.stefanm.ibus.gui.map.settings.MapFollowGpsSettingsScreen
import ca.stefanm.ibus.gui.map.settings.GpsSettingsScreen
import ca.stefanm.ibus.gui.map.poi.PoiSelectorScreen
import ca.stefanm.ibus.gui.map.settings.MapSettingsMainScreen
import ca.stefanm.ibus.gui.menu.widgets.themes.ThemeSelectorScreen
import ca.stefanm.ibus.gui.networkInfo.NetworkInfoScreen
import ca.stefanm.ibus.di.*
import ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowScreen
import ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowSettingsScreen
import ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen
import ca.stefanm.ibus.gui.apps.gallery.PhotoCollectionGridScreen
import ca.stefanm.ibus.gui.apps.gallery.SlideShowAppHomeScreen
import ca.stefanm.ibus.gui.apps.immich.ImmichAlbumsScreen
import ca.stefanm.ibus.gui.apps.immich.ImmichClientHomeScreen
import ca.stefanm.ibus.gui.apps.immich.ImmichPhotoGridScreen
import ca.stefanm.ibus.gui.apps.immich.ImmichSettingsScreen
import ca.stefanm.ibus.gui.apps.photoBooth.PhotoBoothScreen
import ca.stefanm.ibus.gui.apps.newsreader.DripFeedCardDetailsScreen
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderHomeScreen
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderSettingsScreen
import ca.stefanm.ibus.gui.apps.weather.WeatherAppHomeScreen
import ca.stefanm.ibus.gui.bluetoothPairing.BluetoothPairingMenu
import ca.stefanm.ibus.gui.bluetoothPairing.ui.*
import ca.stefanm.ibus.gui.chat.screens.chat.*
import ca.stefanm.ibus.gui.generalSettings.*
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.menu.ComposeDebugMenu
import ca.stefanm.ibus.gui.map.settings.MapCenterSettingsScreen
import ca.stefanm.ibus.gui.map.settings.MapsBackendSettingsScreen
import ca.stefanm.ibus.gui.map.settings.MapTileSourceScreen
import ca.stefanm.ibus.gui.map.settings.MapTileDownloaderScreen
import ca.stefanm.ibus.gui.menu.*
import ca.stefanm.ibus.gui.menu.navigator.NavigationModule.Companion.ALL_NODES
import ca.stefanm.ibus.gui.menu.navigator.NavigationModule.Companion.ROOT_NODE
import ca.stefanm.ibus.gui.pim.accounts.views.AddMailAccountScreen
import ca.stefanm.ibus.gui.pim.accounts.views.PimAccountsScreen
import ca.stefanm.ibus.gui.pim.accounts.views.PhoneLoginScreen
import ca.stefanm.ibus.gui.pim.calendar.setup.views.AddCalDavAccountScreen
import ca.stefanm.ibus.gui.pim.calendar.setup.views.CalendarListScreen
import ca.stefanm.ibus.gui.pim.calendar.setup.views.CalendarSetupRootScreen
import ca.stefanm.ibus.gui.pim.calendar.views.MonthScreen
import ca.stefanm.ibus.gui.pim.calendar.views.WeekScreen
import ca.stefanm.ibus.gui.pim.calendar.views.TodoListScreen
import ca.stefanm.ibus.gui.pim.calendar.views.TwoWeekScreen
import ca.stefanm.ibus.gui.pim.calendar.views.editor.CalendarEventEditScreen
import ca.stefanm.ibus.gui.security.LockCheckScreen
import ca.stefanm.ibus.gui.security.PinAttemptHistoryScreen
import ca.stefanm.ibus.gui.security.SecuritySettingsScreen
import ca.stefanm.ibus.lib.logging.Logger
import dagger.Module
import dagger.Provides
import dagger.multibindings.ElementsIntoSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Provider
import kotlin.collections.ArrayDeque


@Module
class NavigationModule {
    companion object {
        const val ALL_NODES = "all_nodes"
        const val ROOT_NODE = "root_node"
    }

    @Provides
    @Named(value = ROOT_NODE)
    @JvmSuppressWildcards(suppress = false)
    fun provideRootNode(
//        mainMenu: MainMenu
//        debugHmiRoot: DebugHmiRoot
        emptyMenu: EmptyMenu
    ) : NavigationNode<*> = emptyMenu

    @Provides
    @ElementsIntoSet
    @Named(ALL_NODES)
    fun provideAllNodes(
        bluetoothpairingmenu: BluetoothPairingMenu,
        bluetoothPinConfirmationScreen: BluetoothPinConfirmationScreen,
        btEmptyMenu: BtEmptyMenu,
        currentDeviceChooser: CurrentDeviceChooser,
        mainBtMenu: MainBtMenu,
        pairableDeviceChooser: PairableDeviceChooser,
        currentDeviceViewer: CurrentDeviceViewer,
        emptymenu: EmptyMenu,
        bmwmainmenu: BMWMainMenu,
        settingsRootMenu: SettingsRootMenu,
        mapTileDownloaderScreen: MapTileDownloaderScreen,
        composedebugmenu: ComposeDebugMenu,
        debughmimenutest: DebugHmiMenuTest,
        debughmikeyboard: DebugHmiKeyboard,
        debughmimenutesttwocolumn: DebugHmiMenuTestTwoColumn,
        debughmimenutestonecolumn: DebugHmiMenuTestOneColumn,
        smoothScrollTest: SmoothScrollTest,
        reorderableListTestScreen: ReorderableListTestScreen,
        debughmiroot: DebugHmiRoot,
        optionPromptTest: OptionPromptTest,
        mapScreen: MapScreen,
        aboutScreen: AboutScreen,
        timeZoneScreen: TimeZoneScreen,
        dateTimeScreen: DateTimeScreen,
        audioSettingsScreen: AudioSettingsScreen,
        audioOutputsScreen: AudioOutputsScreen,
        carServiceConfigScreen: CarServiceConfigScreen,
        carPlatformConfigScreen: CarPlatformConfigScreen,
        hmiLogViewerScreen: HmiLogViewerScreen,
        relayToggleScreen: RelayToggleScreen,
        mapSettingsMainScreen: MapSettingsMainScreen,
        mapCenterSettingsScreen: MapCenterSettingsScreen,
        mapsBackendSettingsScreen: MapsBackendSettingsScreen,
        mapTileSourceScreen: MapTileSourceScreen,
        themeSelectorScreen: ThemeSelectorScreen,
        createOrEditPoiScreen: CreateOrEditPoiScreen,
        poiManagerScreen: PoiManagerScreen,
        poiSelectorScreen: PoiSelectorScreen,
        placesNearbyScreen: PlacesNearbyScreen,
        placesListScreen: PlacesListScreen,
        guidanceInstructionSettingsScreen: GuidanceInstructionSettingsScreen,
        mapFollowGpsSettingsScreen: MapFollowGpsSettingsScreen,
        gpsSettingsScreen: GpsSettingsScreen,
        guidanceSetupScreen: GuidanceSetupScreen,
        setupRouteSubScreen: SetupRouteSubScreen,
        inGuidanceSubScreen: InGuidanceSubScreen,
        routeTerminatedSubScreen: RouteTerminatedSubScreen,
        networkInfoScreen: NetworkInfoScreen,
        brightnessCompensationScreen: BrightnessCompensationScreen,
        displayColorTestScreen: DisplayColorTestScreen,
        nowPlayingMenu: NowPlayingMenu,
        musicPlayerScreen: MusicPlayerScreen,
        musicQueueScreen: MusicQueueScreen,
        musicLibraryScreen: MusicLibraryScreen,
        musicSettingsScreen: MusicSettingsScreen,
        createRoomScreen: CreateRoomScreen,
        chatAppHomeScreen: ChatAppHomeScreen,
        chatSetupMenuRoot: ChatSetupMenuRoot,
        chatRoomScreen: ChatRoomScreen,
        roomMembersListScreen: RoomMembersListScreen,
        roomUploadsList: RoomUploadsList,
        pictureViewerScreen: PictureViewerScreen,
        personPickerScreen: PersonPickerScreen,
        loginScreen: LoginScreen,
        matrixAccountsScreen: MatrixAccountsScreen,
        roomSelectorScreen: RoomSelectorScreen,
        roomInfoScreen: RoomInfoScreen,
        contactInfoScreen: ContactInfoScreen,
        notificationPreferencesScreen: NotificationPreferencesScreen,
        verificationSetupScreen: VerificationSetupScreen,
        calendarScreen: CalendarScreen,
        monthScreen: MonthScreen,
        weekScreen: WeekScreen,
        todoListScreen: TodoListScreen,
        twoWeekScreen: TwoWeekScreen,
        calendarSetupRootScreen : CalendarSetupRootScreen,
        calendarListScreen: CalendarListScreen,
        pimAccountsScreen: PimAccountsScreen,
        addMailAccountScreen: AddMailAccountScreen,
        phoneLoginScreen: PhoneLoginScreen,
        addCalDavAccountScreen: AddCalDavAccountScreen,
        calendarEventEditScreen: CalendarEventEditScreen,
        todoItemEditorScreen: TodoItemEditorScreen,
        griffinPowermateConfigScreen: GriffinPowermateConfigScreen,
        externalDisplaySettingsScreen: ExternalDisplaySettingsScreen,
        batteryDiagnosticsScreen: BatteryDiagnosticsScreen,
        backlightSettingsScreen: BacklightSettingsScreen,
        surfaceRtBlankingPolicyScreen: SurfaceRtBlankingPolicyScreen,
        usbModeSettingsScreen: UsbModeSettingsScreen,
        expansionPortsSettingsScreen: ExpansionPortsSettingsScreen,
        powerMenuScreen: PowerMenuScreen,
        cardputerKeyboardSettingsScreen: CardputerKeyboardSettingsScreen,
        onDemandBackendsSettingsScreen: OnDemandBackendsSettingsScreen,
        cacheSettingsScreen: CacheSettingsScreen,
        oobeWelcomeScreen: OobeWelcomeScreen,
        oobeBackendsScreen: OobeBackendsScreen,
        oobeWifiScreen: OobeWifiScreen,
        oobeTimezoneScreen: OobeTimezoneScreen,
        oobeThemeScreen: OobeThemeScreen,
        oobeMatrixSetupScreen: OobeMatrixSetupScreen,
        oobeDripfeedSetupScreen: OobeDripfeedSetupScreen,
        oobePimSetupScreen: OobePimSetupScreen,
        oobeCompleteScreen: OobeCompleteScreen,
        networkSetupMenu: NetworkSetupMenu,
        radioPowerScreen: RadioPowerScreen,
        setHostnameScreen: SetHostnameScreen,
        activateConnectionScreen: ActivateConnectionScreen,
        dummyConnectionListScreen: DummyConnectionListScreen,
        getDevicesUseCaseDebugScreen : GetDevicesUseCaseDebugScreen,
        getConnectionsUseCaseDebugScreen: GetConnectionsUseCaseDebugScreen,
        getActiveConnectionsUseCaseDebugScreen: GetActiveConnectionsUseCaseDebugScreen,
        networkManagerDebugLaunchpad: NetworkManagerDebugLaunchpad,
        getConnectionListUseCaseDebugScreen: GetConnectionListUseCaseDebugScreen,
        getConnectionsForApsUseCaseDebugScreen: GetConnectionsForApsUseCaseDebugScreen,
        filterConnectionsListForDevicesUseCaseDebugScreen: FilterConnectionsListForDevicesUseCaseDebugScreen,
        promptSecretScreen: PromptSecretScreen,
        pdfViewerScreen: PdfViewerScreen,
        smoothGridScrollTest: SmoothGridScrollTest,
        pdfPageSelectorScreen: PdfPageSelectorScreen,
        videoPlayerScreen: VideoPlayerScreen,
        videoPlayerAppHomeScreen: VideoPlayerAppHomeScreen,
        videoPlaylistEditorScreen: VideoPlaylistEditorScreen,
        videoTranscodeScreen: VideoTranscodeScreen,
        fileManagerScreen: FileManagerScreen,
        filePaneDebugScreen: FilePaneDebugScreen,
        deleteFileScreen: DeleteFileScreen,
        multiStepOperationProgressScreen: MultiStepOperationProgressScreen,
        permissionsModifierScreen: PermissionsModifierScreen,
        renameFileScreen: RenameFileScreen,
        fileManagerSettingsScreen: FileManagerSettingsScreen,
        snootPhoneMainMenu: SnootPhoneMainMenu,
        imageViewerScreen: ImageViewerScreen,
        photoCollectionGridScreen: PhotoCollectionGridScreen,
        slideShowAppHomeScreen: SlideShowAppHomeScreen,
        photoBoothScreen: PhotoBoothScreen,
        immichClientHomeScreen: ImmichClientHomeScreen,
        immichAlbumsScreen: ImmichAlbumsScreen,
        immichPhotoGridScreen: ImmichPhotoGridScreen,
        immichSettingsScreen: ImmichSettingsScreen,
        autoSlideshowScreen: AutoSlideshowScreen,
        autoSlideshowSettingsScreen: AutoSlideshowSettingsScreen,
        smoothScrollToolbarTest: SmoothScrollToolbarTest,
        weatherAppHomeScreen: WeatherAppHomeScreen,
        weatherAppSettingsScreen: WeatherAppSettingsScreen,
        multiCityListEditorScreen: MultiCityListEditorScreen,
        multiCityWeatherListScreen: MultiCityWeatherListScreen,
        weatherSevenDayForecastScreen: WeatherSevenDayForecastScreen,
        newsreaderHomeScreen: NewsreaderHomeScreen,
        newsreaderSettingsScreen: NewsreaderSettingsScreen,
        dripFeedCardDetailsScreen: DripFeedCardDetailsScreen,
        mailScreen: MailScreen,
        messageListScreen: MessageListScreen,
        messageReaderScreen: MessageReaderScreen,
        mailComposeScreen: MailComposeScreen,
        contactPickerScreen: ContactPickerScreen,
        mailSettingsScreen: MailSettingsScreen,
        mailMuteScreen: MailMuteScreen,
        quickRepliesScreen: QuickRepliesScreen,
        editConnectionScreen: EditConnectionScreen,
        connectionEditorScreen: ConnectionEditorScreen,
        connectionIpConfigScreen: ConnectionIpConfigScreen,
        connectionStaticRoutesScreen: ConnectionStaticRoutesScreen,
        contactsScreen: ContactsScreen,
        contactDetailsScreen: ContactDetailsScreen,
        contactEditScreen: ContactEditScreen,
        picoSettingsHomeScreen: PicoSettingsHomeScreen,
        iBusLogOutputEnabledSettingsScreen: IBusLogOutputEnabledSettingsScreen,
        alwaysTurnOnRpiOnStartupSettingsScreen: AlwaysTurnOnRpiOnStartupSettingsScreen,
        alwaysTurnScreenOnIbusActivitySettingsScreen: AlwaysTurnScreenOnIbusActivitySettingsScreen,
        videoSourceOnBootSettingsScreen: VideoSourceOnBootSettingsScreen,
        iBusLogLevelSettingsScreen: IBusLogLevelSettingsScreen,
        printfLogLevelSettingsScreen: PrintfLogLevelSettingsScreen,
        scanProgramOnBootSettingsScreen: ScanProgramOnBootSettingsScreen,
        sendBMBTEncodingPacketOnBootupSettingsScreen: SendBMBTEncodingPacketOnBootupSettingsScreen,
        videoEncodingSettingsScreen: VideoEncodingSettingsScreen,
        aspectRatioSettingsScreen: AspectRatioSettingsScreen,
        lockCheckScreen: LockCheckScreen,
        securitySettingsScreen: SecuritySettingsScreen,
        pinAttemptHistoryScreen: PinAttemptHistoryScreen,
        hyperTextExplorerScreen: HyperTextExplorerScreen,
        screenDocPartitionExplorerScreen: ScreenDocPartitionExplorerScreen,
        helpScreen: HelpScreen,
        appSettingsScreen: AppSettingsScreen,
        archiverHomeScreen: ArchiverHomeScreen,
        archiveCompressScreen: ArchiveCompressScreen,
        archiveExtractScreen: ArchiveExtractScreen,
        archiveInspectScreen: ArchiveInspectScreen,
    ) : Set<NavigationNode<*>> = setOf(
        bluetoothpairingmenu,
        bluetoothPinConfirmationScreen,
        pairableDeviceChooser,
        currentDeviceViewer,
        btEmptyMenu,
        currentDeviceChooser,
        settingsRootMenu,
        mapTileDownloaderScreen,
        mainBtMenu,
        emptymenu,
        bmwmainmenu,
        composedebugmenu,
        debughmimenutest,
        debughmikeyboard,
        debughmimenutesttwocolumn,
        debughmimenutestonecolumn,
        smoothScrollTest,
        reorderableListTestScreen,
        debughmiroot,
        optionPromptTest,
        mapScreen,
        aboutScreen,
        timeZoneScreen,
        dateTimeScreen,
        audioSettingsScreen,
        audioOutputsScreen,
        carServiceConfigScreen,
        carPlatformConfigScreen,
        hmiLogViewerScreen,
        relayToggleScreen,
        mapSettingsMainScreen,
        mapCenterSettingsScreen,
        mapsBackendSettingsScreen,
        mapTileSourceScreen,
        themeSelectorScreen,
        createOrEditPoiScreen,
        poiManagerScreen,
        poiSelectorScreen,
        placesNearbyScreen,
        placesListScreen,
        guidanceInstructionSettingsScreen,
        mapFollowGpsSettingsScreen,
        gpsSettingsScreen,
        guidanceSetupScreen,
        setupRouteSubScreen,
        inGuidanceSubScreen,
        routeTerminatedSubScreen,
        networkInfoScreen,
        brightnessCompensationScreen,
        displayColorTestScreen,
        nowPlayingMenu,
        musicPlayerScreen,
        musicQueueScreen,
        musicLibraryScreen,
        musicSettingsScreen,
        createRoomScreen,
        chatAppHomeScreen,
        chatSetupMenuRoot,
        chatRoomScreen,
        roomMembersListScreen,
        roomUploadsList,
        pictureViewerScreen,
        personPickerScreen,
        loginScreen,
        matrixAccountsScreen,
        roomSelectorScreen,
        roomInfoScreen,
        contactInfoScreen,
        notificationPreferencesScreen,
        verificationSetupScreen,
        calendarScreen,
        monthScreen,
        weekScreen,
        todoListScreen,
        twoWeekScreen,
        calendarSetupRootScreen,
        calendarListScreen,
        pimAccountsScreen,
        addMailAccountScreen,
        phoneLoginScreen,
        addCalDavAccountScreen,
        calendarEventEditScreen,
        todoItemEditorScreen,
        griffinPowermateConfigScreen,
        externalDisplaySettingsScreen,
        batteryDiagnosticsScreen,
        backlightSettingsScreen,
        surfaceRtBlankingPolicyScreen,
        usbModeSettingsScreen,
        expansionPortsSettingsScreen,
        powerMenuScreen,
        cardputerKeyboardSettingsScreen,
        onDemandBackendsSettingsScreen,
        cacheSettingsScreen,
        oobeWelcomeScreen,
        oobeBackendsScreen,
        oobeWifiScreen,
        oobeTimezoneScreen,
        oobeThemeScreen,
        oobeMatrixSetupScreen,
        oobeDripfeedSetupScreen,
        oobePimSetupScreen,
        oobeCompleteScreen,
        networkSetupMenu,
        radioPowerScreen,
        setHostnameScreen,
        activateConnectionScreen,
        dummyConnectionListScreen,
        getDevicesUseCaseDebugScreen,
        getConnectionsUseCaseDebugScreen,
        getActiveConnectionsUseCaseDebugScreen,
        networkManagerDebugLaunchpad,
        getConnectionListUseCaseDebugScreen,
        getConnectionsForApsUseCaseDebugScreen,
        filterConnectionsListForDevicesUseCaseDebugScreen,
        promptSecretScreen,
        pdfViewerScreen,
        smoothGridScrollTest,
        pdfPageSelectorScreen,
        videoPlayerScreen,
        videoPlayerAppHomeScreen,
        videoPlaylistEditorScreen,
        videoTranscodeScreen,
        fileManagerScreen,
        filePaneDebugScreen,
        deleteFileScreen,
        multiStepOperationProgressScreen,
        permissionsModifierScreen,
        renameFileScreen,
        fileManagerSettingsScreen,
        snootPhoneMainMenu,
        imageViewerScreen,
        photoCollectionGridScreen,
        slideShowAppHomeScreen,
        photoBoothScreen,
        immichClientHomeScreen,
        immichAlbumsScreen,
        immichPhotoGridScreen,
        immichSettingsScreen,
        autoSlideshowScreen,
        autoSlideshowSettingsScreen,
        smoothScrollToolbarTest,
        weatherAppHomeScreen,
        weatherAppSettingsScreen,
        multiCityListEditorScreen,
        multiCityWeatherListScreen,
        weatherSevenDayForecastScreen,
        newsreaderHomeScreen,
        newsreaderSettingsScreen,
        dripFeedCardDetailsScreen,
        mailScreen,
        messageListScreen,
        messageReaderScreen,
        mailComposeScreen,
        contactPickerScreen,
        mailSettingsScreen,
        mailMuteScreen,
        quickRepliesScreen,
        editConnectionScreen,
        connectionEditorScreen,
        connectionIpConfigScreen,
        connectionStaticRoutesScreen,
        contactsScreen,
        contactDetailsScreen,
        contactEditScreen,
        picoSettingsHomeScreen,
        iBusLogOutputEnabledSettingsScreen,
        alwaysTurnOnRpiOnStartupSettingsScreen,
        alwaysTurnScreenOnIbusActivitySettingsScreen,
        videoSourceOnBootSettingsScreen,
        iBusLogLevelSettingsScreen,
        printfLogLevelSettingsScreen,
        scanProgramOnBootSettingsScreen,
        sendBMBTEncodingPacketOnBootupSettingsScreen,
        videoEncodingSettingsScreen,
        aspectRatioSettingsScreen,
        lockCheckScreen,
        securitySettingsScreen,
        pinAttemptHistoryScreen,
        hyperTextExplorerScreen,
        screenDocPartitionExplorerScreen,
        helpScreen,
        appSettingsScreen,
        archiverHomeScreen,
        archiveCompressScreen,
        archiveExtractScreen,
        archiveInspectScreen,
    )
}

//@Module
//abstract class NavigationBindsModule {
//    @Binds
//    abstract fun bindAutoProvider(
//        provider: AutoDiscoveredNodesProviderImpl
//    ) : AutoDiscoveredNodesProvider
//}



@Stable
@ApplicationScope
class Navigator @Inject constructor(
    @Named(ROOT_NODE) private val rootNode : NavigationNode<*>,
    private val logger: Logger
) {

    data class BackStackRecord<R>(
        val node : NavigationNode<R>,
        var incomingResult : IncomingResult?
    )

    data class IncomingResult(
        val requestParameters : Any?,
        val resultFrom : Class<out NavigationNode<*>>?,
        val result : Any?
    )

    sealed interface NavigationDecision {
        object Allow : NavigationDecision
        data class Redirect(
            val targetNode: NavigationNode<*>,
            val parameters: Any? = null,
        ) : NavigationDecision
    }

    fun interface NavigationGate {
        fun evaluate(
            targetNode: NavigationNode<*>,
            parameters: Any?,
            targetPartitions: Set<String>,
        ): NavigationDecision
    }

    private val _mainContentScreen = MutableStateFlow(BackStackRecord(rootNode, null))
    val mainContentScreen : StateFlow<BackStackRecord<*>>
        get() = _mainContentScreen

    private val _currentPartitions = MutableStateFlow(ScreenPartitionResolver.partitionsOf(rootNode.thisClass))
    /** All `@ScreenDoc.GraphPartition` names of the currently displayed screen (including ancestor partitions). */
    val currentPartitions: StateFlow<Set<String>> = _currentPartitions.asStateFlow()

    @Volatile
    private var navigationGate: NavigationGate? = null

    private val backStack : ArrayDeque<BackStackRecord<*>> = ArrayDeque()
    init {
        backStack.addLast(BackStackRecord(rootNode, null))
    }

    fun setNavigationGate(gate: NavigationGate?) {
        navigationGate = gate
    }

    private fun setCurrentScreen(record: BackStackRecord<*>) {
        _mainContentScreen.value = record
        _currentPartitions.value = ScreenPartitionResolver.partitionsOf(record.node.thisClass)
    }

    private fun navigateApplyingGate(newNode: NavigationNode<*>, parameters: Any?) {
        val gate = navigationGate
        val decision = gate?.evaluate(
            targetNode = newNode,
            parameters = parameters,
            targetPartitions = ScreenPartitionResolver.partitionsOf(newNode.thisClass),
        ) ?: NavigationDecision.Allow

        val (effectiveNode, effectiveParams) = when (decision) {
            NavigationDecision.Allow -> newNode to parameters
            is NavigationDecision.Redirect -> decision.targetNode to decision.parameters
        }

        backStack.addLast(mainContentScreen.value)
        val incoming = effectiveParams?.let {
            IncomingResult(
                requestParameters = it, //Intent.putExtra()
                resultFrom = null, //Use instead of requestCode
                result = null,
            )
        }
        setCurrentScreen(BackStackRecord(effectiveNode, incoming))
    }

    fun navigateToNode(newNode : NavigationNode<*>) {
        navigateApplyingGate(newNode, parameters = null)
    }

    fun navigateToNodeWithParameters(newNode: NavigationNode<*>, parameters : Any) {
        //Think of this as an Intent.putExtra()
        //This could be something like a prompt...
        navigateApplyingGate(newNode, parameters = parameters)
    }

    fun navigateToRoot() {
        backStack.clear()
        backStack.addLast(BackStackRecord(rootNode, null))
        setCurrentScreen(backStack.last())
    }

    fun goBack() {
        setCurrentScreen(backStack.removeLast())
        if (backStack.isEmpty()) {
            backStack.addLast(BackStackRecord(rootNode, null))
        }
    }

    /**
     * Removes every screen belonging to [partitionName] from the back stack. If the currently
     * displayed screen belongs to [partitionName], pops down to the nearest surviving screen not
     * in [partitionName] (or [rootNode] if none remain).
     *
     * Returns `true` if the current screen or any back-stack entry was removed.
     */
    fun evictPartition(partitionName: String): Boolean {
        val removedFromStack = backStack.removeAll {
            ScreenPartitionResolver.isInPartition(it.node.thisClass, partitionName)
        }
        val currentMatches = ScreenPartitionResolver.isInPartition(
            _mainContentScreen.value.node.thisClass,
            partitionName,
        )
        if (backStack.isEmpty()) {
            backStack.addLast(BackStackRecord(rootNode, null))
        }
        if (currentMatches) {
            val target = backStack.removeLast()
            if (backStack.isEmpty()) {
                backStack.addLast(BackStackRecord(rootNode, null))
            }
            setCurrentScreen(target)
        }
        return removedFromStack || currentMatches
    }

    /**
     * Clears one-shot child result fields ([IncomingResult.resultFrom] and [IncomingResult.result])
     * from the current screen's [BackStackRecord] while preserving [IncomingResult.requestParameters].
     *
     * Call after handling a child result so navigating forward to another screen and returning via
     * [goBack] does not replay the same result.
     */
    fun consumeIncomingResult() {
        val current = _mainContentScreen.value
        val incoming = current.incomingResult ?: return
        if (incoming.resultFrom == null && incoming.result == null) return
        val preserved = incoming.requestParameters?.let {
            IncomingResult(requestParameters = it, resultFrom = null, result = null)
        }
        setCurrentScreen(current.copy(incomingResult = preserved))
    }

    fun <R> setResultForNodeAndGoBack(node: NavigationNode<R>, result : R) {
        //We're setting a result for the currently displayed node
        //TODO First assert that node is what's on top of the stack.
        //TODO Then, take the second item on the stack, and set result on it.
        //TODO also check that the node we're modifiyng isn't the root node.

        if (node != mainContentScreen.value.node) {
            logger.w("Navigator", "WARNING: Trying to navigate back from " +
                    "not the top node! Node: $node, ${mainContentScreen.value.node}")
        }

        backStack.last().incomingResult = IncomingResult(
            resultFrom = _mainContentScreen.value.node.thisClass,
            result = result,
            requestParameters = backStack.last().incomingResult?.requestParameters,
        )

        setCurrentScreen(backStack.removeLast()) //TODO removeLast()?
    }

    fun <R> cleanupBackStackDescendentsOf(node: Class<out NavigationNode<R>>) {
        val indexNewTail = backStack
            .firstOrNull { it.node.thisClass == node }
            .let { backStack.indexOf(it) }

        val indicesToDelete = (indexNewTail+ 1 .. backStack.lastIndex)

        indicesToDelete.reversed().forEach { backStack.removeAt(it) }
        if (backStack.isEmpty()) {
            logger.w("Navigator", "CleanupBackstackDescendants of has nowhere to go, navigating to root")
            navigateToRoot()
            return
        }
        setCurrentScreen(backStack.last())
    }

    suspend fun <R> navigateToNodeAndAwaitResult(node: NavigationNode<R>, parameters: Any?) : R {
        val oldScreen = _mainContentScreen.value
        if (parameters == null) {
            navigateToNode(node)
        } else {
            navigateToNodeWithParameters(node, parameters)
        }

        //Wait while the user is doing stuff
        while (_mainContentScreen.value.node == node) {
            yield()
        }

        if (oldScreen.node.thisClass != _mainContentScreen.value.node.thisClass
            && _mainContentScreen.value.incomingResult?.resultFrom != node.thisClass) {
            error("User navigated away instead of returning a result. Incoming result: ${_mainContentScreen.value.incomingResult}")
        }

        return _mainContentScreen.value.incomingResult?.result as R ?: error("Result not expected! Got ")

    }

    //This is an interface returned to the HMINavigatorDebugWindow.
    //None of the objects in this interface should ever be modified
    //in normal operation.
    interface NavigatorDebugClient {
        //Don't change this value unless you know what you're doing.
        val mutableMainContentScreen : MutableStateFlow<BackStackRecord<*>>

        val backStack : ArrayDeque<BackStackRecord<*>>
    }

    fun getDebugClient() : NavigatorDebugClient {
        return object : NavigatorDebugClient {
            override val mutableMainContentScreen: MutableStateFlow<BackStackRecord<*>>
                get() = _mainContentScreen
            override val backStack: ArrayDeque<BackStackRecord<*>>
                get() = this@Navigator.backStack
        }
    }
}

interface NavigationNode<Result> {
    val thisClass : Class<out NavigationNode<Result>>
    fun provideMainContent() : @Composable (incomingResult : Navigator.IncomingResult?) -> Unit
}

@ApplicationScope
class NavigationNodeTraverser @Inject constructor(
    private val navigator: Provider<Navigator>,
    @Named(ALL_NODES) private val allNodes : Provider<Set<NavigationNode<*>>>,
    private val logger: Logger
) {

    private fun findNode(node : Class<out NavigationNode<*>>) : NavigationNode<*>? {
        val newNode = allNodes.get().find { it.thisClass == node }
        if (newNode == null) {
            logger.e("NAVIGATOR", "No new node found. Requested ${node.toGenericString()}")
            //selfRegisteredNavigationNodesHolder.checkAllNodesRegistered()
            return null
        }
        return newNode
    }

    fun navigateToNode(node : Class<out NavigationNode<*>>) {
        findNode(node)?.let { newNode ->
            navigator.get().navigateToNode(newNode)
        }
    }

    fun navigateToNodeWithParameters(node : Class<out NavigationNode<*>>, parameters: Any) {
        findNode(node)?.let { newNode ->
            navigator.get().navigateToNodeWithParameters(newNode, parameters)
        }
    }

    fun <R> setResultAndGoBack(node : Class<out NavigationNode<*>>, result : R) {
        setResultAndGoBack(findNode(node) as NavigationNode<R>, result)
    }

    fun <R> setResultAndGoBack(node : NavigationNode<R>, result : R) {
        //Nothing really preventing a bad child from getting a copy of ALL_NODES
        //and setting results on random things.
        navigator.get().setResultForNodeAndGoBack(node, result)
    }

    fun navigateToRoot() {
        navigator.get().navigateToRoot()
    }

    fun goBack() {
        navigator.get().goBack()
    }

    fun consumeIncomingResult() {
        navigator.get().consumeIncomingResult()
    }

    val currentPartitions: StateFlow<Set<String>>
        get() = navigator.get().currentPartitions

    fun setNavigationGate(gate: Navigator.NavigationGate?) {
        navigator.get().setNavigationGate(gate)
    }

    fun evictPartition(partitionName: String): Boolean =
        navigator.get().evictPartition(partitionName)

    fun resolveNode(node: Class<out NavigationNode<*>>): NavigationNode<*>? = findNode(node)

    //Remove all items in the backstack below the most recent one that
    //has the given class. This can be used to implement a sort of task
    //affinity scheme.
    fun <R> cleanupBackStackDescendentsOf(node: Class<out NavigationNode<R>>) {
        navigator.get().cleanupBackStackDescendentsOf(node)
    }

    suspend fun <R> navigateToNodeAndAwaitResult(node: Class<out NavigationNode<*>>, parameters: Any?) : R {
        return findNode(node)!!.let {
            withContext(Dispatchers.Main) {
                navigator.get().navigateToNodeAndAwaitResult(it, parameters) as R
            }
        }
    }

    fun isNodeVisible(node : Class<out NavigationNode<*>>) : Boolean {
        val nodeClass = allNodes.get().find { it.thisClass == node }
        return navigator.get().mainContentScreen.value.node.thisClass == nodeClass
    }
}


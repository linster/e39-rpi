package ca.stefanm.ibus.configuration

import ca.stefanm.ibus.car.desktop.input.griffinPowermate.PowermateSensitivityConfig
import ca.stefanm.ibus.gui.map.guidance.PersistedGuidanceSession
import com.uchuhimo.konf.Config
import com.uchuhimo.konf.ConfigSpec


object HmiVersion : ConfigSpec() {
    val sdHash by optional("<no version set>",
        "sdHash", description = "Git Hash of the e39-rpi OS image")
    val hmiHash by optional("<no version set>",
        "hmiHash", description = "Git Hash of the e39-rpi HMI")
    val fwHash by optional("<no version set>",
        "fwHash", description = "Git Hash of the e39-rpi firmware on pico")
    val mapVersion by optional("<no version set>",
        "mapVersion", description = "The installed map, named like its e39-rpi-maps release " +
                "(map-ottawa-20261113T044215Z); written by the device's map installer (e39maps-mapdb)")
}

object E39Config : ConfigSpec() {

    object CarPlatformConfigSpec : ConfigSpec() {

        fun toCarPlatformConfiguration(config: Config) : CarPlatformConfiguration {
            return object : CarPlatformConfiguration {
                override val machineType get() = config[_machineType]
                override val hasBrowser: Boolean get() = config[_hasBrowser]
                override val iBusInterfaceUri: String get() = config[_iBusInterfaceUri]
                override val displayDriver get() = config[_displayDriver]
                override val pairedPhone get() = config[_pairedPhone]
                override val serialPortReadMode get() = config[_serialPortReadMode]
                override val serialPortWriteMode get() = config[_serialPortWriteMode]
                override val serialPortBaudRate get() = config[_serialPortBaudRate]
                override val iBusConnection get() = config[_iBusConnection]
                override val trackInfoPrinter get() = config[_trackInfoPrinter]
                override val listOfServiceGroupsOnStartup: List<String> = config[_listOfServiceGroupsOnStartup]
            }
        }


        val _machineType by optional(
            CarPlatformConfiguration.MachineType.E39,
            "MachineType",
            "Which product the HMI is built into: E39, VOLVO_P2 or CARDPUTER_ZERO. Chooses the features " +
                    "that need hardware (BMW IBus and screen, PIM). Set by the image (e39-rpi-yocto's E39_PRODUCT)."
        )

        /**
         * The old "running on the Pi" setting (linster/e39-rpi#66), split into
         * [MachineType][_machineType], [WindowManagerConfig.kioskWindows] and others.
         * Only read as the default of kioskWindows, for config files from
         * before the split.
         */
        val _legacyIsPi by optional(false,
            "isPi", description = "Replaced (linster/e39-rpi#66): only the default for KioskWindows in old config files.")

        val _hasBrowser by optional(false,
            "hasBrowser", description = "Does the HMI have its own web browser (OAuth logins, captive portals)?")

        val _iBusInterfaceUri by optional("/dev/ttyUSB0",
            name = "iBusInterfaceUri", description = "Device file for the LIN transceiver"
        )
        val _displayDriver by optional(
            CarPlatformConfiguration.DisplayDriver.MK4,
            "DisplayDriver",
            "Which Nav Computer is installed in the car driving the stock display?")
        val _pairedPhone by optional<CarPlatformConfiguration.PairedPhone?>(
            null,
            "PairedPhone",
            "Which phone is being used for track changing and printing?")
        val _serialPortReadMode by optional(
            CarPlatformConfiguration.SerialPortReadMode.BLOCKING,
            "SerialPortReadMode",
        "Which impl of the IBus reader to use?")
        val _serialPortWriteMode by optional(
            CarPlatformConfiguration.SerialPortWriteMode.NON_BLOCKING,
            "SerialPortWriteMode",
            "Which impl of the IBus writer to use?", )
        val _serialPortBaudRate by optional(
            CarPlatformConfiguration.PicoSerialBaudRate.SERIAL_115200_8N1,
            "SerialPortBaudRate",
            "SERIAL_115200_8N1 or SERIAL_9600_8E1. Depends on bus topology."
        )
        val _iBusConnection by optional(
            CarPlatformConfiguration.IBusConnection.PICO,
            "IBusConnection",
            "PICO (the Pico's UART link) or DIRECT_BUS (a USB IBus interface on the car bus). " +
                    "Not the same as the baud rate: the Pico's car firmware uses 9600 8E1 too."
        )
        val _trackInfoPrinter by optional(
            CarPlatformConfiguration.TrackInfoPrinterType.BMBT,
            "TrackInfoPrinter",
            "Which trackInfoPrinter to use?"
        )
        val _switchVideoToBmwOnHmiStart by optional(true,
            "SwitchVideoToBmwOnHmiStart",
            "On the Pi (talking to the Pico), switch the screen's video input to the BMW picture every time the HMI starts (linster/e39-rpi#56).")

        val _listOfServiceGroupsOnStartup by optional(
            emptyList<String>(),
            "ServiceGroupsOnStartup",
            "List of PlatformServiceGroup names to start on platform start. Empty list is start all."
        )
    }

    object WindowManagerConfig : ConfigSpec() {

        /**
         * Windows that fill the screen, with no title bar, not resizable: the
         * HMI as the machine's only program. Off: ordinary windows, for
         * development on a laptop. Unset (null): the old isPi setting
         * ([isKiosk] resolves it).
         */
        val kioskWindows by optional<Boolean?>(
            null,
            "KioskWindows",
            "Full-screen windows without a title bar (the HMI on its own machine) rather than ordinary windows (development)."
        )

        fun isKiosk(config: Config) : Boolean =
            config[kioskWindows] ?: config[CarPlatformConfigSpec._legacyIsPi]

        val hmiShiftRight by optional(
            false,
            "DEBUG_HMI_SHIFT_RIGHT",
            "Open HMI window shifted to the right. True for debug."
        )

        val hmiWindowSize by optional(
            Pair(400, 234),
            "HmiWindowSize",
            "Size in px of the HMI window"
        )

        val displayProfile by optional(
            "CUSTOM",
            "DisplayProfile",
            "Target display preset: E39, VOLVO_P2, CARDPUTER_ZERO, HDMI_720P, HDMI_1080P, or CUSTOM (uses HmiWindowSize)."
        )

        val devZoom by optional(
            1.0F,
            "DevZoom",
            "Desktop developer window zoom multiplier (e.g. 2.0 opens a 400x234 target as 800x468). Ignored in kiosk mode."
        )

        val hmiWindowOffset by optional(
            Pair(0, 0),
            "HmiWindowOffset",
            "Pixels to offset HMI window from top-left"
        )

        val brightnessCompensation by optional(
            1.0F,
            "brightnessCompensation",
            "Tint HMI to work around failing BMBT."
        )

        val errorScreen by optional(
            false,
            "errorScreen",
            "On a crash, show a dark error screen and restart the HMI, instead of an error dialog " +
                    "(which the knob can't close). Always on on the Pi (isPi)."
        )

        val errorScreenSeconds by optional(
            10,
            "errorScreenSeconds",
            "How long the error screen shows before the HMI restarts."
        )

        val useFakeExternalDisplay by optional(
            false,
            "useFakeExternalDisplay",
            "Simulate external HDMI TV hotplug/output state (for desktop dev and UI tests; #150)."
        )

        val useFakePower by optional(
            false,
            "useFakePower",
            "Intercept poweroff/reboot/restartHmi requests in FakeSystemPowerController (for desktop dev and UI tests; #143)."
        )

        val useFakeBattery by optional(
            false,
            "useFakeBattery",
            "Simulate battery telemetry in FakeBatteryRepository (for desktop dev and UI tests; #128, #151)."
        )

        val useFakeRadioPower by optional(
            false,
            "useFakeRadioPower",
            "Simulate Wi-Fi/Bluetooth radio power & Airplane Mode in FakeRadioPowerRepository (for desktop dev and UI tests; #149)."
        )

        val useFakeClock by optional(
            false,
            "useFakeClock",
            "Simulate system clock & hardware RTC status in FakeClockSettingsRepository (for desktop dev and UI tests; #152)."
        )

        val useFakeUsbMode by optional(
            false,
            "useFakeUsbMode",
            "Simulate CardputerZero USB Host / Gadget mode switching in FakeUsbModeRepository (for desktop dev and UI tests; #144)."
        )

        val useFakeExpansionPorts by optional(
            false,
            "useFakeExpansionPorts",
            "Simulate CardputerZero Grove/EXT 5V expansion port switches in FakeExpansionPortsRepository (for desktop dev and UI tests; #148)."
        )
    }

    object LoadingWindowConfig : ConfigSpec() {

        val autoLaunchHmi by optional(
            false,
            "AutoLaunchHmi",
            "Should Open HMI automatically from loading window?"
        )

        val autoLaunchHmiDelay by optional(
            800,
            "AutoLaunchHmiDelayMs",
            "How long to delay launching the hmi?"
        )

        val autoLaunchPlatformOnOpen by optional(
            true,
            "AutoLaunchCarPlatformOnOpen",
            "Do we start the platform on opening the loading window?"
        )

        val hideMenuBehindLoading by optional(
            false,
            "HideMenuBehindLoading",
            "Instead of drawing the config menubar, hide it behind a string"
        )

        val hiddenMenuString by optional(
            "Loading...",
            "hiddenMenuLoadingString",
            "The string to use when hiding the loading menu."
        )

        val useDesktopBackground by optional(
            false,
            "UseDesktopBackground",
            "In kiosk mode (real device), show the system desktop splash image in the loading window instead of the BMW navigation splash."
        )

        val desktopBackgroundPath by optional(
            "/usr/share/e39rpi/splash.png",
            "DesktopBackgroundPath",
            "Path to the desktop background image used when UseDesktopBackground is true in kiosk mode."
        )

        //Auto-launch platform on open?
        //Hide Menu?
    }

    /** Calendars, events, to-dos: the PIM bridge (e39-rpi-pim, Akonadi). */
    object PimConfig : ConfigSpec() {
        /** The PIM bridge's gRPC API. */
        object Backend : ConfigSpec() {
            val host by optional(
                "localhost",
                "host",
                "Host of the PIM bridge's gRPC API. localhost: the bridge's container on the Pi, " +
                        "or e39-rpi-pim's scripts/run-dev.sh on the laptop."
            )
            val port by optional(
                50052,
                "port",
                "Port of the PIM bridge's gRPC API."
            )
        }

        /**
         * Logging in to an account (Google) on a phone: the HMI shows a QR
         * code for a small page it serves on the car's network, and the
         * phone sends Google's last address back through it.
         */
        object LoginRelay : ConfigSpec() {
            val host by optional(
                "",
                "host",
                "The address the phone uses to reach the HMI (in the QR code). Empty: this computer's Wi-Fi/LAN address."
            )
            val port by optional(
                8095,
                "port",
                "Port of the login page for phones. 0: any free port."
            )
        }

        /** The accounts screen (calendars, contacts, mail). */
        object Accounts : ConfigSpec() {
            val useFakeData by optional(
                false,
                "useFakeData",
                "Show sample accounts instead of the PIM bridge's (for working on the screens). Takes effect after a restart."
            )
        }

        /** The contacts app and caller names. */
        object Contacts : ConfigSpec() {
            val useFakeData by optional(
                false,
                "useFakeData",
                "Show sample contacts instead of the PIM bridge's (for working on the screens). Takes effect after a restart."
            )
        }

        /** The mail app and new-mail notifications. */
        object Mail : ConfigSpec() {
            val useFakeData by optional(
                false,
                "useFakeData",
                "Show sample mail instead of the PIM bridge's (for working on the screens). Takes effect after a restart."
            )
            val quickReplies by optional(
                listOf(
                    "I'm driving, I'll reply later.",
                    "On my way.",
                    "Running late, sorry.",
                    "Yes.",
                    "No.",
                    "Thanks!",
                ),
                "quickReplies",
                "Canned replies offered when answering mail in the car."
            )
            val notificationsEnabled by optional(
                true,
                "notificationsEnabled",
                "Show a notification for new mail (needs the Pim platform service group)."
            )
            val sentNotificationsEnabled by optional(
                true,
                "sentNotificationsEnabled",
                "Show a notification when a message was sent or couldn't be sent."
            )
            val mutedAccountIds by optional(
                emptyList<String>(),
                "mutedAccountIds",
                "Accounts (bridge account IDs) whose new mail doesn't notify."
            )
            val mutedFolderIds by optional(
                emptyList<String>(),
                "mutedFolderIds",
                "Folders (bridge folder IDs) whose new mail doesn't notify."
            )
        }
    }

    object MapConfig : ConfigSpec() {

        val showDebugInfoOnTiles by optional(
            false,
            "showDebugInfoOnTiles",
            "Should each mapTile have its osm x, y, zoom printed on it in the UI?"
        )

        val defaultMapCenter by optional(
            Pair(45.3154699,-75.9194058),
            "defaultMapCenter",
            "default LatLng to open all maps at. Default is in Kanata, ON, Canada."
        )

        val followGpsByDefault by optional(
            false,
            "followGpsByDefault",
            "Should the map follow the GPS when the HMI starts? A pan stops following; " +
                    "\"Re-center map on current location\" starts it again."
        )

        /** Where the map's raster tiles come from. */
        enum class TileSource {
            /** tile.openstreetmap.org, directly. */
            OPENSTREETMAP,
            /** The maps backend's /tiles (its cache, else OSM; works offline for cached tiles). */
            MAPS_BACKEND
        }

        val tileSource by optional(
            TileSource.OPENSTREETMAP,
            "tileSource",
            "Where map tiles are downloaded from: OPENSTREETMAP or MAPS_BACKEND " +
                    "(http://<Backend.host>:<Backend.httpPort>/tiles/...)."
        )

        /** The maps backend (e39-rpi-maps) gRPC API: POIs, routes. */
        object Backend : ConfigSpec() {
            val host by optional(
                "localhost",
                "host",
                "Host of the maps backend's gRPC API. localhost: the backend on the Pi, " +
                        "or on the laptop QEMU's port forward / a local run_grpc_server."
            )
            val port by optional(
                50051,
                "port",
                "Port of the maps backend's gRPC API."
            )
            val httpPort by optional(
                8080,
                "httpPort",
                "Port of the maps backend's web server (map tiles)."
            )
        }

        /** Addresses to positions (#59): the maps backend's GeocodeService, or sample places. */
        object Geocode : ConfigSpec() {
            val useFakeData by optional(
                false,
                "useFakeData",
                "Look addresses up in a few sample places instead of the maps backend (for working on the screens). Takes effect after a restart."
            )
        }

        object GuidanceService : ConfigSpec() {
            val hereMapsApiToken by optional(
                "",
                "HereMapsApiToken",
                "API Token for HERE Maps Guidance service."
            )
        }
    }

    object GpsConfig : ConfigSpec() {
        val gpsdHost by optional(
            "localhost",
            "gpsdHost",
            "Where gpsd listens (GpsdService). The Pi's image runs it on localhost."
        )
        val gpsdPort by optional(
            2947,
            "gpsdPort",
            "gpsd's port (its default is 2947)."
        )
        val staleAfterSeconds by optional(
            5,
            "staleAfterSeconds",
            "A fix older than this (no new position from gpsd) is stale: the last known position, not the current one."
        )
    }

    object GuidanceConfig : ConfigSpec() {
        val currentSession by optional(PersistedGuidanceSession.DEFAULT,
            "guidanceSession",
            "The current guidance session"
        )

        val replayableSessions by optional(listOf<PersistedGuidanceSession>(),
            "replayableSessions",
            "Navigation routes that are stored and can be replayed for offline use"
        )

        val notificationInstructionConsumerIsEnabled by optional(
            true,
            "notificationInstructionConsumerIsEnabled",
            "Whether to show notifications of guidance instructins?"
        )

        enum class SidePanelInstructionEnablementState { NEVER, ONLY_OVER_MAP, ALWAYS}
        val sidePanelScreenInstructionConsumerIsEnabled by optional(
            SidePanelInstructionEnablementState.ONLY_OVER_MAP,
            "sidePanelScreenInstructionConsumerIsEnabled"
        )
    }

    object MatrixMostRecentlyUsedConfig : ConfigSpec() {
        val mostRecentRoomId by optional<String?>(null, "mostRecentRoomId")
        val mostRecentRoomAccountId by optional<String?>(null, "mostRecentRoomAccountId")
        val mostRecentDmId by optional<String?>(null, "mostRecentDmId")
        val mostRecentDmAccountId by optional<String?>(null, "mostRecentDmAccountId")
    }

    object GriffinPowermateSensitivity : ConfigSpec() {
        val normalSkip by optional<Int>(PowermateSensitivityConfig.DefaultSkip, "normalSkip")
        val mapSkip by optional<Int>(PowermateSensitivityConfig.DefaultSkip, "mapSkip")
    }

    object AudioConfig : ConfigSpec() {
        // ca.stefanm.ibus.lib.audio.BluetoothAudioRole: "sink" (phones play
        // to the device: the E39) or "source" (the device plays to a
        // Bluetooth speaker). Applied at start-up by BluetoothAudioRoleService.
        val bluetoothRole by optional("sink", "bluetoothRole", "Bluetooth audio role: sink or source")

        val useFakeData by optional(
            false,
            "useFakeData",
            "Simulate PipeWire audio outputs & volume in FakeAudioOutputsRepository (for desktop dev and UI tests; #146)."
        )
    }

    /** Hardware PWM backlight & idle screen timeout settings (CardputerZero; #145). */
    object BacklightConfig : ConfigSpec() {
        val brightnessPercent by optional(
            75,
            "brightnessPercent",
            "Preferred hardware backlight brightness (5..100%)."
        )
        val screenTimeoutSeconds by optional(
            60,
            "screenTimeoutSeconds",
            "Idle screen timeout in seconds (0 = Never)."
        )
        val keepScreenOnDuringMedia by optional(
            true,
            "keepScreenOnDuringMedia",
            "Keep screen awake during active video playback or slideshows."
        )
        val useFakeData by optional(
            false,
            "useFakeData",
            "Simulate hardware backlight in FakeBacklightRepository (for desktop dev and UI tests; #145)."
        )
    }

    /** Music Player Daemon (MPD) settings for the Music Player app and MPD platform services. */
    object MpdConfig : ConfigSpec() {
        val host by optional(
            "localhost",
            "host",
            "Host where MPD listens. localhost: the Pi's daemon or QEMU's forwarded port 6600."
        )
        val port by optional(
            6600,
            "port",
            "Port where MPD listens (default 6600)."
        )
        val password by optional(
            "",
            "password",
            "Optional MPD password (empty if MPD has no password configured)."
        )
        val useFakeData by optional(
            false,
            "useFakeData",
            "Show sample music data instead of talking to MPD (for working on screens / UI tests). Takes effect after a restart."
        )
    }

    /**
     * Configurable physical-keyboard navigation bindings for CardputerZero (#147).
     * Active only when `MachineType.hasPhysicalKeyboard` is true and no on-screen
     * keyboard is open (`!ModalMenuService.isKeyboardShowing`).
     */
    object CardputerKeyboardConfig : ConfigSpec() {
        val knobLeftKey by optional(
            "1",
            "knobLeftKey",
            "Key mapped to Knob Left when no keyboard is open (default '1'; 'NONE' to disable)."
        )
        val prevTrackKey by optional(
            "2",
            "prevTrackKey",
            "Key mapped to Previous Track when no keyboard is open (default '2'; 'NONE' to disable)."
        )
        val nextTrackKey by optional(
            "3",
            "nextTrackKey",
            "Key mapped to Next Track when no keyboard is open (default '3'; 'NONE' to disable)."
        )
        val knobPressKey by optional(
            "9",
            "knobPressKey",
            "Key mapped to Knob Click/Press when no keyboard is open (default '9'; 'NONE' to disable)."
        )
        val knobRightKey by optional(
            "0",
            "knobRightKey",
            "Key mapped to Knob Right when no keyboard is open (default '0'; 'NONE' to disable)."
        )
        val menuKey by optional(
            "ESCAPE",
            "menuKey",
            "Key mapped to Menu/Back when no keyboard is open (default 'ESCAPE'; 'NONE' to disable)."
        )
        val arrowNavigationEnabled by optional(
            true,
            "arrowNavigationEnabled",
            "Also map Arrow keys and Enter to knob turns/clicks when no keyboard is open."
        )
    }

    /**
     * CardputerZero on-demand PIM / Maps backend mutual-exclusion settings & status chips (e39-rpi-yocto#59).
     */
    object OnDemandBackendsConfig : ConfigSpec() {
        val enabled by optional(
            true,
            "enabled",
            "Automatically pause/resume PIM and Maps backends on demand on 512 MB handhelds."
        )
        val showPimStatusChip by optional(
            false,
            "showPimStatusChip",
            "Show the PIM backend status chip (running/paused) in the bottom bar."
        )
        val showMapsStatusChip by optional(
            false,
            "showMapsStatusChip",
            "Show the Maps backend status chip (running/paused) in the bottom bar."
        )
    }

    /**
     * Out-of-Box Experience (OOBE) first-boot setup wizard state (linster/e39-rpi#192).
     */
    object OobeConfig : ConfigSpec() {
        val completed by optional(
            false,
            "completed",
            "Whether the Out-of-Box Experience (OOBE) setup wizard has been completed."
        )
    }

    /** Environment Canada Weather app settings (#171, #173, #174). */
    object WeatherConfig : ConfigSpec() {
        val useFakeData by optional(
            false,
            "useFakeData",
            "Use FakeWeatherRepository instead of live api.weather.gc.ca (for desktop dev and UI tests; #171)."
        )
        val defaultSiteId by optional(
            "on-118",
            "defaultSiteId",
            "Default Environment Canada citypage site identifier (e.g. on-118 for Ottawa)."
        )
        val followGpsDefault by optional(
            false,
            "followGpsDefault",
            "Automatically select the Environment Canada weather station nearest to the current GPS fix (#173)."
        )
        val savedCitiesJson by optional(
            "",
            "savedCitiesJson",
            "JSON-serialized ordered list of saved Environment Canada cities for the Weather app (#173)."
        )
        val refreshIntervalMinutes by optional(
            15,
            "refreshIntervalMinutes",
            "Minimum minutes between automatic live API fetches per city."
        )
    }

    /** Matrix-backed Dripfeed Newsreader standalone HMI app settings (#202). */
    object NewsreaderConfig : ConfigSpec() {
        enum class PdfLayout(val wireValue: String, val displayLabel: String) {
            COMPACT("compact", "Compact (A5)"),
            STANDARD("standard", "Standard (Letter)"),
        }

        val matrixAccountId by optional(
            "",
            "matrixAccountId",
            "MatrixAccountId hosting Dripfeed news rooms (blank = auto-pick primary logged-in Matrix account)."
        )
        val roomIds by optional(
            emptyList<String>(),
            "roomIds",
            "Explicit Matrix room IDs to include in Newsreader (empty = auto-detect rooms containing Dripfeed cards)."
        )
        val pdfLayout by optional(
            PdfLayout.COMPACT,
            "pdfLayout",
            "Default page layout requested when opening or prefetching Dripfeed PDFs (COMPACT A5 or STANDARD)."
        )
        val includeHnCommentsInPdf by optional(
            false,
            "includeHnCommentsInPdf",
            "Include Hacker News comment threads when generating or prefetching article PDFs."
        )
        val prefetchPdfsOnWifi by optional(
            true,
            "prefetchPdfsOnWifi",
            "Automatically warm Trixnity's OkioMediaStore with pre-uploaded mxc:// article PDFs on Wi-Fi (#208)."
        )
        val autoMarkDoneOnDetailsView by optional(
            false,
            "autoMarkDoneOnDetailsView",
            "Automatically mark an article as done (✅) after viewing it on DripFeedCardDetailsScreen."
        )
        val useFakeData by optional(
            false,
            "useFakeData",
            "Use FakeMatrixNewsreaderRepository instead of live Matrix rooms (for desktop dev and headless uitest; #206)."
        )
    }

    /** NetworkManager Edit Connection settings (#166). */
    object NetworkConfig : ConfigSpec() {
        val useFakeData by optional(
            false,
            "useFakeData",
            "Use FakeNetworkConnectionsRepository instead of live NetworkManager D-Bus (for desktop dev and headless uitest; #166)."
        )
    }

    /** Automatic photo-frame / screensaver slideshow settings (#200). */
    object SlideshowConfig : ConfigSpec() {
        val rootFolders by optional(
            listOf("/home/hmi/media"),
            "rootFolders",
            "Configured root folder path(s) scanned for automatic slideshow / photo-frame mode (#200)."
        )
        val recursive by optional(
            true,
            "recursive",
            "Recursively scan subdirectories beneath configured slideshow root folders."
        )
        val slideDurationSeconds by optional(
            10,
            "slideDurationSeconds",
            "Seconds each slide is displayed before auto-advancing."
        )
        val sortMode by optional(
            "SHUFFLE",
            "sortMode",
            "Slide order mode: SHUFFLE, ALPHABETIC, ALPHABETIC_INV, MODIFIED_DATE, MODIFIED_DATE_INV, DATE_TAKEN, DATE_TAKEN_INV, NO_SORT."
        )
        val mediaFilter by optional(
            "IMAGES_ONLY",
            "mediaFilter",
            "Media filter for automatic slideshow: IMAGES_ONLY or IMAGES_AND_VIDEO."
        )
        val triggerMode by optional(
            "MANUAL",
            "triggerMode",
            "Automatic trigger: MANUAL, AUTO_START_ON_LAUNCH, IDLE_SCREENSAVER, or AUTO_START_AND_IDLE."
        )
        val idleTimeoutMinutes by optional(
            5,
            "idleTimeoutMinutes",
            "Minutes of inactivity before launching the screensaver slideshow."
        )
        val rescanIntervalSeconds by optional(
            60,
            "rescanIntervalSeconds",
            "Periodic folder rescan interval (seconds) to pick up newly mounted/unmounted NAS media."
        )
        val showClockOverlay by optional(
            true,
            "showClockOverlay",
            "Show subtle clock & date overlay in a corner during photo-frame slideshow."
        )
        val showWeatherOverlay by optional(
            true,
            "showWeatherOverlay",
            "Show subtle favourite-city weather overlay in a corner during photo-frame slideshow."
        )
        val showFilenameOverlay by optional(
            false,
            "showFilenameOverlay",
            "Show subtle filename & slide counter overlay during photo-frame slideshow."
        )
        val keepScreenAwake by optional(
            true,
            "keepScreenAwake",
            "Acquire ScreenBlankInhibitor.Slideshow to keep the screen awake while photo-frame slideshow runs."
        )
    }

    /** Photo Booth camera app settings (#231). */
    object PhotoBoothConfig : ConfigSpec() {
        val useFakeData by optional(
            false,
            "useFakeData",
            "Use FakeCameraRepository emitting synthetic preview frames instead of a live V4L2 camera (#231)."
        )
        val saveDirectory by optional(
            "",
            "saveDirectory",
            "Directory where captured Photo Booth JPEGs are saved (empty = ~/Pictures/PhotoBooth)."
        )
        val preferredDevicePath by optional(
            "",
            "preferredDevicePath",
            "Preferred V4L2 camera device path (e.g. /dev/video0; empty = auto-select first capture camera)."
        )
        val countdownSeconds by optional(
            0,
            "countdownSeconds",
            "Shutter countdown timer in seconds (0 = instant, 3, 5, or 10)."
        )
        val burstCount by optional(
            1,
            "burstCount",
            "Number of photos per shutter press (1 = single shot, 3 or 4 = photo-booth burst)."
        )
        val mirrorPreview by optional(
            false,
            "mirrorPreview",
            "Horizontally mirror the live camera preview (selfie mode)."
        )
    }

    /** Shared Immich photo backup settings used by Photo Booth (#232) and File Manager (#233). */
    object ImmichConfig : ConfigSpec() {
        val useFakeData by optional(
            false,
            "useFakeData",
            "Use FakeImmichClient instead of making live HTTP calls to an Immich server (#232)."
        )
        val serverUrl by optional(
            "",
            "serverUrl",
            "Immich server base URL (e.g. http://homeserver:2283 or https://photos.example.com)."
        )
        val apiKey by optional(
            "",
            "apiKey",
            "Immich API key sent via the x-api-key HTTP header. Required scopes: asset.read, asset.view " +
                "(thumbnails & /video/playback), asset.download (fallback to /original for non-transcoded videos), " +
                "album.read; plus asset.upload, album.create, album.update for uploads."
        )
        val deviceId by optional(
            "e39-rpi-photobooth",
            "deviceId",
            "Device identifier recorded on uploaded Immich assets."
        )
        val autoUploadPhotoBooth by optional(
            false,
            "autoUploadPhotoBooth",
            "Automatically upload kept Photo Booth captures to Immich in the background."
        )
        val defaultAlbumName by optional(
            "",
            "defaultAlbumName",
            "Optional Immich album name to add Photo Booth uploads to (empty = no album)."
        )
        val videoStreamBufferKb by optional(
            0,
            "videoStreamBufferKb",
            "Loopback proxy stream copy buffer in KiB (0 = auto by MachineType: 16 KiB on CARDPUTER_ZERO, 64 KiB on other machines; #285)."
        )
        val videoProxyMaxConcurrentStreams by optional(
            0,
            "videoProxyMaxConcurrentStreams",
            "Max concurrent upstream HTTP streams served by the Immich video loopback proxy (0 = auto by MachineType: 2 on CARDPUTER_ZERO, 4 on others; #285)."
        )
        val maxCachedThumbnails by optional(
            0,
            "maxCachedThumbnails",
            "Max decoded Immich grid thumbnails kept in RAM (0 = auto by MachineType: 24 on CARDPUTER_ZERO, 72 on others; #285)."
        )
        val maxCachedPreviews by optional(
            0,
            "maxCachedPreviews",
            "Max decoded Immich full-size previews kept in RAM (0 = auto by MachineType: 2 on CARDPUTER_ZERO, 10 on others; #285)."
        )
    }

    /** HMI lock settings for screens displaying personal data (#70). */
    object SecurityConfig : ConfigSpec() {
        val lockEnabled by optional(
            false,
            "lockEnabled",
            "Require unlocking before viewing sensitive screens (PIM, Matrix chat, POIs/saved places, guidance)."
        )
        val unlockOnCarUnlock by optional(
            false,
            "unlockOnCarUnlock",
            "On BMW (E39), unlock the HMI when the General Module reports a car door unlock."
        )
        val pinSalt by optional(
            "",
            "pinSalt",
            "Base64-encoded random salt for the PBKDF2 PIN hash."
        )
        val pinHash by optional(
            "",
            "pinHash",
            "Base64-encoded PBKDF2-HMAC-SHA256 hash of the configured PIN (never plaintext)."
        )
        val skipLockCheck by optional(
            false,
            "skipLockCheck",
            "Bypass LockCheckScreen and sensitive-screen gating (used by non-security UI tests)."
        )
    }

    /** Surface RT thin-client screen blanking policy (battery/AC timeouts & AC keep-awake time windows). */
    object SurfaceRtBlankingConfig : ConfigSpec() {
        val activeBrightnessPct by optional(
            85,
            "activeBrightnessPct",
            "Active Surface RT backlight percentage (10..100)."
        )
        val dimBrightnessPct by optional(
            18,
            "dimBrightnessPct",
            "Dimmed Surface RT backlight percentage (5..50)."
        )
        val batteryDimAfterSec by optional(
            120,
            "batteryDimAfterSec",
            "Seconds of idle before dimming on battery (0 = Never)."
        )
        val batteryBlankAfterSec by optional(
            300,
            "batteryBlankAfterSec",
            "Seconds of idle before blanking on battery (0 = Never)."
        )
        val acDimAfterSec by optional(
            300,
            "acDimAfterSec",
            "Seconds of idle before dimming on AC outside keep-awake windows (0 = Never)."
        )
        val acBlankAfterSec by optional(
            600,
            "acBlankAfterSec",
            "Seconds of idle before blanking on AC outside keep-awake windows (0 = Never)."
        )
        val acAlwaysOn by optional(
            false,
            "acAlwaysOn",
            "When true, never dim or blank on AC power regardless of schedule (burn-in risk)."
        )
        val acKeepAwakeWindowsJson by optional(
            "",
            "acKeepAwakeWindowsJson",
            "JSON-serialized AC keep-awake time windows (blank = default Breakfast/Lunch/Dinner schedule)."
        )
    }
}
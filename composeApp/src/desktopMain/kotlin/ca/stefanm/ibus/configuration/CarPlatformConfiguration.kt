package ca.stefanm.ibus.configuration


interface CarPlatformConfiguration {
    /**
     * Which product the HMI is built into (linster/e39-rpi-yocto#11), and so
     * which hardware and features it has. Not where it runs: a development
     * laptop runs any machine type (its windows: WindowManagerConfig.kioskWindows).
     */
    val machineType : MachineType

    enum class PhysicalKeyboardSupport {
        /** No physical keyboard (rotary knob / touch only). */
        NONE,
        /** Permanently built-in physical keyboard (CardputerZero's 46-key TCA8418 matrix). */
        BUILT_IN,
        /** Detachable physical keyboard (Surface RT Type Cover / Touch Cover; #280). */
        DETACHABLE,
    }

    enum class MachineType(
        /** The BMW side: IBus (through the Pico or a USB interface) and the BMBT screen. */
        val hasBmwIBus : Boolean,
        /** The PIM bridge: calendar, mail, contacts, accounts. */
        val hasPim : Boolean,
        /** External HDMI TV output (CardputerZero switches between built-in LCD and HDMI TV). */
        val hasExternalHdmiOutput : Boolean = false,
        /** Dedicated Power Menu in Settings (battery-powered handhelds without car ignition). */
        val hasPowerMenu : Boolean = false,
        /** Rechargeable battery monitored via /sys/class/power_supply (#128, #151). */
        val hasBattery : Boolean = false,
        /** Physical keyboard support: none, built-in (CardputerZero), or detachable (Surface RT Type Cover; #280). */
        val physicalKeyboardSupport : PhysicalKeyboardSupport = PhysicalKeyboardSupport.NONE,
        /** Real PWM hardware backlight (`/sys/class/backlight/<dev>`) & idle screen timeout (#145). */
        val hasHardwareBacklight : Boolean = false,
        /** Wi-Fi / Bluetooth radio power & Airplane Mode screen on NetworkSetupMenu (#149). */
        val hasRadioPowerControls : Boolean = false,
        /** USB-C Host / Device (Gadget) mode switching (CardputerZero OTG; #144). */
        val hasUsbModeSwitch : Boolean = false,
        /** Grove & 14-pin EXT expansion header 5V/mux toggles (CardputerZero m5ioe1; #148). */
        val hasExpansionPortPower : Boolean = false,
        /** On-demand mutual-exclusion lifecycle for heavy PIM & Maps backends on 512 MB RAM (e39-rpi-yocto#59). */
        val hasOnDemandBackends : Boolean = false,
        /** Surface RT thin-client screen blanking policy (battery/AC timeouts & AC keep-awake schedules). */
        val hasScreenBlankingPolicy : Boolean = false,
        /** Constrained-RAM target (e.g. 512 MB CardputerZero) that uses tighter media stream & cache buffers (#285). */
        val isLowMemoryDevice : Boolean = false,
        /** Local Wi-Fi setup step in OOBE (false on RDP thin clients such as Surface RT; #275). */
        val hasWifiSetup : Boolean = true,
    ) {
        /** The BMW E39 head unit. */
        E39(
            hasBmwIBus = true,
            hasPim = true,
            hasExternalHdmiOutput = false,
            hasPowerMenu = false,
            hasBattery = false,
            physicalKeyboardSupport = PhysicalKeyboardSupport.NONE,
            hasHardwareBacklight = false,
            hasRadioPowerControls = false,
            hasUsbModeSwitch = false,
            hasExpansionPortPower = false,
            hasOnDemandBackends = false,
            isLowMemoryDevice = false,
            hasWifiSetup = true,
        ),
        /** A Volvo P2: Waveshare 4" DSI LCD, a GPIO knob, Bluetooth audio to a speaker. */
        VOLVO_P2(
            hasBmwIBus = false,
            hasPim = true,
            hasExternalHdmiOutput = false,
            hasPowerMenu = false,
            hasBattery = false,
            physicalKeyboardSupport = PhysicalKeyboardSupport.NONE,
            hasHardwareBacklight = false,
            hasRadioPowerControls = false,
            hasUsbModeSwitch = false,
            hasExpansionPortPower = false,
            hasOnDemandBackends = false,
            isLowMemoryDevice = false,
            hasWifiSetup = true,
        ),
        /** M5Stack CardputerZero: 512 MB, a keyboard, HDMI when plugged in; PIM & Maps run on demand. */
        CARDPUTER_ZERO(
            hasBmwIBus = false,
            hasPim = true,
            hasExternalHdmiOutput = true,
            hasPowerMenu = true,
            hasBattery = true,
            physicalKeyboardSupport = PhysicalKeyboardSupport.BUILT_IN,
            hasHardwareBacklight = true,
            hasRadioPowerControls = true,
            hasUsbModeSwitch = true,
            hasExpansionPortPower = true,
            hasOnDemandBackends = true,
            isLowMemoryDevice = true,
            hasWifiSetup = true,
        ),
        /** Microsoft Surface RT thin client: 1366×768 RDP display, detachable Type Cover, PowerMate, bridged battery & PIM. */
        SURFACE_RT(
            hasBmwIBus = false,
            hasPim = true,
            hasExternalHdmiOutput = false,
            hasPowerMenu = true,
            hasBattery = true,
            physicalKeyboardSupport = PhysicalKeyboardSupport.DETACHABLE,
            hasHardwareBacklight = false,
            hasRadioPowerControls = false,
            hasUsbModeSwitch = false,
            hasExpansionPortPower = false,
            hasOnDemandBackends = false,
            hasScreenBlankingPolicy = true,
            isLowMemoryDevice = false,
            hasWifiSetup = false,
        );

        /** True on machines that support a physical keyboard (either built-in or detachable). */
        val hasPhysicalKeyboard : Boolean
            get() = physicalKeyboardSupport != PhysicalKeyboardSupport.NONE

        /** True only on machines whose physical keyboard is permanently built in (CardputerZero). */
        val hasBuiltInPhysicalKeyboard : Boolean
            get() = physicalKeyboardSupport == PhysicalKeyboardSupport.BUILT_IN

        /** True on machines whose physical keyboard is detachable (Surface RT Type Cover; #280). */
        val hasDetachablePhysicalKeyboard : Boolean
            get() = physicalKeyboardSupport == PhysicalKeyboardSupport.DETACHABLE

        /**
         * Service groups (car/platform/ServiceGroups.kt) for hardware this
         * machine type doesn't have: never started, also when
         * ServiceGroupsOnStartup lists them or is empty ("all").
         */
        val unavailableServiceGroups : Set<String>
            get() = buildSet {
                if (!hasBmwIBus) {
                    addAll(listOf("SerialInterface", "SerialInterfaceDebug", "PicoToPiParsers",
                        "TelephoneControlSimulation", "TvModuleAnnounceSim"))
                }
                if (!hasPim) {
                    add("Pim")
                }
                if (!hasBattery) {
                    add("Battery")
                }
                if (!hasHardwareBacklight) {
                    add("Backlight")
                }
            }
    }

    /**
     * A Pico sits between the Pi and the car (and switches the BMBT's video
     * input): an E39 whose serial port goes to the Pico.
     */
    val hasPico : Boolean
        get() = machineType.hasBmwIBus && iBusConnection == IBusConnection.PICO

    /**
     * The HMI has its own web browser (for OAuth logins and Wi-Fi captive
     * portals). A machine may ship without it, and a laptop may use it
     * instead of the desktop's browser.
     */
    val hasBrowser : Boolean
    val iBusInterfaceUri : String
    val displayDriver : DisplayDriver

    enum class DisplayDriver { TV_MODULE, MK4 }

    val pairedPhone : PairedPhone?

    data class PairedPhone(
        val friendlyName : String,
        val macAddress : List<Int>
    )

    fun toDebugString() : String {
        return "DeviceConfiguration(" +
                "machineType: $machineType," +
                "hasBrowser: $hasBrowser," +
                "iBusInterfaceUri: $iBusInterfaceUri," +
                "baudRate: $serialPortBaudRate, " +
                "iBusConnection: $iBusConnection, " +
                "displayDriver: $displayDriver," +
                "pairedPhone : $pairedPhone"
    }

    enum class SerialPortReadMode { NON_BLOCKING, BLOCKING }
    enum class SerialPortWriteMode { NON_BLOCKING, BLOCKING }

    val serialPortReadMode : SerialPortReadMode
    val serialPortWriteMode : SerialPortWriteMode

    //TODO expose 8N1, 8E1, and baudrate here.

    enum class PicoSerialBaudRate{
        SERIAL_115200_8N1,
        SERIAL_9600_8E1
    }
    val serialPortBaudRate : PicoSerialBaudRate

    /**
     * What the serial port ([iBusInterfaceUri]) is connected to. Not derivable from the baud rate:
     * the Pico's CAR_WITH_PI firmware talks to the Pi at 9600 8E1, the same as the car bus.
     */
    enum class IBusConnection {
        /** The Pico's UART link (point to point): the Pico forwards to and from the car bus. */
        PICO,
        /** The car's I/K-bus itself, through a USB IBus interface: the Pi is one of several talkers. */
        DIRECT_BUS
    }
    val iBusConnection : IBusConnection get() = IBusConnection.PICO

    enum class TrackInfoPrinterType { BMBT, CLI } //Do we stub out track info printing to the cli?

    val trackInfoPrinter : TrackInfoPrinterType

    /** Empty list means start all service groups */
    val listOfServiceGroupsOnStartup : List<String>
}

class LaptopDeviceConfiguration : CarPlatformConfiguration {
    override val machineType = CarPlatformConfiguration.MachineType.E39
    override val hasBrowser = false
//    override val iBusInterfaceUri = "/dev/ttyS5"
    override val iBusInterfaceUri = "/dev/ttyUSB0"
    override val displayDriver = CarPlatformConfiguration.DisplayDriver.TV_MODULE

    override val pairedPhone = CarPlatformConfiguration.PairedPhone(
        friendlyName = "Stefan's Pixel 2",
        macAddress = listOf(0x40, 0x4E, 0x36, 0xB9, 0x47, 0x3E)
    )

    override fun toString() = toDebugString()


    override val serialPortReadMode = CarPlatformConfiguration.SerialPortReadMode.BLOCKING
    override val serialPortWriteMode = CarPlatformConfiguration.SerialPortWriteMode.NON_BLOCKING

    override val serialPortBaudRate = CarPlatformConfiguration.PicoSerialBaudRate.SERIAL_115200_8N1

    override val trackInfoPrinter = CarPlatformConfiguration.TrackInfoPrinterType.CLI

    override val listOfServiceGroupsOnStartup: List<String> = emptyList()
}
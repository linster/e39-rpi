package ca.stefanm.ibus.car.platform

import ca.stefanm.ibus.annotations.services.PlatformServiceGroup
import ca.stefanm.ibus.car.di.ConfiguredCarComponent
import kotlin.reflect.KClass

data class DiscoveredPlatformServiceGroup(
    val name: String,
    val description: String
)

data class DiscoveredServiceInfo(
    val name: String,
    val description: String,
    val implementingClass: KClass<*>,
    val accessor: ConfiguredCarComponent.() -> Service
)

@PlatformServiceGroup(
    name = "Bluetooth",
    description = "Monolithic Bluetooth Service"
)
annotation class BluetoothServiceGroup

@PlatformServiceGroup(
    name = "CliPrinters",
    description = "Services that print debug info to stdout."
)
annotation class CliPrinterServiceGroup

@PlatformServiceGroup(
    name = "SerialInterface",
    description = "Services that interact with the (USB Modbmw) LIN transceiver"
)
annotation class SerialInterfaceServiceGroup

@PlatformServiceGroup(
    name = "SerialInterfaceDebug",
    description = "Services at attach to SerialInterfaceServiceGroup services to provide debug information"
)
annotation class SerialInterfaceServiceDebugGroup

@PlatformServiceGroup(
    name = "Peripherals",
    description = "Various peripherals for RPI Case",
)
annotation class PeripheralsServiceGroup

@PlatformServiceGroup(
    name = "PeripheralsGen2",
    description = "Peripherals for 2nd gen hardware"
)
annotation class Peripherals2ServiceGroup

@PlatformServiceGroup(
    name = "TelephoneControlSimulation",
    description = "Simulate BMW Telephone Control Unit? May conflict with pre-installed " +
            "telephone computer."
)
annotation class TelephoneControlSimulationServiceGroup

@PlatformServiceGroup(
    name = "Empty Group",
    description = "Enable this group and disable all others if for some reason you don't want any services to run."
)
annotation class EmptyServiceGroup

@PlatformServiceGroup(
    name = "TvModuleAnnounceSim",
    description = "Simulate the Announce Req/Resp cycle so that the Rpi can be wired into RGBS white conn on TV Module."
)
annotation class TvModuleAnnounceSim


@PlatformServiceGroup(
    name = "PicoToPiParsers",
    description = "Services that listen for PicoToPi messages and do their action"
)
annotation class PicoToPiParserGroup


@PlatformServiceGroup(
    name = "PeripheralsDesktop",
    description = "Services that are run to subscribe to devices and services that exist on desktop installations of e39-rpi"
)
annotation class PeripheralsDesktopGroup

@PlatformServiceGroup(
    name = "LongRunningGuiServices",
    description = "Services that are exist in the GUI for 'frilly' things like Slideshows"
)
annotation class LongRunningGuiServices

@PlatformServiceGroup(
    name = "Pim",
    description = "Services that use the PIM bridge (e39-rpi-pim): new-mail notifications."
)
annotation class PimServiceGroup

@PlatformServiceGroup(
    name = "GpsLocationProviders",
    description = "Services that tell where the car is: gpsd (a GPS receiver on USB or a UART HAT)."
)
annotation class GpsLocationProvidersServiceGroup

@PlatformServiceGroup(
    name = "GpsLocationProvidersDebug",
    description = "Location services for the laptop and tests (no receiver): a location they're given goes " +
            "into the LocationRepository. Not for the car."
)
annotation class GpsLocationProvidersDebugServiceGroup

@PlatformServiceGroup(
    name = "Mpd",
    description = "Services that integrate MPD playback with BMW track info displays and steering-wheel track buttons."
)
annotation class MpdServiceGroup

@PlatformServiceGroup(
    name = "Battery",
    description = "Monitors /sys/class/power_supply battery telemetry and posts low-battery warnings on handhelds."
)
annotation class BatteryServiceGroup

@PlatformServiceGroup(
    name = "Backlight",
    description = "Manages hardware backlight dimming, idle screen blanking, and wake-on-input for battery handhelds."
)
annotation class BacklightServiceGroup

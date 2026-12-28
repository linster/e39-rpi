package ca.stefanm.ibus.gui.docs

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc



const val SENSITIVE_SCREEN_PARTITION = "Sensitive"

@ScreenDoc.GraphPartition(
    partitionName = "allPartitions",
    description = "A graph partition that contains all others."
)
annotation class BaseScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = SENSITIVE_SCREEN_PARTITION,
    description = "Screens that display personal data (PIM, Matrix chat, saved places/POIs, guidance destinations) and are gated by the HMI lock."
)
@BaseScreenDocPartition
annotation class SensitiveScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Bluetooth",
    description = "Screens for configuring Bluetooth Pairing to a phone."
)
@BaseScreenDocPartition
annotation class BluetoothScreenDocPartition



/*** Navigation Screen Partitions */

@ScreenDoc.GraphPartition(
    partitionName = "Navigation",
    description = "All screens related to navigation (Map, POI, Guidance)"
)
@BaseScreenDocPartition
annotation class NavigationScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "POI",
    description = "Points of Interest management screens"
)
@NavigationScreenDocPartition
@SensitiveScreenDocPartition
annotation class PoiScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Map",
    description = "Map, Places, and Map Settings screens"
)
@NavigationScreenDocPartition
annotation class MapScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Guidance",
    description = "Screens shown when setting up or in a route guidance"
)
@NavigationScreenDocPartition
@SensitiveScreenDocPartition
annotation class GuidanceScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "CarPlatform",
    description = "All screens for configuring the Car Platform"
)
@BaseScreenDocPartition
annotation class CarPlatformScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Music",
    description = "MPD-backed Music Player, queue, library, settings, and Now Playing screens"
)
@BaseScreenDocPartition
annotation class MusicScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "PicoSettings",
    description = "Raspberry Pi Pico video switcher and hardware configuration screens"
)
@BaseScreenDocPartition
annotation class PicoSettingsScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Settings",
    description = "General HMI settings screens (audio, display, clock, theme, about)"
)
@BaseScreenDocPartition
annotation class SettingsScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "OOBE",
    description = "Out-of-Box Experience (OOBE) first-boot setup wizard screens"
)
@BaseScreenDocPartition
annotation class OobeScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Network",
    description = "Network info and NetworkManager Wi-Fi / connection configuration screens"
)
@BaseScreenDocPartition
annotation class NetworkScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "MatrixChat",
    description = "Matrix chat client screens (rooms, messaging, members, setup, login)"
)
@BaseScreenDocPartition
@SensitiveScreenDocPartition
annotation class MatrixChatScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "PIM",
    description = "Personal Information Manager screens (Mail, Calendar, Contacts, Accounts)"
)
@BaseScreenDocPartition
@SensitiveScreenDocPartition
annotation class PimScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Mail",
    description = "PIM Email screens (mailboxes, reading, composing, mail settings)"
)
@PimScreenDocPartition
annotation class MailScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Calendar",
    description = "PIM Calendar and Todo list screens"
)
@PimScreenDocPartition
annotation class CalendarScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Contacts",
    description = "PIM Contacts directory, editor, and picker screens"
)
@PimScreenDocPartition
annotation class ContactsScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Apps",
    description = "Media and utility apps (File Manager, Gallery, PDF Viewer, Video Player, Weather, Audio)"
)
@BaseScreenDocPartition
annotation class AppsScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "PhotoBooth",
    description = "Knob-controlled Photo Booth camera app screens"
)
@BaseScreenDocPartition
annotation class PhotoBoothScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Immich",
    description = "Standalone Immich client app screens (home, settings, and future photo grid / album viewers)"
)
@BaseScreenDocPartition
annotation class ImmichScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "MainMenus",
    description = "Top-level HMI launcher menus (BMWMainMenu and SnootPhoneMainMenu)"
)
@BaseScreenDocPartition
annotation class MainMenusScreenDocPartition

@ScreenDoc.GraphPartition(
    partitionName = "Debug",
    description = "Developer and HMI debug/test screens"
)
@BaseScreenDocPartition
annotation class DebugScreenDocPartition



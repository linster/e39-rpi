# ScreenDoc Navigation Graph Report

## Summary

| Metric | Count |
|---|---:|
| Total concrete `NavigationNode` classes | 135 |
| Documented with `@ScreenDoc` | 135 |
| Result-returning screens (`NavigationNode<R>`) | 18 |
| Undocumented `NavigationNode` classes | 0 |
| `@ScreenDoc.SubScreen` panes | 24 |
| `@ScreenDoc.GraphPartition` slices emitted | 19 (of 19 defined) |
| Result-returning screens missing `@AllowsGoBack` | 0 |
| Dead-end screens | 1 |
| Unreachable screens from root (`BMWMainMenu`) | 15 |
| `NavigateTo` targets missing `@ScreenDoc` | 0 |
| Broken subscreen references | 0 |
| Unreferenced `@SubScreen` functions | 0 |
| Duplicate `screenName` values | 0 |

## Generated Graphs

- `all-screens.mmd` / `all-screens.dot` (135 screens)
- `partition-allpartitions.mmd` / `partition-allpartitions.dot` (135 screens) — A graph partition that contains all others.
- `partition-apps.mmd` / `partition-apps.dot` (16 screens) — Media and utility apps (File Manager, Gallery, PDF Viewer, Video Player, Weather, Audio)
- `partition-bluetooth.mmd` / `partition-bluetooth.dot` (7 screens) — Screens for configuring Bluetooth Pairing to a phone.
- `partition-calendar.mmd` / `partition-calendar.dot` (9 screens) — PIM Calendar and Todo list screens
- `partition-carplatform.mmd` / `partition-carplatform.dot` (4 screens) — All screens for configuring the Car Platform
- `partition-contacts.mmd` / `partition-contacts.dot` (4 screens) — PIM Contacts directory, editor, and picker screens
- `partition-debug.mmd` / `partition-debug.dot` (19 screens) — Developer and HMI debug/test screens
- `partition-guidance.mmd` / `partition-guidance.dot` (5 screens) — Screens shown when setting up or in a route guidance
- `partition-mail.mmd` / `partition-mail.dot` (7 screens) — PIM Email screens (mailboxes, reading, composing, mail settings)
- `partition-mainmenus.mmd` / `partition-mainmenus.dot` (3 screens) — Top-level HMI launcher menus (BMWMainMenu and SnootPhoneMainMenu)
- `partition-map.mmd` / `partition-map.dot` (11 screens) — Map, Places, and Map Settings screens
- `partition-matrixchat.mmd` / `partition-matrixchat.dot` (14 screens) — Matrix chat client screens (rooms, messaging, members, setup, login)
- `partition-music.mmd` / `partition-music.dot` (5 screens) — MPD-backed Music Player, queue, library, settings, and Now Playing screens
- `partition-navigation.mmd` / `partition-navigation.dot` (18 screens) — All screens related to navigation (Map, POI, Guidance)
- `partition-network.mmd` / `partition-network.dot` (6 screens) — Network info and NetworkManager Wi-Fi / connection configuration screens
- `partition-picosettings.mmd` / `partition-picosettings.dot` (11 screens) — Raspberry Pi Pico video switcher and hardware configuration screens
- `partition-pim.mmd` / `partition-pim.dot` (23 screens) — Personal Information Manager screens (Mail, Calendar, Contacts, Accounts)
- `partition-poi.mmd` / `partition-poi.dot` (3 screens) — Points of Interest management screens
- `partition-settings.mmd` / `partition-settings.dot` (10 screens) — General HMI settings screens (audio, display, clock, theme, about)

## Result-Returning Screens (`NavigationNode<R>`)

| Screen | Return Type | Sealed Variants |
|---|---|---|
| `PdfPageSelectorScreen` | `PageSelectorResult` | `NoSelection`, `PageSelected` |
| `VideoPlayerScreen` | `VideoPlayerScreenResult` | `ClosedDueToParameterError`, `ClosedWithoutPlayback`, `PlaybackCompleted` |
| `MultiCityListEditorScreen` | `MultiCityListEditorScreen.Result` | `InsertionRequested`, `NewOrderRequested`, `NoChangesRequested` |
| `BluetoothPinConfirmationScreen` | `PinConfirmationResult` | — |
| `CurrentDeviceChooser` | `CurrentDeviceChooserResult` | `Cancelled`, `RequestViewDevice` |
| `CurrentDeviceViewer` | `ViewResult` | `Cancelled`, `ConnectDevice`, `DisconnectDevice`, `ForgetDevice`, `SetDeviceForCarPlatform` |
| `PairableDeviceChooser` | `PairableDeviceChooserResult` | `Cancelled`, `RequestPairToDevice` |
| `PersonPickerScreen` | `PersonPickerResult` | `ChosenPerson`, `NoChoiceMade` |
| `RoomSelectorScreen` | `RoomSelectorResult` | `DmSelected`, `NoSelection`, `RoomSelected` |
| `LoginScreen` | `LoginScreenResult` | `Success` |
| `OptionPromptTest` | `Boolean` | — |
| `InGuidanceSubScreen` | `SubScreenResult` | `GO_BACK`, `STATE_CHANGED` |
| `RouteTerminatedSubScreen` | `SubScreenResult` | `GO_BACK`, `STATE_CHANGED` |
| `SetupRouteSubScreen` | `SubScreenResult` | `GO_BACK`, `STATE_CHANGED` |
| `MapScreen` | `MapScreenResult` | `PointSelectedResult` |
| `PoiSelectorScreen` | `PoiSelectionResult` | `NothingSelected`, `PoiSelected` |
| `PromptSecretScreen` | `PromptSecretResult` | `Cancelled`, `SecretEntered` |
| `ContactPickerScreen` | `ContactPickerScreen.Result` | `Picked` |

## Potential Dead-End Screens

Screens with no `navigatesTo`, no `@AllowsGoBack`, and no `@AllowsGoRoot`:

- `WeatherAppHomeScreen` (`ca.stefanm.ibus.gui.apps.weather.WeatherAppHomeScreen`)

## Screens Unreachable From Root (15)

Often means the parent menu's `@ScreenDoc(navigatesTo = [...])` hasn't been updated yet:

- `FilePaneDebugScreen` (`ca.stefanm.ibus.gui.apps.fileManager.impl.debug.screens.FilePaneDebugScreen`)
- `CreateRoomScreen` (`ca.stefanm.ibus.gui.chat.screens.chat.CreateRoomScreen`)
- `PersonPickerScreen` (`ca.stefanm.ibus.gui.chat.screens.chat.PersonPickerScreen`)
- `DebugHmiKeyboard` (`ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiKeyboard`)
- `DebugHmiMenuTest` (`ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiMenuTest`)
- `DebugHmiMenuTestOneColumn` (`ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiMenuTestOneColumn`)
- `DebugHmiMenuTestTwoColumn` (`ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiMenuTestTwoColumn`)
- `DebugHmiRoot` (`ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiRoot`)
- `OptionPromptTest` (`ca.stefanm.ibus.gui.debug.hmiScreens.OptionPromptTest`)
- `SmoothGridScrollTest` (`ca.stefanm.ibus.gui.debug.hmiScreens.SmoothGridScrollTest`)
- `SmoothScrollTest` (`ca.stefanm.ibus.gui.debug.hmiScreens.SmoothScrollTest`)
- `SmoothScrollToolbarTest` (`ca.stefanm.ibus.gui.debug.hmiScreens.SmoothScrollToolbarTest`)
- `ComposeDebugMenu` (`ca.stefanm.ibus.gui.menu.ComposeDebugMenu`)
- `EmptyMenu` (`ca.stefanm.ibus.gui.menu.EmptyMenu`)
- `TwoWeekScreen` (`ca.stefanm.ibus.gui.pim.calendar.views.TwoWeekScreen`)


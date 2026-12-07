# ScreenDoc Navigation Graph Report

## Summary

| Metric | Count |
|---|---:|
| Total concrete `NavigationNode` classes | 131 |
| Documented with `@ScreenDoc` | 81 |
| Result-returning screens (`NavigationNode<R>`) | 11 |
| Undocumented `NavigationNode` classes | 50 |
| `@ScreenDoc.SubScreen` panes | 9 |
| `@ScreenDoc.GraphPartition` slices emitted | 3 (of 7 defined) |
| Result-returning screens missing `@AllowsGoBack` | 1 |
| Dead-end screens | 8 |
| Unreachable screens from root (`BMWMainMenu`) | 66 |
| `NavigateTo` targets missing `@ScreenDoc` | 10 |
| Broken subscreen references | 1 |
| Unreferenced `@SubScreen` functions | 1 |
| Duplicate `screenName` values | 0 |

## Generated Graphs

- `all-screens.mmd` / `all-screens.dot` (81 screens)
- `partition-allpartitions.mmd` / `partition-allpartitions.dot` (9 screens) — A graph partition that contains all others.
- `partition-carplatform.mmd` / `partition-carplatform.dot` (4 screens) — All screens for configuring the Car Platform
- `partition-guidance.mmd` / `partition-guidance.dot` (5 screens) — Screens shown when setting up or in a route guidance

## Result-Returning Screens (`NavigationNode<R>`)

| Screen | Return Type | Sealed Variants |
|---|---|---|
| `PdfPageSelectorScreen` | `PageSelectorResult` | `NoSelection`, `PageSelected` |
| `MultiCityListEditorScreen` | `MultiCityListEditorScreen.Result` | `InsertionRequested`, `NewOrderRequested`, `NoChangesRequested` |
| `PersonPickerScreen` | `PersonPickerResult` | `ChosenPerson`, `NoChoiceMade` |
| `RoomSelectorScreen` | `RoomSelectorResult` | `DmSelected`, `NoSelection`, `RoomSelected` |
| `LoginScreen` | `LoginScreenResult` | `Success` |
| `InGuidanceSubScreen` | `SubScreenResult` | `GO_BACK`, `STATE_CHANGED` |
| `RouteTerminatedSubScreen` | `SubScreenResult` | `GO_BACK`, `STATE_CHANGED` |
| `SetupRouteSubScreen` | `SubScreenResult` | `GO_BACK`, `STATE_CHANGED` |
| `PoiSelectorScreen` | `PoiSelectionResult` | `NothingSelected`, `PoiSelected` |
| `PromptSecretScreen` | `PromptSecretResult` | `Cancelled`, `SecretEntered` |
| `ContactPickerScreen` | `ContactPickerScreen.Result` | `Picked` |

## Result-Returning Screens Missing `@ScreenDoc.AllowsGoBack`

- `RouteTerminatedSubScreen` (`NavigationNode<SubScreenResult>`)

## Broken SubScreen References

- `SetupRouteSubScreen` (`ca.stefanm.ibus.gui.map.guidance.setupScreens.SetupRouteSubScreen`): references unknown subscreen `openLocatonChooser`

## Unreferenced `@ScreenDoc.SubScreen` Functions

- `SetupRouteSubScreen` (`ca.stefanm.ibus.gui.map.guidance.setupScreens.SetupRouteSubScreen`): ` v` is never opened via `@OpensSubScreen` or `@NavigateToSubscreen`

## `NavigateTo` Targets Without `@ScreenDoc`

- `ChatRoomScreen` -> `ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.RoomUploadsList`
- `SettingsRootMenu` -> `ca.stefanm.ibus.gui.bluetoothPairing.BluetoothPairingMenu`
- `SettingsRootMenu` -> `ca.stefanm.ibus.gui.map.settings.MapSettingsMainScreen`
- `SettingsRootMenu` -> `ca.stefanm.ibus.gui.menu.widgets.themes.ThemeSelectorScreen`
- `InGuidanceSubScreen` -> `ca.stefanm.ibus.gui.map.mapScreen.MapScreen`
- `SetupRouteSubScreen` -> `ca.stefanm.ibus.gui.map.mapScreen.MapScreen`
- `SetupRouteSubScreen` -> `ca.stefanm.ibus.gui.map.mapScreen.MapScreen`
- `PlacesListScreen` -> `ca.stefanm.ibus.gui.map.mapScreen.MapScreen`
- `PoiManagerScreen` -> `ca.stefanm.ibus.gui.map.poi.CreateOrEditPoiScreen`
- `BMWMainMenu` -> `ca.stefanm.ibus.gui.map.mapScreen.MapScreen`

## Potential Dead-End Screens

Screens with no `navigatesTo`, no `@AllowsGoBack`, and no `@AllowsGoRoot`:

- `FileManagerScreen` (`ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen`)
- `FilePaneDebugScreen` (`ca.stefanm.ibus.gui.apps.fileManager.impl.debug.screens.FilePaneDebugScreen`)
- `RenameFileScreen` (`ca.stefanm.ibus.gui.apps.fileManager.impl.operation.RenameFileScreen`)
- `WeatherAppHomeScreen` (`ca.stefanm.ibus.gui.apps.weather.WeatherAppHomeScreen`)
- `WeatherAppSettingsScreen` (`ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherAppSettingsScreen`)
- `RoomMembersListScreen` (`ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.RoomMembersListScreen`)
- `HmiLogViewerScreen` (`ca.stefanm.ibus.gui.menu.HmiLogViewerScreen`)
- `SnootPhoneMainMenu` (`ca.stefanm.ibus.gui.menu.SnootPhoneMainMenu`)

## `NavigationNode` Classes Missing `@ScreenDoc` (50)

- `ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerSettingsScreen`
- `ca.stefanm.ibus.gui.apps.fileManager.impl.operation.DeleteFileScreen`
- `ca.stefanm.ibus.gui.apps.fileManager.impl.operation.MultiStepOperationProgressScreen`
- `ca.stefanm.ibus.gui.apps.gallery.ImageViewerScreen`
- `ca.stefanm.ibus.gui.apps.gallery.SlideShowAppHomeScreen`
- `ca.stefanm.ibus.gui.apps.pdfViewer.PdfViewerScreen`
- `ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerAppHomeScreen`
- `ca.stefanm.ibus.gui.apps.videoPlayer.VideoPlayerScreen`
- `ca.stefanm.ibus.gui.bluetoothPairing.BluetoothPairingMenu`
- `ca.stefanm.ibus.gui.bluetoothPairing.ui.BluetoothPinConfirmationScreen`
- `ca.stefanm.ibus.gui.bluetoothPairing.ui.BtEmptyMenu`
- `ca.stefanm.ibus.gui.bluetoothPairing.ui.CurrentDeviceChooser`
- `ca.stefanm.ibus.gui.bluetoothPairing.ui.CurrentDeviceViewer`
- `ca.stefanm.ibus.gui.bluetoothPairing.ui.MainBtMenu`
- `ca.stefanm.ibus.gui.bluetoothPairing.ui.PairableDeviceChooser`
- `ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.PictureViewerScreen`
- `ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.RoomUploadsList`
- `ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiKeyboard`
- `ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiMenuTest`
- `ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiMenuTestOneColumn`
- `ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiMenuTestTwoColumn`
- `ca.stefanm.ibus.gui.debug.hmiScreens.DebugHmiRoot`
- `ca.stefanm.ibus.gui.debug.hmiScreens.OptionPromptTest`
- `ca.stefanm.ibus.gui.debug.hmiScreens.SmoothGridScrollTest`
- `ca.stefanm.ibus.gui.debug.hmiScreens.SmoothScrollTest`
- `ca.stefanm.ibus.gui.debug.hmiScreens.SmoothScrollToolbarTest`
- `ca.stefanm.ibus.gui.generalSettings.pico.AlwaysTurnOnRpiOnStartupSettingsScreen`
- `ca.stefanm.ibus.gui.generalSettings.pico.AlwaysTurnScreenOnIbusActivitySettingsScreen`
- `ca.stefanm.ibus.gui.generalSettings.pico.AspectRatioSettingsScreen`
- `ca.stefanm.ibus.gui.generalSettings.pico.IBusLogLevelSettingsScreen`
- `ca.stefanm.ibus.gui.generalSettings.pico.IBusLogOutputEnabledSettingsScreen`
- `ca.stefanm.ibus.gui.generalSettings.pico.PrintfLogLevelSettingsScreen`
- `ca.stefanm.ibus.gui.generalSettings.pico.ScanProgramOnBootSettingsScreen`
- `ca.stefanm.ibus.gui.generalSettings.pico.SendBMBTEncodingPacketOnBootupSettingsScreen`
- `ca.stefanm.ibus.gui.generalSettings.pico.VideoEncodingSettingsScreen`
- `ca.stefanm.ibus.gui.generalSettings.pico.VideoSourceOnBootSettingsScreen`
- `ca.stefanm.ibus.gui.map.mapScreen.MapScreen`
- `ca.stefanm.ibus.gui.map.poi.CreateOrEditPoiScreen`
- `ca.stefanm.ibus.gui.map.settings.MapCenterSettingsScreen`
- `ca.stefanm.ibus.gui.map.settings.MapSettingsMainScreen`
- `ca.stefanm.ibus.gui.map.settings.MapTileDownloaderScreen`
- `ca.stefanm.ibus.gui.map.settings.MapTileSourceScreen`
- `ca.stefanm.ibus.gui.map.settings.MapsBackendSettingsScreen`
- `ca.stefanm.ibus.gui.menu.ComposeDebugMenu`
- `ca.stefanm.ibus.gui.menu.widgets.themes.ThemeSelectorScreen`
- `ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.FilterConnectionsListForDevicesUseCaseDebugScreen`
- `ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.GetConnectionListUseCaseDebugScreen`
- `ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.GetConnectionsForApsUseCaseDebugScreen`
- `ca.stefanm.ibus.gui.networkSetup.debug.ui.NetworkManagerDebugLaunchpad`
- `ca.stefanm.ibus.gui.pim.calendar.setup.views.CalendarSetupRootScreen`

## Screens Unreachable From Root (66)

Often means the parent menu's `@ScreenDoc(navigatesTo = [...])` hasn't been updated yet:

- `FileManagerScreen` (`ca.stefanm.ibus.gui.apps.fileManager.FileManagerScreen`)
- `FilePaneDebugScreen` (`ca.stefanm.ibus.gui.apps.fileManager.impl.debug.screens.FilePaneDebugScreen`)
- `PermissionsModifierScreen` (`ca.stefanm.ibus.gui.apps.fileManager.impl.operation.PermissionsModifierScreen`)
- `RenameFileScreen` (`ca.stefanm.ibus.gui.apps.fileManager.impl.operation.RenameFileScreen`)
- `PdfPageSelectorScreen` (`ca.stefanm.ibus.gui.apps.pdfViewer.impl.PdfPageSelectorScreen`)
- `WeatherAppHomeScreen` (`ca.stefanm.ibus.gui.apps.weather.WeatherAppHomeScreen`)
- `MultiCityListEditorScreen` (`ca.stefanm.ibus.gui.apps.weather.impl.views.MultiCityListEditorScreen`)
- `WeatherAppSettingsScreen` (`ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherAppSettingsScreen`)
- `NowPlayingMenu` (`ca.stefanm.ibus.gui.audio.NowPlayingMenu`)
- `ChatAppHomeScreen` (`ca.stefanm.ibus.gui.chat.screens.ChatAppHomeScreen`)
- `ContactInfoScreen` (`ca.stefanm.ibus.gui.chat.screens.chat.ContactInfoScreen`)
- `CreateRoomScreen` (`ca.stefanm.ibus.gui.chat.screens.chat.CreateRoomScreen`)
- `PersonPickerScreen` (`ca.stefanm.ibus.gui.chat.screens.chat.PersonPickerScreen`)
- `RoomInfoScreen` (`ca.stefanm.ibus.gui.chat.screens.chat.RoomInfoScreen`)
- `RoomSelectorScreen` (`ca.stefanm.ibus.gui.chat.screens.chat.RoomSelectorScreen`)
- `ChatRoomScreen` (`ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.ChatRoomScreen`)
- `RoomMembersListScreen` (`ca.stefanm.ibus.gui.chat.screens.chat.roomScreen.RoomMembersListScreen`)
- `ChatSetupMenuRoot` (`ca.stefanm.ibus.gui.chat.screens.setup.ChatSetupMenuRoot`)
- `LoginScreen` (`ca.stefanm.ibus.gui.chat.screens.setup.LoginScreen`)
- `NotificationPreferencesScreen` (`ca.stefanm.ibus.gui.chat.screens.setup.NotificationPreferencesScreen`)
- `VerificationSetupScreen` (`ca.stefanm.ibus.gui.chat.screens.setup.VerificationSetupScreen`)
- `GriffinPowermateConfigScreen` (`ca.stefanm.ibus.gui.generalSettings.GriffinPowermateConfigScreen`)
- `GuidanceSetupScreen` (`ca.stefanm.ibus.gui.map.guidance.setupScreens.GuidanceSetupScreen`)
- `InGuidanceSubScreen` (`ca.stefanm.ibus.gui.map.guidance.setupScreens.InGuidanceSubScreen`)
- `RouteTerminatedSubScreen` (`ca.stefanm.ibus.gui.map.guidance.setupScreens.RouteTerminatedSubScreen`)
- `SetupRouteSubScreen` (`ca.stefanm.ibus.gui.map.guidance.setupScreens.SetupRouteSubScreen`)
- `PlacesListScreen` (`ca.stefanm.ibus.gui.map.places.PlacesListScreen`)
- `PlacesNearbyScreen` (`ca.stefanm.ibus.gui.map.places.PlacesNearbyScreen`)
- `PoiManagerScreen` (`ca.stefanm.ibus.gui.map.poi.PoiManagerScreen`)
- `PoiSelectorScreen` (`ca.stefanm.ibus.gui.map.poi.PoiSelectorScreen`)
- `GpsSettingsScreen` (`ca.stefanm.ibus.gui.map.settings.GpsSettingsScreen`)
- `GuidanceInstructionSettingsScreen` (`ca.stefanm.ibus.gui.map.settings.GuidanceInstructionSettingsScreen`)
- `MapFollowGpsSettingsScreen` (`ca.stefanm.ibus.gui.map.settings.MapFollowGpsSettingsScreen`)
- `EmptyMenu` (`ca.stefanm.ibus.gui.menu.EmptyMenu`)
- `SnootPhoneMainMenu` (`ca.stefanm.ibus.gui.menu.SnootPhoneMainMenu`)
- `NetworkSetupMenu` (`ca.stefanm.ibus.gui.networkSetup.NetworkSetupMenu`)
- `ActivateConnectionScreen` (`ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.ActivateConnectionScreen`)
- `PromptSecretScreen` (`ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.PromptSecretScreen`)
- `GetActiveConnectionsUseCaseDebugScreen` (`ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.GetActiveConnectionsUseCaseDebugScreen`)
- `GetConnectionsUseCaseDebugScreen` (`ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.GetConnectionsUseCaseDebugScreen`)
- `GetDevicesUseCaseDebugScreen` (`ca.stefanm.ibus.gui.networkSetup.activateConnection.screens.debug.GetDevicesUseCaseDebugScreen`)
- `DummyConnectionListScreen` (`ca.stefanm.ibus.gui.networkSetup.debug.ui.DummyConnectionListScreen`)
- `EditConnectionScreen` (`ca.stefanm.ibus.gui.networkSetup.editConnection.screens.EditConnectionScreen`)
- `SetHostnameScreen` (`ca.stefanm.ibus.gui.networkSetup.ui.SetHostnameScreen`)
- `AddMailAccountScreen` (`ca.stefanm.ibus.gui.pim.accounts.views.AddMailAccountScreen`)
- `PhoneLoginScreen` (`ca.stefanm.ibus.gui.pim.accounts.views.PhoneLoginScreen`)
- `PimAccountsScreen` (`ca.stefanm.ibus.gui.pim.accounts.views.PimAccountsScreen`)
- `CalendarScreen` (`ca.stefanm.ibus.gui.pim.calendar.CalendarScreen`)
- `AddCalDavAccountScreen` (`ca.stefanm.ibus.gui.pim.calendar.setup.views.AddCalDavAccountScreen`)
- `MonthScreen` (`ca.stefanm.ibus.gui.pim.calendar.views.MonthScreen`)
- `TodoListScreen` (`ca.stefanm.ibus.gui.pim.calendar.views.TodoListScreen`)
- `TwoWeekScreen` (`ca.stefanm.ibus.gui.pim.calendar.views.TwoWeekScreen`)
- `WeekScreen` (`ca.stefanm.ibus.gui.pim.calendar.views.WeekScreen`)
- `CalendarEventEditScreen` (`ca.stefanm.ibus.gui.pim.calendar.views.editor.CalendarEventEditScreen`)
- `TodoItemEditorScreen` (`ca.stefanm.ibus.gui.pim.calendar.views.editor.TodoItemEditorScreen`)
- `ContactPickerScreen` (`ca.stefanm.ibus.gui.pim.contacts.picker.ContactPickerScreen`)
- `ContactDetailsScreen` (`ca.stefanm.ibus.gui.pim.contacts.views.ContactDetailsScreen`)
- `ContactEditScreen` (`ca.stefanm.ibus.gui.pim.contacts.views.ContactEditScreen`)
- `ContactsScreen` (`ca.stefanm.ibus.gui.pim.contacts.views.ContactsScreen`)
- `MailComposeScreen` (`ca.stefanm.ibus.gui.pim.email.views.MailComposeScreen`)
- `MailScreen` (`ca.stefanm.ibus.gui.pim.email.views.MailScreen`)
- `MessageListScreen` (`ca.stefanm.ibus.gui.pim.email.views.MessageListScreen`)
- `MessageReaderScreen` (`ca.stefanm.ibus.gui.pim.email.views.MessageReaderScreen`)
- `MailMuteScreen` (`ca.stefanm.ibus.gui.pim.email.views.settings.MailMuteScreen`)
- `MailSettingsScreen` (`ca.stefanm.ibus.gui.pim.email.views.settings.MailSettingsScreen`)
- `QuickRepliesScreen` (`ca.stefanm.ibus.gui.pim.email.views.settings.QuickRepliesScreen`)


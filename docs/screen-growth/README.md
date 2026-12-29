# HMI Screen Growth Over Time

This page tracks the growth of registered HMI screens in `e39-rpi` across the repository's git history, measured from `NavigationModule.provideAllNodes()` in [`Navigator.kt`](../../composeApp/src/desktopMain/kotlin/ca/stefanm/ibus/gui/menu/navigator/Navigator.kt).

> **Methodology:** Counts are extracted from every `--first-parent` commit on `master` that touched `Navigator.kt` (across its historical locations `src/main/...`, `src/desktopMain/...`, and `composeApp/src/desktopMain/...`), ordered by author date. A brief same-day annotation-processor experiment on `2021-08-31` (`ef9b426a`, `1e75775e`) that temporarily commented out `provideAllNodes` before restoring the same 8 screens in `40e5001e` is excluded so the chart reflects actual app screens. Four Jan–Feb 2025 Matrix commits (`511a594b`–`37eb2f32`) were later rebased on `2025-09-16` to redact a server name; author dates are preserved here. Snapshot taken at `master` (`c3a3e8e9`, `2026-12-28`).

## Summary

| Metric | Value |
| --- | --- |
| Repository initial commit | `2020-09-12` (`847fdf57`) |
| `Navigator.kt` introduced | `2021-05-14` (`070f795e`, **2** screens) |
| Current registered screens (`master`) | **183** (`c3a3e8e9`, `2026-12-28`) |
| Cumulative additions / removals | **+190** added, **-7** removed/renamed (**+183** net) |
| Commits changing `provideAllNodes()` | **112** (out of 951 total repo commits) |
| Active months with screen changes | **22** months across 2021–2026 |
| Biggest month | **December 2026** (**+64** net screens, 119 → 183) |
| Biggest single day | **2026-11-15** (**+17** net screens: +18 / -1 across 9 PR merges) |
| Largest single commit / PR | **PR #91** (`daf9f89d`, `2026-12-05`): **+11** Pico settings screens |

## Screen Count Over Time

![e39-rpi HMI Screen Growth Over Time (2020–2026)](screen-growth.svg)

Two-thirds of the app's screens (**123 of 183**, or **67.2%**) were added in **2026**, and just over half (**92 net screens**, **50.3%**) landed during the 58-day surge from **November 1 to December 28, 2026**. The zoomed-in graph below breaks down that late-2026 doubling week by week:

![Zoom-In: The Late-2026 Surge (Nov 1 – Dec 28, 2026)](screen-growth-late-2026.svg)

## Growth by Year

| Year | Start | End | Added | Removed | Net | % of Current | Commits | Major Themes |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| **2020** | 0 | **0** | +0 | -0 | 0 | 0.0% | 0 | Repository created (`2020-09-12`); IBus packet parsing & core services before Compose HMI navigator existed |
| **2021** | 0 | **24** | +26 | -2 | +24 | 13.1% | 17 | Navigator introduced; main menus, debug test screens, Bluetooth pairing, MapScreen, initial settings & logs |
| **2022** | 24 | **37** | +13 | -0 | +13 | 7.1% | 8 | Map settings, themes, smooth scroll, POI management, turn-by-turn guidance setup & brightness compensation |
| **2023** | 37 | **37** | +0 | -0 | 0 | 0.0% | 0 | No `provideAllNodes` changes (22-month plateau at 37 screens) |
| **2024** | 37 | **47** | +10 | -0 | +10 | 5.5% | 4 | Now Playing menu and initial Matrix Chat client screens (9 screens in one day) |
| **2025** | 47 | **60** | +15 | -2 | +13 | 7.1% | 8 | Matrix Chat completion (login, room selector/info, verification) and Calendar / Todo suite |
| **2026** | 60 | **183** | +126 | -3 | +123 | 67.2% | 75 | NetworkManager, PDF/Video/File Manager/Gallery/Weather, PIM Mail & Contacts, Pico, Music, CardputerZero, OOBE, Newsreader, Photo Booth/Immich, Security, HyperText/ScreenDoc Explorer & Archiver |
| **Total** | **0** | **183** | **+190** | **-7** | **+183** | **100.0%** | **112** | Full history of `provideAllNodes()` |

## Growth by Active Month

Months with zero changes to `provideAllNodes()` are omitted (including all of 2023).

| Month | Start | End | Added | Removed | Net | Commits | Highlights |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| `2021-05` | 0 | **2** | +2 | -0 | +2 | 1 | `Navigator.kt` created with `MainMenu` and `BluetoothPairingMenu` |
| `2021-07` | 2 | **6** | +5 | -1 | +4 | 4 | Debug HMI root, `EmptyMenu`, `BMWMainMenu`, `ComposeDebugMenu` (replacing `MainMenu`) |
| `2021-08` | 6 | **8** | +3 | -1 | +2 | 1 | Two-column / one-column menu tests & on-screen keyboard (`DebugHmiKeyboard`) |
| `2021-09` | 8 | **13** | +5 | -0 | +5 | 3 | Bluetooth pairing UIs (`BluetoothPinConfirmationScreen`, `PairableDeviceChooser`, `CurrentDeviceViewer`), `OptionPromptTest` |
| `2021-10` | 13 | **24** | +11 | -0 | +11 | 8 | Bluetooth DBus menus, `MapScreen`, `SettingsRootMenu`, map tile downloader, About, Car Platform & Relay settings |
| `2022-03` | 24 | **27** | +3 | -0 | +3 | 2 | Map Settings, default map center picker, `ThemeSelectorScreen` |
| `2022-08` | 27 | **37** | +10 | -0 | +10 | 6 | POI editor/manager/selector, Guidance setup & sub-screens, `NetworkInfoScreen`, `BrightnessCompensationScreen` |
| `2024-06` | 37 | **38** | +1 | -0 | +1 | 1 | `NowPlayingMenu` (first screen added after 22-month gap) |
| `2024-11` | 38 | **47** | +9 | -0 | +9 | 3 | Matrix Chat client foundation (9 screens across 3 commits on Nov 27) |
| `2025-01` | 47 | **50** | +4 | -1 | +3 | 4 | Matrix Chat login, room selector, room info, contact info (replacing `AddRoomMemberScreen`) |
| `2025-02` | 50 | **53** | +3 | -0 | +3 | 1 | Matrix notifications & verification setup, initial `CalendarScreen` |
| `2025-10` | 53 | **54** | +1 | -0 | +1 | 1 | Calendar `MonthScreen` |
| `2025-11` | 54 | **58** | +4 | -0 | +4 | 1 | Calendar week/two-week views, `TodoListScreen`, `CalendarSetupRootScreen` |
| `2025-12` | 58 | **60** | +3 | -1 | +2 | 1 | Calendar & Todo editors (`WeekScreen` replacing `OneWeekScreen`) |
| `2026-03` | 60 | **65** | +5 | -0 | +5 | 5 | Griffin PowerMate config, `NetworkSetupMenu`, hostname, activate connection & dummy list |
| `2026-04` | 65 | **75** | +11 | -1 | +10 | 9 | NetworkManager use-case debug screens, `PromptSecretScreen`, `PdfViewerScreen`, `SmoothGridScrollTest` |
| `2026-05` | 75 | **79** | +4 | -0 | +4 | 2 | `PdfPageSelectorScreen`, `VideoPlayerAppHomeScreen`, `VideoPlayerScreen`, `FilePickerScreen` |
| `2026-08` | 79 | **81** | +2 | -0 | +2 | 2 | `FileManagerScreen` and `FilePaneDebugScreen` |
| `2026-09` | 81 | **89** | +8 | -0 | +8 | 4 | File operations (delete, rename, permissions, progress, settings), `SnootPhoneMainMenu`, Image Viewer & Slideshow |
| `2026-10` | 89 | **91** | +3 | -1 | +2 | 3 | `SmoothScrollToolbarTest`, `WeatherAppHomeScreen`, `WeatherAppSettingsScreen` (removed unused `FilePickerScreen`) |
| `2026-11` | 91 | **119** | +29 | -1 | +28 | 17 | Maps backend/tile source/Places/Guidance/GPS settings, TimeZone/DateTime/Audio settings, Mail (8 screens), Contacts (3), PIM Accounts (3) |
| `2026-12` | 119 | **183** | +64 | -0 | +64 | 33 | Pico Settings (11), Display Color Test, Music Player (4), CardputerZero hardware (8), OOBE (7), Matrix multi-account, Video Transcode/Playlists, Weather+, Newsreader (3), NM Edit (3), Auto-Slideshow (2), Photo Booth, Immich (4), Photo Grid, Cache, Security (3), HyperText/ScreenDoc Explorer & Help (3), Archiver (4) |

## Current Screens by Feature Area (183 Screens)

Every screen currently registered in `provideAllNodes()` grouped by its Kotlin package area, showing when that area first appeared and when it last gained a screen.

| Feature Area | Package(s) | Screens | Share | First Added | Last Expanded |
| --- | --- | ---: | ---: | --- | --- |
| PIM (Calendar, Mail, Contacts, Accounts) | `gui.pim.*` | **24** | 13.1% | `2025-02-01` | `2026-12-12` |
| General & Hardware Settings | `gui.generalSettings`, themes | **23** | 12.6% | `2021-10-12` | `2026-12-28` |
| Navigation (Map, Guidance, POI, Places) | `gui.map.*` | **18** | 9.8% | `2021-10-09` | `2026-11-26` |
| Networking & NetworkManager | `gui.networkSetup.*`, `networkInfo` | **18** | 9.8% | `2022-08-09` | `2026-12-20` |
| Matrix Chat | `gui.chat.*` | **15** | 8.2% | `2024-11-27` | `2026-12-20` |
| Debug & HMI Test Screens | `gui.debug.*`, debug menus | **12** | 6.6% | `2021-07-30` | `2026-12-11` |
| File Manager & Archiver | `gui.apps.fileManager`, `archiver` | **11** | 6.0% | `2026-08-22` | `2026-12-28` |
| Pico Settings | `gui.generalSettings.pico` | **11** | 6.0% | `2026-12-05` | `2026-12-05` |
| Photos, Slideshow, Immich & Photo Booth | `gallery`, `immich`, `photoBooth` | **10** | 5.5% | `2026-09-22` | `2026-12-28` |
| Bluetooth Pairing | `gui.bluetoothPairing.*` | **7** | 3.8% | `2021-05-14` | `2021-10-03` |
| First-Boot / OOBE Wizard | `gui.generalSettings.oobe` | **7** | 3.8% | `2026-12-13` | `2026-12-20` |
| Music Player & Now Playing | `gui.apps.music`, `gui.audio` | **5** | 2.7% | `2024-06-18` | `2026-12-08` |
| Weather | `gui.apps.weather` | **5** | 2.7% | `2026-10-25` | `2026-12-20` |
| Video Player | `gui.apps.videoPlayer` | **4** | 2.2% | `2026-05-14` | `2026-12-28` |
| Main Launcher Menus | `gui.menu` | **3** | 1.6% | `2021-07-31` | `2026-09-13` |
| Newsreader (DripFeed) | `gui.apps.newsreader` | **3** | 1.6% | `2026-12-20` | `2026-12-20` |
| Security & HMI Lock | `gui.security` | **3** | 1.6% | `2026-12-28` | `2026-12-28` |
| HyperText & ScreenDoc Explorers | `hyperTextExplorer`, `docs.explorer` | **2** | 1.1% | `2026-12-28` | `2026-12-28` |
| PDF Viewer | `gui.apps.pdfViewer` | **2** | 1.1% | `2026-04-26` | `2026-05-01` |
| **Total** | | **183** | **100.0%** | `2021-05-14` | `2026-12-28` |

## Largest Single-Day Screen Surges (+4 or More Net Screens)

| Date | Net Change | Added / Removed | Commits | Ending Total | What Landed |
| --- | ---: | --- | ---: | ---: | --- |
| `2026-11-15` | **+17** | +18 / -1 | 9 | 117 | Audio & Date/Time settings, Mail suite (8 screens), Contacts (3), PIM Accounts (3), `EditConnectionScreen` |
| `2026-12-20` | **+13** | +13 / -0 | 8 | 163 | Matrix multi-account, OOBE Wi-Fi/Timezone/Theme (3), Video Transcode, Multi-City & 7-Day Weather, Newsreader (3), NM Edit (3) |
| `2026-12-28` | **+13** | +13 / -0 | 5 | 183 | Photo Grid, Cache Settings, Security/Lock (3), Video Playlists, HyperText Explorer, Archiver (4), ScreenDoc Explorer & Help |
| `2026-12-05` | **+11** | +11 / -0 | 1 | 130 | Raspberry Pi Pico video-switcher settings suite (11 screens in PR #91) |
| `2024-11-27` | **+9** | +9 / -0 | 3 | 47 | Initial Matrix Chat client screens (rooms, members, uploads, picture viewer, person picker) |
| `2026-11-13` | **+8** | +8 / -0 | 5 | 100 | Maps backend, tile source, Calendar accounts (2), Places Nearby/List, Guidance instructions, TimeZone |
| `2026-12-10` | **+6** | +6 / -0 | 6 | 143 | CardputerZero hardware settings: Battery, Keyboard, Backlight, Radio, USB Mode, Expansion Ports |
| `2022-08-13` | **+5** | +5 / -0 | 2 | 37 | POI selector and turn-by-turn Guidance setup / active / terminated flow |
| `2026-12-25` | **+5** | +5 / -0 | 3 | 170 | Photo Booth camera app and Immich client (home, settings, albums, photo grid) |
| `2025-11-17` | **+4** | +4 / -0 | 1 | 58 | Calendar views (`OneWeekScreen`, `TwoWeekScreen`), `TodoListScreen`, `CalendarSetupRootScreen` |
| `2026-09-10` | **+4** | +4 / -0 | 1 | 85 | File Manager operations (Delete, Rename, Permissions, Multi-Step Progress) |
| `2026-12-08` | **+4** | +4 / -0 | 2 | 135 | MPD Music Player suite (`MusicPlayerScreen`, `MusicQueueScreen`, `MusicLibraryScreen`, `MusicSettingsScreen`) |
| `2026-12-13` | **+4** | +4 / -0 | 1 | 150 | First-boot OOBE setup wizard (Welcome, Backends, PIM Setup, Complete) |

## Removed & Renamed Screens

Only 7 screens have ever been removed or renamed in `provideAllNodes()` over the life of the repository:

| Date | Commit | Removed Screen | Context |
| --- | --- | --- | --- |
| `2021-07-31` | `670506cb` | `MainMenu` | Replaced by `BMWMainMenu` and `ComposeDebugMenu` |
| `2021-08-01` | `40ce50e4` | `DebugScreen2` | Replaced by dedicated 1-column, 2-column, and keyboard test screens |
| `2025-01-04` | `98182577` | `AddRoomMemberScreen` | Removed while trimming non-essential chat features (`ContactInfoScreen` added) |
| `2025-12-21` | `6642b005` | `OneWeekScreen` | Renamed / generalized into `WeekScreen` (1 / 3 / 5-day view) |
| `2026-04-05` | `28084c57` | `DeviceListScreen` | Replaced by `GetDevicesUseCaseDebugScreen` & `NetworkManagerDebugLaunchpad` |
| `2026-10-02` | `500a5716` | `FilePickerScreen` | Deleted unused prototype file picker screen |
| `2026-11-15` | `50a92315` | `AccountListScreen` | Replaced by shared `PimAccountsScreen` (plus `AddMailAccountScreen`, `PhoneLoginScreen`) |

## Complete Chronological Change Log (All 112 Commits)

| # | Date | Commit | Total | Delta | Screens Added / Removed | Commit / PR Summary |
| ---: | --- | --- | ---: | ---: | --- | --- |
| 1 | `2021-05-14` | `070f795e` | **2** | +2 | **+** `MainMenu`, `BluetoothPairingMenu` | We now have navigation between screens |
| 2 | `2021-07-30` | `4fdd7e39` | **3** | +1 | **+** `DebugHmiRoot` | Menus almost work |
| 3 | `2021-07-31` | `e3f33a40` | **4** | +1 | **+** `DebugScreen2` | Ugh. This was no fun. I need a composition local for the knob listener because it needs to be passed into the composition before it enters the screen, not during or after. |
| 4 | `2021-07-31` | `8c725765` | **5** | +1 | **+** `EmptyMenu` | Fix Two column so that list is recomposed on modal popup. |
| 5 | `2021-07-31` | `670506cb` | **6** | +1 | **+** `ComposeDebugMenu`, `BMWMainMenu`<br/>**-** `MainMenu` | Menus coming up! |
| 6 | `2021-08-01` | `40ce50e4` | **8** | +2 | **+** `DebugHmiMenuTestTwoColumn`, `DebugHmiMenuTestOneColumn`, `DebugHmiKeyboard`<br/>**-** `DebugScreen2` | Keyboard WIP |
| 7 | `2021-09-11` | `b0a3b359` | **9** | +1 | **+** `DebugHmiMenuTest` | Fix Keyboard. Add BackStack UI debug window. |
| 8 | `2021-09-11` | `4fdd6dfe` | **11** | +2 | **+** `BluetoothPinConfirmationScreen`, `OptionPromptTest` | Begin sketching out BT pairing UIs. |
| 9 | `2021-09-19` | `348acad3` | **13** | +2 | **+** `PairableDeviceChooser`, `CurrentDeviceViewer` | Scroll lists work. PairableDeviceChooser is written. Add AgentManager. |
| 10 | `2021-10-03` | `76d76335` | **16** | +3 | **+** `BtEmptyMenu`, `CurrentDeviceChooser`, `MainBtMenu` | Start wiring up BT UI to DBus |
| 11 | `2021-10-09` | `8f92ad39` | **17** | +1 | **+** `MapScreen` | Maps hooked up |
| 12 | `2021-10-12` | `8ae73a62` | **19** | +2 | **+** `SettingsRootMenu`, `MapTileDownloaderScreen` | Start config. Make map also be a location selector that can return a result. Add map downloader screen. Hide items from main menu that won't be in MVP |
| 13 | `2021-10-13` | `1567112a` | **20** | +1 | **+** `AboutScreen` | About Screen |
| 14 | `2021-10-15` | `abb506cd` | **21** | +1 | **+** `CarServiceConfigScreen` | CompositionLocalProvider is amazing. UI for service configuration done. |
| 15 | `2021-10-19` | `9a1c8750` | **22** | +1 | **+** `CarPlatformConfigScreen` | Car Serial port config. Save config to file. |
| 16 | `2021-10-20` | `e4e2df54` | **23** | +1 | **+** `HmiLogViewerScreen` | Add a log viewer screen. Fix slight bug on composition local provider for ui |
| 17 | `2021-10-26` | `dd0d8d02` | **24** | +1 | **+** `RelayToggleScreen` | Add GUI for relay toggle |
| 18 | `2022-03-02` | `0168cbe6` | **26** | +2 | **+** `MapSettingsMainScreen`, `MapCenterSettingsScreen` | Add default map center picker |
| 19 | `2022-03-05` | `6fa4f545` | **27** | +1 | **+** `ThemeSelectorScreen` | WIP Themes with selectable pixel doubling |
| 20 | `2022-08-06` | `b1317873` | **28** | +1 | **+** `SmoothScrollTest` | Start smooth scroll |
| 21 | `2022-08-06` | `374ddf32` | **29** | +1 | **+** `CreateOrEditPoiScreen` | WIP POI Editor. |
| 22 | `2022-08-06` | `2e42bb2a` | **30** | +1 | **+** `PoiManagerScreen` | Composable function references not being allowed shows up in subtle ways. |
| 23 | `2022-08-09` | `bc36aea3` | **32** | +2 | **+** `NetworkInfoScreen`, `BrightnessCompensationScreen` | Update version. Add brightness comp |
| 24 | `2022-08-13` | `b52e8264` | **34** | +2 | **+** `PoiSelectorScreen`, `GuidanceSetupScreen` | Guidance setup almost working |
| 25 | `2022-08-13` | `eab7179b` | **37** | +3 | **+** `SetupRouteSubScreen`, `InGuidanceSubScreen`, `RouteTerminatedSubScreen` | Guidance UI flow works. |
| 26 | `2024-06-18` | `1f26f260` | **38** | +1 | **+** `NowPlayingMenu` | Add now playing menu |
| 27 | `2024-11-27` | `10d647e0` | **42** | +4 | **+** `CreateRoomScreen`, `ChatAppHomeScreen`, `ChatSetupMenuRoot`, `ChatRoomScreen` | Fuckit let's write a Matrix client. Gotta chat with da boyz on the road. |
| 28 | `2024-11-27` | `0a8089b4` | **45** | +3 | **+** `RoomMembersListScreen`, `RoomUploadsList`, `PictureViewerScreen` | Moar chat UI |
| 29 | `2024-11-27` | `ae349adf` | **47** | +2 | **+** `PersonPickerScreen`, `AddRoomMemberScreen` | Add trixnity, update dependencies |
| 30 | `2025-01-03` | `997638bf` | **48** | +1 | **+** `LoginScreen` | Plugging away at the matrix chat app |
| 31 | `2025-01-03` | `511a594b` | **49** | +1 | **+** `RoomSelectorScreen` | Redact server Room List works |
| 32 | `2025-01-03` | `77e2e2c0` | **50** | +1 | **+** `RoomInfoScreen` | Room info screen seems to work |
| 33 | `2025-01-04` | `98182577` | **50** | 0 | **+** `ContactInfoScreen`<br/>**-** `AddRoomMemberScreen` | Putter on the room uploads list, hide non-essential features |
| 34 | `2025-02-01` | `37eb2f32` | **53** | +3 | **+** `NotificationPreferencesScreen`, `VerificationSetupScreen`, `CalendarScreen` | Start some more screens |
| 35 | `2025-10-25` | `ea714e90` | **54** | +1 | **+** `MonthScreen` | wip calendar shenanigans |
| 36 | `2025-11-17` | `07c4d795` | **58** | +4 | **+** `OneWeekScreen`, `TodoListScreen`, `TwoWeekScreen`, `CalendarSetupRootScreen` | Navigating between calendar screens work. Clean up some imports IntelliJ screwed up. |
| 37 | `2025-12-21` | `6642b005` | **60** | +2 | **+** `WeekScreen`, `CalendarEventEditScreen`, `TodoItemEditorScreen`<br/>**-** `OneWeekScreen` | edit screen |
| 38 | `2026-03-22` | `10cae962` | **61** | +1 | **+** `GriffinPowermateConfigScreen` | Add powermate config screen |
| 39 | `2026-03-28` | `ca793d2a` | **62** | +1 | **+** `NetworkSetupMenu` | Docker is still mostly a mystery |
| 40 | `2026-03-28` | `cf0af378` | **63** | +1 | **+** `SetHostnameScreen` | Hostname set screen works! |
| 41 | `2026-03-29` | `30e4589b` | **64** | +1 | **+** `ActivateConnectionScreen` | Hook up the activate connection screen |
| 42 | `2026-03-31` | `6ca3d2f7` | **65** | +1 | **+** `DummyConnectionListScreen` | that dummy screen looks handsome |
| 43 | `2026-04-04` | `152ba749` | **66** | +1 | **+** `DeviceListScreen` | WIP devices use cases |
| 44 | `2026-04-04` | `7649dbfc` | **67** | +1 | **+** `GetConnectionsUseCaseDebugScreen` | Couple more sub-use-cases work. |
| 45 | `2026-04-04` | `2cb253c3` | **68** | +1 | **+** `GetActiveConnectionsUseCaseDebugScreen` | Another working sub-use-case |
| 46 | `2026-04-05` | `28084c57` | **70** | +2 | **+** `GetDevicesUseCaseDebugScreen`, `NetworkManagerDebugLaunchpad`, `GetConnectionListUseCaseDebugScreen`<br/>**-** `DeviceListScreen` | molecule still makes no sense |
| 47 | `2026-04-06` | `1e770543` | **71** | +1 | **+** `GetConnectionsForApsUseCaseDebugScreen` | Wifi ssid list works but doesn't update. |
| 48 | `2026-04-12` | `c94259ac` | **72** | +1 | **+** `FilterConnectionsListForDevicesUseCaseDebugScreen` | BT Filtering soup |
| 49 | `2026-04-26` | `622e8dce` | **73** | +1 | **+** `PromptSecretScreen` | Add a skeleton to a secret select screen |
| 50 | `2026-04-26` | `5be21e50` | **74** | +1 | **+** `PdfViewerScreen` | Start the PDF viewer |
| 51 | `2026-04-30` | `5df393be` | **75** | +1 | **+** `SmoothGridScrollTest` | Work on the SmoothScroll Grid. Will be used for PDF pages, files, and home screen. |
| 52 | `2026-05-01` | `d404fb21` | **76** | +1 | **+** `PdfPageSelectorScreen` | Wip sidebar |
| 53 | `2026-05-14` | `e4330e7c` | **79** | +3 | **+** `FilePickerScreen`, `VideoPlayerScreen`, `VideoPlayerAppHomeScreen` | Start Video player screen |
| 54 | `2026-08-22` | `fb98789b` | **80** | +1 | **+** `FileManagerScreen` | File manager tool bar wip |
| 55 | `2026-08-26` | `3f6bbca5` | **81** | +1 | **+** `FilePaneDebugScreen` | Start making file sidebars |
| 56 | `2026-09-10` | `f0cbe5f2` | **85** | +4 | **+** `DeleteFileScreen`, `MultiStepOperationProgressScreen`, `PermissionsModifierScreen`, `RenameFileScreen` | File selection on the video player and pdf reader work pretty reliably. |
| 57 | `2026-09-11` | `52d514d1` | **86** | +1 | **+** `FileManagerSettingsScreen` | File manager config screen has persistence. Need to add a folder select mode. |
| 58 | `2026-09-13` | `48f64708` | **87** | +1 | **+** `SnootPhoneMainMenu` | Some more thoughts about multi step operations. Start a scrolling homescreen that can show all the apps. |
| 59 | `2026-09-22` | `510582c7` | **89** | +2 | **+** `ImageViewerScreen`, `SlideShowAppHomeScreen` | Make a service for the slideshow to choreograph the screen transitions. |
| 60 | `2026-10-02` | `b5dbfa58` | **90** | +1 | **+** `SmoothScrollToolbarTest` | Can see why the toolbar + smooth scroll doesn't work. |
| 61 | `2026-10-02` | `500a5716` | **89** | -1 | **-** `FilePickerScreen` | Delete the file picker screen that was unused. |
| 62 | `2026-10-25` | `0e278110` | **91** | +2 | **+** `WeatherAppHomeScreen`, `WeatherAppSettingsScreen` | Start picking away at the weather app. |
| 63 | `2026-11-09` | `f590bf84` | **92** | +1 | **+** `MultiCityListEditorScreen` | Putter on reorderable lists 2 |
| 64 | `2026-11-13` | `af5fb06c` | **93** | +1 | **+** `MapsBackendSettingsScreen` | Merge pull request #20 from linster/routing-client |
| 65 | `2026-11-13` | `5fc9c8cd` | **94** | +1 | **+** `MapTileSourceScreen` | Merge pull request #21 from linster/map-tile-source |
| 66 | `2026-11-13` | `6ef4f74f` | **96** | +2 | **+** `AccountListScreen`, `AddCalDavAccountScreen` | Merge pull request #22 from linster/pim-calendar |
| 67 | `2026-11-13` | `a9980069` | **99** | +3 | **+** `PlacesNearbyScreen`, `PlacesListScreen`, `GuidanceInstructionSettingsScreen` | Merge pull request #23 from linster/routing-hmi |
| 68 | `2026-11-13` | `c920f795` | **100** | +1 | **+** `TimeZoneScreen` | Merge pull request #26 from linster/timezone |
| 69 | `2026-11-15` | `19573228` | **102** | +2 | **+** `AudioSettingsScreen`, `AudioOutputsScreen` | Merge pull request #40 from linster/audio-enhancements |
| 70 | `2026-11-15` | `72e2b1ae` | **103** | +1 | **+** `DateTimeScreen` | Merge pull request #45 from linster/time-settings |
| 71 | `2026-11-15` | `f8b89096` | **106** | +3 | **+** `MailScreen`, `MessageListScreen`, `MessageReaderScreen` | Merge pull request #32 from linster/pim-mail-ui |
| 72 | `2026-11-15` | `099a5e72` | **108** | +2 | **+** `MailComposeScreen`, `ContactPickerScreen` | Merge pull request #33 from linster/pim-mail-util-11.2 |
| 73 | `2026-11-15` | `296ad008` | **111** | +3 | **+** `MailSettingsScreen`, `MailMuteScreen`, `QuickRepliesScreen` | Merge pull request #34 from linster/pim-mail-util-11.3 |
| 74 | `2026-11-15` | `06452052` | **112** | +1 | **+** `EditConnectionScreen` | Merge pull request #38 from linster/pim-knob-fixes |
| 75 | `2026-11-15` | `df0e69e4` | **114** | +2 | **+** `ContactsScreen`, `ContactDetailsScreen` | Merge pull request #41 from linster/pim-contacts-app |
| 76 | `2026-11-15` | `4f7cc6dc` | **115** | +1 | **+** `ContactEditScreen` | Merge pull request #42 from linster/pim-contacts-edit-ui |
| 77 | `2026-11-15` | `50a92315` | **117** | +2 | **+** `PimAccountsScreen`, `AddMailAccountScreen`, `PhoneLoginScreen`<br/>**-** `AccountListScreen` | Merge pull request #46 from linster/pim-accounts-screen |
| 78 | `2026-11-23` | `01572b40` | **118** | +1 | **+** `MapFollowGpsSettingsScreen` | Merge pull request #71 from linster/finish-guidance-ui |
| 79 | `2026-11-26` | `7dc850df` | **119** | +1 | **+** `GpsSettingsScreen` | Merge pull request #75 from linster/gpsd-service |
| 80 | `2026-12-05` | `daf9f89d` | **130** | +11 | **+** `PicoSettingsHomeScreen`, `IBusLogOutputEnabledSettingsScreen`, `AlwaysTurnOnRpiOnStartupSettingsScreen`, `AlwaysTurnScreenOnIbusActivitySettingsScreen`, `VideoSourceOnBootSettingsScreen`, `IBusLogLevelSettingsScreen`, `PrintfLogLevelSettingsScreen`, `ScanProgramOnBootSettingsScreen`, `SendBMBTEncodingPacketOnBootupSettingsScreen`, `VideoEncodingSettingsScreen`, `AspectRatioSettingsScreen` | Merge pull request #91 from linster/pico-config-screens |
| 81 | `2026-12-06` | `3de1e2f8` | **131** | +1 | **+** `DisplayColorTestScreen` | Merge pull request #99 from linster/display-color-test-screens |
| 82 | `2026-12-08` | `94342129` | **133** | +2 | **+** `MusicPlayerScreen`, `MusicQueueScreen` | Merge pull request #122 from linster/music-player-screens-114 |
| 83 | `2026-12-08` | `9794e2b8` | **135** | +2 | **+** `MusicLibraryScreen`, `MusicSettingsScreen` | Merge pull request #123 from linster/music-library-settings-115 |
| 84 | `2026-12-09` | `e1dd27d9` | **136** | +1 | **+** `ExternalDisplaySettingsScreen` | Merge pull request #158 from linster/cardputer-hdmi-tv |
| 85 | `2026-12-09` | `d5541766` | **137** | +1 | **+** `PowerMenuScreen` | Merge pull request #161 from linster/cardputer-power-menu |
| 86 | `2026-12-10` | `9cf48d51` | **138** | +1 | **+** `BatteryDiagnosticsScreen` | Merge pull request #162 from linster/cardputer-battery |
| 87 | `2026-12-10` | `8cd027b8` | **139** | +1 | **+** `CardputerKeyboardSettingsScreen` | Merge pull request #157 from linster/cardputer-keyboard |
| 88 | `2026-12-10` | `7b838c9d` | **140** | +1 | **+** `BacklightSettingsScreen` | Merge pull request #164 from linster/cardputer-backlight |
| 89 | `2026-12-10` | `d6204bbe` | **141** | +1 | **+** `RadioPowerScreen` | Merge pull request #167 from linster/cardputer-radio |
| 90 | `2026-12-10` | `8c26b405` | **142** | +1 | **+** `UsbModeSettingsScreen` | Merge pull request #169 from linster/cardputer-usb |
| 91 | `2026-12-10` | `20f3439a` | **143** | +1 | **+** `ExpansionPortsSettingsScreen` | Merge pull request #170 from linster/cardputer-expansion-ports |
| 92 | `2026-12-11` | `9a1ee26a` | **144** | +1 | **+** `ReorderableListTestScreen` | Merge pull request #177 from linster/reorderable-lists |
| 93 | `2026-12-11` | `72830910` | **145** | +1 | **+** `OnDemandBackendsSettingsScreen` | Merge pull request #186 from linster/register-ondemand-backends-screen |
| 94 | `2026-12-12` | `53ca7e09` | **146** | +1 | **+** `CalendarListScreen` | Merge pull request #190 from linster/pim-timeouts-and-grace-period |
| 95 | `2026-12-13` | `26a08d28` | **150** | +4 | **+** `OobeWelcomeScreen`, `OobeBackendsScreen`, `OobePimSetupScreen`, `OobeCompleteScreen` | Merge pull request #196 from linster/oobe-setup-wizard |
| 96 | `2026-12-20` | `ceab7c55` | **151** | +1 | **+** `MatrixAccountsScreen` | Merge pull request #197 from linster/matrix-multi-server |
| 97 | `2026-12-20` | `d236bb2f` | **154** | +3 | **+** `OobeWifiScreen`, `OobeTimezoneScreen`, `OobeThemeScreen` | Merge pull request #209 from linster/oobe-followup-194 |
| 98 | `2026-12-20` | `91500620` | **155** | +1 | **+** `VideoTranscodeScreen` | Merge pull request #210 from linster/video-transcode-phase1-198 |
| 99 | `2026-12-20` | `e1fdd1b7` | **156** | +1 | **+** `MultiCityWeatherListScreen` | Merge pull request #211 from linster/weather-multicity-173 |
| 100 | `2026-12-20` | `7734083d` | **158** | +2 | **+** `NewsreaderHomeScreen`, `NewsreaderSettingsScreen` | Merge pull request #214 from linster/newsreader-matrix-202 |
| 101 | `2026-12-20` | `a10826b9` | **159** | +1 | **+** `DripFeedCardDetailsScreen` | Merge pull request #218 from linster/newsreader-feed-details-204-205 |
| 102 | `2026-12-20` | `88dd0ca5` | **160** | +1 | **+** `WeatherSevenDayForecastScreen` | Merge pull request #225 from linster/weather-forecast-212 |
| 103 | `2026-12-20` | `cf9d15e3` | **163** | +3 | **+** `ConnectionEditorScreen`, `ConnectionIpConfigScreen`, `ConnectionStaticRoutesScreen` | Merge pull request #226 from linster/nm-edit-connection-166 |
| 104 | `2026-12-21` | `73cf213a` | **165** | +2 | **+** `AutoSlideshowScreen`, `AutoSlideshowSettingsScreen` | Merge pull request #227 from linster/auto-slideshow-200 |
| 105 | `2026-12-25` | `1554d68e` | **166** | +1 | **+** `PhotoBoothScreen` | Merge pull request #235 from linster/photo-booth-231 |
| 106 | `2026-12-25` | `7d43cf0b` | **168** | +2 | **+** `ImmichClientHomeScreen`, `ImmichSettingsScreen` | Merge pull request #238 from linster/immich-photo-booth-232 |
| 107 | `2026-12-25` | `c4f4294b` | **170** | +2 | **+** `ImmichAlbumsScreen`, `ImmichPhotoGridScreen` | Merge pull request #240 from linster/immich-grid-album-viewer |
| 108 | `2026-12-28` | `9b4187b0` | **171** | +1 | **+** `PhotoCollectionGridScreen` | Merge pull request #253 from linster/email-attachments-242 |
| 109 | `2026-12-28` | `7b48bd50` | **172** | +1 | **+** `CacheSettingsScreen` | Merge pull request #256 from linster/image-collection-adoption-255 |
| 110 | `2026-12-28` | `9b728fde` | **175** | +3 | **+** `LockCheckScreen`, `SecuritySettingsScreen`, `PinAttemptHistoryScreen` | Merge pull request #257 from linster/hmi-lock-70 |
| 111 | `2026-12-28` | `a8240443` | **176** | +1 | **+** `VideoPlaylistEditorScreen` | Merge pull request #262 from linster/video-playlists-8 |
| 112 | `2026-12-28` | `c3a3e8e9` | **183** | +7 | **+** `HyperTextExplorerScreen`, `ScreenDocPartitionExplorerScreen`, `HelpScreen`, `ArchiverHomeScreen`, `ArchiveCompressScreen`, `ArchiveExtractScreen`, `ArchiveInspectScreen` | Merge pull request #266 from linster/hypertext-explorer-104 |

# Generated `@ScreenDoc` Navigation Graphs (100% App Coverage)

Generated directly from `composeApp` using PR #106's kapt processor (`./gradlew :composeApp:kaptKotlinDesktop`).

- **Coverage:** **135 / 135** concrete `NavigationNode` classes documented (**0 undocumented**)
- **Result-returning screens (`NavigationNode<R>`):** **18** automatically inferred with sealed variants (purple `[[...]]` subroutine shapes)
- **Root menu context:** Partitions reachable from `BMWMainMenu` or containing `@AllowsGoRoot` screens automatically render `BMWMainMenu (root menu)` in green
- **Sub-screen panes (`@ScreenDoc.SubScreen`):** **24** (0 broken references, 0 unreferenced)
- **Partitions:** **19 / 19** emitted and validated with Graphviz `dot -Tsvg`
- **Full report:** [`report.md`](report.md)
- **Full 135-screen graphs:** [`all-screens.mmd`](all-screens.mmd) / [`all-screens.dot`](all-screens.dot) · [`partition-allpartitions.mmd`](partition-allpartitions.mmd) / [`partition-allpartitions.dot`](partition-allpartitions.dot)

## Table of Contents

- [1. Main Menus](#1-main-menus) (`partition-mainmenus.mmd`)
- [2. Navigation (Combined: Map + POI + Guidance)](#2-navigation-combined-map--poi--guidance) (`partition-navigation.mmd`)
- [3. Map, Places & Map Settings](#3-map-places--map-settings) (`partition-map.mmd`)
- [4. Guidance](#4-guidance) (`partition-guidance.mmd`)
- [5. Guidance — Full Edges Mode (`-PscreenDocShowAllEdges=true`)](#5-guidance--full-edges-mode--pscreendocshowalledgestrue) (`partition-guidance-all-edges.mmd`)
- [6. POI Management](#6-poi-management) (`partition-poi.mmd`)
- [7. PIM (Combined: Mail + Calendar + Contacts + Accounts)](#7-pim-combined-mail--calendar--contacts--accounts) (`partition-pim.mmd`)
- [8. PIM: Mail](#8-pim-mail) (`partition-mail.mmd`)
- [9. PIM: Calendar & Todo](#9-pim-calendar--todo) (`partition-calendar.mmd`)
- [10. PIM: Contacts](#10-pim-contacts) (`partition-contacts.mmd`)
- [11. Matrix Chat](#11-matrix-chat) (`partition-matrixchat.mmd`)
- [12. Matrix Chat — Full Edges Mode (`-PscreenDocShowAllEdges=true`)](#12-matrix-chat--full-edges-mode--pscreendocshowalledgestrue) (`partition-matrixchat-all-edges.mmd`)
- [13. Apps (File Manager, Gallery, PDF, Video, Weather, Audio)](#13-apps-file-manager-gallery-pdf-video-weather-audio) (`partition-apps.mmd`)
- [14. Music Player (MPD)](#14-music-player-mpd) (`partition-music.mmd`)
- [15. Settings (General HMI Settings)](#15-settings-general-hmi-settings) (`partition-settings.mmd`)
- [16. Car Platform](#16-car-platform) (`partition-carplatform.mmd`)
- [17. Pico Settings](#17-pico-settings) (`partition-picosettings.mmd`)
- [18. Bluetooth Pairing](#18-bluetooth-pairing) (`partition-bluetooth.mmd`)
- [19. Network](#19-network) (`partition-network.mmd`)
- [20. Debug & HMI Test Screens](#20-debug--hmi-test-screens) (`partition-debug.mmd`)

---

## 1. Main Menus

Top-level HMI launcher menus (`BMWMainMenu`, `SnootPhoneMainMenu`, and startup entrypoint `EmptyMenu`). (`partition-mainmenus.mmd`)

```mermaid
%% Partition: MainMenus
%% Top-level HMI launcher menus (BMWMainMenu and SnootPhoneMainMenu)
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/>[⌂ Root]"]:::rootScreen
    n_ca_stefanm_ibus_gui_menu_EmptyMenu["EmptyMenu"]:::screen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu["SnootPhoneMainMenu"]:::screen

    n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen["FileManagerScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_apps_gallery_SlideShowAppHomeScreen["SlideShowAppHomeScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen["MusicPlayerScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_apps_pdfViewer_PdfViewerScreen["PdfViewerScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_apps_videoPlayer_VideoPlayerAppHomeScreen["VideoPlayerAppHomeScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_apps_weather_WeatherAppHomeScreen["WeatherAppHomeScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_audio_NowPlayingMenu["NowPlayingMenu<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen["ChatAppHomeScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu["SettingsRootMenu<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen["MapScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen["CalendarScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactsScreen["ContactsScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_pim_email_views_MailScreen["MailScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"GPS-Navigation"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Matrix Chat"| n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Calendar"| n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Mail"| n_ca_stefanm_ibus_gui_pim_email_views_MailScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Contacts"| n_ca_stefanm_ibus_gui_pim_contacts_views_ContactsScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Now Playing"| n_ca_stefanm_ibus_gui_audio_NowPlayingMenu
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Music Player"| n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"PdfViewer"| n_ca_stefanm_ibus_gui_apps_pdfViewer_PdfViewerScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"File manager"| n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"More Apps..."| n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Settings"| n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Video Player"| n_ca_stefanm_ibus_gui_apps_videoPlayer_VideoPlayerAppHomeScreen
    n_ca_stefanm_ibus_gui_menu_EmptyMenu -->|"Auto-redirect on launch"| n_ca_stefanm_ibus_gui_menu_BMWMainMenu
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"GPS-Navigation"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"Matrix Chat"| n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"Calendar"| n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"Mail"| n_ca_stefanm_ibus_gui_pim_email_views_MailScreen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"Contacts"| n_ca_stefanm_ibus_gui_pim_contacts_views_ContactsScreen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"Now Playing"| n_ca_stefanm_ibus_gui_audio_NowPlayingMenu
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"Music Player"| n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"PDF Viewer"| n_ca_stefanm_ibus_gui_apps_pdfViewer_PdfViewerScreen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"File Manager"| n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"Video Player"| n_ca_stefanm_ibus_gui_apps_videoPlayer_VideoPlayerAppHomeScreen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"Slideshow"| n_ca_stefanm_ibus_gui_apps_gallery_SlideShowAppHomeScreen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"Weather"| n_ca_stefanm_ibus_gui_apps_weather_WeatherAppHomeScreen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu -->|"Settings"| n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu
```

---

## 2. Navigation (Combined: Map + POI + Guidance)

Combined view of all navigation screens (`@NavigationScreenDocPartition`). (`partition-navigation.mmd`)

```mermaid
%% Partition: Navigation
%% All screens related to navigation (Map, POI, Guidance)
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen["GuidanceSetupScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen[["InGuidanceSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen[["RouteTerminatedSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
    subgraph n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen_group["SetupRouteSubScreen"]
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen[["SetupRouteSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen__sub_openLocationChooser(["openLocationChooser"]):::subScreen
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen --> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen__sub_openLocationChooser
    end
    subgraph n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen_group["MapScreen"]
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen[["MapScreen<br/>[↩ returns MapScreenResult: PointSelectedResult] [⌂ Root]"]]:::resultScreen
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_modifyViewMenu(["modifyViewMenu<br/>[× Close parent]"]):::subScreen
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_guidanceMenu(["guidanceMenu"]):::subScreen
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_poiOverlayMenu(["poiOverlayMenu"]):::subScreen
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_selectablePoiSideMenu(["selectablePoiSideMenu"]):::subScreen
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen --> n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_modifyViewMenu
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen --> n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_guidanceMenu
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen --> n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_poiOverlayMenu
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen --> n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_selectablePoiSideMenu
    end
    subgraph n_ca_stefanm_ibus_gui_map_places_PlacesListScreen_group["PlacesListScreen"]
        n_ca_stefanm_ibus_gui_map_places_PlacesListScreen["PlacesListScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_map_places_PlacesListScreen__sub_placePane(["placePane"]):::subScreen
        n_ca_stefanm_ibus_gui_map_places_PlacesListScreen --> n_ca_stefanm_ibus_gui_map_places_PlacesListScreen__sub_placePane
    end
    n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen["PlacesNearbyScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_poi_CreateOrEditPoiScreen["CreateOrEditPoiScreen<br/>[↩ Back]"]:::screen
    subgraph n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen_group["PoiManagerScreen"]
        n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen["PoiManagerScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen__sub_viewPoi(["viewPoi"]):::subScreen
        n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen --> n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen__sub_viewPoi
    end
    n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen[["PoiSelectorScreen<br/>[↩ returns PoiSelectionResult: NothingSelected | PoiSelected]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_map_settings_GpsSettingsScreen["GpsSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_GuidanceInstructionSettingsScreen["GuidanceInstructionSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapCenterSettingsScreen["MapCenterSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapFollowGpsSettingsScreen["MapFollowGpsSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen["MapSettingsMainScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapTileDownloaderScreen["MapTileDownloaderScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapTileSourceScreen["MapTileSourceScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapsBackendSettingsScreen["MapsBackendSettingsScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"GPS-Navigation"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen -->|"Setting up / ready"| n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen -->|"In guidance"| n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen -->|"Terminated"| n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen -->|"Back to Map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen --> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start / End on Map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start / End from POIs"| n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select from POI Search"| n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen
    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen -->|"Guidance Setup"| n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen -->|"Manage POIs"| n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen
    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen -->|"Places Nearby"| n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen
    n_ca_stefanm_ibus_gui_map_places_PlacesListScreen --> n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen --> n_ca_stefanm_ibus_gui_map_places_PlacesListScreen
    n_ca_stefanm_ibus_gui_map_poi_CreateOrEditPoiScreen -->|"Pick location on map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen -->|"Create / Edit POI"| n_ca_stefanm_ibus_gui_map_poi_CreateOrEditPoiScreen
    n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen -->|"View on map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_settings_MapCenterSettingsScreen -->|"Pick Default Center..."| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Map Tile Source"| n_ca_stefanm_ibus_gui_map_settings_MapTileSourceScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Download Map Tiles"| n_ca_stefanm_ibus_gui_map_settings_MapTileDownloaderScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Set Default Center"| n_ca_stefanm_ibus_gui_map_settings_MapCenterSettingsScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Follow GPS"| n_ca_stefanm_ibus_gui_map_settings_MapFollowGpsSettingsScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"GPS"| n_ca_stefanm_ibus_gui_map_settings_GpsSettingsScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Maps Backend"| n_ca_stefanm_ibus_gui_map_settings_MapsBackendSettingsScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Guidance Instructions"| n_ca_stefanm_ibus_gui_map_settings_GuidanceInstructionSettingsScreen
    n_ca_stefanm_ibus_gui_map_settings_MapTileDownloaderScreen -->|"Pick download center"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
```

---

## 3. Map, Places & Map Settings

Map viewport, Places search, and Map Settings (`@MapScreenDocPartition`). (`partition-map.mmd`)

```mermaid
%% Partition: Map
%% Map, Places, and Map Settings screens
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    subgraph n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen_group["MapScreen"]
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen[["MapScreen<br/>[↩ returns MapScreenResult: PointSelectedResult] [⌂ Root]"]]:::resultScreen
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_modifyViewMenu(["modifyViewMenu<br/>[× Close parent]"]):::subScreen
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_guidanceMenu(["guidanceMenu"]):::subScreen
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_poiOverlayMenu(["poiOverlayMenu"]):::subScreen
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_selectablePoiSideMenu(["selectablePoiSideMenu"]):::subScreen
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen --> n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_modifyViewMenu
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen --> n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_guidanceMenu
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen --> n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_poiOverlayMenu
        n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen --> n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen__sub_selectablePoiSideMenu
    end
    subgraph n_ca_stefanm_ibus_gui_map_places_PlacesListScreen_group["PlacesListScreen"]
        n_ca_stefanm_ibus_gui_map_places_PlacesListScreen["PlacesListScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_map_places_PlacesListScreen__sub_placePane(["placePane"]):::subScreen
        n_ca_stefanm_ibus_gui_map_places_PlacesListScreen --> n_ca_stefanm_ibus_gui_map_places_PlacesListScreen__sub_placePane
    end
    n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen["PlacesNearbyScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_GpsSettingsScreen["GpsSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_GuidanceInstructionSettingsScreen["GuidanceInstructionSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapCenterSettingsScreen["MapCenterSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapFollowGpsSettingsScreen["MapFollowGpsSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen["MapSettingsMainScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapTileDownloaderScreen["MapTileDownloaderScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapTileSourceScreen["MapTileSourceScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapsBackendSettingsScreen["MapsBackendSettingsScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen["GuidanceSetupScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen["PoiManagerScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"GPS-Navigation"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen -->|"Guidance Setup"| n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen -->|"Manage POIs"| n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen
    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen -->|"Places Nearby"| n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen
    n_ca_stefanm_ibus_gui_map_places_PlacesListScreen --> n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen --> n_ca_stefanm_ibus_gui_map_places_PlacesListScreen
    n_ca_stefanm_ibus_gui_map_settings_MapCenterSettingsScreen -->|"Pick Default Center..."| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Map Tile Source"| n_ca_stefanm_ibus_gui_map_settings_MapTileSourceScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Download Map Tiles"| n_ca_stefanm_ibus_gui_map_settings_MapTileDownloaderScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Set Default Center"| n_ca_stefanm_ibus_gui_map_settings_MapCenterSettingsScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Follow GPS"| n_ca_stefanm_ibus_gui_map_settings_MapFollowGpsSettingsScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"GPS"| n_ca_stefanm_ibus_gui_map_settings_GpsSettingsScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Maps Backend"| n_ca_stefanm_ibus_gui_map_settings_MapsBackendSettingsScreen
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen -->|"Guidance Instructions"| n_ca_stefanm_ibus_gui_map_settings_GuidanceInstructionSettingsScreen
    n_ca_stefanm_ibus_gui_map_settings_MapTileDownloaderScreen -->|"Pick download center"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
```

---

## 4. Guidance

Route guidance setup, active guidance, and termination screens (`@GuidanceScreenDocPartition`). (`partition-guidance.mmd`)

```mermaid
%% Partition: Guidance
%% Screens shown when setting up or in a route guidance
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen["GuidanceSetupScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen[["InGuidanceSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen[["RouteTerminatedSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
    subgraph n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen_group["SetupRouteSubScreen"]
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen[["SetupRouteSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen__sub_openLocationChooser(["openLocationChooser"]):::subScreen
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen --> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen__sub_openLocationChooser
    end
    n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen[["PoiSelectorScreen<br/>[↩ returns PoiSelectionResult: NothingSelected | PoiSelected]"]]:::resultScreen

    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen["MapScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen["PlacesNearbyScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen -->|"Setting up / ready"| n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen -->|"In guidance"| n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen -->|"Terminated"| n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen -->|"Back to Map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen --> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start / End on Map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start / End from POIs"| n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select from POI Search"| n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen
```

---

## 5. Guidance — Full Edges Mode (`-PscreenDocShowAllEdges=true`)

Same Guidance partition rendered with explicit `@AllowsGoBack` / `@AllowsGoRoot` edges. (`partition-guidance-all-edges.mmd`)

```mermaid
%% Partition: Guidance
%% Screens shown when setting up or in a route guidance
%% Mode: all edges
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen["GuidanceSetupScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen[["InGuidanceSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen[["RouteTerminatedSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
    subgraph n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen_group["SetupRouteSubScreen"]
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen[["SetupRouteSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen__sub_openLocationChooser(["openLocationChooser"]):::subScreen
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen --> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen__sub_openLocationChooser
    end
    n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen[["PoiSelectorScreen<br/>[↩ returns PoiSelectionResult: NothingSelected | PoiSelected]"]]:::resultScreen

    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen["MapScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen["PlacesNearbyScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen -->|"Setting up / ready"| n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen -->|"In guidance"| n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen -->|"Terminated"| n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen -->|"Back to Map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen --> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start / End on Map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start / End from POIs"| n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select from POI Search"| n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen

    %% Explicit GoBack / GoRoot edges (screendoc.showAllEdges=true)
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen -. "returns SubScreenResult (GO_BACK | STATE_CHANGED)" .-> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen -. "returns SubScreenResult (GO_BACK | STATE_CHANGED)" .-> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -. "returns SubScreenResult (GO_BACK | STATE_CHANGED)" .-> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen -. "returns PoiSelectionResult (NothingSelected | PoiSelected)" .-> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen
```

---

## 6. POI Management

Points of Interest browser, editor, and selector screens (`@PoiScreenDocPartition`). (`partition-poi.mmd`)

```mermaid
%% Partition: POI
%% Points of Interest management screens
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_map_poi_CreateOrEditPoiScreen["CreateOrEditPoiScreen<br/>[↩ Back]"]:::screen
    subgraph n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen_group["PoiManagerScreen"]
        n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen["PoiManagerScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen__sub_viewPoi(["viewPoi"]):::subScreen
        n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen --> n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen__sub_viewPoi
    end
    n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen[["PoiSelectorScreen<br/>[↩ returns PoiSelectionResult: NothingSelected | PoiSelected]"]]:::resultScreen

    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen["MapScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_map_poi_CreateOrEditPoiScreen -->|"Pick location on map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen -->|"Create / Edit POI"| n_ca_stefanm_ibus_gui_map_poi_CreateOrEditPoiScreen
    n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen -->|"View on map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
```

---

## 7. PIM (Combined: Mail + Calendar + Contacts + Accounts)

Combined Personal Information Manager screens (`@PimScreenDocPartition`). (`partition-pim.mmd`)

```mermaid
%% Partition: PIM
%% Personal Information Manager screens (Mail, Calendar, Contacts, Accounts)
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    n_ca_stefanm_ibus_gui_pim_accounts_views_AddMailAccountScreen["AddMailAccountScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_accounts_views_PhoneLoginScreen["PhoneLoginScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen["PimAccountsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen["CalendarScreen<br/>[↩ Back] [⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_setup_views_AddCalDavAccountScreen["AddCalDavAccountScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_setup_views_CalendarSetupRootScreen["CalendarSetupRootScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_MonthScreen["MonthScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_TodoListScreen["TodoListScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_TwoWeekScreen["TwoWeekScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_WeekScreen["WeekScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_editor_CalendarEventEditScreen["CalendarEventEditScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_editor_TodoItemEditorScreen["TodoItemEditorScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_contacts_picker_ContactPickerScreen[["ContactPickerScreen<br/>[↩ returns ContactPickerScreen.Result: Picked]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactDetailsScreen["ContactDetailsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactEditScreen["ContactEditScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactsScreen["ContactsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_MailComposeScreen["MailComposeScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_MailScreen["MailScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_MessageListScreen["MessageListScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_MessageReaderScreen["MessageReaderScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_MailMuteScreen["MailMuteScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_MailSettingsScreen["MailSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_QuickRepliesScreen["QuickRepliesScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Calendar"| n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Mail"| n_ca_stefanm_ibus_gui_pim_email_views_MailScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Contacts"| n_ca_stefanm_ibus_gui_pim_contacts_views_ContactsScreen
    n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen --> n_ca_stefanm_ibus_gui_pim_accounts_views_AddMailAccountScreen
    n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen --> n_ca_stefanm_ibus_gui_pim_calendar_setup_views_AddCalDavAccountScreen
    n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen --> n_ca_stefanm_ibus_gui_pim_accounts_views_PhoneLoginScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen -->|"Month view"| n_ca_stefanm_ibus_gui_pim_calendar_views_MonthScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen -->|"1 / 3 / 5 Day view"| n_ca_stefanm_ibus_gui_pim_calendar_views_WeekScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen -->|"Todo list"| n_ca_stefanm_ibus_gui_pim_calendar_views_TodoListScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen -->|"New Event"| n_ca_stefanm_ibus_gui_pim_calendar_views_editor_CalendarEventEditScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen -->|"Calendar Setup"| n_ca_stefanm_ibus_gui_pim_calendar_setup_views_CalendarSetupRootScreen
    n_ca_stefanm_ibus_gui_pim_calendar_setup_views_CalendarSetupRootScreen -->|"Accounts"| n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen
    n_ca_stefanm_ibus_gui_pim_calendar_views_TodoListScreen -->|"Create / edit to-do"| n_ca_stefanm_ibus_gui_pim_calendar_views_editor_TodoItemEditorScreen
    n_ca_stefanm_ibus_gui_pim_calendar_views_TwoWeekScreen --> n_ca_stefanm_ibus_gui_pim_calendar_views_WeekScreen
    n_ca_stefanm_ibus_gui_pim_calendar_views_WeekScreen -->|"Create / edit event"| n_ca_stefanm_ibus_gui_pim_calendar_views_editor_CalendarEventEditScreen
    n_ca_stefanm_ibus_gui_pim_calendar_views_WeekScreen -->|"New to-do"| n_ca_stefanm_ibus_gui_pim_calendar_views_editor_TodoItemEditorScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactDetailsScreen --> n_ca_stefanm_ibus_gui_pim_email_views_MailComposeScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactDetailsScreen --> n_ca_stefanm_ibus_gui_pim_contacts_views_ContactEditScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactEditScreen --> n_ca_stefanm_ibus_gui_pim_contacts_views_ContactDetailsScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactsScreen --> n_ca_stefanm_ibus_gui_pim_contacts_views_ContactDetailsScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactsScreen --> n_ca_stefanm_ibus_gui_pim_contacts_views_ContactEditScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MailComposeScreen --> n_ca_stefanm_ibus_gui_pim_contacts_picker_ContactPickerScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MailScreen --> n_ca_stefanm_ibus_gui_pim_email_views_MessageListScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MailScreen --> n_ca_stefanm_ibus_gui_pim_email_views_MailComposeScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MailScreen --> n_ca_stefanm_ibus_gui_pim_email_views_settings_MailSettingsScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MessageListScreen --> n_ca_stefanm_ibus_gui_pim_email_views_MessageReaderScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MessageReaderScreen --> n_ca_stefanm_ibus_gui_pim_email_views_MailComposeScreen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_MailSettingsScreen --> n_ca_stefanm_ibus_gui_pim_email_views_settings_MailMuteScreen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_MailSettingsScreen --> n_ca_stefanm_ibus_gui_pim_email_views_settings_QuickRepliesScreen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_MailSettingsScreen --> n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen
```

---

## 8. PIM: Mail

Email mailboxes, message list, reader, compose, and mail settings (`@MailScreenDocPartition`). (`partition-mail.mmd`)

```mermaid
%% Partition: Mail
%% PIM Email screens (mailboxes, reading, composing, mail settings)
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MailComposeScreen["MailComposeScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_MailScreen["MailScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_MessageListScreen["MessageListScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_MessageReaderScreen["MessageReaderScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_MailMuteScreen["MailMuteScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_MailSettingsScreen["MailSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_QuickRepliesScreen["QuickRepliesScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen["PimAccountsScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_pim_contacts_picker_ContactPickerScreen["ContactPickerScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Mail"| n_ca_stefanm_ibus_gui_pim_email_views_MailScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MailComposeScreen --> n_ca_stefanm_ibus_gui_pim_contacts_picker_ContactPickerScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MailScreen --> n_ca_stefanm_ibus_gui_pim_email_views_MessageListScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MailScreen --> n_ca_stefanm_ibus_gui_pim_email_views_MailComposeScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MailScreen --> n_ca_stefanm_ibus_gui_pim_email_views_settings_MailSettingsScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MessageListScreen --> n_ca_stefanm_ibus_gui_pim_email_views_MessageReaderScreen
    n_ca_stefanm_ibus_gui_pim_email_views_MessageReaderScreen --> n_ca_stefanm_ibus_gui_pim_email_views_MailComposeScreen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_MailSettingsScreen --> n_ca_stefanm_ibus_gui_pim_email_views_settings_MailMuteScreen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_MailSettingsScreen --> n_ca_stefanm_ibus_gui_pim_email_views_settings_QuickRepliesScreen
    n_ca_stefanm_ibus_gui_pim_email_views_settings_MailSettingsScreen --> n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen
```

---

## 9. PIM: Calendar & Todo

Calendar views, event editor, todo list, and setup (`@CalendarScreenDocPartition`). (`partition-calendar.mmd`)

```mermaid
%% Partition: Calendar
%% PIM Calendar and Todo list screens
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen["CalendarScreen<br/>[↩ Back] [⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_setup_views_AddCalDavAccountScreen["AddCalDavAccountScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_setup_views_CalendarSetupRootScreen["CalendarSetupRootScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_MonthScreen["MonthScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_TodoListScreen["TodoListScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_TwoWeekScreen["TwoWeekScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_WeekScreen["WeekScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_editor_CalendarEventEditScreen["CalendarEventEditScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_views_editor_TodoItemEditorScreen["TodoItemEditorScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen["PimAccountsScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Calendar"| n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen -->|"Month view"| n_ca_stefanm_ibus_gui_pim_calendar_views_MonthScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen -->|"1 / 3 / 5 Day view"| n_ca_stefanm_ibus_gui_pim_calendar_views_WeekScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen -->|"Todo list"| n_ca_stefanm_ibus_gui_pim_calendar_views_TodoListScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen -->|"New Event"| n_ca_stefanm_ibus_gui_pim_calendar_views_editor_CalendarEventEditScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen -->|"Calendar Setup"| n_ca_stefanm_ibus_gui_pim_calendar_setup_views_CalendarSetupRootScreen
    n_ca_stefanm_ibus_gui_pim_calendar_setup_views_CalendarSetupRootScreen -->|"Accounts"| n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen
    n_ca_stefanm_ibus_gui_pim_calendar_views_TodoListScreen -->|"Create / edit to-do"| n_ca_stefanm_ibus_gui_pim_calendar_views_editor_TodoItemEditorScreen
    n_ca_stefanm_ibus_gui_pim_calendar_views_TwoWeekScreen --> n_ca_stefanm_ibus_gui_pim_calendar_views_WeekScreen
    n_ca_stefanm_ibus_gui_pim_calendar_views_WeekScreen -->|"Create / edit event"| n_ca_stefanm_ibus_gui_pim_calendar_views_editor_CalendarEventEditScreen
    n_ca_stefanm_ibus_gui_pim_calendar_views_WeekScreen -->|"New to-do"| n_ca_stefanm_ibus_gui_pim_calendar_views_editor_TodoItemEditorScreen
```

---

## 10. PIM: Contacts

Contacts list, detail, editor, and contact picker (`@ContactsScreenDocPartition`). (`partition-contacts.mmd`)

```mermaid
%% Partition: Contacts
%% PIM Contacts directory, editor, and picker screens
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    n_ca_stefanm_ibus_gui_pim_contacts_picker_ContactPickerScreen[["ContactPickerScreen<br/>[↩ returns ContactPickerScreen.Result: Picked]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactDetailsScreen["ContactDetailsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactEditScreen["ContactEditScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactsScreen["ContactsScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_pim_email_views_MailComposeScreen["MailComposeScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Contacts"| n_ca_stefanm_ibus_gui_pim_contacts_views_ContactsScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactDetailsScreen --> n_ca_stefanm_ibus_gui_pim_email_views_MailComposeScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactDetailsScreen --> n_ca_stefanm_ibus_gui_pim_contacts_views_ContactEditScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactEditScreen --> n_ca_stefanm_ibus_gui_pim_contacts_views_ContactDetailsScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactsScreen --> n_ca_stefanm_ibus_gui_pim_contacts_views_ContactDetailsScreen
    n_ca_stefanm_ibus_gui_pim_contacts_views_ContactsScreen --> n_ca_stefanm_ibus_gui_pim_contacts_views_ContactEditScreen
```

---

## 11. Matrix Chat

Matrix chat client screens (`@MatrixChatScreenDocPartition`). (`partition-matrixchat.mmd`)

```mermaid
%% Partition: MatrixChat
%% Matrix chat client screens (rooms, messaging, members, setup, login)
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen["ChatAppHomeScreen<br/>[↩ Back] [⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_chat_screens_chat_ContactInfoScreen["ContactInfoScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_chat_screens_chat_CreateRoomScreen["CreateRoomScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_chat_screens_chat_PersonPickerScreen[["PersonPickerScreen<br/>[↩ returns PersonPickerResult: ChosenPerson | NoChoiceMade]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomInfoScreen["RoomInfoScreen<br/>[↩ Back] [⌂ Root]"]:::screen
    subgraph n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen_group["RoomSelectorScreen"]
        n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen[["RoomSelectorScreen<br/>[↩ returns RoomSelectorResult: DmSelected | NoSelection | RoomSelected] [⌂ Root]"]]:::resultScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen__sub_roomSelectionMenu(["roomSelectionMenu"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen --> n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen__sub_roomSelectionMenu
    end
    subgraph n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen_group["ChatRoomScreen"]
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen["ChatRoomScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomPopupMenu(["roomPopupMenu<br/>[× Close parent]"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_writeMessage(["writeMessage"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_pollVoter(["pollVoter"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomSettings(["roomSettings"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen --> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomPopupMenu
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen --> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_pollVoter
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomPopupMenu --> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_writeMessage
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomPopupMenu --> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomSettings
    end
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_PictureViewerScreen["PictureViewerScreen<br/>[↩ Back]"]:::screen
    subgraph n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen_group["RoomMembersListScreen"]
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen["RoomMembersListScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen__sub_userInfoMenu(["userInfoMenu"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen --> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen__sub_userInfoMenu
    end
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomUploadsList["RoomUploadsList"]:::screen
    subgraph n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot_group["ChatSetupMenuRoot"]
        n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot["ChatSetupMenuRoot<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot__sub_serviceControl(["serviceControl"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot --> n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot__sub_serviceControl
    end
    n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen[["LoginScreen<br/>[↩ returns LoginScreenResult: Success] [⌂ Root]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_NotificationPreferencesScreen["NotificationPreferencesScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_chat_screens_setup_VerificationSetupScreen["VerificationSetupScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Matrix Chat"| n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen -->|"If not logged in"| n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen -->|"Most recent room / DM"| n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen -->|"Select room"| n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen -->|"Settings"| n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen -->|"More info..."| n_ca_stefanm_ibus_gui_chat_screens_chat_RoomInfoScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen -->|"Room Uploads List"| n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomUploadsList
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen -->|"Room Members List"| n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen -->|"More info..."| n_ca_stefanm_ibus_gui_chat_screens_chat_ContactInfoScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomUploadsList -->|"View picture (TODO)"| n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_PictureViewerScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot -->|"Login"| n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot -->|"Notifications"| n_ca_stefanm_ibus_gui_chat_screens_setup_NotificationPreferencesScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot -->|"Verification"| n_ca_stefanm_ibus_gui_chat_screens_setup_VerificationSetupScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen -->|"Login failed -> Matrix Settings"| n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot
    n_ca_stefanm_ibus_gui_chat_screens_setup_NotificationPreferencesScreen -->|"Select room"| n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen
```

---

## 12. Matrix Chat — Full Edges Mode (`-PscreenDocShowAllEdges=true`)

Same Matrix Chat partition rendered with explicit `@AllowsGoBack` / `@AllowsGoRoot` edges. (`partition-matrixchat-all-edges.mmd`)

```mermaid
%% Partition: MatrixChat
%% Matrix chat client screens (rooms, messaging, members, setup, login)
%% Mode: all edges
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen["ChatAppHomeScreen<br/>[↩ Back] [⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_chat_screens_chat_ContactInfoScreen["ContactInfoScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_chat_screens_chat_CreateRoomScreen["CreateRoomScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_chat_screens_chat_PersonPickerScreen[["PersonPickerScreen<br/>[↩ returns PersonPickerResult: ChosenPerson | NoChoiceMade]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomInfoScreen["RoomInfoScreen<br/>[↩ Back] [⌂ Root]"]:::screen
    subgraph n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen_group["RoomSelectorScreen"]
        n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen[["RoomSelectorScreen<br/>[↩ returns RoomSelectorResult: DmSelected | NoSelection | RoomSelected] [⌂ Root]"]]:::resultScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen__sub_roomSelectionMenu(["roomSelectionMenu"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen --> n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen__sub_roomSelectionMenu
    end
    subgraph n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen_group["ChatRoomScreen"]
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen["ChatRoomScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomPopupMenu(["roomPopupMenu<br/>[× Close parent]"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_writeMessage(["writeMessage"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_pollVoter(["pollVoter"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomSettings(["roomSettings"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen --> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomPopupMenu
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen --> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_pollVoter
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomPopupMenu --> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_writeMessage
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomPopupMenu --> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen__sub_roomSettings
    end
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_PictureViewerScreen["PictureViewerScreen<br/>[↩ Back]"]:::screen
    subgraph n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen_group["RoomMembersListScreen"]
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen["RoomMembersListScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen__sub_userInfoMenu(["userInfoMenu"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen --> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen__sub_userInfoMenu
    end
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomUploadsList["RoomUploadsList"]:::screen
    subgraph n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot_group["ChatSetupMenuRoot"]
        n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot["ChatSetupMenuRoot<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot__sub_serviceControl(["serviceControl"]):::subScreen
        n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot --> n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot__sub_serviceControl
    end
    n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen[["LoginScreen<br/>[↩ returns LoginScreenResult: Success] [⌂ Root]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_NotificationPreferencesScreen["NotificationPreferencesScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_chat_screens_setup_VerificationSetupScreen["VerificationSetupScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Matrix Chat"| n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen -->|"If not logged in"| n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen -->|"Most recent room / DM"| n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen -->|"Select room"| n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen -->|"Settings"| n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen -->|"More info..."| n_ca_stefanm_ibus_gui_chat_screens_chat_RoomInfoScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen -->|"Room Uploads List"| n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomUploadsList
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen -->|"Room Members List"| n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen -->|"More info..."| n_ca_stefanm_ibus_gui_chat_screens_chat_ContactInfoScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomUploadsList -->|"View picture (TODO)"| n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_PictureViewerScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot -->|"Login"| n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot -->|"Notifications"| n_ca_stefanm_ibus_gui_chat_screens_setup_NotificationPreferencesScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot -->|"Verification"| n_ca_stefanm_ibus_gui_chat_screens_setup_VerificationSetupScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen -->|"Login failed -> Matrix Settings"| n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot
    n_ca_stefanm_ibus_gui_chat_screens_setup_NotificationPreferencesScreen -->|"Select room"| n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen

    %% Explicit GoBack / GoRoot edges (screendoc.showAllEdges=true)
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_menu_BMWMainMenu
    n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen -. "Root" .-> n_ca_stefanm_ibus_gui_menu_BMWMainMenu
    n_ca_stefanm_ibus_gui_chat_screens_chat_ContactInfoScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomInfoScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomInfoScreen -. "Root" .-> n_ca_stefanm_ibus_gui_menu_BMWMainMenu
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen -. "returns RoomSelectorResult (DmSelected | NoSelection | RoomSelected)" .-> n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen -. "returns RoomSelectorResult (DmSelected | NoSelection | RoomSelected)" .-> n_ca_stefanm_ibus_gui_chat_screens_setup_NotificationPreferencesScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen -. "Root" .-> n_ca_stefanm_ibus_gui_menu_BMWMainMenu
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_PictureViewerScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomUploadsList
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen -. "returns LoginScreenResult (Success)" .-> n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen -. "returns LoginScreenResult (Success)" .-> n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot
    n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen -. "Root" .-> n_ca_stefanm_ibus_gui_menu_BMWMainMenu
    n_ca_stefanm_ibus_gui_chat_screens_setup_NotificationPreferencesScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot
    n_ca_stefanm_ibus_gui_chat_screens_setup_VerificationSetupScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot
```

---

## 13. Apps (File Manager, Gallery, PDF, Video, Weather, Audio)

Media and utility apps (`@AppsScreenDocPartition`). (`partition-apps.mmd`)

```mermaid
%% Partition: Apps
%% Media and utility apps (File Manager, Gallery, PDF Viewer, Video Player, Weather, Audio)
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen["FileManagerScreen<br/>[↩ Back] [⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_apps_fileManager_impl_FileManagerSettingsScreen["FileManagerSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_DeleteFileScreen["DeleteFileScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_MultiStepOperationProgressScreen["MultiStepOperationProgressScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_PermissionsModifierScreen["PermissionsModifierScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_RenameFileScreen["RenameFileScreen<br/>[↩ Back] [⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_apps_gallery_ImageViewerScreen["ImageViewerScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_apps_gallery_SlideShowAppHomeScreen["SlideShowAppHomeScreen<br/>[⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_apps_pdfViewer_PdfViewerScreen["PdfViewerScreen<br/>[⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_apps_pdfViewer_impl_PdfPageSelectorScreen[["PdfPageSelectorScreen<br/>[↩ returns PageSelectorResult: NoSelection | PageSelected]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_apps_videoPlayer_VideoPlayerAppHomeScreen["VideoPlayerAppHomeScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_apps_videoPlayer_VideoPlayerScreen[["VideoPlayerScreen<br/>[↩ returns VideoPlayerScreenResult: ClosedDueToParameterError | ClosedWithoutPlayback | PlaybackCompleted] [⌂ Root]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_apps_weather_WeatherAppHomeScreen["WeatherAppHomeScreen"]:::screen
    n_ca_stefanm_ibus_gui_apps_weather_impl_views_MultiCityListEditorScreen[["MultiCityListEditorScreen<br/>[↩ returns MultiCityListEditorScreen.Result: InsertionRequested | NewOrderRequested | NoChangesRequested]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_apps_weather_impl_views_WeatherAppSettingsScreen["WeatherAppSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_audio_NowPlayingMenu["NowPlayingMenu<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen["MusicPlayerScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Now Playing"| n_ca_stefanm_ibus_gui_audio_NowPlayingMenu
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"PdfViewer"| n_ca_stefanm_ibus_gui_apps_pdfViewer_PdfViewerScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"File manager"| n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Video Player"| n_ca_stefanm_ibus_gui_apps_videoPlayer_VideoPlayerAppHomeScreen
    n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen -->|"Delete"| n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_DeleteFileScreen
    n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen -->|"Rename"| n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_RenameFileScreen
    n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen -->|"Permissions"| n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_PermissionsModifierScreen
    n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen -->|"Copy / Move progress"| n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_MultiStepOperationProgressScreen
    n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen -->|"Open image"| n_ca_stefanm_ibus_gui_apps_gallery_ImageViewerScreen
    n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen -->|"Open PDF"| n_ca_stefanm_ibus_gui_apps_pdfViewer_PdfViewerScreen
    n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen -->|"Open video"| n_ca_stefanm_ibus_gui_apps_videoPlayer_VideoPlayerScreen
    n_ca_stefanm_ibus_gui_apps_fileManager_impl_FileManagerSettingsScreen -->|"Pick default folder"| n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen
    n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_MultiStepOperationProgressScreen -->|"Return to File Manager"| n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen
    n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_RenameFileScreen -->|"After rename"| n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen
    n_ca_stefanm_ibus_gui_apps_gallery_SlideShowAppHomeScreen -->|"Pick slideshow folder"| n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen
    n_ca_stefanm_ibus_gui_apps_gallery_SlideShowAppHomeScreen -->|"Show image slide"| n_ca_stefanm_ibus_gui_apps_gallery_ImageViewerScreen
    n_ca_stefanm_ibus_gui_apps_gallery_SlideShowAppHomeScreen -->|"Play video slide"| n_ca_stefanm_ibus_gui_apps_videoPlayer_VideoPlayerScreen
    n_ca_stefanm_ibus_gui_apps_pdfViewer_PdfViewerScreen -->|"Open PDF file"| n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen
    n_ca_stefanm_ibus_gui_apps_pdfViewer_PdfViewerScreen -->|"Jump to page"| n_ca_stefanm_ibus_gui_apps_pdfViewer_impl_PdfPageSelectorScreen
    n_ca_stefanm_ibus_gui_apps_videoPlayer_VideoPlayerAppHomeScreen -->|"Open File Picker"| n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen
    n_ca_stefanm_ibus_gui_apps_videoPlayer_VideoPlayerAppHomeScreen -->|"Play selected video"| n_ca_stefanm_ibus_gui_apps_videoPlayer_VideoPlayerScreen
    n_ca_stefanm_ibus_gui_apps_weather_impl_views_WeatherAppSettingsScreen -->|"Re-order Multi-City List"| n_ca_stefanm_ibus_gui_apps_weather_impl_views_MultiCityListEditorScreen
    n_ca_stefanm_ibus_gui_audio_NowPlayingMenu --> n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen
```

---

## 14. Music Player (MPD)

MPD-backed Music Player, queue, library browser, music settings, and Now Playing screens (`@MusicScreenDocPartition`). (`partition-music.mmd`)

```mermaid
%% Partition: Music
%% MPD-backed Music Player, queue, library, settings, and Now Playing screens
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    subgraph n_ca_stefanm_ibus_gui_apps_music_views_MusicLibraryScreen_group["MusicLibraryScreen"]
        n_ca_stefanm_ibus_gui_apps_music_views_MusicLibraryScreen["MusicLibraryScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_apps_music_views_MusicLibraryScreen__sub_libraryTrackActions(["libraryTrackActions"]):::subScreen
        n_ca_stefanm_ibus_gui_apps_music_views_MusicLibraryScreen__sub_libraryPlaylistActions(["libraryPlaylistActions"]):::subScreen
        n_ca_stefanm_ibus_gui_apps_music_views_MusicLibraryScreen --> n_ca_stefanm_ibus_gui_apps_music_views_MusicLibraryScreen__sub_libraryTrackActions
        n_ca_stefanm_ibus_gui_apps_music_views_MusicLibraryScreen --> n_ca_stefanm_ibus_gui_apps_music_views_MusicLibraryScreen__sub_libraryPlaylistActions
    end
    subgraph n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen_group["MusicPlayerScreen"]
        n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen["MusicPlayerScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen__sub_musicOptions(["musicOptions"]):::subScreen
        n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen --> n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen__sub_musicOptions
    end
    subgraph n_ca_stefanm_ibus_gui_apps_music_views_MusicQueueScreen_group["MusicQueueScreen"]
        n_ca_stefanm_ibus_gui_apps_music_views_MusicQueueScreen["MusicQueueScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_apps_music_views_MusicQueueScreen__sub_queueTrackActions(["queueTrackActions"]):::subScreen
        n_ca_stefanm_ibus_gui_apps_music_views_MusicQueueScreen --> n_ca_stefanm_ibus_gui_apps_music_views_MusicQueueScreen__sub_queueTrackActions
    end
    n_ca_stefanm_ibus_gui_apps_music_views_MusicSettingsScreen["MusicSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_audio_NowPlayingMenu["NowPlayingMenu<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Now Playing"| n_ca_stefanm_ibus_gui_audio_NowPlayingMenu
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Music Player"| n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen
    n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen --> n_ca_stefanm_ibus_gui_apps_music_views_MusicQueueScreen
    n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen --> n_ca_stefanm_ibus_gui_apps_music_views_MusicLibraryScreen
    n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen --> n_ca_stefanm_ibus_gui_apps_music_views_MusicSettingsScreen
    n_ca_stefanm_ibus_gui_audio_NowPlayingMenu --> n_ca_stefanm_ibus_gui_apps_music_views_MusicPlayerScreen
```

---

## 15. Settings (General HMI Settings)

General HMI settings screens (`@SettingsScreenDocPartition`). (`partition-settings.mmd`)

```mermaid
%% Partition: Settings
%% General HMI settings screens (audio, display, clock, theme, about)
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    n_ca_stefanm_ibus_gui_generalSettings_AboutScreen["AboutScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_AudioOutputsScreen["AudioOutputsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_AudioSettingsScreen["AudioSettingsScreen<br/>[↩ Back]"]:::screen
    subgraph n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen_group["BrightnessCompensationScreen"]
        n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen["BrightnessCompensationScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen__sub_introductionScreen(["introductionScreen<br/>[× Close parent]"]):::subScreen
        n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen__sub_brightnessTestingScreen(["brightnessTestingScreen"]):::subScreen
        n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen --> n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen__sub_introductionScreen
        n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen --> n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen__sub_brightnessTestingScreen
        n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen__sub_introductionScreen --> n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen__sub_brightnessTestingScreen
        n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen__sub_brightnessTestingScreen --> n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen__sub_introductionScreen
    end
    n_ca_stefanm_ibus_gui_generalSettings_DateTimeScreen["DateTimeScreen<br/>[↩ Back]"]:::screen
    subgraph n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen_group["DisplayColorTestScreen"]
        n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen["DisplayColorTestScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen__sub_colorTestMenu(["colorTestMenu<br/>[× Close parent]"]):::subScreen
        n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen__sub_colorTestFullScreen(["colorTestFullScreen"]):::subScreen
        n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen --> n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen__sub_colorTestMenu
        n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen --> n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen__sub_colorTestFullScreen
        n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen__sub_colorTestMenu --> n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen__sub_colorTestFullScreen
        n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen__sub_colorTestFullScreen --> n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen__sub_colorTestMenu
    end
    n_ca_stefanm_ibus_gui_generalSettings_GriffinPowermateConfigScreen["GriffinPowermateConfigScreen<br/>[↩ Back] [⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu["SettingsRootMenu<br/>[↩ Back] [⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_TimeZoneScreen["TimeZoneScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_menu_widgets_themes_ThemeSelectorScreen["ThemeSelectorScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_apps_fileManager_impl_FileManagerSettingsScreen["FileManagerSettingsScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_apps_music_views_MusicSettingsScreen["MusicSettingsScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_apps_weather_impl_views_WeatherAppSettingsScreen["WeatherAppSettingsScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_bluetoothPairing_BluetoothPairingMenu["BluetoothPairingMenu<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen["CarPlatformConfigScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen["MapSettingsMainScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_networkInfo_NetworkInfoScreen["NetworkInfoScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Settings"| n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu
    n_ca_stefanm_ibus_gui_generalSettings_AudioSettingsScreen --> n_ca_stefanm_ibus_gui_generalSettings_AudioOutputsScreen
    n_ca_stefanm_ibus_gui_generalSettings_DateTimeScreen --> n_ca_stefanm_ibus_gui_generalSettings_TimeZoneScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Bluetooth"| n_ca_stefanm_ibus_gui_bluetoothPairing_BluetoothPairingMenu
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Audio"| n_ca_stefanm_ibus_gui_generalSettings_AudioSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Music Settings"| n_ca_stefanm_ibus_gui_apps_music_views_MusicSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Map Settings"| n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Car Platform Config"| n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Theme"| n_ca_stefanm_ibus_gui_menu_widgets_themes_ThemeSelectorScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Network Info"| n_ca_stefanm_ibus_gui_networkInfo_NetworkInfoScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Brightness"| n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Display Color Test"| n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Griffin Powermate Sensitivity"| n_ca_stefanm_ibus_gui_generalSettings_GriffinPowermateConfigScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"File Manager Settings"| n_ca_stefanm_ibus_gui_apps_fileManager_impl_FileManagerSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Weather App Settings"| n_ca_stefanm_ibus_gui_apps_weather_impl_views_WeatherAppSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Date & Time"| n_ca_stefanm_ibus_gui_generalSettings_DateTimeScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"Time Zone"| n_ca_stefanm_ibus_gui_generalSettings_TimeZoneScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu -->|"About"| n_ca_stefanm_ibus_gui_generalSettings_AboutScreen
```

---

## 16. Car Platform

Car Platform configuration, service config, log viewer, and relay toggle (`@CarPlatformScreenDocPartition`). (`partition-carplatform.mmd`)

```mermaid
%% Partition: CarPlatform
%% All screens for configuring the Car Platform
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    subgraph n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen_group["CarPlatformConfigScreen"]
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen["CarPlatformConfigScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_serialPortPrompt(["serialPortPrompt"]):::subScreen
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_restartCarPlatformPrompt(["restartCarPlatformPrompt"]):::subScreen
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_serialPortPrompt
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_restartCarPlatformPrompt
    end
    n_ca_stefanm_ibus_gui_generalSettings_CarServiceConfigScreen["CarServiceConfigScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_RelayToggleScreen["RelayToggleScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_menu_HmiLogViewerScreen["HmiLogViewerScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen["PicoSettingsHomeScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen -->|"Screen to enable, disable, restart car services while running."| n_ca_stefanm_ibus_gui_generalSettings_CarServiceConfigScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_menu_HmiLogViewerScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_RelayToggleScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen
```

---

## 17. Pico Settings

Raspberry Pi Pico video switcher and hardware configuration screens (`@PicoSettingsScreenDocPartition`). (`partition-picosettings.mmd`)

```mermaid
%% Partition: PicoSettings
%% Raspberry Pi Pico video switcher and hardware configuration screens
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_generalSettings_pico_AlwaysTurnOnRpiOnStartupSettingsScreen["AlwaysTurnOnRpiOnStartupSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_pico_AlwaysTurnScreenOnIbusActivitySettingsScreen["AlwaysTurnScreenOnIbusActivitySettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_pico_AspectRatioSettingsScreen["AspectRatioSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_pico_IBusLogLevelSettingsScreen["IBusLogLevelSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_pico_IBusLogOutputEnabledSettingsScreen["IBusLogOutputEnabledSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen["PicoSettingsHomeScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PrintfLogLevelSettingsScreen["PrintfLogLevelSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_pico_ScanProgramOnBootSettingsScreen["ScanProgramOnBootSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_pico_SendBMBTEncodingPacketOnBootupSettingsScreen["SendBMBTEncodingPacketOnBootupSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_pico_VideoEncodingSettingsScreen["VideoEncodingSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_pico_VideoSourceOnBootSettingsScreen["VideoSourceOnBootSettingsScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen -->|"IBUS Log Output"| n_ca_stefanm_ibus_gui_generalSettings_pico_IBusLogOutputEnabledSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen -->|"Always turn on RPI"| n_ca_stefanm_ibus_gui_generalSettings_pico_AlwaysTurnOnRpiOnStartupSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen -->|"Screen on IBUS activity"| n_ca_stefanm_ibus_gui_generalSettings_pico_AlwaysTurnScreenOnIbusActivitySettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen -->|"Video Source on Startup"| n_ca_stefanm_ibus_gui_generalSettings_pico_VideoSourceOnBootSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen -->|"IBUS Log Level"| n_ca_stefanm_ibus_gui_generalSettings_pico_IBusLogLevelSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen -->|"Printf Log Level"| n_ca_stefanm_ibus_gui_generalSettings_pico_PrintfLogLevelSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen -->|"Bootsplash"| n_ca_stefanm_ibus_gui_generalSettings_pico_ScanProgramOnBootSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen -->|"BMBT encoding packet"| n_ca_stefanm_ibus_gui_generalSettings_pico_SendBMBTEncodingPacketOnBootupSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen -->|"Video Encoding"| n_ca_stefanm_ibus_gui_generalSettings_pico_VideoEncodingSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen -->|"Aspect Ratio"| n_ca_stefanm_ibus_gui_generalSettings_pico_AspectRatioSettingsScreen
```

---

## 18. Bluetooth Pairing

Bluetooth phone pairing and device management screens (`@BluetoothScreenDocPartition`). (`partition-bluetooth.mmd`)

```mermaid
%% Partition: Bluetooth
%% Screens for configuring Bluetooth Pairing to a phone.
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    n_ca_stefanm_ibus_gui_bluetoothPairing_BluetoothPairingMenu["BluetoothPairingMenu"]:::screen
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_BluetoothPinConfirmationScreen[["BluetoothPinConfirmationScreen<br/>[↩ returns PinConfirmationResult]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_BtEmptyMenu["BtEmptyMenu"]:::screen
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_CurrentDeviceChooser[["CurrentDeviceChooser<br/>[↩ returns CurrentDeviceChooserResult: Cancelled | RequestViewDevice]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_CurrentDeviceViewer[["CurrentDeviceViewer<br/>[↩ returns ViewResult: Cancelled | ConnectDevice | DisconnectDevice | ForgetDevice | SetDeviceForCarPlatform]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_MainBtMenu["MainBtMenu<br/>[⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_PairableDeviceChooser[["PairableDeviceChooser<br/>[↩ returns PairableDeviceChooserResult: Cancelled | RequestPairToDevice]"]]:::resultScreen

    n_ca_stefanm_ibus_gui_bluetoothPairing_BluetoothPairingMenu -->|"Initial load"| n_ca_stefanm_ibus_gui_bluetoothPairing_ui_BtEmptyMenu
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_BtEmptyMenu -->|"PairingManager init"| n_ca_stefanm_ibus_gui_bluetoothPairing_ui_MainBtMenu
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_CurrentDeviceChooser -->|"Inspect device"| n_ca_stefanm_ibus_gui_bluetoothPairing_ui_CurrentDeviceViewer
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_MainBtMenu -->|"View Connected Devices"| n_ca_stefanm_ibus_gui_bluetoothPairing_ui_CurrentDeviceChooser
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_MainBtMenu -->|"Pair New Device"| n_ca_stefanm_ibus_gui_bluetoothPairing_ui_PairableDeviceChooser
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_PairableDeviceChooser -->|"Confirm pairing PIN"| n_ca_stefanm_ibus_gui_bluetoothPairing_ui_BluetoothPinConfirmationScreen
    n_ca_stefanm_ibus_gui_bluetoothPairing_ui_MainBtMenu -. "Root" .-> n_ca_stefanm_ibus_gui_menu_BMWMainMenu
```

---

## 19. Network

Network info and NetworkManager Wi-Fi / connection configuration screens (`@NetworkScreenDocPartition`). (`partition-network.mmd`)

```mermaid
%% Partition: Network
%% Network info and NetworkManager Wi-Fi / connection configuration screens
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/><i>(root menu)</i>"]:::rootScreen
    n_ca_stefanm_ibus_gui_networkInfo_NetworkInfoScreen["NetworkInfoScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_NetworkSetupMenu["NetworkSetupMenu<br/>[⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_ActivateConnectionScreen["ActivateConnectionScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_PromptSecretScreen[["PromptSecretScreen<br/>[↩ returns PromptSecretResult: Cancelled | SecretEntered]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_networkSetup_editConnection_screens_EditConnectionScreen["EditConnectionScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_ui_SetHostnameScreen["SetHostnameScreen<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_networkSetup_debug_ui_NetworkManagerDebugLaunchpad["NetworkManagerDebugLaunchpad<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_networkInfo_NetworkInfoScreen -->|"Network Setup"| n_ca_stefanm_ibus_gui_networkSetup_NetworkSetupMenu
    n_ca_stefanm_ibus_gui_networkSetup_NetworkSetupMenu -->|"Edit a connection"| n_ca_stefanm_ibus_gui_networkSetup_editConnection_screens_EditConnectionScreen
    n_ca_stefanm_ibus_gui_networkSetup_NetworkSetupMenu -->|"Activate a connection"| n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_ActivateConnectionScreen
    n_ca_stefanm_ibus_gui_networkSetup_NetworkSetupMenu -->|"Set system hostname"| n_ca_stefanm_ibus_gui_networkSetup_ui_SetHostnameScreen
    n_ca_stefanm_ibus_gui_networkSetup_NetworkSetupMenu -->|"Debug"| n_ca_stefanm_ibus_gui_networkSetup_debug_ui_NetworkManagerDebugLaunchpad
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_ActivateConnectionScreen -->|"Enter Wi-Fi password"| n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_PromptSecretScreen
    n_ca_stefanm_ibus_gui_networkSetup_NetworkSetupMenu -. "Root" .-> n_ca_stefanm_ibus_gui_menu_BMWMainMenu
```

---

## 20. Debug & HMI Test Screens

Developer and HMI debug/test screens (`@DebugScreenDocPartition`). (`partition-debug.mmd`)

```mermaid
%% Partition: Debug
%% Developer and HMI debug/test screens
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_apps_fileManager_impl_debug_screens_FilePaneDebugScreen["FilePaneDebugScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiKeyboard["DebugHmiKeyboard<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiMenuTest["DebugHmiMenuTest<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiMenuTestOneColumn["DebugHmiMenuTestOneColumn<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiMenuTestTwoColumn["DebugHmiMenuTestTwoColumn<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiRoot["DebugHmiRoot<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_debug_hmiScreens_OptionPromptTest[["OptionPromptTest<br/>[↩ returns Boolean]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_debug_hmiScreens_SmoothGridScrollTest["SmoothGridScrollTest<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_debug_hmiScreens_SmoothScrollTest["SmoothScrollTest<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_debug_hmiScreens_SmoothScrollToolbarTest["SmoothScrollToolbarTest<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_menu_ComposeDebugMenu["ComposeDebugMenu"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_FilterConnectionsListForDevicesUseCaseDebugScreen["FilterConnectionsListForDevicesUseCaseDebugScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetActiveConnectionsUseCaseDebugScreen["GetActiveConnectionsUseCaseDebugScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetConnectionListUseCaseDebugScreen["GetConnectionListUseCaseDebugScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetConnectionsForApsUseCaseDebugScreen["GetConnectionsForApsUseCaseDebugScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetConnectionsUseCaseDebugScreen["GetConnectionsUseCaseDebugScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetDevicesUseCaseDebugScreen["GetDevicesUseCaseDebugScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_debug_ui_DummyConnectionListScreen["DummyConnectionListScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_debug_ui_NetworkManagerDebugLaunchpad["NetworkManagerDebugLaunchpad<br/>[↩ Back]"]:::screen

    n_ca_stefanm_ibus_gui_bluetoothPairing_BluetoothPairingMenu["BluetoothPairingMenu<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiMenuTest -->|"Two Column"| n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiMenuTestTwoColumn
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiMenuTest -->|"Keyboard Input Test"| n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiKeyboard
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiMenuTest -->|"Options Prompt Test"| n_ca_stefanm_ibus_gui_debug_hmiScreens_OptionPromptTest
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiMenuTestTwoColumn -->|"One Column"| n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiMenuTestOneColumn
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiRoot -->|"DebugHmiMenuTests"| n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiMenuTest
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiRoot -->|"Smooth Scroll test"| n_ca_stefanm_ibus_gui_debug_hmiScreens_SmoothScrollTest
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiRoot -->|"Smooth Grid Scroll test"| n_ca_stefanm_ibus_gui_debug_hmiScreens_SmoothGridScrollTest
    n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiRoot -->|"Smooth Scroll Toolbar test"| n_ca_stefanm_ibus_gui_debug_hmiScreens_SmoothScrollToolbarTest
    n_ca_stefanm_ibus_gui_menu_ComposeDebugMenu -->|"Go to bt"| n_ca_stefanm_ibus_gui_bluetoothPairing_BluetoothPairingMenu
    n_ca_stefanm_ibus_gui_menu_ComposeDebugMenu -->|"Debug 2 with passed in listener"| n_ca_stefanm_ibus_gui_debug_hmiScreens_DebugHmiRoot
    n_ca_stefanm_ibus_gui_networkSetup_debug_ui_NetworkManagerDebugLaunchpad -->|"Active Connections"| n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetActiveConnectionsUseCaseDebugScreen
    n_ca_stefanm_ibus_gui_networkSetup_debug_ui_NetworkManagerDebugLaunchpad -->|"Connections"| n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetConnectionsUseCaseDebugScreen
    n_ca_stefanm_ibus_gui_networkSetup_debug_ui_NetworkManagerDebugLaunchpad -->|"Devices"| n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetDevicesUseCaseDebugScreen
    n_ca_stefanm_ibus_gui_networkSetup_debug_ui_NetworkManagerDebugLaunchpad -->|"Connections for APs"| n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetConnectionsForApsUseCaseDebugScreen
    n_ca_stefanm_ibus_gui_networkSetup_debug_ui_NetworkManagerDebugLaunchpad -->|"Filtered Connections"| n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_FilterConnectionsListForDevicesUseCaseDebugScreen
    n_ca_stefanm_ibus_gui_networkSetup_debug_ui_NetworkManagerDebugLaunchpad -->|"Connection List"| n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetConnectionListUseCaseDebugScreen
    n_ca_stefanm_ibus_gui_networkSetup_debug_ui_NetworkManagerDebugLaunchpad -->|"Dummy Connection List"| n_ca_stefanm_ibus_gui_networkSetup_debug_ui_DummyConnectionListScreen
```

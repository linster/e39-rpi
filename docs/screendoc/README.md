# Generated `@ScreenDoc` Navigation Graphs

Generated directly from `composeApp` using PR #106's kapt processor (`./gradlew :composeApp:kaptKotlinDesktop`).

See [`report.md`](report.md) for the full coverage and drift report (**83 / 131** concrete `NavigationNode` classes documented, **11** result-returning screens inferred automatically from `NavigationNode<R>`, **16** `@SubScreen` panes).

---

## 1. Partition: MatrixChat — Default Badges Mode (`partition-matrixchat.mmd`)

All 14 Matrix chat screens (`@MatrixChatScreenDocPartition`), including `NavigationNode<R>` subroutine shapes (`RoomSelectorScreen`, `LoginScreen`, `PersonPickerScreen`) and modal/side-pane `@SubScreen` clusters (`ChatRoomScreen`, `RoomSelectorScreen`, `RoomMembersListScreen`, `ChatSetupMenuRoot`).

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

## 2. Partition: MatrixChat — Full Edges Mode (`-PscreenDocShowAllEdges=true`)

Same partition with explicit dashed return arrows (`returns RoomSelectorResult (...)`, `returns LoginScreenResult (...)`, `Go Back`).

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
    n_ca_stefanm_ibus_gui_chat_screens_chat_ContactInfoScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomInfoScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen -. "returns RoomSelectorResult (DmSelected | NoSelection | RoomSelected)" .-> n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_RoomSelectorScreen -. "returns RoomSelectorResult (DmSelected | NoSelection | RoomSelected)" .-> n_ca_stefanm_ibus_gui_chat_screens_setup_NotificationPreferencesScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_PictureViewerScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomUploadsList
    n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_RoomMembersListScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_chat_roomScreen_ChatRoomScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen -. "returns LoginScreenResult (Success)" .-> n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_chat_screens_setup_LoginScreen -. "returns LoginScreenResult (Success)" .-> n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot
    n_ca_stefanm_ibus_gui_chat_screens_setup_NotificationPreferencesScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot
    n_ca_stefanm_ibus_gui_chat_screens_setup_VerificationSetupScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_chat_screens_setup_ChatSetupMenuRoot
```

---

## 3. Partition: CarPlatform (`partition-carplatform.mmd`)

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
    n_ca_stefanm_ibus_gui_menu_HmiLogViewerScreen["HmiLogViewerScreen"]:::screen

    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen["PicoSettingsHomeScreen<br/><i>(other partition)</i>"]:::external

    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen -->|"Screen to enable, disable, restart car services while running."| n_ca_stefanm_ibus_gui_generalSettings_CarServiceConfigScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_menu_HmiLogViewerScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_RelayToggleScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen
```

---

## 4. Partition: Guidance — Default Badges Mode (`partition-guidance.mmd`)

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
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen__sub__v(["v"]):::subScreen
    end
    n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen[["PoiSelectorScreen<br/>[↩ returns PoiSelectionResult: NothingSelected | PoiSelected]"]]:::resultScreen

    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen["MapScreen<br/><i>(undocumented)</i>"]:::external

    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen -->|"Back to Map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen --> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start Location"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select End Location"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start Location"| n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select End Location"| n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen
```

---

## 5. Partition: Guidance — Full Edges Mode (`-PscreenDocShowAllEdges=true`)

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
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen__sub__v(["v"]):::subScreen
    end
    n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen[["PoiSelectorScreen<br/>[↩ returns PoiSelectionResult: NothingSelected | PoiSelected]"]]:::resultScreen

    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen["MapScreen<br/><i>(undocumented)</i>"]:::external

    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen -->|"Back to Map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen --> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start Location"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select End Location"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start Location"| n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select End Location"| n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen

    %% Explicit GoBack / GoRoot edges (screendoc.showAllEdges=true)
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen -. "Go Back" .-> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen
    n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen -. "returns PoiSelectionResult (NothingSelected | PoiSelected)" .-> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen
```

---

## 6. Partition: allPartitions (`partition-allpartitions.mmd`)

Transitive rollup of every partition annotated with `@BaseScreenDocPartition` (`CarPlatform`, `Guidance`, `MatrixChat`).

```mermaid
%% Partition: allPartitions
%% A graph partition that contains all others.
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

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
    subgraph n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen_group["CarPlatformConfigScreen"]
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen["CarPlatformConfigScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_serialPortPrompt(["serialPortPrompt"]):::subScreen
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_restartCarPlatformPrompt(["restartCarPlatformPrompt"]):::subScreen
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_serialPortPrompt
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_restartCarPlatformPrompt
    end
    n_ca_stefanm_ibus_gui_generalSettings_CarServiceConfigScreen["CarServiceConfigScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_RelayToggleScreen["RelayToggleScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen["GuidanceSetupScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen[["InGuidanceSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen[["RouteTerminatedSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
    subgraph n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen_group["SetupRouteSubScreen"]
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen[["SetupRouteSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen__sub__v(["v"]):::subScreen
    end
    n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen[["PoiSelectorScreen<br/>[↩ returns PoiSelectionResult: NothingSelected | PoiSelected]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_menu_HmiLogViewerScreen["HmiLogViewerScreen"]:::screen

    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen["PicoSettingsHomeScreen<br/><i>(other partition)</i>"]:::external
    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen["MapScreen<br/><i>(undocumented)</i>"]:::external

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
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen -->|"Screen to enable, disable, restart car services while running."| n_ca_stefanm_ibus_gui_generalSettings_CarServiceConfigScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_menu_HmiLogViewerScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_RelayToggleScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen -->|"Back to Map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen --> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start Location"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select End Location"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start Location"| n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select End Location"| n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen
```

---

## 7. Full Graph — All 83 Annotated Screens (`all-screens.mmd`)

```mermaid
%% All Screens
%% Complete navigation graph across all @ScreenDoc-annotated screens
%% Mode: badges only (default)
flowchart LR
    classDef screen fill:#1f3b5c,stroke:#79b5dc,color:#ffffff,stroke-width:1.5px
    classDef resultScreen fill:#3a2d5c,stroke:#c4a8f0,color:#ffffff,stroke-width:2px
    classDef rootScreen fill:#2d5a27,stroke:#9be58a,color:#ffffff,stroke-width:2.5px
    classDef subScreen fill:#2e3d52,stroke:#a0c4e2,color:#eef6ff,stroke-dasharray:3 2
    classDef external fill:#3a3a3a,stroke:#b0b0b0,color:#e8e8e8,stroke-dasharray:5 3

    n_ca_stefanm_ibus_gui_apps_fileManager_FileManagerScreen["FileManagerScreen"]:::screen
    n_ca_stefanm_ibus_gui_apps_fileManager_impl_debug_screens_FilePaneDebugScreen["FilePaneDebugScreen"]:::screen
    n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_PermissionsModifierScreen["PermissionsModifierScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_apps_fileManager_impl_operation_RenameFileScreen["RenameFileScreen"]:::screen
    n_ca_stefanm_ibus_gui_apps_pdfViewer_impl_PdfPageSelectorScreen[["PdfPageSelectorScreen<br/>[↩ returns PageSelectorResult: NoSelection | PageSelected]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_apps_weather_WeatherAppHomeScreen["WeatherAppHomeScreen"]:::screen
    n_ca_stefanm_ibus_gui_apps_weather_impl_views_MultiCityListEditorScreen[["MultiCityListEditorScreen<br/>[↩ returns MultiCityListEditorScreen.Result: InsertionRequested | NewOrderRequested | NoChangesRequested]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_apps_weather_impl_views_WeatherAppSettingsScreen["WeatherAppSettingsScreen"]:::screen
    n_ca_stefanm_ibus_gui_audio_NowPlayingMenu["NowPlayingMenu<br/>[↩ Back]"]:::screen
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
    subgraph n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen_group["CarPlatformConfigScreen"]
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen["CarPlatformConfigScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_serialPortPrompt(["serialPortPrompt"]):::subScreen
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_restartCarPlatformPrompt(["restartCarPlatformPrompt"]):::subScreen
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_serialPortPrompt
        n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen__sub_restartCarPlatformPrompt
    end
    n_ca_stefanm_ibus_gui_generalSettings_CarServiceConfigScreen["CarServiceConfigScreen<br/>[↩ Back]"]:::screen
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
    n_ca_stefanm_ibus_gui_generalSettings_GriffinPowermateConfigScreen["GriffinPowermateConfigScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_RelayToggleScreen["RelayToggleScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu["SettingsRootMenu<br/>[⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_TimeZoneScreen["TimeZoneScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen["PicoSettingsHomeScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen["GuidanceSetupScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen[["InGuidanceSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen[["RouteTerminatedSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
    subgraph n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen_group["SetupRouteSubScreen"]
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen[["SetupRouteSubScreen<br/>[↩ returns SubScreenResult: GO_BACK | STATE_CHANGED]"]]:::resultScreen
        n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen__sub__v(["v"]):::subScreen
    end
    subgraph n_ca_stefanm_ibus_gui_map_places_PlacesListScreen_group["PlacesListScreen"]
        n_ca_stefanm_ibus_gui_map_places_PlacesListScreen["PlacesListScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_map_places_PlacesListScreen__sub_placePane(["placePane"]):::subScreen
        n_ca_stefanm_ibus_gui_map_places_PlacesListScreen --> n_ca_stefanm_ibus_gui_map_places_PlacesListScreen__sub_placePane
    end
    n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen["PlacesNearbyScreen<br/>[↩ Back]"]:::screen
    subgraph n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen_group["PoiManagerScreen"]
        n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen["PoiManagerScreen<br/>[↩ Back]"]:::screen
        n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen__sub_viewPoi(["viewPoi"]):::subScreen
        n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen --> n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen__sub_viewPoi
    end
    n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen[["PoiSelectorScreen<br/>[↩ returns PoiSelectionResult: NothingSelected | PoiSelected]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_map_settings_GpsSettingsScreen["GpsSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_GuidanceInstructionSettingsScreen["GuidanceInstructionSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_map_settings_MapFollowGpsSettingsScreen["MapFollowGpsSettingsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu["BMWMainMenu<br/>[⌂ Root]"]:::rootScreen
    n_ca_stefanm_ibus_gui_menu_EmptyMenu["EmptyMenu"]:::screen
    n_ca_stefanm_ibus_gui_menu_HmiLogViewerScreen["HmiLogViewerScreen"]:::screen
    n_ca_stefanm_ibus_gui_menu_SnootPhoneMainMenu["SnootPhoneMainMenu"]:::screen
    n_ca_stefanm_ibus_gui_networkInfo_NetworkInfoScreen["NetworkInfoScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_NetworkSetupMenu["NetworkSetupMenu<br/>[⌂ Root]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_ActivateConnectionScreen["ActivateConnectionScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_PromptSecretScreen[["PromptSecretScreen<br/>[↩ returns PromptSecretResult: Cancelled | SecretEntered]"]]:::resultScreen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetActiveConnectionsUseCaseDebugScreen["GetActiveConnectionsUseCaseDebugScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetConnectionsUseCaseDebugScreen["GetConnectionsUseCaseDebugScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_activateConnection_screens_debug_GetDevicesUseCaseDebugScreen["GetDevicesUseCaseDebugScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_debug_ui_DummyConnectionListScreen["DummyConnectionListScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_editConnection_screens_EditConnectionScreen["EditConnectionScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_networkSetup_ui_SetHostnameScreen["SetHostnameScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_accounts_views_AddMailAccountScreen["AddMailAccountScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_accounts_views_PhoneLoginScreen["PhoneLoginScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen["PimAccountsScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen["CalendarScreen<br/>[↩ Back]"]:::screen
    n_ca_stefanm_ibus_gui_pim_calendar_setup_views_AddCalDavAccountScreen["AddCalDavAccountScreen<br/>[↩ Back]"]:::screen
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

    n_ca_stefanm_ibus_gui_bluetoothPairing_BluetoothPairingMenu["BluetoothPairingMenu<br/><i>(undocumented)</i>"]:::external
    n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen["MapScreen<br/><i>(undocumented)</i>"]:::external
    n_ca_stefanm_ibus_gui_map_poi_CreateOrEditPoiScreen["CreateOrEditPoiScreen<br/><i>(undocumented)</i>"]:::external
    n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen["MapSettingsMainScreen<br/><i>(undocumented)</i>"]:::external
    n_ca_stefanm_ibus_gui_menu_widgets_themes_ThemeSelectorScreen["ThemeSelectorScreen<br/><i>(undocumented)</i>"]:::external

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
    n_ca_stefanm_ibus_gui_generalSettings_AudioSettingsScreen --> n_ca_stefanm_ibus_gui_generalSettings_AudioOutputsScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen -->|"Screen to enable, disable, restart car services while running."| n_ca_stefanm_ibus_gui_generalSettings_CarServiceConfigScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_menu_HmiLogViewerScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_RelayToggleScreen
    n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen --> n_ca_stefanm_ibus_gui_generalSettings_pico_PicoSettingsHomeScreen
    n_ca_stefanm_ibus_gui_generalSettings_DateTimeScreen --> n_ca_stefanm_ibus_gui_generalSettings_TimeZoneScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu --> n_ca_stefanm_ibus_gui_bluetoothPairing_BluetoothPairingMenu
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu --> n_ca_stefanm_ibus_gui_generalSettings_AudioSettingsScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu --> n_ca_stefanm_ibus_gui_map_settings_MapSettingsMainScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu --> n_ca_stefanm_ibus_gui_generalSettings_CarPlatformConfigScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu --> n_ca_stefanm_ibus_gui_menu_widgets_themes_ThemeSelectorScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu --> n_ca_stefanm_ibus_gui_networkInfo_NetworkInfoScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu --> n_ca_stefanm_ibus_gui_generalSettings_BrightnessCompensationScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu --> n_ca_stefanm_ibus_gui_generalSettings_DisplayColorTestScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu --> n_ca_stefanm_ibus_gui_generalSettings_DateTimeScreen
    n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu --> n_ca_stefanm_ibus_gui_generalSettings_AboutScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_InGuidanceSubScreen -->|"Back to Map"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_RouteTerminatedSubScreen --> n_ca_stefanm_ibus_gui_map_guidance_setupScreens_GuidanceSetupScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start Location"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select End Location"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select Start Location"| n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen
    n_ca_stefanm_ibus_gui_map_guidance_setupScreens_SetupRouteSubScreen -->|"Select End Location"| n_ca_stefanm_ibus_gui_map_poi_PoiSelectorScreen
    n_ca_stefanm_ibus_gui_map_places_PlacesListScreen --> n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_map_places_PlacesNearbyScreen --> n_ca_stefanm_ibus_gui_map_places_PlacesListScreen
    n_ca_stefanm_ibus_gui_map_poi_PoiManagerScreen --> n_ca_stefanm_ibus_gui_map_poi_CreateOrEditPoiScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"GPS-Navigation"| n_ca_stefanm_ibus_gui_map_mapScreen_MapScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Matrix Chat"| n_ca_stefanm_ibus_gui_chat_screens_ChatAppHomeScreen
    n_ca_stefanm_ibus_gui_menu_BMWMainMenu -->|"Settings"| n_ca_stefanm_ibus_gui_generalSettings_SettingsRootMenu
    n_ca_stefanm_ibus_gui_menu_EmptyMenu --> n_ca_stefanm_ibus_gui_menu_BMWMainMenu
    n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen --> n_ca_stefanm_ibus_gui_pim_accounts_views_AddMailAccountScreen
    n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen --> n_ca_stefanm_ibus_gui_pim_calendar_setup_views_AddCalDavAccountScreen
    n_ca_stefanm_ibus_gui_pim_accounts_views_PimAccountsScreen --> n_ca_stefanm_ibus_gui_pim_accounts_views_PhoneLoginScreen
    n_ca_stefanm_ibus_gui_pim_calendar_CalendarScreen --> n_ca_stefanm_ibus_gui_pim_calendar_views_MonthScreen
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

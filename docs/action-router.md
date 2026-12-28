# ActionRouter

`ActionRouter` is the HMI's cross-app dispatcher (`composeApp/src/desktopMain/kotlin/ca/stefanm/ibus/gui/apps/actionRouter/`). It plays roughly the same role as Android Intents: an app that has a file, a set of photos, or a location can ask *"what can I do with this?"* or *"open/send/attach this"* without importing the screens or repositories of every other app.

Before `ActionRouter`, screens like `FileSidebar` hardcoded `when` branches for PDFs, images, and videos, and each new integration (Immich, Matrix Chat, Email, Calendar) meant editing every screen that held a file or location. With `ActionRouter`, each app registers what it can handle in one place, and callers just hand over a subject.

---

## The Four Pieces

Every action is described by three values and implemented by a fourth:

1. **`ActionSubject`** (`actions/ActionSubject.kt`) — *the thing being acted on.*
   There are four families:
   - **`ActionFile`** — any single file, local or remote. It exposes cheap metadata (`displayName`, `mimeTypeHint`, `sizeBytes`) and a suspending `materializeToFile(): Result<File>` that only downloads the file when a handler actually runs.
     - `FileManagerFile` — already on disk; `materializeToFile()` just checks it is readable.
     - `MatrixFile` — a Matrix `mxc://` or encrypted attachment downloaded on demand.
     - `ImmichAssetFile` — an Immich photo/video fetched on demand.
     - `MailAttachmentFile` — an email attachment fetched via `MailService.GetAttachment`.
     - `CalendarAttachmentFile` — an inline RFC 5545 `ATTACH` fetched via `CalendarService.GetEventAttachment`.
   - **`ImageCollection(title, subtitle, items: List<ActionFile>)`** — a group of pictures (e.g., all photos in an email, a photo folder, an Immich album, a Photo Booth directory, a RemoteCompose card, or a calendar event). Items stay lazy `ActionFile`s so large collections don't download up front.
   - **`FolderSubject(folder: File, allowModify: Boolean)`** — a local directory (e.g., selected in File Manager's `FolderSidebar`) for generic folder-level actions such as compressing/archiving or bulk directory sync (#260).
   - **`LocationSubject`** — a geographic place with `displayName`, optional `subtitle` / `address`, optional `knownLocation: LatLng?`, and a suspending `resolveLocation(): Result<LatLng>`:
     - `CurrentGpsLocation` — live GPS fix + timestamp.
     - `LocationWithName` — known coordinates plus a label/address (POIs, EXIF photo GPS, Matrix `m.location`, RemoteCompose map cards).
     - `UnresolvedAddress` — address string only; calls the geocoder the first time `resolveLocation()` is invoked and caches the `LatLng` in memory.

2. **`ActionVerb`** (`actions/ActionVerb.kt`) — *what kind of operation the handler does.*
   Ordered deliberately because menu items sort by `verb.ordinal` first:
   `VIEW`, `NAVIGATE`, `TRANSFORM`, `UPLOAD`, `SYNC`, `SEND`, `ATTACH`, `SAVE`.

3. **`ActionRecipient`** (`actions/ActionRecipient.kt`) — *which app or tool owns the handler.*
   Just an identifier plus a display name and optional notification icon (e.g., `IMAGE_VIEWER`, `SLIDESHOW`, `PDF_VIEWER`, `VIDEO_PLAYER`, `VIDEO_TRANSCODER`, `FILE_MANAGER`, `MAP`, `GUIDANCE`, `POI_ADDRESS_BOOK`, `MATRIX_CHAT`, `EMAIL`, `CALENDAR`, `TODO`, `IMMICH`). Recipients never carry prompt state like "which Matrix room" or "which album" — the handler asks the user for that when it runs.

4. **`ActionHandler`** (`actions/ActionHandler.kt`) — *one capability contributed by an app.*
   Most handlers subclass `TypedActionHandler<S : ActionSubject>`, which handles the type check and casts `subject` for you. A handler implements three methods:
   - `canHandle(subject): Boolean` — **must be fast and synchronous (no network or disk reads).** It runs while building menus and sidebars. Check the subject type, MIME/file type (`ActionFileTypes.resolve`), write permissions, file size limits, or an in-memory capability flag (for example, `CalendarAttachFileActionHandler` checks a cached `StateFlow<List<CalendarInfo>>` and returns `false` if only Google Calendar or read-only calendars exist).
   - `label(subject): String` — the button text shown in sidebars and choosers (e.g., `"Open..."`, `"Attach to Email..."`, `"View Pictures (3)..."`).
   - `suspend fun handle(subject): ActionResult` — does the actual work on `Dispatchers.IO` (downloads/geocodes if needed, opens any picker side pane, navigates or uploads) and returns `ActionResult.Handled`, `ActionResult.Cancelled(reason?)`, or `ActionResult.Failed(message, cause?)`.

---

## Registration (Dagger Multibinding)

`ActionRouter` itself does not import any app screens, MIME tools, or repositories. It receives a `Set<ActionHandler>` injected by Dagger.

All handlers live under `actionRouter/apps/<app>/` and are registered in `ActionRouterModule.kt` with `@Binds @IntoSet`:

```kotlin
@Binds
@IntoSet
abstract fun bindCalendarAttachFile(handler: CalendarAttachFileActionHandler): ActionHandler
```

Adding a new capability to the HMI means writing one handler class and adding one `@Binds @IntoSet` entry in `ActionRouterModule`. Every existing sidebar and caller picks it up automatically.

---

## How Callers Use It

`ActionRouter` has three entry points:

### 1. Building a menu: `availableActions(subject, verb = null, recipient = null)`
Returns a `List<ResolvedAction>` (`id`, `verb`, `recipient`, `label`, `invoke: () -> Unit`) for every handler whose `canHandle(subject)` returned `true`.

The list is sorted deterministically by:
1. `verb.ordinal` (`VIEW` first, then `NAVIGATE`, `TRANSFORM`, `UPLOAD`, `SEND`, `ATTACH`, `SAVE`)
2. `priority` descending (higher number first within the same verb)
3. `label(subject)` alphabetically
4. `id` as a final tiebreaker

If a handler's `canHandle` throws, `ActionRouter` logs a warning and skips it instead of crashing the menu.

This is what `FileSidebar`, `FolderSidebar`, `MessageReaderScreen`, `CalendarEventEditScreen`, `ChatRoomScreen`, `PhotoBoothScreen`, `DripFeedCardDetailsScreen`, and `ImageViewerScreen` (for EXIF GPS) use to populate their side panes.

### 2. Direct dispatch from coroutines: `suspend fun dispatch(subject, verb, recipient = null, postNotification = true)`
Finds all matching handlers for `(subject, verb, recipient)`:
- **0 matches**: posts an `"Action unavailable"` notification (if `postNotification` is true) and returns `ActionResult.Failed`.
- **1 match**: runs that handler directly and returns its `ActionResult`.
- **>1 matches**: opens a `SmoothScrollSidePanelMenu` chooser via `ModalMenuService`, suspends until the user picks a handler or backs out, and either runs the chosen handler or returns `ActionResult.Cancelled()`.

### 3. Fire-and-forget from Compose `onClicked`: `launch(subject, verb, recipient = null, postNotification = true)`
Wraps `dispatch(...)` in `coroutineScope.launch(Dispatchers.IO)` so Compose button callbacks don't need their own coroutine wiring.

### Notifications on outcome
When `postNotification = true` (the default for `launch` and `ResolvedAction.invoke`):
- `ActionResult.Handled` — silent (the handler either navigated to a screen or posted its own confirmation).
- `ActionResult.Cancelled(reason)` — silent when `reason == null` (user simply pressed Go Back); posts an info notification with the recipient's icon when `reason` is non-blank (e.g., `"Immich is not configured"`, `"No Matrix rooms available"`).
- `ActionResult.Failed(message)` — posts an alert-triangle notification with the recipient's display name and `message`. Uncaught exceptions (other than coroutine `CancellationException`) are caught and converted to `ActionResult.Failed`.

---

## Interactive Prompts, File Pickers, and Cancellation

Several handlers need user input before completing (picking a Matrix room, picking an Immich album, choosing *"Add to Draft"* vs *"New Draft"*, picking a calendar event, or choosing a destination folder).

Two rules keep this safe on the rotary-knob HMI:
1. **No `navigateToNodeAndAwaitResult`.** Interactive pickers use `ModalMenuService` side panes via the shared helper `awaitSidePaneSelection(...)` (`actions/ActionSidePanePicker.kt`). It opens a side pane and suspends on a `CompletableDeferred` while watching `modalMenuService.sidePaneOverlay`:
   - Picking an item completes the deferred with the selection and closes the overlay.
   - Pressing **Go Back**, closing the overlay, or another overlay replacing it completes with `null`, and the handler returns `ActionResult.Cancelled()`.
2. **Direct `onResult` callbacks for `FileManagerScreen`.** When a handler needs the full File Manager (like `FileManagerSaveActionHandler` picking a destination folder), it navigates to `FileManagerScreen` with `FileManagerScreenOpenParameters(openMode = ..., onResult = { ... })` backed by a `CompletableDeferred<FileManagerScreenResult>`. `FileManagerScreen` guards delivery with an `AtomicBoolean` + `DisposableEffect` so slow double-taps can't double-pop, and cancelling or exiting always delivers `NoFolderSelected` / `NoFileSelected` → `ActionResult.Cancelled()`.

---

## Caching and File Naming

`ActionRouter` itself does not manage disk caches — each `ActionFile` source decides where `materializeToFile()` writes:
- Local files (`FileManagerFile`) are read in place with no copy.
- Remote files cache under `ConfigurationStorage.e39CacheFolder` (`$E39_CACHE_DIR` → `$XDG_CACHE_HOME/e39` → `~/.cache/e39` → `/var/cache/e39`), split by app bucket:
  - `immich/slideshow`
  - `matrix/{chat-media, card-images, mxc-pdf, mxc-rc}`
  - `mail/attachments`
  - `calendar/attachments`
- Cache keys use SHA-256 hex (`ConfigurationStorage.sha256Hex`) instead of regex-sanitizing IDs or URIs; human-readable filenames (when saving to disk or naming cached attachments) use Apache Commons IO (`FilenameUtils` + `FileSystem.toLegalFileName` via `ConfigurationStorage.toLegalFileName`) plus a canonical parent-directory check to block path traversal.
- File-type and extension inference goes through `MimeTools` (`getMimeTypeForFile`, `getMimeTypeForFileName`, `getFileExtensionForMimeType`, `resolveCacheExtension`).
- Users can inspect sizes and clear individual buckets or all caches from **Settings → Storage & Caches** (`CacheSettingsScreen` / `AppCacheManager`).

For `ActionSubject.ImageCollection`, `PhotoCollectionGridScreen` materializes thumbnails on `Dispatchers.IO` as the screen opens, and `AutoSlideshowScreen` uses `ImageCollectionSlideLoader` to materialize only the current slide on demand and prefetch `index + 1` in the background, skipping unreadable items instead of stalling playback.

---

## Registered Handlers (Current Set in `ActionRouterModule`)

| Package | Handler | Subject | Verb | Recipient | Gating / Notes |
| --- | --- | --- | --- | --- | --- |
| `pdfViewer` | `PdfViewActionHandler` | `ActionFile` | `VIEW` | `PDF_VIEWER` | `FileType.PDF` |
| `imageViewer` | `ImageViewActionHandler` | `ActionFile` | `VIEW` | `IMAGE_VIEWER` | `FileType.Picture` |
| `imageViewer` | `ImageCollectionGridActionHandler` | `ImageCollection` | `VIEW` | `IMAGE_VIEWER` | `items.isNotEmpty()`; opens `PhotoCollectionGridScreen` |
| `imageViewer` | `ImageCollectionSlideshowActionHandler` | `ImageCollection` | `VIEW` | `SLIDESHOW` | `items.isNotEmpty()`; opens `AutoSlideshowScreen` lazily |
| `video` | `VideoViewActionHandler` | `ActionFile` | `VIEW` | `VIDEO_PLAYER` | `FileType.Movie`; offers existing `.small` copy or shrink prompt for heavy local videos |
| `video` | `VideoTranscodeActionHandler` | `FileManagerFile` | `TRANSFORM` | `VIDEO_TRANSCODER` | `FileType.Movie` in a writable folder |
| `maps` | `MapViewActionHandler` | `LocationSubject` | `VIEW` | `MAP` | Opens `MapScreen` with a labeled ad-hoc POI |
| `maps` | `GuidanceNavigateActionHandler` | `LocationSubject` | `NAVIGATE` | `GUIDANCE` | Prompts Start/End and confirms before replacing an active route |
| `maps` | `PoiSaveActionHandler` | `LocationSubject` | `SAVE` | `POI_ADDRESS_BOOK` | Opens `CreateOrEditPoiScreen` prefilled |
| `matrixChat` | `MatrixSendFileActionHandler` | `ActionFile` | `SEND` | `MATRIX_CHAT` | Hidden unless logged into Matrix; prompts room picker |
| `matrixChat` | `MatrixSendLocationActionHandler` | `LocationSubject` | `SEND` | `MATRIX_CHAT` | Hidden unless logged into Matrix; sends `m.location` |
| `fileManager` | `FileManagerSaveActionHandler` | `ActionFile` | `SAVE` | `FILE_MANAGER` | Remote files only (`subject !is FileManagerFile`); collision-free copy |
| `immich` | `ImmichUploadActionHandler` | `ActionFile` | `UPLOAD` | `IMMICH` | `Picture` or `Movie` when Immich is configured; prompts album picker |
| `pim` | `EmailSendLocationActionHandler` | `LocationSubject` | `SEND` | `EMAIL` | Prompts Append vs New if a draft is open |
| `pim` | `EmailAttachFileActionHandler` | `ActionFile` | `ATTACH` | `EMAIL` | `sizeBytes <= 25 MiB`; prompts Add to Draft vs New Draft if a draft is open |
| `pim` | `CalendarAttachLocationActionHandler` | `LocationSubject` | `ATTACH` | `CALENDAR` | Opens `CalendarEventEditScreen` prefilled |
| `pim` | `CalendarAttachFileActionHandler` | `ActionFile` | `ATTACH` | `CALENDAR` | Gated on `Calendar.supports_attachments && !readOnly` and `<= 5 MiB`; prompts New vs Existing Event |
| `pim` | `TodoCreateFromLocationActionHandler` | `LocationSubject` | `ATTACH` | `TODO` | Opens `TodoItemEditorScreen` prefilled |
| `archive` | `ArchiveInspectActionHandler` | `ActionFile` | `VIEW` | `ARCHIVE_EXTRACTOR` | Supported `FileType.Archive`; opens `ArchiveInspectScreen` |
| `archive` | `ArchiveExtractActionHandler` | `ActionFile` | `TRANSFORM` | `ARCHIVE_EXTRACTOR` | Supported `FileType.Archive`; opens `ArchiveExtractScreen` |
| `archive` | `ArchiveCompressFileActionHandler` | `FileManagerFile` | `TRANSFORM` | `ARCHIVE_COMPRESSOR` | Non-archive readable local file; opens `ArchiveCompressScreen` |
| `archive` | `ArchiveCompressFolderActionHandler` | `FolderSubject` | `TRANSFORM` | `ARCHIVE_COMPRESSOR` | Readable local folder; opens `ArchiveCompressScreen` |

---

## Adding a New Handler (Checklist)

1. Put the handler under `actionRouter/apps/<yourApp>/`, subclassing `TypedActionHandler<...>` with a unique `id`, `verb`, `recipient`, and `priority`.
2. Keep `canHandleTyped` synchronous (no network calls, no file reads). If gating depends on remote capabilities, cache them in your repository and read the cached value.
3. If the handler needs a user choice, use `awaitSidePaneSelection(modalMenuService)` and return `ActionResult.Cancelled()` when it returns `null`.
4. Return `ActionResult.Failed(message)` on errors rather than swallowing them — `ActionRouter` turns that into a user-visible notification automatically.
5. Bind it with `@Binds @IntoSet` in `ActionRouterModule.kt`.
6. Write unit tests under `desktopTest/.../actionRouter/` using `createTestModalMenuService` and `SilentLogger`.

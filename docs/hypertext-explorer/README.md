# HyperText Explorer & Canvas DSL

The **HyperText Explorer** (`composeApp/src/desktopMain/kotlin/ca/stefanm/ibus/gui/apps/hyperTextExplorer/`) is a reusable framework for building **2D spatial apps** on the BMW E39 HMI (`400x234` logical dp) and compact handhelds like CardputerZero (`320x170` logical dp).

Whenever you want to let a user roam around a surface that is much larger than the screen — a screen-navigation flowchart, a mind map, a fuse-box wiring diagram, or an annotated photo — you can subclass `HyperTextExplorerBaseScreen<T>` and describe your surface with the **`HyperTextCanvasScope` DSL**. The base class takes care of panning, zooming, scrollbars, rotary-knob mode switching, visible-only target cycling, the customizable `i/N of Total` footer, and opening side panes.

---

## Table of Contents

1. [Anatomy of a HyperText Explorer Screen](#1-anatomy-of-a-hypertext-explorer-screen)
2. [The Mental Model: Why a `LazyColumn`-Style DSL?](#2-the-mental-model-why-a-lazycolumn-style-dsl)
3. [API Reference](#3-api-reference)
   - [3.1 Subclassing `HyperTextExplorerBaseScreen<T>`](#31-subclassing-hypertextexplorerbasescreent)
   - [3.2 The Snap-In Contract (`HyperTextExplorerSnapIn<T>`)](#32-the-snap-in-contract-hypertextexplorersnapint)
   - [3.3 Building a Canvas (`HyperTextCanvasScope<T>`)](#33-building-a-canvas-hypertextcanvasscopet)
   - [3.4 Boxes vs. Points: Anchors, Scaling, and `autoClick`](#34-boxes-vs-points-anchors-scaling-and-autoclick)
   - [3.5 Inside a Target Overlay (`HyperTextTargetScope<T>`)](#35-inside-a-target-overlay-hypertexttargetscopet)
   - [3.6 Talking Back to the Host (`HyperTextExplorerActions<T>`)](#36-talking-back-to-the-host-hypertextexploreractionst)
4. [Worked Examples (Case Studies)](#4-worked-examples-case-studies)
   - [Case Study 1: ScreenDoc Partition Explorer (Flowchart & Hypertext Jumping)](#case-study-1-screendoc-partition-explorer-flowchart--hypertext-jumping)
   - [Case Study 2: Interactive Mind Map (Center Anchors, Curves & Mixed Pins)](#case-study-2-interactive-mind-map-center-anchors-curves--mixed-pins)
   - [Case Study 3: Annotated Hardware Schematic (Non-Graph Surface & `autoClick = false`)](#case-study-3-annotated-hardware-schematic-non-graph-surface--autoclick--false)
   - [Case Study 4: Extending the DSL with Reusable Builders (`spatialGraph`)](#case-study-4-extending-the-dsl-with-reusable-builders-spatialgraph)
5. [Design Checklist & Common Pitfalls](#5-design-checklist--common-pitfalls)

---

## 1. Anatomy of a HyperText Explorer Screen

Every concrete explorer inherits the same five-part HMI frame so that drivers and handheld users only have to learn the controls once:

![Anatomy of a HyperText Explorer screen in TARGETS mode](images/01-anatomy-targets-mode.png)

Reading from top to bottom:

1. **Header Bar** — displays the app's title on the left and the active filter summary (if any) plus the current zoom percentage on the right (for example, `NAVIGATION · 100%`).
2. **Knob-State Pills (left of the north bar)** — four small pills showing all four rotary-knob modes at a glance, with the currently active mode highlighted in the theme's selection color:
   - **Pan Up/Down** — turning the knob scrolls the canvas vertically; pressing returns to Toolbar mode.
   - **Pan Left/Right** — turning the knob scrolls the canvas horizontally; pressing returns to Toolbar mode.
   - **Targets (dartboard)** — turning the knob cycles through **only the hot targets currently visible in the viewport**; pressing opens the focused target's side pane.
   - **Toolbar / Select (mouse)** — turning the knob moves across the north toolbar buttons; pressing activates the highlighted button.
3. **North Button Row (right of the north bar)** — knob-navigable buttons for switching modes, opening the snap-in's custom **Filter** side pane (which gains a `*` badge whenever a filter is active), exiting the app, opening the zoom slider (`25%`–`400%`), and running **Fit Width**, **Fit Height**, or **Fit All**.
4. **2D Scrollable Canvas** — a pannable, zoomable XY plane with horizontal and vertical scrollbars, pointer drag-to-pan, `Ctrl + scroll wheel` zoom, and your snap-in's backdrops, decorations, and hot targets.
5. **Customizable Footer (Bottom Bar)** — while in `TARGETS` mode, the center of the BMW bottom bar shows your app's custom status string, such as `Markers (1/3 of 4) — Origin` or `Screen Nodes (1/4 of 5) — BMWMainMenu`. When you leave `TARGETS` mode, the bottom bar automatically restores its normal date/time view.

---

## 2. The Mental Model: Why a `LazyColumn`-Style DSL?

If you try to build a pan-and-zoom canvas in plain Compose, you quickly run into what we call the **two-list problem**:

- On one hand, you want to draw an arbitrary large canvas and only spend CPU/memory composing the target overlays that are actually on screen right now.
- On the other hand, the explorer still needs to know about **off-screen** targets so it can display accurate totals (`1/4 of 50`) and let a side pane jump to a linked off-screen node via `actions.panToTarget("targetId")`.

If targets were only discovered while composing them, you would either have to compose all 50 off-screen nodes on every frame or maintain two separate lists that can easily drift out of sync.

Jetpack Compose's `LazyColumn` solved this exact problem years ago: its builder block (`LazyListScope.() -> Unit`) is **not** `@Composable`. It runs once in microseconds to register lightweight metadata for every item, and Compose only invokes each item's `@Composable` body when that item enters the visible viewport.

`HyperTextCanvasScope<T>` uses the same idea in two dimensions:

1. You call `rememberHyperTextCanvas(key1, key2) { ... }` inside your snap-in.
2. The builder runs synchronously only when its keys change (never while panning or zooming), collecting the canvas dimensions, backdrop layers, decorations, and every target's `(id, label, x, y, size, anchor, scalePolicy, payload)`.
3. On each frame, the base explorer checks which targets intersect the current scrolled viewport, composes **only those visible targets**, and wires each one into an enableable `KnobObserverBuilder` (`knobStateTargets`).

### The Three Visual Layers

Every canvas is painted in three predictable layers from back to front:

| Layer | DSL function | Participates in `TARGETS` knob cycle? | Typical uses |
| --- | --- | --- | --- |
| **1. Backdrops** | `backdrop`, `backdropWithFocus` | No | Coordinate grids, schematic images, connector arrows, Bezier branch curves |
| **2. Decorations** | `decoration` | No | Section titles, legends, partition frames, rail callouts |
| **3. Targets** | `boxTarget` / `boxTargets`, `pointTarget` / `pointTargets` | **Yes** (when visible in viewport) | Screen cards, mind-map concepts, fuse pins, clickable schematic zones |

---

## 3. API Reference

All types live in package `ca.stefanm.ibus.gui.apps.hyperTextExplorer`.

### 3.1 Subclassing `HyperTextExplorerBaseScreen<T>`

Each concrete explorer is its own standalone HMI app (`NavigationNode<Nothing>`), with its own `@ScreenDoc`, `@AutoDiscover`, `NavigationModule.provideAllNodes` entry, and menu launcher. The type parameter `T` is the domain payload attached to each target (for example, `ScreenNode`, `MindMapIdea`, or `FuseInfo`).

```kotlin
@ScreenDoc(screenName = "MyExplorerScreen", description = "...")
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@AppsScreenDocPartition
@AutoDiscover
class MyExplorerScreen @Inject constructor(
    @Named(ApplicationModule.KNOB_LISTENER_MAIN) knobMain: KnobListenerService,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN_AUX) knobAux: KnobListenerService,
    modalMenuService: ModalMenuService,
    logger: Logger,
    navigationNodeTraverser: NavigationNodeTraverser,
    trackButtonArbiter: TrackButtonArbiter,
    bottomBarController: BottomBarController,
) : HyperTextExplorerBaseScreen<MyNode>(
    knobMain, knobAux, modalMenuService, logger,
    navigationNodeTraverser, trackButtonArbiter, bottomBarController,
) {
    override val logTag = "MyExplorerScreen"
    override val thisClass = MyExplorerScreen::class.java

    @Composable
    override fun rememberSnapIn(
        incomingResult: Navigator.IncomingResult?,
    ): HyperTextExplorerSnapIn<MyNode> = remember { MyExplorerSnapIn() }
}
```

### 3.2 The Snap-In Contract (`HyperTextExplorerSnapIn<T>`)

Your snap-in plugs five small pieces into the base shell:

```kotlin
interface HyperTextExplorerSnapIn<T> {
    val title: String
    val supportsFiltering: Boolean get() = true

    /** Short text shown next to zoom % in the header bar, e.g. "Navigation". Null = unfiltered. */
    @Composable
    fun activeFilterSummary(): String? = null

    /** Builds and caches the spatial scene via rememberHyperTextCanvas(...). */
    @Composable
    fun rememberCanvas(): HyperTextCanvas<T>

    /** Side pane opened when a target is clicked or activated with the knob. */
    @Composable
    fun TargetSidePane(target: HyperTextTarget<T>, actions: HyperTextExplorerActions<T>)

    /** Custom filter side pane opened from the north row Filter button. */
    @Composable
    fun FilterSidePane(actions: HyperTextExplorerActions<T>) {}

    /** Bottom-bar status text while in TARGETS mode. */
    fun formatTargetFooter(
        currentVisibleIndex1Based: Int,
        visibleCount: Int,
        totalCount: Int,
        focusedTarget: HyperTextTarget<T>?,
    ): String
}
```

Because `rememberCanvas()` is `@Composable`, a snap-in can read Compose state or call `collectAsState()` on an injected repository `StateFlow` right inside `rememberCanvas()`, then pass those values as cache keys to `rememberHyperTextCanvas(key1, key2) { ... }`.

### 3.3 Building a Canvas (`HyperTextCanvasScope<T>`)

Inside `rememberHyperTextCanvas(keys...) { ... }`, you have six building blocks:

- **`size(width: Dp, height: Dp)`** (optional) — sets the logical unscaled canvas size. If you omit `size(...)`, the builder automatically computes the bounding box of all registered targets and decorations plus `40.dp` of padding.
- **`backdrop { zoomScale -> ... }`** — adds a full-canvas background composable. You can call `backdrop` more than once to stack layers (for example, a grid underneath an edges `Canvas`).
- **`backdropWithFocus { zoomScale, focusedTargetId -> ... }`** — same as `backdrop`, but also receives the currently focused target's `id` (or `null` when not in `TARGETS` mode).
- **`decoration(id, x, y, width?, height?, anchor, scalePolicy) { zoomScale -> ... }`** — places a non-interactive composable at `(x, y)`. It is culled when off-screen and never appears in `TARGETS` knob cycling.
- **`boxTarget(...)` / `boxTargets(items, ...)`** — registers rectangular targets whose position **and** dimensions scale with `zoomScale`.
- **`pointTarget(...)` / `pointTargets(items, ...)`** — registers fixed-screen-size point targets (pins, badges, callouts) whose position scales with `zoomScale` while the composable itself stays a constant, readable screen size.

### 3.4 Boxes vs. Points: Anchors, Scaling, and `autoClick`

Choosing between `boxTarget` and `pointTarget` is one of the most useful distinctions in the DSL:

| Helper | Default `scalePolicy` | Default `anchor` | Best for |
| --- | --- | --- | --- |
| `boxTarget` | `SCALE_WITH_CANVAS` | `OverlayAnchor.TOP_LEFT` | Flowchart nodes, screen cards, relay bays, rectangular schematic zones |
| `pointTarget` | `FIXED_SIZE_AT_POINT` | `OverlayAnchor.CENTER` | Map-style POI pins, fuse markers, mind-map sticky notes, info callouts |

Both helpers let you override `anchor` when needed. For instance, a mind map's central idea often wants to be a `boxTarget` (so the bubble grows when you zoom in) with `anchor = OverlayAnchor.CENTER` (so it stays perfectly centered on the hub of radiating branch lines).

#### The Hybrid `autoClick` Rule

- **Rotary knob activation is always automatic.** The base explorer wires `CallWhen(currentIndexIs = allocatedIndex) { actions.openTargetSidePane(target) }` for every visible target.
- **Pointer/touch clicks default to `autoClick = true`**, meaning the base explorer automatically wraps the placed overlay with `.clickable { activate() }`. Simple overlays work for both knob and pointer with zero extra code.
- **Opt out with `autoClick = false`** when a target has an irregular shape or transparent gaps (such as a pin plus a separate floating label box), and attach `.clickable { activate() }` manually to the exact sub-composables that should respond to clicks.

### 3.5 Inside a Target Overlay (`HyperTextTargetScope<T>`)

Every `boxTarget` or `pointTarget` body receives a `HyperTextTargetScope<T>`:

```kotlin
interface HyperTextTargetScope<T> {
    val target: HyperTextTarget<T>
    val id: String
    val label: String
    val payload: T
    val zoomScale: Float
    val visibleIndex: Int          // 1-based position among visible targets
    val isTargetsModeActive: Boolean
    val isFocused: Boolean         // true when knob is on this target in TARGETS mode
    val actions: HyperTextExplorerActions<T>

    // Escape hatch for MapWidget.SelectablePoi-style direct knob access:
    val knobScope: KnobObserverBuilderScope
    val allocatedIndex: Int
    val currentIndex: Int

    fun activate()                 // opens TargetSidePane for this target
}
```

Two ready-made helpers are included so you do not have to style every target from scratch:

- **`DefaultTargetBox()`** — a rounded BMW-themed card that highlights in `selectedColor` when `isFocused` is true.
- **`DefaultPointPin(showLabel = true)`** — a circular pin + pill label inspired by `MapWidget.SelectablePoi` that stays legible at any zoom level.

### 3.6 Talking Back to the Host (`HyperTextExplorerActions<T>`)

Both `TargetSidePane`, `FilterSidePane`, and target overlays receive `HyperTextExplorerActions<T>`:

- `openTargetSidePane(target)` / `openFilterSidePane()` / `closeSidePane()`
- **`returnToToolbar()`** — closes any open side pane and switches knob control back to `SELECT` (toolbar) mode. Always include a **"Return to Toolbar"** button in `TargetSidePane` so knob-only users can leave `TARGETS` mode effortlessly.
- **`panToTarget(targetId)`** — smoothly centers the viewport on any target in the canvas (even one currently off-screen). This is what makes the explorer genuinely *hypertext*: a side pane can list outgoing links and jump the camera straight to them.
- `panToCanvasPoint(xDp, yDp)` — centers the viewport on any unscaled `(x, y)` coordinate.
- `goBack()` / `navigateToRoot()` — standard HMI navigation helpers.

---

## 4. Worked Examples (Case Studies)

The four case studies below walk through real use cases from simple to advanced. Every screenshot is rendered live by `HyperTextExplorerDocsRenderTest` using the actual `HyperTextExplorerBaseScreen` and `HyperTextCanvasScope` DSL at BMW E39 resolution (`400x234`).

---

### Case Study 1: ScreenDoc Partition Explorer (Flowchart & Hypertext Jumping)

**The Problem.** The E39 HMI has over 135 screens grouped into `@ScreenDoc` partitions (`Navigation`, `PIM`, `Apps`, `Settings`, and so on). We want an interactive map where a developer can filter to a single partition, cycle through visible screen cards with the rotary knob, inspect a screen's metadata in a side pane, jump the camera to linked screens, or launch parameterless screens directly.

**Design Choices.**
- Screens are rectangular cards that should grow and shrink with the diagram, so we use **`boxTargets`**.
- Navigation arrows belong underneath the cards, so we draw them in a **`backdrop`** `Canvas` layer right on top of `FramedXYGridBackdrop(zoomScale = zoom, showLabels = false)`.
- The partition heading (`Partition: Navigation`) is purely informational, so it becomes a **`decoration`** — visible on screen, but skipped by the rotary knob.
- The active partition name is returned from `activeFilterSummary()` so the header reads `NAVIGATION · 100%` and the north-row Filter button shows `🏷*`.
- The footer is customized to `"Screen Nodes (1/4 of 5) — BMWMainMenu"`.

![ScreenDoc Partition Explorer canvas showing Navigation partition nodes and edges](images/02-example-screendoc-canvas.png)

```kotlin
class ScreenDocPartitionSnapIn(
    private val allPartitions: Map<String, PartitionLayout>,
    private val onJumpToScreen: (ScreenNode) -> Unit,
) : HyperTextExplorerSnapIn<ScreenNode> {

    private val selectedPartition = MutableStateFlow("Navigation")

    override val title = "ScreenDoc Explorer"

    @Composable
    override fun activeFilterSummary(): String = selectedPartition.collectAsState().value

    @Composable
    override fun rememberCanvas(): HyperTextCanvas<ScreenNode> {
        val partitionName by selectedPartition.collectAsState()
        val layout = allPartitions.getValue(partitionName)

        return rememberHyperTextCanvas(partitionName, layout) {
            size(layout.widthDp, layout.heightDp)

            // Layer 1: subtle grid + directed navigation arrows underneath the screen cards
            backdrop { zoom ->
                FramedXYGridBackdrop(zoomScale = zoom, showLabels = false)
                Canvas(Modifier.fillMaxSize()) {
                    layout.edges.forEach { edge ->
                        val start = Offset((edge.fromX * zoom).toPx(), (edge.fromY * zoom).toPx())
                        val end = Offset((edge.toX * zoom).toPx(), (edge.toY * zoom).toPx())
                        drawLine(Color(0xFF79B5DC), start, end, strokeWidth = 2f)
                        drawCircle(Color(0xFF79B5DC), radius = 3.5f, center = end)
                    }
                }
            }

            // Layer 2: non-interactive partition header
            decoration(id = "partition-title", x = 142.dp, y = 2.dp) {
                Text(
                    text = "Partition: $partitionName",
                    color = Color(0xFF9BE58A),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Layer 3: interactive screen cards (color-coded by root / normal / result-returning)
            boxTargets(
                items = layout.nodes,
                id = { it.screen.fqn },
                label = { it.screen.screenName },
                x = { it.xDp },
                y = { it.yDp },
                width = { it.widthDp },
                height = { it.heightDp },
                payload = { it.screen },
            ) { placed ->
                val colors = ThemeWrapper.ThemeHandle.current.colors
                val cardColor = when {
                    placed.isRoot -> Color(0xFF2D5A27)
                    placed.screen.returnsResult -> Color(0xFF3A2D5C)
                    else -> Color(0xFF1F3B5C)
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(cardColor, RoundedCornerShape(4.dp))
                        .border(
                            width = if (isFocused) 2.5.dp else 1.2.dp,
                            color = if (isFocused) colors.selectedColor else Color(0xFF79B5DC),
                            shape = RoundedCornerShape(4.dp),
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(placed.subtitle, color = Color(0xFFCDE6F7), fontSize = 7.5.sp, maxLines = 1)
                    }
                }
            }
        }
    }

    @Composable
    override fun TargetSidePane(
        target: HyperTextTarget<ScreenNode>,
        actions: HyperTextExplorerActions<ScreenNode>,
    ) {
        val screen = target.payload
        SidePanelMenu.SmoothScrollSidePanelMenu(
            title = screen.screenName,
            tag = "ScreenDoc:target",
            onGoBack = { actions.closeSidePane() },
            text = {
                SidePanelMenu.InfoLabel("Partition: ${selectedPartition.value}", FontWeight.Bold)
                SidePanelMenu.InfoLabel(screen.description, FontWeight.Light)
            },
            buttons = buildList {
                if (screen.canOpenWithoutParameters) {
                    add(TextMenuItem("Jump to Screen") {
                        actions.closeSidePane()
                        onJumpToScreen(screen)
                    })
                }
                screen.navigatesTo.forEach { edge ->
                    add(TextMenuItem("Focus ${edge.targetSimpleName}") {
                        actions.panToTarget(edge.targetFqn)
                        actions.closeSidePane()
                    })
                }
                add(TextMenuItem("Return to Toolbar") { actions.returnToToolbar() })
            },
        )
    }

    @Composable
    override fun FilterSidePane(actions: HyperTextExplorerActions<ScreenNode>) {
        SidePanelMenu.SmoothScrollSidePanelMenu(
            title = "Select Partition",
            tag = "ScreenDoc:filter",
            onGoBack = { actions.closeSidePane() },
            text = { SidePanelMenu.InfoLabel("Active: ${selectedPartition.value}") },
            buttons = allPartitions.keys.map { name ->
                TextMenuItem(if (name == selectedPartition.value) "✓ $name" else name) {
                    selectedPartition.value = name
                    actions.closeSidePane()
                }
            },
        )
    }

    override fun formatTargetFooter(
        currentVisibleIndex1Based: Int,
        visibleCount: Int,
        totalCount: Int,
        focusedTarget: HyperTextTarget<ScreenNode>?,
    ): String = "Screen Nodes ($currentVisibleIndex1Based/$visibleCount of $totalCount)" +
        (focusedTarget?.let { " — ${it.label}" } ?: "")
}
```

When the user presses the rotary knob on `BMWMainMenu`, the base explorer darkens the canvas and slides in `TargetSidePane`, giving one-click access to **Jump to Screen**, **Focus MapScreen** (which pans the canvas via `actions.panToTarget(...)`), and **Return to Toolbar**:

![ScreenDoc target detail side pane open over the canvas](images/03-example-screendoc-sidepane.png)

> **Why this works so well:** Notice that `ScreenDocPartitionSnapIn` never touches `ScrollState`, `KnobListenerService`, `BottomBarController`, or viewport visibility math. When you pan across a 50-screen graph, off-screen cards are not even composed, yet the footer accurately reports `Screen Nodes (1/4 of 5)`.

---

### Case Study 2: Interactive Mind Map (Center Anchors, Curves & Mixed Pins)

**The Problem.** Unlike a left-to-right flowchart, a mind map radiates outward from a central concept in all directions. Branches use curved lines, major ideas are pill-shaped boxes, and quick reminders (like a fuel stop note) work best as compact floating pins that stay readable even when zoomed out.

**Design Choices.**
- The central concept (`Road Trip`) is a **`boxTarget` with `anchor = OverlayAnchor.CENTER`** placed at `(185.dp, 66.dp)` — the exact hub coordinate where all four Bezier curves begin. Because it is center-anchored, you do not have to subtract `width / 2` or `height / 2` by hand.
- Major subtopics (`Route`, `Playlists`, `Spare Kit`) are ordinary **`boxTarget`** items using `DefaultTargetBox()`.
- The reminder (`Fuel Stop`) is a **`pointTarget`** using `DefaultPointPin()`, demonstrating how `boxTarget` and `pointTarget` live side by side in the same `TARGETS` knob cycle.
- Notice we omitted `FramedXYGridBackdrop` completely — a mind map looks cleaner on the solid theme background with colored cubic Bezier branches drawn in `backdrop`.

![Mind Map Explorer with center-anchored root bubble, Bezier branches, and Fuel Stop pin](images/04-example-mindmap-canvas.png)

```kotlin
@Composable
override fun rememberCanvas(): HyperTextCanvas<MindMapNode> =
    rememberHyperTextCanvas(selectedBranchFilter) {
        size(600.dp, 320.dp)

        // Smooth curved branches radiating from the central hub (185, 66) dp
        backdrop { zoom ->
            Canvas(Modifier.fillMaxSize()) {
                val cx = (185.dp * zoom).toPx()
                val cy = (66.dp * zoom).toPx()
                branches.forEach { branch ->
                    val ex = (branch.anchorX * zoom).toPx()
                    val ey = (branch.anchorY * zoom).toPx()
                    val curve = Path().apply {
                        moveTo(cx, cy)
                        cubicTo((cx + ex) / 2f, cy, (cx + ex) / 2f, ey, ex, ey)
                    }
                    drawPath(curve, color = branch.color, style = Stroke(width = 2.5f))
                }
            }
        }

        // Center-anchored pill bubble for the root concept
        boxTarget(
            id = "root",
            label = "Road Trip",
            x = 185.dp,
            y = 66.dp,
            width = 92.dp,
            height = 36.dp,
            anchor = OverlayAnchor.CENTER,
            payload = rootIdea,
        ) {
            val colors = ThemeWrapper.ThemeHandle.current.colors
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF284B7A), RoundedCornerShape(18.dp))
                    .border(
                        width = if (isFocused) 2.5.dp else 1.5.dp,
                        color = if (isFocused) colors.selectedColor else Color.White,
                        shape = RoundedCornerShape(18.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Subtopic cards (scale with zoom)
        boxTarget("route", "Route", 18.dp, 16.dp, 74.dp, 28.dp, payload = routeIdea)
        boxTarget("music", "Playlists", 18.dp, 88.dp, 74.dp, 28.dp, payload = musicIdea)
        boxTarget("tools", "Spare Kit", 278.dp, 16.dp, 78.dp, 28.dp, payload = toolsIdea)

        // Floating sticky note pin (stays fixed screen size even when zoomed out)
        pointTarget("note-fuel", "Fuel Stop", 315.dp, 102.dp, payload = fuelNote)

        // Off-screen branch — counted in "of 6", skipped until panned into view
        boxTarget("lodging", "Lodging", 480.dp, 220.dp, 80.dp, 28.dp, payload = lodgingIdea)
    }
```

And overriding `formatTargetFooter(...)` turns the bottom bar into `Concept (1/5 of 6) — Road Trip` without touching any bottom-bar plumbing.

---

### Case Study 3: Annotated Hardware Schematic (Non-Graph Surface & `autoClick = false`)

**The Problem.** Not every spatial surface is a node-and-edge graph. Imagine an in-car reference viewer for the **BMW E39 rear trunk fuse carrier & IBus rail**: you have a schematic plate (either drawn with Compose `Canvas` or loaded as a high-res PNG/SVG), large relay sockets, and tiny individual fuse positions along a bus trace.

**Design Choices.**
- The carrier outline and gold IBus signal trace live in **`backdrop`**.
- The silkscreen title (`REAR CARRIER — K-BUS / I-BUS RAIL`) is a **`decoration`**.
- `Relay K1` occupies a physical rectangle on the carrier, so it is a **`boxTarget`** that scales proportionally with the drawing.
- `F43 5A` and `F56 30A` are small fuse slots along the trace; making them **`pointTarget`** items keeps their pin badges legible even when the user zooms out to inspect the entire carrier!
- For a custom pin with a separate floating callout and empty space between them, we can pass **`autoClick = false`** and place `.clickable { activate() }` only on the pin and label card.

![Annotated E39 Fuse and IBus Panel schematic with Relay box target and Fuse point pins](images/05-example-schematic-canvas.png)

```kotlin
@Composable
override fun rememberCanvas(): HyperTextCanvas<CircuitInfo> =
    rememberHyperTextCanvas(selectedBusFilter) {
        size(640.dp, 300.dp)

        backdrop { zoom ->
            // Could equally be Image(painterResource("e39_fuse_panel.png"), ..., Modifier.fillMaxSize())
            RearFuseCarrierDrawing(zoomScale = zoom)
        }

        decoration(id = "rail-title", x = 22.dp, y = 16.dp) {
            Text(
                text = "REAR CARRIER — K-BUS / I-BUS RAIL",
                color = Color(0xFFF3B76B),
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Physical relay socket scales with the schematic
        boxTarget(
            id = "relay-k1",
            label = "Relay K1",
            x = 24.dp,
            y = 36.dp,
            width = 86.dp,
            height = 40.dp,
            payload = CircuitInfo.RelayK1,
        )

        // Fuse markers stay readable screen-space size along the gold bus rail
        pointTarget("f43", "F43 5A", x = 165.dp, y = 92.dp, payload = CircuitInfo.Fuse43)
        pointTarget("f56", "F56 30A", x = 285.dp, y = 92.dp, payload = CircuitInfo.Fuse56)

        // Example of autoClick = false when a custom callout has non-clickable whitespace
        pointTarget(
            id = "f64",
            label = "F64 10A",
            x = 520.dp,
            y = 180.dp,
            payload = CircuitInfo.Fuse64,
            autoClick = false,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FuseDot(isFocused = isFocused, modifier = Modifier.clickable { activate() })
                Spacer(Modifier.width(8.dp)) // transparent gap is NOT clickable
                FuseTag(label = label, isFocused = isFocused, modifier = Modifier.clickable { activate() })
            }
        }
    }
```

---

### Case Study 4: Extending the DSL with Reusable Builders (`spatialGraph`)

Because `HyperTextCanvasScope<T>` is an ordinary Kotlin class, you never have to modify `HyperTextExplorerBaseScreen` to invent higher-level domain abstractions. Any repeated pattern — a layered DAG, a radial tree, a timeline, or a swimlane board — can be packaged as a **plain Kotlin extension function** on `HyperTextCanvasScope<T>`.

Here is how a pure-Kotlin graph layout (`SpatialGraph<T>`, zero Compose dependencies, completely unit-testable) plugs into the DSL in ~25 lines:

```kotlin
data class SpatialNode<T>(
    val id: String, val label: String,
    val xDp: Dp, val yDp: Dp, val widthDp: Dp, val heightDp: Dp,
    val payload: T,
)
data class SpatialEdge(val fromId: String, val toId: String, val label: String = "")
data class SpatialGroup(val id: String, val title: String, val xDp: Dp, val yDp: Dp, val widthDp: Dp, val heightDp: Dp)
data class SpatialGraph<T>(
    val widthDp: Dp,
    val heightDp: Dp,
    val nodes: List<SpatialNode<T>>,
    val edges: List<SpatialEdge>,
    val groups: List<SpatialGroup> = emptyList(),
)

fun <T> HyperTextCanvasScope<T>.spatialGraph(
    graph: SpatialGraph<T>,
    padding: Dp = 40.dp,
    nodeContent: @Composable HyperTextTargetScope<T>.(SpatialNode<T>) -> Unit = { DefaultTargetBox() },
) {
    size(graph.widthDp + padding * 2, graph.heightDp + padding * 2)

    backdrop { zoom ->
        FramedXYGridBackdrop(zoomScale = zoom, showLabels = false)
        GraphEdgeLayer(graph = graph, padding = padding, zoomScale = zoom)
    }

    graph.groups.forEach { group ->
        decoration(id = "group:${group.id}", x = group.xDp + padding, y = group.yDp + padding) {
            GroupTitleBadge(group.title)
        }
    }

    boxTargets(
        items = graph.nodes,
        id = { it.id },
        label = { it.label },
        x = { it.xDp + padding },
        y = { it.yDp + padding },
        width = { it.widthDp },
        height = { it.heightDp },
        payload = { it.payload },
    ) { node ->
        nodeContent(node)
    }
}
```

With that extension in place, any graph-based explorer reduces its entire `rememberCanvas()` method to a handful of readable lines:

```kotlin
@Composable
override fun rememberCanvas(): HyperTextCanvas<ScreenNode> {
    val partition by selectedPartition.collectAsState()
    val graph = remember(partition) { layoutEngine.layout(slices.getValue(partition)) }
    return rememberHyperTextCanvas(graph) {
        spatialGraph(graph) { node ->
            ScreenDocNodeCard(node = node.payload, isFocused = isFocused)
        }
    }
}
```

---

## 5. Design Checklist & Common Pitfalls

- **Pass every reactive input to `rememberHyperTextCanvas(key1, key2) { ... }`.** If your filter state changes and you forgot to include it as a key, the canvas will keep rendering the old layout.
- **Always add `"Return to Toolbar"` to `TargetSidePane`.** Remember that in a car with only the BMW rotary knob (no touchscreen or mouse), pressing the knob in `TARGETS` mode opens `TargetSidePane`; calling `actions.returnToToolbar()` is how the user gets back to the north button row.
- **Use `Dp` coordinates, never raw pixels.** E39 runs at `density = 2f` (`800x468` backing surface for `400x234` logical dp). Working in `Dp` guarantees your layouts look identical on the car, desktop debug windows, and CardputerZero.
- **Pick `boxTarget` vs. `pointTarget` intentionally.** If an element represents a physical area of a diagram or a flowchart card, use `boxTarget`. If it is a pin, marker, or badge that must stay readable when zoomed out to 25%, use `pointTarget`.
- **Register every new concrete explorer app** with `@AutoDiscover`, `@ScreenDoc`, a partition annotation (e.g. `@AppsScreenDocPartition`), and `NavigationModule.provideAllNodes` in `Navigator.kt`.

---

### Regenerating Documentation Screenshots

All screenshots in `docs/hypertext-explorer/images/` are generated headlessly from live Compose code so they never go stale:

```bash
HYPERTEXT_DOCS_IMG_DIR=docs/hypertext-explorer/images \
  ./gradlew :composeApp:desktopTest \
  --tests "ca.stefanm.ibus.gui.apps.hyperTextExplorer.HyperTextExplorerDocsRenderTest"
```

# How the `@ScreenDoc` Annotation Processor Works

This document explains how `autoDiscovery`'s `@ScreenDoc` graph generator works, why the original kapt attempt stalled, how the processor is structured so **KSP (#103)** and **runtime reflection (#104)** can plug into the same graph builder and renderers, and how to run it.

Tracking issues: #102 (parent), #105 (kapt), #103 (KSP), #104 (runtime).

---

## 1. Why the Original kapt Processor Got Stuck

In the original draft of `ScreenDocAnnotationProcessor.kt`, reading `NavigateTo.targetClass` did:

```kotlin
this.targetClass.asClassName() // throws MirroredTypeException!
```

During `javac`/kapt annotation processing, the classes being compiled **do not exist as loaded JVM classes yet**. Whenever you call a `Class<*>` or `KClass<*>` getter on a Java `Annotation` proxy (`element.getAnnotation(...)`), the compiler intentionally throws `MirroredTypeException` (whose `.typeMirror` carries the compiler's `TypeMirror` representation instead).

### The clean kapt pattern: `AnnotationMirror`

Instead of going through `getAnnotation(...)` proxies and catching `MirroredTypeException`, `ScreenDocAnnotationProcessor.kt` reads **`Element.annotationMirrors`** directly:

1. **Defaults included:** `mirror.elementValues` only contains arguments explicitly written in source code. Calling `processingEnv.elementUtils.getElementValuesWithDefaults(mirror)` fills in default parameter values too (e.g. `linkDescription = ""`, `isDynamic = false`).
2. **`KClass<*>` values never throw:** In an `AnnotationMirror`, a `KClass<*>` parameter's `AnnotationValue.value` is already a `DeclaredType` (`TypeMirror`), so:
   ```kotlin
   val declared = rawArg("targetClass")?.value as? DeclaredType
   val fqn = (declared?.asElement() as? TypeElement)?.qualifiedName?.toString()
   ```
   resolves `NavigateTo.targetClass` and `SetParent.subscreenHolder` cleanly without exceptions.
3. **Kotlin `@Repeatable` container unpacking:** When an element has **one** `@ScreenDoc.OpensSubScreen("a")`, `annotationMirrors` contains `...OpensSubScreen`. When it has **two or more**, Kotlin/javac wraps them inside a synthetic container annotation `...OpensSubScreen.Container(value = [...])`. The same applies to `AllowsGoBack`, `SubScreen`, `NavigateToSubscreen`, and `GraphPartition`. `findAnnotations(element, canonicalName)` handles both single mirrors and `.Container` lists uniformly.
4. **Multi-round processing:** kapt calls `process(annotations, env)` across multiple rounds (round 1 has source classes, later rounds have Dagger-generated classes, and a final round has `env.processingOver() == true`). The processor accumulates discovered partitions, screens, and `NavigationNode`s across all non-final rounds and writes output files **once** when `env.processingOver()` is true. Returning `false` ensures we never prevent another processor from seeing any annotation.
5. **Finding undocumented `NavigationNode`s:** Even screens without `@ScreenDoc` appear in `env.rootElements`. Checking `typeUtils.isAssignable(typeUtils.erasure(el.asType()), typeUtils.erasure(navNodeEl.asType()))` (skipping interfaces and `abstract` classes) finds every concrete `NavigationNode` subclass in `composeApp` so `report.md` can flag undocumented screens.
6. **Inferring returned results from `NavigationNode<R>`:** Walking `typeUtils.directSupertypes(...)` to `NavigationNode<R>` extracts `R` directly from the class signature (`Nothing` / `java.lang.Void` = no return value). For sealed classes/interfaces, recursively inspecting `enclosedElements`, Java 17+ `permittedSubclasses`, and same-package root elements extracts all concrete variant names (`NothingSelected`, `PoiSelected`, `GO_BACK`, `STATE_CHANGED`, etc.) with zero manual annotations.

---

## 2. Three-Layer Architecture (Reused by #103 KSP & #104 Runtime)

All processor code lives in `autoDiscovery/src/desktopMain/kotlin/ca/stefanm/ibus/annotations/screendoc/` and is deliberately split into three decoupled layers:

```text
┌─────────────────────────────────────────────────────────────────────────┐
│ Layer 3: Frontend (swappable)                                           │
│   • ScreenDocAnnotationProcessor.kt  (kapt — #105, implemented)         │
│   • Future: KSP SymbolProcessor      (#103 — reads KSType directly)     │
│   • Future: Runtime reflection       (#104 — @Retention(RUNTIME) +      │
│                                              Navigator's live nodes)    │
└──────────────────────────────────┬──────────────────────────────────────┘
                                   │ produces ScreenDocInput
                                   ▼
┌─────────────────────────────────────────────────────────────────────────┐
│ Layer 1: Model & Graph Builder (ScreenDocGraphModel.kt)                 │
│   • Zero javax.annotation.processing / KSP / reflection imports         │
│   • Transitive @GraphPartition closure (e.g. Map -> allPartitions)      │
│   • Per-partition slicing with (other partition) vs (undocumented) tags │
│   • Validation: undocumented nodes, dead ends, unreachable screens,     │
│                 broken NavigateTo targets, broken/unused @SubScreens    │
└──────────────────────────────────┬──────────────────────────────────────┘
                                   │ produces BuiltScreenDocGraph
                                   ▼
┌─────────────────────────────────────────────────────────────────────────┐
│ Layer 2: Pure Renderers (zero frontend imports)                         │
│   • MermaidRenderer.kt          -> *.mmd (primary, for e39-rpi-book)    │
│   • GraphvizRenderer.kt         -> *.dot (renderable with `dot -Tsvg`)  │
│   • ValidationReportRenderer.kt -> report.md                            │
└─────────────────────────────────────────────────────────────────────────┘
```

Because Layers 1 and 2 are pure Kotlin data structures and functions, building **#103 (KSP)** or **#104 (runtime reflection)** only requires writing a new Layer 3 that populates `ScreenDocInput` and calls `ScreenDocGraphBuilder.build(...)` + the three renderers.

### Why KSP (#103) will be even simpler than kapt

In KSP, you won't need `AnnotationMirror`, `getElementValuesWithDefaults`, or `.Container` unpacking:
- `Resolver.getSymbolsWithAnnotation(...)` finds `@ScreenDoc` classes and `@ScreenDoc.GraphPartition` meta-annotations directly.
- `KSAnnotation.arguments` exposes Kotlin defaults and resolves `KClass<*>` arguments directly as `KSType` (`(arg.value as KSType).declaration.qualifiedName?.asString()`).
- Output files go through KSP's `CodeGenerator.createNewFile(...)`.

---

## 3. Back / Root Clutter Control & Returned Results

Drawing an explicit arrow from every `@ScreenDoc.AllowsGoBack` screen back to every caller—and from every `@ScreenDoc.AllowsGoRoot` screen back to `BMWMainMenu`—quickly turns a 10+ node diagram into a spiderweb.

- **Default (`screendoc.showAllEdges=false`):**
  - `AllowsGoBack` and `AllowsGoRoot` render as compact **badges inside the screen node** (`[↩ Back]`, `[⌂ Root]`). Only forward `NavigateTo` and intra-screen `@SubScreen` arrows are drawn.
  - Result-returning screens (`NavigationNode<R>` where `R != Nothing`) render with a **distinct visual style** (Mermaid subroutine shape `[[...]]` with purple fill/border; Graphviz `peripheries=2` double border) and a **`[↩ returns Type: Variant1 | Variant2]`** badge — keeping 1 edge per call while making pickers and sub-flows immediately recognizable.
- **Full edges (`screendoc.showAllEdges=true`):** Keeps the badges *and* emits explicit dashed return edges (typed as `returns Type (Variant1 | Variant2)` for result-returning screens, or `Go Back` otherwise) plus dotted `AllowsGoRoot` arrows to the root screen.

---

## 4. Running It

`composeApp/build.gradle.kts` passes `screendoc.outputDir` and `screendoc.showAllEdges` to kapt automatically:

```sh
# Default: node badges for GoBack / GoRoot (clean diagrams for e39-rpi-book)
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew :composeApp:kaptKotlinDesktop

# Expand explicit dashed GoBack / GoRoot edges too
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew :composeApp:kaptKotlinDesktop -PscreenDocShowAllEdges=true

# Run the unit tests for the model, partition slicing, renderers, and validation
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew :autoDiscovery:desktopTest
```

Generated files appear in `composeApp/build/generated/screendoc/`:
- `all-screens.mmd` / `all-screens.dot` — full graph of all `@ScreenDoc` screens
- `partition-<name>.mmd` / `partition-<name>.dot` — one slice per non-empty `@ScreenDoc.GraphPartition`
- `report.md` — Markdown coverage & drift report

To render any `.dot` file to SVG or PNG locally with Graphviz:
```sh
dot -Tsvg composeApp/build/generated/screendoc/partition-carplatform.dot -o carplatform.svg
```

---

## 5. Initial Findings on `composeApp` (Baseline Run)

Running the processor on `composeApp` right after implementation produced 4 graphs (`all-screens`, `partition-allpartitions`, `partition-carplatform`, `partition-guidance`) and immediately flagged real annotation drift in `report.md`:

- **81 / 131** concrete `NavigationNode` classes carry `@ScreenDoc` (**50** undocumented, including `MapScreen`, `ThemeSelectorScreen`, `BluetoothPairingMenu`, and the Pico settings sub-screens).
- **1 broken subscreen reference + 1 unreferenced `@SubScreen`** on `SetupRouteSubScreen`: `@OpensSubScreen("openLocatonChooser")` doesn't match `@SubScreen(screenName = " v", ...)`.
- **8 potential dead-end screens** (missing `@AllowsGoBack`, `@AllowsGoRoot`, and `navigatesTo`, e.g. `HmiLogViewerScreen`, `FileManagerScreen`, `RoomMembersListScreen`).
- **66 screens unreachable from `BMWMainMenu`** along declared `NavigateTo` edges (mostly because `BMWMainMenu`'s `@ScreenDoc(navigatesTo = [...])` only lists `MapScreen` and `SettingsRootMenu`, not `MailScreen`, `CalendarScreen`, `ContactsScreen`, `ChatAppHomeScreen`, etc.).

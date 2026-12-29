import org.gradle.api.internal.artifacts.dependencies.DefaultExternalModuleDependency
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import java.nio.file.FileSystems
import java.nio.file.Files
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kapt)

    //https://imperceptiblethoughts.com/shadow/getting-started/
//    id("com.github.johnrengelman.shadow") version "7.1.0"

//    id("com.google.protobuf") version "0.9.4"
}

kotlin {

    jvm("desktop") {
        withJava()
    }

    sourceSets {

        val commonMain by getting
        val desktopMain by getting {
            languageSettings {
                optIn("kotlin.time.ExperimentalTime")
                optIn("kotlin.ExperimentalUnsignedTypes")
                optIn("kotlin.ExperimentalCoroutinesApi")
                optIn("kotlin.uuid.ExperimentalUuidApi")
                optIn("kotlinx.coroutines.ExperimentalCoroutinesApi")
            }
        }
        //desktopMain.dependsOn(commonMain)

        commonMain.dependencies {
            implementation(compose.components.resources)
        }

        // Unit tests (./gradlew :composeApp:desktopTest), JUnit 4.
        val desktopTest by getting {
            dependencies {
                implementation("junit:junit:4.13.2")
                // Compose UI tests (runComposeUiTest). Not compose.uiTest: that is
                // ui-test 1.9.3, but another dependency resolves compose ui to
                // 1.10.3, and mismatched versions fail with NoSuchFieldError.
                // Keep this on the version the app resolves.
                implementation("org.jetbrains.compose.ui:ui-test:1.10.3")
                implementation(compose.desktop.currentOs)
                // runTest, TestScope, virtual time. Tests only: in the app's
                // runtime it would replace Dispatchers.Main (see composemediaplayer below).
                implementation(libs.kotlinx.coroutines.test)
                // AndroidX RemoteCompose pure-JVM creation DSL for generating real binary .rc cards in tests (#203).
                implementation("androidx.compose.remote:remote-creation-core:1.0.0-alpha26")
                implementation("androidx.compose.remote:remote-creation-jvm:1.0.0-alpha26")
            }
        }

        desktopMain.dependencies {
            implementation(kotlin("reflect"))
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(compose.components.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.androidx.lifecycle.runtime.compose)

            //https://github.com/Lavmee/constraintlayout-compose-multiplatform
            /// Compose 1.9.0+
            implementation("tech.annexflow.compose:constraintlayout-compose-multiplatform:0.6.1")
            /// Compose 1.9.0+ with different tech.annexflow.constraintlayout.core package
            implementation("tech.annexflow.compose:constraintlayout-compose-multiplatform:0.6.1-shaded-core")
            /// Compose 1.9.0+ with different tech.annexflow.constraintlayout package
            implementation("tech.annexflow.compose:constraintlayout-compose-multiplatform:0.6.1-shaded")


            implementation("com.kizitonwose.calendar:compose-multiplatform:2.9.0")

            //https://github.com/gradle/kotlin-dsl-samples/issues/1372#issuecomment-515285784
            configurations.get("kapt").dependencies.add(project(":autoDiscovery"))
//            kapt(project(":autoDiscovery"))
            implementation(project(":autoDiscovery"))
            implementation(project(":autoDiscoveryAnnotations"))
            implementation(project(":mpdClient"))

            implementation("com.google.dagger:dagger:2.54")


            configurations.get("kapt").dependencies.add(
                DefaultExternalModuleDependency("com.google.dagger", "dagger-compiler", "2.57.2"))


            configurations.get("kapt").dependencies.add(
                DefaultExternalModuleDependency("org.jetbrains.kotlin","kotlin-metadata-jvm","2.2.0"))

            //implementation(compose.desktop.currentOs)
            println(System.getenv("BUILD_PI"))
            if (System.getenv("BUILD_PI") == "true") {
                implementation(compose.desktop.linux_arm64)
            } else {
                implementation(compose.desktop.currentOs)
            }

            implementation(libs.kotlinx.coroutines.swing)
//            implementation( "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.5.0")

            implementation("commons-io:commons-io:2.14.0")
            // Archive compression & extraction (ZIP, TAR, GZIP, BZIP2, XZ; #260).
            implementation("org.apache.commons:commons-compress:1.27.1")
            implementation("org.tukaani:xz:1.10")

            implementation("com.squareup.okio:okio:3.4.0")
            implementation( "com.github.hypfvieh:dbus-java-core:5.2.0")
            implementation( "com.github.hypfvieh:dbus-java-osgi:5.2.0")
            implementation( "com.github.hypfvieh:dbus-java-transport-native-unixsocket:5.2.0")
            implementation( "com.github.hypfvieh:bluez-dbus:0.3.2")

            implementation("com.fazecast:jSerialComm:2.10.1")

            implementation("com.pi4j:pi4j-core:1.1")

            implementation("com.google.protobuf:protobuf-java:4.28.2")
            implementation("com.google.protobuf:protobuf-kotlin:4.28.2")
            implementation("com.google.protobuf:protobuf-java-util:3.23.0")

            // gRPC client for the maps backend (e39-rpi-maps: POIs, routes),
            // code generated by makeMapsProtos.sh (keep its versions in sync).
            val grpcVersion = "1.85.1"
            implementation("io.grpc:grpc-netty-shaded:$grpcVersion")
            implementation("io.grpc:grpc-protobuf:$grpcVersion")
            implementation("io.grpc:grpc-stub:$grpcVersion")
            implementation("io.grpc:grpc-kotlin-stub:1.5.0")
            // JSON from the maps backend's /healthz (the installed map, for
            // the About screen); the version gRPC already brings.
            implementation("com.google.code.gson:gson:2.14.0")

            implementation("com.javadocmd:simplelatlng:1.3.1")
            implementation("org.jxmapviewer:jxmapviewer2:2.5")

            implementation("com.ginsberg:cirkle:1.0.1")

            // QR codes (PIM logins on a phone: PhoneLoginScreen).
            implementation("com.google.zxing:core:3.5.3")

            // Only the HOCON format is used. The "konf" umbrella artifact also
            // pulls in konf-xml -> dom4j -> XPP, whose SAXParserFactory service
            // entry replaces the JDK's XML parser and breaks logback.xml parsing.
            implementation("com.uchuhimo:konf-core:1.1.2")
            implementation("com.uchuhimo:konf-hocon:1.1.2")

            // JNA: Journald.kt calls sd_journal_send() in libsystemd.
            implementation("net.java.dev.jna:jna:5.18.1")

            //Web
            val ktor_version = "3.5.2"
            implementation("io.ktor:ktor-server-netty:${ktor_version}")

            implementation("io.ktor:ktor-client-core:${ktor_version}")
            implementation("io.ktor:ktor-client-cio:${ktor_version}")

            implementation("ch.qos.logback:logback-classic:1.4.12")
            implementation("io.ktor:ktor-client-logging:${ktor_version}")

            // Trixnity 5.x (Kotlin 2.3 / kotlin.time.Clock / Ktor 3.5.x + Vodozemac
            // crypto driver with bundled linux-x86-64 and linux-aarch64 native libs).
            val trixnityVersion = "5.12.2"

            fun trixnity(module: String, version: String = trixnityVersion) =
                "de.connect2x.trixnity:trixnity-$module:$version"

            implementation(trixnity("client"))
            implementation(trixnity("client-repository-exposed"))
            implementation(trixnity("client-media-okio"))
            implementation(trixnity("crypto-driver-vodozemac"))

            // Pure-JVM R2DBC file database for Trixnity's Exposed repository (works on both x86_64 and aarch64).
            implementation("io.r2dbc:r2dbc-h2:1.1.0.RELEASE")

            implementation("io.github.pablichjenkov:daily-agenda-view:1.2.0")
            // Match Trixnity 5.12.2 / Exposed 1.4.0 runtime version (0.8.0) on
            // desktopCompileClasspath too so removed kotlinx.datetime.Instant/Clock
            // references fail at compile time instead of throwing NoClassDefFoundError.
            implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.8.0")

//            desktopTestImplementation("junit:junit:4.13.1")


            //Griffin Powermate
            implementation("io.github.irgaly.kfswatch:kfswatch:1.4.0")

            implementation("app.cash.molecule:molecule-runtime:2.2.0")

            //PDF
            implementation("dev.nucleusframework:pdfium:149.0.7802.0b")

            // AndroidX RemoteCompose binary `.rc` CoreDocument decoder (pure JVM, no Android SDK; #203).
            implementation("androidx.compose.remote:remote-core:1.0.0-alpha26")

            //FileKit for filemanager, picker
            val fileKitversion = "0.14.1"
            implementation("io.github.vinceglb:filekit-core:${fileKitversion}")
            implementation("io.github.vinceglb:filekit-dialogs:${fileKitversion}")
            implementation("io.github.vinceglb:filekit-dialogs-compose:${fileKitversion}")
            implementation("io.github.vinceglb:filekit-coil:${fileKitversion}")

            // Media player
            // composemediaplayer leaks kotlinx-coroutines-test into the runtime
            // classpath (https://github.com/kdroidFilter/ComposeMediaPlayer/pull/264,
            // not in a release yet). In the uber jar its MainDispatcherFactory
            // service entry replaces kotlinx-coroutines-swing's, so Dispatchers.Main
            // throws "Dispatchers.Main was accessed when the platform dispatcher was
            // absent" (e.g. LinuxVideoPlayerState.openUri). Drop it until fixed.
            implementation("io.github.kdroidfilter:composemediaplayer:0.10.0") {
                exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-test")
                exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-test-jvm")
            }
// TODO update to Kotlin 2.4 eventually.
//            implementation("io.github.kdroidfilter:composemediaplayer:0.11.4")

            // Mime tools
            // https://github.com/overview/mime-types
            implementation("org.overviewproject:mime-types:2.0.0")
            // This is more for getting exif data, etc, after we know
            // the mime-type
            // https://github.com/drewnoakes/metadata-extractor
            implementation("com.drewnoakes:metadata-extractor:2.19.0")

            // Kamera (Compose Multiplatform camera library, #231): exclude the multi-OS
            // javacv-platform umbrella and bundle only javacv + javacpp + ffmpeg natives for
            // the target Linux architecture (linux-x86_64 on dev laptops, linux-arm64 on Pi/CM0).
            val bytedecoPlatform = if (System.getenv("BUILD_PI") == "true") "linux-arm64" else "linux-x86_64"
            implementation("io.github.kashif-mehmood-km:camerak:1.2") {
                exclude(group = "org.bytedeco", module = "javacv-platform")
                exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-test")
                exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-test-jvm")
            }
            implementation("org.bytedeco:javacv:1.5.12") {
                exclude(group = "org.bytedeco")
            }
            implementation("org.bytedeco:javacpp:1.5.12")
            runtimeOnly("org.bytedeco:javacpp:1.5.12:$bytedecoPlatform")
            implementation("org.bytedeco:ffmpeg:7.1.1-1.5.12")
            runtimeOnly("org.bytedeco:ffmpeg:7.1.1-1.5.12:$bytedecoPlatform")
        }
    }
}

compose.desktop {
    application {
        mainClass = "ca.stefanm.ComposeMain"
        nativeDistributions {
            packageVersion = "1.0.0"
            packageName = "e39Rpi"
            description = "BMW E39 HMI"
            copyright = "© 2021-2025 Stefan Martynkiw."
            vendor = "stefanm.ca"
            targetFormats(
                TargetFormat.Deb
            )
//            includeAllModules = true
            //appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))

        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "ca.stefanm.ibus.resources"
    generateResClass = always
}
// The uber jar (packageUberJarForCurrentOS: what the image and QEMU deploys
// run) keeps only the first library's copy of each file. For the
// ServiceLoader lists in META-INF/services/ that drops providers: grpc-core's
// DNS name resolver and pick_first load balancer lost to grpc-netty-shaded's
// and grpc-util's lists, so the maps backend's "localhost:50051" was taken
// for a Unix socket path and every call failed. Merge each list from all
// libraries into the jar, like a shadow jar does.
tasks.matching { it.name in setOf("packageUberJarForCurrentOS", "packageReleaseUberJarForCurrentOS") }.configureEach {
    val runtimeJars = configurations.getByName("desktopRuntimeClasspath")
    doLast {
        val uberJar = (this as AbstractArchiveTask).archiveFile.get().asFile
        val merged = linkedMapOf<String, LinkedHashSet<String>>()
        // The jar's own lists first (what the first library said), then
        // every library's.
        (listOf(uberJar) + runtimeJars.files.filter { it.name.endsWith(".jar") }).forEach { file ->
            ZipFile(file).use { zip ->
                zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.startsWith("META-INF/services/") }
                    .forEach { entry ->
                        merged.getOrPut(entry.name) { linkedSetOf() } += zip.getInputStream(entry).reader().readText()
                            .lines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
                    }
            }
        }
        // Libraries' signature files (e.g. Eclipse's ECLIPSE_.SF) don't match
        // the merged jar: java -jar refuses it ("Invalid signature file
        // digest"). The image's recipe also deletes them (zip -d).
        var unsigned = 0
        FileSystems.newFileSystem(uberJar.toPath()).use { fs ->
            merged.forEach { (name, providers) ->
                Files.write(fs.getPath(name), (providers.joinToString("\n") + "\n").toByteArray())
            }
            Files.list(fs.getPath("META-INF")).use { entries ->
                entries.filter { Regex("[^/]+\\.(SF|RSA|DSA|EC)").matches(it.fileName.toString()) }.toList()
            }.forEach {
                Files.delete(it)
                unsigned++
            }
        }
        logger.lifecycle("Merged ${merged.size} META-INF/services lists into ${uberJar.name}; removed $unsigned signature files")
    }
}

// --- Protobuf / gRPC code, generated at build time (not committed) --------
//
// The .proto files in src/desktopMain/proto/<folder>/ are compiled by protoc
// into build/generated/proto/desktopMain: messages (Java + Kotlin DSL),
// grpc-java stubs and grpc-kotlin coroutine stubs. protoc and the plugins
// are Maven artifacts resolved by Gradle like the libraries (so image builds
// fetch and cache them in GRADLE_USER_HOME too). Their versions must match
// the runtime libraries above: code from a newer protoc refuses to load with
// an older protobuf-java.
//
// Which protos: the folders listed here, each with the include root its
// imports are relative to (protoc runs once per folder).
val generatedProtoApis = mapOf(
    // The maps backend's API (copied from e39-rpi-maps by makeMapsProtos.sh):
    // imports "e39maps_api/v1/common.proto".
    "e39maps_api" to ".",
    // The PIM bridge's API (copied from e39-rpi-pim by makePimProtos.sh):
    // imports "e39pim_api/v1/common.proto".
    "e39pim_api" to ".",
    // The Pi <-> Pico messages (also used by the Pico firmware): import
    // each other as "ConfigProto.proto".
    "pico" to "pico",
    // The HMI's own UI test probe (uitest/ drives the HMI through it).
    "e39hmi_test" to ".",
)
val protobufVersion = "4.28.2"     // = com.google.protobuf:protobuf-java
val grpcJavaVersion = "1.85.1"     // = io.grpc:grpc-*
val grpcKotlinVersion = "1.5.0"    // = io.grpc:grpc-kotlin-stub

/** protoc's and protoc-gen-grpc-java's classifier for the build machine. */
val protocClassifier: String = run {
    val os = System.getProperty("os.name").lowercase()
    val arch = when (System.getProperty("os.arch")) {
        "amd64", "x86_64" -> "x86_64"
        "aarch64", "arm64" -> "aarch_64"
        else -> error("protoc: unsupported build machine architecture ${System.getProperty("os.arch")}")
    }
    when {
        os.contains("linux") -> "linux-$arch"
        os.contains("mac") -> "osx-$arch"
        os.contains("windows") -> "windows-$arch"
        else -> error("protoc: unsupported build machine OS $os")
    }
}

val protocTools: Configuration by configurations.creating { isTransitive = false }
dependencies {
    protocTools("com.google.protobuf:protoc:$protobufVersion:$protocClassifier@exe")
    protocTools("io.grpc:protoc-gen-grpc-java:$grpcJavaVersion:$protocClassifier@exe")
    protocTools("io.grpc:protoc-gen-grpc-kotlin:$grpcKotlinVersion:jdk8@jar")
    // The well-known types (google/protobuf/empty.proto, ...) aren't in
    // protoc's download; protobuf-java's jar carries them.
    protocTools("com.google.protobuf:protobuf-java:$protobufVersion")
}

val protoSourceDir = layout.projectDirectory.dir("src/desktopMain/proto")
val generatedProtoDir = layout.buildDirectory.dir("generated/proto/desktopMain")

val generateProtos by tasks.registering {
    description = "Generates the protobuf/gRPC code from src/desktopMain/proto (${generatedProtoApis.keys})."
    group = "build"
    val apiDirs = generatedProtoApis.keys.map { protoSourceDir.dir(it) }
    inputs.files(apiDirs).withPropertyName("protos")
    inputs.files(protocTools).withPropertyName("protocTools")
    outputs.dir(generatedProtoDir)

    doLast {
        val tools = protocTools.files
        fun tool(prefix: String) = tools.single { it.name.startsWith(prefix) }
        val protoc = tool("protoc-$protobufVersion").apply { setExecutable(true) }
        val grpcJava = tool("protoc-gen-grpc-java").apply { setExecutable(true) }
        val grpcKotlinJar = tool("protoc-gen-grpc-kotlin")
        val protobufJar = tool("protobuf-java-$protobufVersion")

        // protoc plugins must be executables: wrap the grpc-kotlin jar.
        val work = temporaryDir
        val grpcKotlin = File(work, "protoc-gen-grpckt").apply {
            writeText("#!/bin/sh\nexec \"${System.getProperty("java.home")}/bin/java\" -jar \"$grpcKotlinJar\" \"\$@\"\n")
            setExecutable(true)
        }
        val wellKnownTypes = File(work, "wkt").apply { deleteRecursively() }
        project.copy {
            from(project.zipTree(protobufJar)) { include("google/protobuf/*.proto") }
            into(wellKnownTypes)
        }

        val out = generatedProtoDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        generatedProtoApis.forEach { (folder, includeRoot) ->
            val protos = protoSourceDir.dir(folder).asFileTree.matching { include("**/*.proto") }.files.sorted()
            project.exec {
                commandLine(
                    listOf(
                        protoc.absolutePath,
                        "-I", protoSourceDir.dir(includeRoot).asFile.absolutePath,
                        "-I", wellKnownTypes.absolutePath,
                        "--java_out=$out", "--kotlin_out=$out",
                        "--plugin=protoc-gen-grpc-java=$grpcJava", "--grpc-java_out=$out",
                        "--plugin=protoc-gen-grpckt=$grpcKotlin", "--grpckt_out=$out",
                    ) + protos.map { it.absolutePath }
                )
            }
        }
    }
}

// The generated code is part of desktopMain: Kotlin (and kapt) see the Java
// and Kotlin files, javac compiles the Java ones.
kotlin.sourceSets.getByName("desktopMain").kotlin.srcDir(generateProtos.map { generatedProtoDir })
java.sourceSets.getByName("main").java.srcDir(generateProtos.map { generatedProtoDir })
tasks.matching { it.name.startsWith("compile") && it.name.contains("Desktop") || it.name.startsWith("kapt") || it.name == "compileJava" }
    .configureEach { dependsOn(generateProtos) }

// Pass @ScreenDoc graph generator options to ScreenDocAnnotationProcessor (kapt).
// Default renders AllowsGoBack / AllowsGoRoot as compact node badges; pass
// -PscreenDocShowAllEdges=true to emit explicit dashed back/root edges too.
kapt {
    arguments {
        arg("screendoc.outputDir", layout.buildDirectory.dir("generated/screendoc").get().asFile.absolutePath)
        arg("screendoc.showAllEdges", providers.gradleProperty("screenDocShowAllEdges").orElse("false").get())
    }
}

// Runtime reflection-based @ScreenDoc graph generator (#104).
// Writes Mermaid (.mmd), Graphviz (.dot), and report.md (including Navigator registration diff)
// to <root>/build/screendoc-runtime/. Pass -PscreenDocShowAllEdges=true for explicit GoBack/GoRoot edges.
tasks.register<JavaExec>("generateScreenDocGraphsRuntime") {
    group = "documentation"
    description = "Generates Mermaid (.mmd), Graphviz (.dot), and report.md from live @ScreenDoc annotations via kotlin-reflect (#104)."
    dependsOn("desktopMainClasses")
    mainClass.set("ca.stefanm.ibus.gui.docs.ScreenDocRuntimeGraphGenerator")
    classpath(
        kotlin.targets.getByName("desktop").compilations.getByName("main").output.allOutputs,
        configurations.getByName("desktopRuntimeClasspath"),
    )
    val outputDir = rootProject.layout.buildDirectory.dir("screendoc-runtime").get().asFile
    val showAllEdges = providers.gradleProperty("screenDocShowAllEdges").orElse("false").get()
    args(
        "--outputDir=${outputDir.absolutePath}",
        "--showAllEdges=$showAllEdges",
    )
    outputs.dir(outputDir)
}

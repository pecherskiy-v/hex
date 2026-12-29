import java.security.MessageDigest
import java.time.LocalDate
import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.android.gms.oss-licenses-plugin")
}

// Labs › Dictation sounds plays desktop Hex's own sound sets, read from the repository rather than copied: the
// dictation sounds of each set only (none of the onboarding sounds), as assets/sounds/<set>/<sound>.wav.
val soundAssets = layout.buildDirectory.dir("generated/sounds/assets")
val prepareDictationSounds by tasks.registering(Sync::class) {
    val sets = listOf("classic", "signature", "click", "soft", "wood", "analog", "thock")
    val sounds = listOf("start", "stop", "done", "cancel", "error")
    from(rootProject.file("../resources/audio/sounds")) {
        sets.forEach { set -> sounds.forEach { include("$set/$it.wav") } }
    }
    into(soundAssets.map { it.dir("sounds") })
}

// Resolve the key relative to its private properties file, never to a checked-in path.
// TinyASR (Settings › Dictation › Model on the phone) needs Silero VAD (MIT), which the repo keeps gzip-packed beside
// the desktop's engine: resources/tinyasr/silero_vad.onnx.gz goes under assets/tinyasr/, read from the repository rather
// than copied (as the sounds are). AGP's asset merge unpacks a .gz asset and drops the extension, so the APK carries
// assets/tinyasr/silero_vad.onnx; TinyAsrModel pins both forms' checksums and copies the file beside the model on the
// phone at the first load.
val tinyAsrAssets = layout.buildDirectory.dir("generated/tinyasr/assets")
val prepareTinyAsrVad by tasks.registering(Sync::class) {
    from(rootProject.file("../resources/tinyasr")) { include("silero_vad.onnx.gz") }
    into(tinyAsrAssets.map { it.dir("tinyasr") })
}

// TinyASR's engine is the tinyasr crate (crates/tinyasr, kept as upstream publishes it), built by cargo as a static
// library for the phone with its C API, which CMake links into libhextiny.so (src/main/cpp/CMakeLists.txt) for arm64 only.
// cargo is the stable toolchain rustup keeps for this Mac (HEX_CARGO names another), and the aarch64-linux-android target
// must be installed in it beforehand (`rustup target add aarch64-linux-android`): nothing here downloads or installs
// anything, and the native build stops with a sentence saying what is missing. Only the native build needs any of it —
// the Kotlin, the resources and the unit tests (`:app:testDebugUnitTest`) run without these tasks — and the Rust panic
// strategy is abort for it, as a static library linked into a C++ process takes no unwinding.
// The crate is built from a copy under build/tinyasr-src, as a package of its own. In the repository itself it cannot be
// built where it lies: it is in the workspace's exclude list, so cargo from the root refuses it (`cargo rustc -p tinyasr`:
// "cannot specify features for packages outside of workspace"), and cargo run in its folder walks up to the repository's
// root manifest, which excludes it, and stops ("current package believes it's in a workspace when it's not"). The copy's
// Cargo.toml gets an empty [workspace] table appended, which makes it a root, and cargo builds it by --manifest-path,
// offline: the crate has no dependencies, so nothing is fetched.
val cargo = providers.environmentVariable("HEX_CARGO").orNull?.takeIf { it.isNotBlank() }?.let(::file)
    ?: File(System.getProperty("user.home"), ".rustup/toolchains/stable-aarch64-apple-darwin/bin/cargo")
// The rustc of that cargo's toolchain (rustup keeps the two side by side), for asking where its target's standard
// library is: cargo has no --print of its own.
val rustc = cargo.parentFile.resolve("rustc").takeIf { it.canExecute() } ?: file("rustc")
val rustTarget = "aarch64-linux-android"
val tinyasrCrate = rootProject.file("../crates/tinyasr")
val tinyasrFiles = fileTree(tinyasrCrate) { include("src/**", "include/**", "Cargo.toml") }
val tinyasrSource = layout.buildDirectory.dir("tinyasr-src")
val tinyasrManifest = tinyasrSource.map { it.file("Cargo.toml") }
val tinyasrTargetDir = layout.buildDirectory.dir("tinyasr")
val tinyasrStaticLib = tinyasrTargetDir.map { it.file("$rustTarget/release/libtinyasr.a") }
val copyTinyAsr by tasks.registering(Sync::class) {
    group = "native"
    description = "Copies the tinyasr crate into build/tinyasr-src as a package of its own, outside the repository's workspace"
    from(tinyasrFiles)
    into(tinyasrSource)
    doLast {
        // A root of its own: cargo would otherwise take the copy for a member of the repository's workspace, which excludes it.
        tinyasrManifest.get().asFile.appendText("\n[workspace]\n")
    }
}
val buildTinyAsr by tasks.registering(Exec::class) {
    group = "native"
    description = "Builds the tinyasr crate with cargo as a static library for $rustTarget (libhextiny.so links it)"
    dependsOn(copyTinyAsr)
    inputs.dir(tinyasrSource)
    inputs.property("target", rustTarget)
    outputs.file(tinyasrStaticLib)
    doFirst {
        check(cargo.isFile && cargo.canExecute()) {
            "cargo not found at $cargo: libhextiny.so (TinyASR) needs the Rust toolchain. Set HEX_CARGO to a cargo binary."
        }
        // Where rustc keeps the target's standard library; an uninstalled target has none, and cargo would stop on a
        // sentence of its own about it — this one says what to do.
        val asked = ProcessBuilder(rustc.absolutePath, "--print", "target-libdir", "--target", rustTarget).redirectErrorStream(true).start()
        val libdir = asked.inputStream.bufferedReader().readText().trim()
        check(asked.waitFor() == 0 && File(libdir).isDirectory) {
            "The Rust target $rustTarget is not installed for $cargo (no library at $libdir): run `rustup target add $rustTarget`. " +
                "Nothing in this build installs it."
        }
    }
    environment("CARGO_PROFILE_RELEASE_PANIC", "abort")
    // cargo runs the rustc it finds on the PATH: the toolchain's, beside it (rustup's proxies would add it; this path isn't one).
    environment("PATH", "${cargo.parentFile}${File.pathSeparator}${System.getenv("PATH")}")
    commandLine(cargo.path, "rustc", "--offline", "--release", "--features", "c-api", "--crate-type", "staticlib",
        "--target", rustTarget, "--target-dir", tinyasrTargetDir.get().asFile.absolutePath,
        "--manifest-path", tinyasrManifest.get().asFile.absolutePath)
}

val uploadProperties = providers.environmentVariable("HEX_ANDROID_KEYSTORE_PROPERTIES").orNull
    ?.let(::file) ?: File(System.getProperty("user.home"), ".config/hex-android/keystore.properties")
val upload = Properties().apply {
    if (uploadProperties.isFile) uploadProperties.inputStream().use(::load)
}
val requireUploadKey by tasks.registering {
    doLast {
        check(listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all { !upload.getProperty(it).isNullOrBlank() } &&
            uploadProperties.parentFile.resolve(upload.getProperty("storeFile")).isFile) {
            "Release packaging requires a local upload keystore and keystore.properties."
        }
    }
}

// Hex Preview (the `preview` build type) is signed with its own key, never the Play upload key, read the same way.
val previewProperties = providers.environmentVariable("HEX_ANDROID_PREVIEW_KEYSTORE_PROPERTIES").orNull
    ?.let(::file) ?: File(System.getProperty("user.home"), ".config/hex-android-preview/keystore.properties")
val previewKey = Properties().apply {
    if (previewProperties.isFile) previewProperties.inputStream().use(::load)
}
val requirePreviewKey by tasks.registering {
    doLast {
        check(listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all { !previewKey.getProperty(it).isNullOrBlank() } &&
            previewProperties.parentFile.resolve(previewKey.getProperty("storeFile")).isFile) {
            "Hex Preview packaging requires the preview keystore and its keystore.properties."
        }
    }
}
// A Hex Preview build's number: android/scripts/preview-release.sh passes the count of dev's commits up to the
// commit it builds, which only grows. A local build without it is build 1 and updates to any published one.
val previewBuild = providers.gradleProperty("hexPreviewBuild").orNull?.toInt() ?: 1
val previewChannel = providers.gradleProperty("hexPreviewChannel").orNull
    ?: "https://raw.githubusercontent.com/anomalyco/hex/android-preview/latest.json"
// Send feedback's Bellhop report key (gradle.properties, or -PhexFeedbackKey=…): publishable, it can only send feedback
// to Hex's inbox, and kept out of the source so it can be rotated. Empty: the build has no Send feedback.
val feedbackKey = providers.gradleProperty("hexFeedbackKey").orNull?.trim().orEmpty()
check(feedbackKey.isEmpty() || Regex("bh_pub_[0-9a-f]{64}").matches(feedbackKey)) { "hexFeedbackKey must be a Bellhop report key (bh_pub_…)" }
// The build's own mark: the commit Gradle builds (its short hash) and the day it was built, shown at the foot
// of Settings and sent with feedback and diagnostics. A tree without git says "unknown".
val gitHash = runCatching {
    providers.exec { commandLine("git", "rev-parse", "--short", "HEAD") }.standardOutput.asText.get().trim()
}.getOrNull()?.takeIf { it.isNotEmpty() } ?: "unknown"
val buildDate = LocalDate.now().toString()

android {
    namespace = "ly.anoma.hex"
    compileSdk = 36
    ndkVersion = "27.2.12479018"

    defaultConfig {
        // The public fork's own identity: the Kotlin packages stay ly.anoma.hex (only this id changes), so code
        // keeps referring to ly.anoma.hex.R and friends while the installed app — and everything Android names by
        // it: authorities, broadcast actions, intent extras, the IME's id — is ru.pecherskiy_v.hex.
        applicationId = "ru.pecherskiy_v.hex"
        minSdk = 31
        targetSdk = 36
        // Hex RU's own version, its own numbering apart from the upstream Hex it builds on: versionName
        // and versionCode count this fork from 1.0, while UPSTREAM_VERSION below names the anomalyco/hex
        // release the code carries.
        versionCode = 6
        versionName = "1.0"
        buildConfigField("String", "FEEDBACK_KEY", "\"$feedbackKey\"")
        // Labs › Diagnostics: Hex Preview and debug builds (below), never the Play release.
        buildConfigField("boolean", "DIAGNOSTICS", "false")
        // The anomalyco/hex release this build's code carries: what Home names as the base of Hex RU and
        // Settings › Приватность checks GitHub for a newer one of. Update it when merging with
        // github.com/anomalyco/hex.
        buildConfigField("String", "UPSTREAM_VERSION", "\"0.2.3\"")
        buildConfigField("String", "GIT_HASH", "\"$gitHash\"")
        buildConfigField("String", "BUILD_DATE", "\"$buildDate\"")
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild.cmake {
            arguments += listOf("-DANDROID_STL=c++_static", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
            // hexspeech: whisper.cpp (Settings › Dictation's Fluid Speech Pro, GigaAM and Whisper models run from
            // Kotlin; Whisper's own models decode here). hexenglish: Parakeet through transcribe.cpp, for the English
            // models upstream Hex picks for the phone (Labs › Dictation › Faster English) — built only when asked for
            // by name, loaded only when such a model is chosen. hextiny: the tinyasr crate's C API (buildTinyAsr builds
            // the static library first), loaded only while TinyASR is the model chosen.
            arguments += listOf("-DTINYASR_STATIC_LIB=${tinyasrStaticLib.get().asFile}", "-DTINYASR_INCLUDE=${tinyasrCrate}/include")
            targets += listOf("hexspeech", "hexenglish", "hextiny")
        }
    }
    externalNativeBuild.cmake {
        path = file("src/main/cpp/CMakeLists.txt")
        version = "3.22.1"
    }
    signingConfigs {
        create("upload") {
            storeFile = upload.getProperty("storeFile")?.let { uploadProperties.parentFile.resolve(it) }
            storePassword = upload.getProperty("storePassword")
            keyAlias = upload.getProperty("keyAlias")
            keyPassword = upload.getProperty("keyPassword")
        }
        create("preview") {
            storeFile = previewKey.getProperty("storeFile")?.let { previewProperties.parentFile.resolve(it) }
            storePassword = previewKey.getProperty("storePassword")
            keyAlias = previewKey.getProperty("keyAlias")
            keyPassword = previewKey.getProperty("keyPassword")
        }
    }
    buildTypes {
        debug { buildConfigField("boolean", "DIAGNOSTICS", "true") }
        release {
            isDebuggable = false
            isJniDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("upload")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Hex Preview: the release build as an APK outside Google Play, beside the Play app, with its own updater
        // (src/preview). Play builds get src/play's empty one: Google Play forbids an app updating itself.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview"
            signingConfig = signingConfigs.getByName("preview")
            matchingFallbacks += "release"
            resValue("string", "update_channel", previewChannel)
            buildConfigField("boolean", "DIAGNOSTICS", "true")
        }
    }
    sourceSets["debug"].java.srcDir("src/play/java")
    sourceSets["release"].java.srcDir("src/play/java")
    // Labs › Diagnostics' speed-test clip ships only where the page does.
    sourceSets["debug"].assets.srcDir("src/diagnostics/assets")
    sourceSets["preview"].assets.srcDir("src/diagnostics/assets")
    packaging.resources.excludes += "DebugProbesKt.bin"
    buildFeatures { compose = true; buildConfig = true }
    // TypingModel.asset maps each typing file through openFd, which fails on a compressed asset (TypingAssetsTest).
    // Labs › Dictation sounds hands SoundPool each sound through openFd too.
    androidResources { noCompress += listOf("hextm", "valid", "capitals", "spellings", "wav") }
    sourceSets["main"].assets.srcDir(soundAssets)
    sourceSets["main"].assets.srcDir(tinyAsrAssets)
    // The strip's own tests draw it as the phone would: Robolectric runs the view code against the app's
    // real resources, where a plain unit test can neither lay a view out nor ask what it shows.
    testOptions { unitTests { isIncludeAndroidResources = true } }
    // The same plain-text Android policy ships in Settings and in the Play listing drafts.
    sourceSets["main"].assets.srcDir(rootProject.file("play/policy"))
    // The Hex words file's shared cases, read by path rather than copied (docs/specs/hex-words.md).
    sourceSets["test"].resources.srcDir("../../tests/fixtures/hex-words")
    // The five Russian clips with developer terms (tests/fixtures/gigaam-dev), decoded against ~/hex-models/gigaam-onnx/{v4,dev,dev10k} when they are there.
    sourceSets["test"].resources.srcDir("../../tests/fixtures/gigaam-dev")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    onVariants(selector().withBuildType("preview")) { variant ->
        val name = "${android.defaultConfig.versionName}-preview.$previewBuild"
        variant.outputs.forEach { it.versionCode.set(previewBuild); it.versionName.set(name) }
    }
}

// Settings › Приватность › Лицензии открытого ПО: the oss-licenses-plugin gathers the licences from AGP's
// dependency report, which AGP writes for release builds only. In a debug build the plugin finds no report and
// writes a stub line instead of the list. The runtime dependencies are the same in both variants, so debug's
// dependency task copies release's list into the file the licences task reads: the plugin then makes the same
// licence list for debug, and the screen is never a stub in the build the owner installs.
val releaseOssDependencies = layout.buildDirectory.file("generated/third_party_licenses/release/dependencies.json")
tasks.matching { it.name == "debugOssDependencyTask" }.configureEach {
    dependsOn(tasks.matching { it.name == "releaseOssDependencyTask" })
    inputs.file(releaseOssDependencies)
    doLast {
        val debugJson = outputs.files.files.single { it.name == "dependencies.json" }
        releaseOssDependencies.get().asFile.copyTo(debugJson, overwrite = true)
    }
}

kotlin.compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
tasks.matching { it.name in setOf("packageRelease", "packageReleaseBundle", "signReleaseBundle", "bundleRelease", "assembleRelease") }
    .configureEach { dependsOn(requireUploadKey) }
tasks.matching { it.name in setOf("packagePreview", "assemblePreview") }.configureEach { dependsOn(requirePreviewKey) }
// Unmodified InterVariable.ttf from rsms/inter v4.1, stored locally for offline builds.
val verifyInter by tasks.registering {
    val font = file("src/main/res/font/inter_variable.ttf")
    inputs.file(font)
    doLast {
        check(MessageDigest.getInstance("SHA-256").digest(font.readBytes()).joinToString("") { "%02x".format(it) }
            == "4989b125924991b90d05b2d16e0e388c48f7d5bb8b30539bbf9c755278d0ccaf") { "Inter v4.1 checksum mismatch" }
    }
}
// Pin the licensed HXTM files. An older prototype word-pair list cannot slip into an APK.
val verifyTypingModels by tasks.registering {
    val dir = file("src/main/assets/typing")
    val names = listOf("en.hextm", "es.hextm", "de.hextm", "nb.hextm", "fr.hextm", "it.hextm", "pt.hextm", "ru.hextm", "en.valid",
        "es.valid", "de.valid", "nb.valid", "fr.valid", "it.valid", "pt.valid",
        "en.capitals", "es.capitals", "de.capitals", "fr.capitals", "it.capitals", "pt.capitals", "en.spellings")
    val manifest = dir.resolve("SHA256SUMS")
    inputs.files(names.map(dir::resolve) + manifest)
    doLast {
        val entries = manifest.readLines().map { it.trim().split(Regex("\\s+")) }.associate { it.last() to it.first() }
        check(entries.keys == names.toSet())
        for (name in names) {
            val actual = MessageDigest.getInstance("SHA-256").digest(dir.resolve(name).readBytes()).joinToString("") { "%02x".format(it) }
            check(entries[name] == actual) { "Unverified typing model: $name" }
        }
    }
}
tasks.named("preBuild").configure { dependsOn(prepareDictationSounds, prepareTinyAsrVad, verifyInter, verifyTypingModels) }
// Only CMake needs tinyasr's static library: its configure and build tasks wait for cargo's, nothing else does.
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }.configureEach { dependsOn(buildTinyAsr) }
// Every native library the APK ships — Hex's own libhexspeech, onnxruntime's and AndroidX's prebuilt ones — gets the
// check Hex's libraries get when they are built (src/main/cpp/check-imports.cmake): no call that starts, replaces or
// traces a process or loads a shared object, and nothing exported but JNI entry points.
tasks.matching { it.name.matches(Regex("merge(Debug|Release|Preview)NativeLibs")) }.configureEach {
    val script = file("src/main/cpp/check-imports.cmake")
    val cmake = android.sdkDirectory.resolve("cmake/3.22.1/bin/cmake")
    val nm = android.ndkDirectory.resolve("toolchains/llvm/prebuilt").listFiles().orEmpty().map { it.resolve("bin/llvm-nm") }
    doLast {
        val tool = nm.first { it.canExecute() }
        val libraries = outputs.files.asFileTree.matching { include("**/*.so") }.files
        check(libraries.isNotEmpty()) { "No native libraries to check" }
        for (library in libraries) {
            val process = ProcessBuilder(cmake.path, "-DNM=${tool.path}", "-DLIB=${library.path}", "-P", script.path)
                .redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor() == 0) { output.trim() }
        }
    }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    // The style bundle Android's password managers require to render inline suggestions in the strip.
    implementation("androidx.autofill:autofill:1.1.0")
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.material3:material3")
    // The keyboard's emoji panel (Apache 2.0): categories, recents and skin tones, all kept on the device.
    implementation("androidx.emoji2:emoji2-emojipicker:1.7.0")
    // The phone's own model, Fluid Speech Pro (Settings › Dictation): onnx-asr's int8 model, run offline through
    // ONNX Runtime's Android package (MIT; its files are pushed to the phone, never bundled).
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    // The daily look for a new original Hex (Settings › Приватность), one WorkManager day on a network.
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    // Translator mode's fallback when the home server doesn't answer: on-device translation, packs downloaded once.
    implementation("com.google.mlkit:translate:17.0.3")
    // Settings › Приватность › Лицензии открытого ПО: Google's screen for the licence list the oss-licenses-plugin
    // gathers (third_party_licenses). 17.3.0 is the last release without Compose 1.10 and Kotlin 2.2 of its own.
    implementation("com.google.android.gms:play-services-oss-licenses:17.3.0")
    testImplementation("junit:junit:4.13.2")
    // Runs the keyboard's views in unit tests (the strip's recording bar), reading the app's own resources.
    testImplementation("org.robolectric:robolectric:4.14.1")
    // Runs Compose itself in unit tests (the settings pages): the rule that drives a composition, over Robolectric.
    testImplementation(platform("androidx.compose:compose-bom:2025.05.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    // The decode paths run on the JVM in tests, against the same model files the phone will have: the desktop
    // package's classes are the Android package's, so main's onnxruntime code resolves against them in tests.
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.32.0")
}

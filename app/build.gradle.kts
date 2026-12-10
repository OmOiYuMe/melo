import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Firebase setup is optional for local builds until the app owner adds app/google-services.json.
// A separate test installation (-PmeloTestApplicationId) has no Firebase client and sends no analytics
// or crash reports.
if (file("google-services.json").isFile && !project.hasProperty("meloTestApplicationId")) {
    apply(plugin = "com.google.gms.google-services")
    // Uploads each release's R8 mapping file, so crash reports show readable stack traces.
    apply(plugin = "com.google.firebase.crashlytics")
}

val updateRepository = providers.gradleProperty("meloUpdateRepository").getOrElse("aarush-io/melo")
require(updateRepository.isEmpty() || updateRepository.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) {
    "meloUpdateRepository must be owner/repository"
}
val statsEndpoint = providers.gradleProperty("meloStatsEndpoint")
    .getOrElse("https://api.melo.aarushsagar.com/api/presence")
require(statsEndpoint.isEmpty() || statsEndpoint.matches(Regex("https://[A-Za-z0-9.-]+/api/presence"))) {
    "meloStatsEndpoint must be an HTTPS /api/presence URL"
}

// Scrobbling API keys: a gradle property, or local.properties, which stays out of Git. A build
// without them still offers Libre.fm and ListenBrainz, and the user can paste their own key.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
fun scrobbleKey(name: String): String =
    providers.gradleProperty(name).orNull ?: localProperties.getProperty(name).orEmpty()

val releaseSigningFile = rootProject.file(".signing/melo-release.properties")
val releaseSigning = Properties().apply {
    if (releaseSigningFile.isFile) releaseSigningFile.inputStream().use { load(it) }
}

android {
    namespace = "in.melo"
    compileSdk = 37

    defaultConfig {
        // A separate installation keeps the regular account and downloads intact during device tests.
        applicationId = providers.gradleProperty("meloTestApplicationId").getOrElse("in.melo")
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "1.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // A fork must never offer the upstream APK as an update.
        buildConfigField("String", "UPDATE_REPOSITORY", "\"$updateRepository\"")
        buildConfigField("String", "MELO_STATS_ENDPOINT", "\"$statsEndpoint\"")
        buildConfigField("boolean", "FORCE_OFFLINE", project.hasProperty("meloNoInternet").toString())
        buildConfigField("String", "LASTFM_API_KEY", "\"${scrobbleKey("LASTFM_API_KEY")}\"")
        buildConfigField("String", "LASTFM_SECRET", "\"${scrobbleKey("LASTFM_SECRET")}\"")
        buildConfigField("String", "SONOSPHERE_API_KEY", "\"${scrobbleKey("SONOSPHERE_API_KEY")}\"")
        buildConfigField("String", "SONOSPHERE_SECRET", "\"${scrobbleKey("SONOSPHERE_SECRET")}\"")
        // The Melo Together server new rooms are made on: the public one unless TOGETHER_SERVER says
        // otherwise (like the keys above). Users can set their own in the app.
        val togetherServer = scrobbleKey("TOGETHER_SERVER").ifBlank { "https://melo-together.onrender.com" }
        buildConfigField("String", "TOGETHER_SERVER", "\"$togetherServer\"")
        buildConfigField("boolean", "IS_TV", "false")
        buildConfigField("boolean", "IS_ISLAND", "false")
    }

    // One code base, two apps: the phone app and the Android TV app, which installs beside it.
    flavorDimensions += "device"
    productFlavors {
        create("phone") {
            dimension = "device"
            isDefault = true
        }
        create("tv") {
            dimension = "device"
            applicationIdSuffix = ".tv"
            buildConfigField("boolean", "IS_TV", "true")
        }
        // The phone app under a package name ColorOS (Fluid Cloud) and OriginOS (Atomic Island)
        // already list for their media capsule, which is offered only to apps they allow by name.
        // It replaces any installed app with that name and cannot sit beside it.
        create("island") {
            dimension = "device"
            applicationId = "com.netease.cloudmusic"
            buildConfigField("boolean", "IS_ISLAND", "true")
        }
    }

    // AutoMix's analyser and loop-mix renderer (app/src/main/cpp, sources under native/).
    ndkVersion = "27.0.12077973"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            // The stub android.jar throws from every method. Right for anything whose behaviour
            // depends on the framework, wrong for android.util.Log, which the bit-perfect output
            // calls on every decision: its tests would fail on the logging, not the logic.
            isReturnDefaultValues = true
        }
    }
    if (releaseSigningFile.isFile) {
        signingConfigs.create("meloRelease") {
            storeFile = rootProject.file(releaseSigning.getProperty("storeFile"))
            storePassword = releaseSigning.getProperty("storePassword")
            keyAlias = releaseSigning.getProperty("keyAlias")
            keyPassword = releaseSigning.getProperty("keyPassword")
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("meloRelease")
    }
    // Release downloads: one APK per phone architecture next to the universal one the updater fetches.
    if (project.hasProperty("meloAbiSplits")) splits.abi {
        isEnable = true
        reset()
        include("arm64-v8a", "armeabi-v7a")
        isUniversalApk = true
    }
    // Offline verification: no socket can open, with no phone setting touched.
    if (project.hasProperty("meloNoInternet")) sourceSets.getByName("debug").manifest.srcFile("src/noInternet/AndroidManifest.xml")
}

/*
 * NewPipeExtractor ships its own org.schabi.newpipe.extractor.utils.Utils, and app/src/main/java
 * carries a patched copy at the same package path (see that file for why). A release build merges
 * every input into one dex set, where D8 rejects the duplicate type, so the library's copy is
 * stripped from its jar first. The artifact is resolved on its own and non-transitive only to
 * re-jar it; the dependencies it would have carried are declared by hand below.
 */
// The Firebase project knows only the phone app, so the TV app is built without Firebase's
// resources; analytics then stays off on TV, which the app already allows for. The island app
// has a package name of its own too: it gets Firebase only when app/google-services.json (or
// app/src/island/google-services.json) holds an Android client for com.netease.cloudmusic, and is otherwise built the same way.
val islandFirebase = file("src/island/google-services.json").isFile ||
    file("google-services.json").takeIf { it.isFile }?.readText()?.contains("\"com.netease.cloudmusic\"") == true
tasks.configureEach {
    val withoutFirebase = name.contains("TvDebug") || name.contains("TvRelease") ||
        (!islandFirebase && (name.contains("IslandDebug") || name.contains("IslandRelease")))
    if (withoutFirebase && name.contains("GoogleServices")) enabled = false
}

val newPipeExtractorRaw: Configuration by configurations.creating {
    isTransitive = false
}
dependencies {
    newPipeExtractorRaw("com.github.TeamNewPipe:NewPipeExtractor:v0.26.3")
}
val newPipeExtractorStripped = tasks.register<org.gradle.api.tasks.bundling.Jar>("stripNewPipeExtractorUtils") {
    archiveFileName.set("NewPipeExtractor-v0.26.3-noutils.jar")
    destinationDirectory.set(layout.buildDirectory.dir("stripped-libs"))
    from(provider { newPipeExtractorRaw.map { zipTree(it) } }) {
        exclude("org/schabi/newpipe/extractor/utils/Utils.class")
        exclude("org/schabi/newpipe/extractor/utils/Utils\$*.class")
    }
}

dependencies {
    implementation(project(":sharedUi"))
    implementation(platform("com.google.firebase:firebase-bom:35.2.0"))
    implementation("com.google.firebase:firebase-analytics")
    implementation("com.google.firebase:firebase-crashlytics")
    implementation("androidx.activity:activity-compose:1.11.0")
    // QR codes for Melo Together invites.
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-process:2.9.4")
    implementation("androidx.compose.material3:material3:1.5.0-beta02")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    // SF Symbols as Compose vectors, for the app's icons. Without its own
    // dependencies: the plain ImageVectors it holds need nothing the app's Compose lacks.
    implementation("com.github.cosmictaserdev-creator.Jetpack_SF_Symbols:sfsymbols-android:1.1.1") {
        isTransitive = false
    }
    implementation("com.google.protobuf:protobuf-javalite:4.32.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    // Add-on streams only: Melo's own sources stay progressive.
    implementation("androidx.media3:media3-exoplayer-dash:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("androidx.media3:media3-datasource:1.11.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
    // The lyrics share video: the card over the song, encoded on the device.
    implementation("androidx.media3:media3-transformer:1.11.1")
    implementation("androidx.media3:media3-effect:1.11.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // UI building blocks.
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("androidx.compose.ui:ui-text-google-fonts:1.10.6")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation("com.google.android.material:material:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-collections-immutable:0.4.0")
    implementation("sh.calvin.reorderable:reorderable:3.1.0")
    implementation("ir.mahozad.multiplatform:wavy-slider:2.2.0")
    implementation("com.github.racra:smooth-corner-rect-android-compose:v1.0.0")
    implementation("com.jakewharton.timber:timber:5.0.1")
    implementation("androidx.mediarouter:mediarouter:1.8.1")
    implementation("com.google.android.gms:play-services-cast-framework:22.1.0")
    implementation("androidx.media3:media3-database:1.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("io.ktor:ktor-client-core:3.5.2")
    implementation("io.ktor:ktor-client-okhttp:3.5.2")
    implementation("io.ktor:ktor-client-websockets:3.5.2")
    implementation("io.ktor:ktor-client-content-negotiation:3.5.2")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.5.2")
    implementation("com.github.MetrolistGroup.innertubex:innertubex-android:v0.7.0")
    // NewPipe, the fallback when InnerTubeX finds no stream. Pinned to v0.26.3: v0.26.4 cannot parse
    // the current player's deobfuscation function. Consumed as the stripped jar above.
    implementation(files(newPipeExtractorStripped))
    implementation("com.github.TeamNewPipe:nanojson:e9d656ddb49a412a5a0a5d5ef20ca7ef09549996")
    implementation("org.jsoup:jsoup:1.22.2")
    implementation("com.google.code.findbugs:jsr305:3.0.2")
    implementation("org.mozilla:rhino:1.8.1")
    implementation("org.mozilla:rhino-engine:1.8.1")
    implementation("io.github.dokar3:quickjs-kt-android:1.0.14")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    // AutoMix's beat and vocal models: onnxruntime-android 1.28.0 with libonnxruntime.so rebuilt from the
    // same tag holding only the operators those two models use (~25 MB less per ABI than the published
    // AAR). Its Java API and JNI library are the official ones. Rebuilt by native/onnxruntime/build.sh.
    // A checkout without it, such as CI, builds against the published AAR of the same version.
    val automixOnnx = file("libs/onnxruntime-android-1.28.0-automix.aar")
    if (automixOnnx.exists()) implementation(files(automixOnnx))
    else implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.3.20")
    testImplementation("org.json:json:20250517")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}

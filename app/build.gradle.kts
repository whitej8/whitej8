import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

/**
 * The release-candidate tag.
 *
 * **A candidate is a build that went onto a device.** Bump this only once the current one has
 * actually been installed and tried -- not for every compile. A build that never left the
 * machine was never a candidate for anything, and burning numbers on those makes the tag
 * meaningless, which defeats the point of stamping it on the icon.
 *
 * It drives the version code, the version name, the launcher label, and -- after running
 * `python3 tools/make_launcher_icons.py rc003` -- the badge on the icon. Pill Check is
 * sideloaded, so the icon and the label are the only places it is visible on the phone.
 */
val releaseCandidate = "rc012"

android {
    namespace = "com.pillcheck"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pillcheck"
        minSdk = 29
        targetSdk = 35
        // Derived from the tag, so each candidate is a distinct version to Android rather than
        // every build being version 1. The updater compares version codes, so without this it
        // could never offer an update, and `adb install -r` of an older candidate would look
        // like a reinstall rather than the downgrade it is.
        versionCode = releaseCandidate.filter(Char::isDigit).toInt()
        versionName = "0.1.0"
        versionNameSuffix = "-$releaseCandidate"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Shown under the icon in the launcher, and in Settings.
        resValue("string", "app_label", "Dosed $releaseCandidate")
        resValue("string", "rc_tag", releaseCandidate)

        // Where the in-app updater looks for a release manifest. Overridable in Settings; see
        // update/UpdateChecker.kt for the JSON shape.
        buildConfigField(
            "String",
            "DEFAULT_UPDATE_MANIFEST_URL",
            "\"https://example.invalid/pillcheck/latest.json\"",
        )
    }

    // MediaPipe ships ~42 MB of native libraries across four CPU architectures, and a sideloaded
    // APK only ever has to run on the phones in front of you. Splitting per ABI gives an
    // arm64 APK for the phone (every Android phone sold for years, the Moto G 2026 included)
    // and an x86_64 one for the emulator, instead of one download carrying all four.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)

    implementation(libs.mediapipe.tasks.vision)
    implementation(libs.play.services.location)
    implementation(libs.androidx.biometric)
    // biometric 1.1.0 drags in fragment 1.2.5, whose legacy startActivityForResult rejects the
    // request codes ActivityResultRegistry now generates: "Can only use lower 16 bits for
    // requestCode". That crashed every permission prompt and the file picker. Pinned forward.
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.pdfbox.android)
    implementation(libs.mlkit.text.recognition)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}

/**
 * Build and push to the phone in one command, with no APK to download and move by hand:
 *
 *     ./gradlew installOnPhone -Pdevice=192.168.0.104:35307
 *
 * The device can also come from ANDROID_SERIAL, or be left out entirely when exactly one is
 * attached. A host:port is connected first, so a phone on wireless debugging needs no separate
 * `adb connect` -- though it does need to have been paired once already.
 *
 * This exists because `installDebug` picks its own device, and a phone on wireless debugging
 * usually shows up twice (once over IP, once over mDNS), which makes that ambiguous.
 */
tasks.register("installOnPhone") {
    group = "install"
    description = "Build the arm64 debug APK and install it on a wireless or USB device."
    dependsOn("assembleDebug")

    doLast {
        val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
        val adb = File(
            android.sdkDirectory,
            "platform-tools/adb" + if (windows) ".exe" else "",
        )
        check(adb.exists()) { "adb not found at $adb -- check sdk.dir in local.properties" }

        val apk = layout.buildDirectory
            .file("outputs/apk/debug/app-arm64-v8a-debug.apk").get().asFile
        check(apk.exists()) { "APK not found at $apk" }

        val device = (findProperty("device") as String?) ?: System.getenv("ANDROID_SERIAL")

        fun adb(vararg args: String): String {
            val command = buildList {
                add(adb.absolutePath)
                if (device != null) { add("-s"); add(device) }
                addAll(args)
            }
            val process = ProcessBuilder(command).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText().trim()
            process.waitFor()
            return output
        }

        // A host:port needs connecting; a USB serial does not.
        if (device != null && device.contains(':')) {
            val connect = ProcessBuilder(adb.absolutePath, "connect", device)
                .redirectErrorStream(true).start()
            logger.lifecycle(connect.inputStream.bufferedReader().readText().trim())
            connect.waitFor()
        }

        logger.lifecycle("Installing ${apk.name} (${apk.length() / 1_048_576} MB)...")
        val result = adb("install", "-r", apk.absolutePath)
        logger.lifecycle(result)
        check(result.contains("Success")) { "Install failed: $result" }
    }
}

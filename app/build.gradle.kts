import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

/**
 * The build-candidate tag. SPEC.md section 19.
 *
 * **A candidate is a build that went onto the phone.** Only a build that actually reaches the
 * device gets a number, a number is never reused, and this never moves backwards: a lower
 * `versionCode` cannot be installed over a higher one, and the only way past that refusal is an
 * uninstall, which deletes the medicines and every reference photograph.
 *
 * It drives `versionCode` (its digits, so `bc001` is 1), the version name suffix, the launcher
 * label, and, after `python tools/make_launcher_icons.py bcNNN`, the badge on the icon. Dosed is
 * sideloaded, so the icon and the label are the only places the build is visible on the phone.
 */
val buildCandidate = "bc027"

/**
 * What this candidate is being called.
 *
 * The release candidate is a name, not a number: `versionCode` comes from the build-candidate
 * tag above and may never go backwards, so a literal `rc001` would be version code 1 and
 * Android would refuse to install it over what is already on the phone. The only way past
 * that refusal is an uninstall, which deletes the medicines and every reference photograph,
 * so the tag keeps climbing and the candidate is named here instead.
 *
 * **This is a release counter and it does not move with a build** (user, 2026-12-09). The tag
 * above counts builds and goes up every time one is put on a phone; this counts releases and
 * goes up when a release is made. Many build candidates belong to one release candidate, which
 * is the whole point of having two numbers. Nobody changes it as part of building.
 */
val releaseCandidate = "RC001"

android {
    namespace = "com.dosed"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dosed"
        minSdk = 29
        targetSdk = 35
        versionCode = buildCandidate.filter(Char::isDigit).toInt()
        versionName = "0.1.0"
        versionNameSuffix = "-$releaseCandidate-$buildCandidate"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Shown under the icon in the launcher, in Settings, and in every permission dialog
        // Android puts the app's name in. It is the **release candidate and nothing else**
        // (user, 2026-12-09): the icon already says DOSED, in its own lettering, so the name
        // beside it spent its width repeating that and truncating the one part that changes.
        //
        // It used to be the build tag, because "Dosed RC001" had been on screen while bc006 was
        // the thing being tested (user, 2026-12-03). That cannot happen now: the build tag is
        // frozen and the release candidate is the version, so naming the build showed a number
        // that will never change again while hiding the only one that does.
        resValue("string", "app_label", releaseCandidate)
        resValue("string", "build_tag", releaseCandidate)
    }

    // MediaPipe ships ~42 MB of native libraries across four CPU architectures, and a sideloaded
    // APK only ever has to run on the phones in front of you. Splitting per ABI gives an arm64
    // APK for the phone (the Moto G 2026 included) and an x86_64 one for the emulator, instead of
    // one download carrying all four.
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
    // The exported schema is what a later migration gets written against. Room is at version 1
    // and stays there until a change needs a real migration; never a destructive fallback.
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)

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

    // Runs the TFLite pill embedder. SPEC.md section 5, Models.
    implementation(libs.mediapipe.tasks.vision)
    // Prescription import: the PDF export, and a bottle label read on device.
    implementation(libs.pdfbox.android)
    implementation(libs.mlkit.text.recognition)

    // Deliberately absent, each for a reason in SPEC.md section 16 or 17: Play Services location
    // (there is no geofence), androidx.biometric and androidx.fragment (no app lock), Firebase
    // (no cloud), OpenCV (about 400 lines of Kotlin instead of a native library).

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}

/**
 * Build and push to the phone in one command, with no APK to move by hand:
 *
 *     ./gradlew installOnPhone -Pdevice=192.168.0.104:35307
 *
 * The device can also come from ANDROID_SERIAL, or be left out when exactly one is attached. A
 * host:port is connected first, so a phone on wireless debugging needs no separate `adb connect`,
 * though it does need to have been paired once already.
 *
 * This exists because `installDebug` picks its own device, and a phone on wireless debugging
 * shows up twice (once over IP, once over mDNS), which makes that ambiguous.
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

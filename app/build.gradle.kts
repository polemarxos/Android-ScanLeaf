plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersion = "1.0.0"
val appVersionCode = 10000

android {
    namespace = "com.polemarxos.scanleaf"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.polemarxos.scanleaf"
        minSdk = 29
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file("keystore/release.jks")
            storePassword = "scanleaf2026"
            keyAlias = "scanleaf"
            keyPassword = "scanleaf2026"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
            // Phones only.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            // -PdeviceTest: the shrunk release build itself runs on the emulator, with what the tests call kept in.
            if (project.hasProperty("deviceTest")) {
                proguardFile("device-test-rules.pro")
                testProguardFile("device-test-apk-rules.pro")
                ndk { abiFilters += "x86_64" }
            }
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    if (project.hasProperty("deviceTest")) testBuildType = "release"
    // Made-up papers for the screenshots and the device tests.
    sourceSets {
        getByName("test").kotlin.srcDir("src/demo/java")
        getByName("androidTest").kotlin.srcDir("src/demo/java")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        noCompress += "onnx"
        generateLocaleConfig = true
    }
    packaging {
        // Packed native code: half the size to download.
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/versions/9/OSGI-INF/MANIFEST.MF", "org/bouncycastle/**/*.properties")
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("screenshots", project.hasProperty("screenshots").toString())
            it.systemProperty("outDir", rootProject.projectDir.absolutePath)
            System.getenv("SAMPLES_DIR")?.let { dir -> it.systemProperty("samplesDir", dir) }
            System.getenv("FLAT_DIR")?.let { dir -> it.systemProperty("flatDir", dir) }
            System.getenv("PICK_DIR")?.let { dir -> it.systemProperty("pickDir", dir) }
            System.getenv("LIVE_DIR")?.let { dir -> it.systemProperty("liveDir", dir) }
            System.getenv("TRIM_DIR")?.let { dir -> it.systemProperty("trimDir", dir) }
            System.getenv("CHAIN_DIR")?.let { dir -> it.systemProperty("chainDir", dir) }
            System.getenv("GLARE_DIR")?.let { dir -> it.systemProperty("glareDir", dir) }
            System.getenv("LOOKS_DIR")?.let { dir -> it.systemProperty("looksDir", dir) }
            System.getenv("ROBOLECTRIC_REPO")?.let { repo -> it.systemProperty("robolectric.defaultRepositoryUrl", repo) }
            it.maxHeapSize = "2g"
        }
    }
}

// On the computer the tests use the same network with the desktop build of its runner.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach { exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android") }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.camera:camera-camera2:1.5.0")
    implementation("androidx.camera:camera-lifecycle:1.5.0")
    implementation("androidx.camera:camera-view:1.5.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    // Runs the network that finds the page.
    // Stay on 1.28.0: 1.23 crashes and 1.27 calculates wrongly on Snapdragon 8 Elite Gen 5, 1.29 and later send usage data. Check others with tools/armcheck.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.28.0")
    testImplementation("org.robolectric:robolectric:4.15.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation(platform("androidx.compose:compose-bom:2025.06.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "bench.app"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = "28.2.13676358"
    defaultConfig {
        applicationId = "app.bench.eda"
        minSdk = 29
        targetSdk = 36
        versionCode = 11
        versionName = "0.5.1"
        // x86_64 is only for emulators: add -Pbench.emulator.
        ndk { abiFilters += "arm64-v8a"; if (project.hasProperty("bench.emulator")) abiFilters += "x86_64" }
        // Shared, because libngspice.so needs it too.
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_shared" } }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    externalNativeBuild { cmake { path = file("../native/benchsim/CMakeLists.txt"); version = "3.22.1" } }
    sourceSets["main"].jniLibs.directories.add(layout.buildDirectory.dir("ngspice").get().asFile.path)
    sourceSets["main"].assets.directories.add(layout.buildDirectory.dir("licences").get().asFile.path)
    buildTypes {
        debug { applicationIdSuffix = ".dev"; versionNameSuffix = "-dev" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard.pro")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // ngspice opens its model files by path, so they must be unpacked at install.
    packaging { jniLibs { useLegacyPackaging = true }; resources { excludes += "META-INF/{AL2.0,LGPL2.1}" } }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.dependsOn(":sim-engine:hostBridge")
                it.systemProperty("java.library.path", rootProject.file("sim-engine/build/host").path)
                it.systemProperty("bench.codemodels", rootProject.file("native/out/linux/lib").path)
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                it.systemProperty("roborazzi.test.record", "true")
                it.maxHeapSize = "3g"
            }
        }
    }
}
kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

/** The engine is built beforehand by native/build-ngspice.sh; this puts it where the APK expects it. */
val copyEngine by tasks.registering(Copy::class) {
    val out = rootProject.file("native/out")
    into(layout.buildDirectory.dir("ngspice"))
    from(File(out, "arm64/lib")) { into("arm64-v8a") }
    if (project.hasProperty("bench.emulator")) from(File(out, "x86_64/lib")) { into("x86_64") }
    // The bridge build links libngspice.so and packs that copy itself.
    exclude("libngspice.so")
    doFirst { check(File(out, "arm64/lib/libngspice.so").exists()) { "Run native/build-ngspice.sh arm64 first" } }
}
val copyLicences by tasks.registering(Copy::class) { into(layout.buildDirectory.dir("licences/licences")); from(rootProject.file("licences")); from(rootProject.file("THIRD_PARTY.md")) }
tasks.named("preBuild") { dependsOn(copyEngine, copyLicences) }

dependencies {
    implementation(project(":schematic")); implementation(project(":breadboard")); implementation(project(":pcb")); implementation(libs.filament)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui); implementation(libs.compose.foundation)
    implementation(libs.activity.compose); implementation(libs.lifecycle.viewmodel.compose); implementation(libs.lifecycle.runtime.compose); implementation(libs.coroutines.android)
    implementation(libs.room.runtime); implementation(libs.room.ktx); ksp(libs.room.compiler)
    implementation(libs.datastore)
    testImplementation(platform(libs.compose.bom)); testImplementation(libs.compose.ui.test); debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.robolectric); testImplementation(libs.roborazzi); testImplementation(libs.junit4); testImplementation(libs.kotlin.test.junit)
}

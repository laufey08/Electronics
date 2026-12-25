plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.animalsniffer) // compiled against desktop Java, so check that Android 10 has every call
}
kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies {
    signature(libs.android.api29) { artifact { type = "signature" } }
    api(project(":schematic"))
    testImplementation(libs.kotlin.test)
}
tasks.test {
    inputs.dir(rootProject.file("native/out/linux/lib")) // a rebuilt engine must be tested again
    dependsOn(":sim-engine:hostBridge")
    systemProperty("java.library.path", project(":sim-engine").layout.buildDirectory.dir("host").get().asFile.path)
    systemProperty("bench.codemodels", rootProject.file("native/out/linux/lib").path)
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

// Writes scenes for looking at while testing; shared by both modules that have something to show in 3D.
kotlin { sourceSets.test { kotlin.srcDir(rootDir.resolve("breadboard/src/dump/kotlin")) } }

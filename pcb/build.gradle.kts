plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.animalsniffer) // compiled against desktop Java, so check that Android 10 has every call
}
kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies {
    signature(libs.android.api29) { artifact { type = "signature" } }
    api(project(":breadboard"))
    implementation(project(":clipper"))
    testImplementation(libs.kotlin.test)
}

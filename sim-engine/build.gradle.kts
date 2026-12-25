plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.animalsniffer) // compiled against desktop Java, so check that Android 10 has every call
    alias(libs.plugins.kotlin.serialization)
}
kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies {
    signature(libs.android.api29) { artifact { type = "signature" } }
    api(project(":core-model"))
    api(project(":firmware"))
    api(libs.coroutines.core)
    testImplementation(project(":library"))
    testImplementation(libs.kotlin.test)
}

val native = rootProject.layout.projectDirectory.dir("native")
val hostBridge by tasks.registering(Exec::class) {
    description = "Builds the JNI bridge for this computer, so tests run against the real ngspice."
    inputs.dir(native.dir("benchsim")); inputs.files(native.dir("chips").asFileTree.matching { include("*.cpp", "*.h") }); inputs.file(native.file("out/linux/lib/libngspice.so.0"))
    outputs.file(layout.buildDirectory.file("host/libbenchsim.so"))
    val out = layout.buildDirectory.dir("host").get().asFile
    commandLine("sh", "-c", "cmake -S '${native.dir("benchsim").asFile}' -B '$out' -DCMAKE_BUILD_TYPE=Release && cmake --build '$out'")
}
tasks.test {
    inputs.dir(rootProject.file("native/out/linux/lib")) // a rebuilt engine must be tested again
    inputs.files(hostBridge)
    systemProperty("java.library.path", layout.buildDirectory.dir("host").get().asFile.path)
    systemProperty("bench.codemodels", native.dir("out/linux/lib").asFile.path)
    maxHeapSize = "2g"; jvmArgs("--enable-native-access=ALL-UNNAMED")
    // ngspice keeps global state; separate JVMs would hide leaks between runs that the app would suffer from.
    maxParallelForks = 1
    doFirst { layout.buildDirectory.file("tested.txt").get().asFile.delete() }
}

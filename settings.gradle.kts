pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories { google(); mavenCentral() }
}
rootProject.name = "bench"
include(":core-model", ":library", ":sim-engine", ":schematic", ":breadboard", ":clipper", ":pcb", ":firmware", ":app")
project(":clipper").projectDir = file("third_party/clipper2")

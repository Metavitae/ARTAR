pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "ARTAR"
include(":app")
// Kithe Link: copied from Classic Casino (commit 81b5491, its copy of ~/LinkLab with the table lock and QR rooms); never edited there
include(":kithe-link")

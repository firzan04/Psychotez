pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // Google's copy of Maven Central. Central itself answers "429 Too Many Requests" to shared build servers.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        mavenCentral()
    }
}

rootProject.name = "AssessForgeProEdge"

include(":app")
include(":core:rules")
include(":core:native")
include(":core:database")
include(":core:assets")
include(":core:audio")
include(":core:importer")
include(":core:session")
include(":core:engine")
include(":core:media")
include(":core:ai")
include(":core:backup")
include(":core:ui")
include(":feature:library", ":feature:practice", ":feature:spatial", ":feature:games", ":feature:tapgrid", ":feature:etray", ":feature:code", ":feature:today", ":feature:results", ":feature:personality", ":feature:interview", ":feature:assistant", ":feature:widget", ":feature:settings")

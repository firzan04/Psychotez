pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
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
include(":core:ui")
include(":feature:library", ":feature:practice", ":feature:spatial", ":feature:games", ":feature:tapgrid", ":feature:etray", ":feature:code")

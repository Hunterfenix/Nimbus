pluginManagement {
    // I convention plugin (build-logic) sono una "included build": Gradle li compila prima
    // del progetto e li rende disponibili per id, senza pubblicarli da nessuna parte.
    includeBuild("build-logic")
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
    // Vieta repository dichiarati nei singoli moduli: tutte le fonti sono qui, verificabili
    // in un colpo d'occhio (utile anche per l'audit FOSS di F-Droid).
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "Nimbus"

// Accessor tipizzati per i moduli: projects.core.model invece di project(":core:model").
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":app")
include(":core:model")
include(":core:domain")
include(":core:source")
include(":core:ui")
include(":core:data")
include(":feature:forecast")
include(":feature:locations")
include(":widget")
include(":feature:radar")
include(":feature:activities")
include(":feature:settings")

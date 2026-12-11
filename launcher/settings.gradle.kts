pluginManagement {
    repositories {
        google()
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
rootProject.name = "watch-launcher"
include(":app")
include(":core")
// One module per home style; each depends only on :core and is registered in app/StyleRegistry.kt.
include(":style-tarjetas", ":style-constelacion", ":style-dial", ":style-terminal", ":style-atlas", ":style-companero")

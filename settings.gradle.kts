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
        // The organisation's own address first, so builds carry on if it's renamed.
        listOfNotNull(System.getenv("GITHUB_REPOSITORY_OWNER")?.lowercase(), "shoalapps").distinct().forEach { owner ->
            maven("https://$owner.github.io/shoal-common/") {
                content { includeGroup("io.github.shoalapps.common") }
            }
        }
    }
}

rootProject.name = "CuttleFeed"
include(":app")

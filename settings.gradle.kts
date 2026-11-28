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

rootProject.name = "OfflineHiResPlayer"

include(":app")
include(":core:model")
include(":core:library")
include(":core:audio")
include(":core:decoder-native")
include(":core:usb-dac-native")
include(":feature:library-ui")
include(":feature:player-ui")

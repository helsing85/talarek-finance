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

rootProject.name = "Talarek"

include(":app")
include(":core:backup")
include(":core:charts")
include(":core:database")
include(":core:data")
include(":core:designsystem")
include(":core:domain")
include(":core:importer")
include(":core:model")
include(":core:platform")
include(":core:rates")
include(":core:sftp")
include(":feature:about")
include(":feature:accounts")
include(":feature:datatools")
include(":feature:reports")
include(":feature:schedules")
include(":feature:settings")
include(":feature:transactions")
include(":feature:widgets")

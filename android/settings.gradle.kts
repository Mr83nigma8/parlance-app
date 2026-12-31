pluginManagement {
    // Convention plugins shared by every module (see build-logic/).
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
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Parlance"
include(":app")
include(":core:biocheck")
include(":core:checkin")
include(":core:common")
include(":core:dates")
include(":core:designsystem")
include(":core:factmerge")
include(":core:followups")
include(":core:framepick")
include(":core:gateway")
include(":core:lineup")
include(":core:imports")
include(":core:insights")
include(":core:makeover")
include(":core:keyboardprefs")
include(":core:model")
include(":core:momentum")
include(":core:occasions")
include(":core:onboarding")
include(":core:photolib")
include(":core:photoquality")
include(":core:pose")
include(":core:ratings")
include(":core:reminders")
include(":core:replycheck")
include(":core:security")
include(":core:shield")
include(":core:similarity")
include(":core:timeparse")
include(":core:stitch")
include(":core:studio")
include(":core:topics")
include(":core:vault")
include(":core:vaultexport")
include(":core:backupparts")
include(":core:voice")
include(":feature:aboutyou")
include(":feature:assist")
include(":feature:backup")
include(":feature:chatcheck")
include(":feature:connections")
include(":feature:dashboard")
include(":feature:dates")
include(":feature:faceoff")
include(":feature:help")
include(":feature:insights")
include(":feature:keepintouch")
include(":feature:keyboard")
include(":feature:makeover")
include(":feature:keyboardrules")
include(":feature:photos")
include(":feature:pose")
include(":feature:planfinder")
include(":feature:recording")
include(":feature:reply")
include(":feature:safedate")
include(":feature:settings")
include(":feature:setup")
include(":feature:studio")
include(":feature:topics")
include(":feature:voice")
include(":feature:welcome")
// Only tests, for the check on a real Android system in the cloud.
include(":phonecheck")

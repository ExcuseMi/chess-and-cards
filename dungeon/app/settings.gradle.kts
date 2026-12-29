pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // chesslib (used by chesscore) is published on JitPack only.
        maven("https://jitpack.io") { content { includeGroup("com.github.bhlangonijr") } }
    }
}
rootProject.name = "DungeonChess"
// Rules, move inference and LEDs: the plain Kotlin chesscore, as a composite build.
includeBuild("../../chesscore")
include(":dungeonchess", ":evoemu")

pluginManagement {
    repositories { gradlePluginPortal(); mavenCentral() }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        // chesslib is published on JitPack only.
        maven("https://jitpack.io") { content { includeGroup("com.github.bhlangonijr") } }
    }
}
rootProject.name = "chesscore"

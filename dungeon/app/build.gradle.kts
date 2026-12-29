// AGP's built-in Kotlin uses the Kotlin Gradle plugin on the classpath: chesscore is built with 2.4,
// so the app compiler must be at least that to read its classes.
buildscript {
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.10") }
}
plugins {
    id("com.android.application") version "9.3.3" apply false
}

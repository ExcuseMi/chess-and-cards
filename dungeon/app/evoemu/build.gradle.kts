// Fake Evo board: implements the Chessnut launcher AIDL service so Dungeon Chess runs unchanged in the emulator.
plugins { id("com.android.application") }

android {
    namespace = "io.github.excusemi.evoemu"
    compileSdk = 35
    defaultConfig {
        applicationId = "io.github.excusemi.evoemu"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
    }
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

kotlin { jvmToolchain(21) }

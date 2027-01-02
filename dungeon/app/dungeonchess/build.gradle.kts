import java.util.Properties

// Kotlin is built into the Android Gradle plugin 9.
plugins { id("com.android.application") }

val home: String = System.getProperty("user.home")
// The family's build: its own servers and their key come from outside the repo. Without them, or with -Pdc.public, updates come from GitHub and no log can be sent.
val family = File(home, ".config/evo-lights").takeIf { it.isDirectory && !providers.gradleProperty("dc.public").isPresent }
val serverKey = family?.resolve("server.key")?.takeIf { it.exists() }?.readText()?.trim() ?: ""
val servers = Properties().apply { family?.resolve("home.properties")?.takeIf { it.exists() }?.inputStream()?.use { load(it) } }

val trial = providers.gradleProperty("dc.trial").orNull?.also { require("-test" in providers.gradleProperty("dc.name").orNull.orEmpty()) { "dc.trial is only for a version to try (dc.name)" } }

android {
    // Android refuses plain http: a version to try may use it, for that one address.
    if (trial != null) { val dir = layout.buildDirectory.dir("trial/res").get().asFile
        File(dir, "xml").apply { mkdirs() }.resolve("network_security.xml").writeText("<network-security-config><base-config cleartextTrafficPermitted=\"false\" /><domain-config cleartextTrafficPermitted=\"true\"><domain includeSubdomains=\"false\">${uri(trial).host}</domain></domain-config></network-security-config>")
        sourceSets.getByName("release").res.srcDir(dir) }
    namespace = "io.github.excusemi.dungeonchess"
    compileSdk = 35
    defaultConfig {
        // Its name on a device since 0.15.21 (owner, 12-31); the code keeps the old one. Never change it again: Android would see another app.
        applicationId = "io.github.excusemi.chessandcards"
        minSdk = 26
        targetSdk = 35
        // -Pdc.test=99: the same app as a newer version, for testing the update (debug builds, dungeon/tools/update-test).
        val test = providers.gradleProperty("dc.test").orNull?.toInt()
        versionCode = test ?: 57
        // -Pdc.name=0.15.21-test1: a version to try, with the number of the one that is out, so the next real one goes over it.
        versionName = providers.gradleProperty("dc.name").orNull ?: if (test == null) "0.15.30" else "0.15.16-test$test"
        buildConfigField("String", "EVO_KEY", "\"$serverKey\"")
        // -Pdc.trial=http://host:port/folder/: a version to try also looks there for the next one. Never in a release.
        buildConfigField("String", "TRIAL", "\"${trial.orEmpty()}\"")
        buildConfigField("String", "HOME_SERVERS", "\"${servers.getProperty("servers", "")}\"")
    }
    // Same release key as ExcuseMi Evo; without it the release APK stays unsigned.
    val keyFile = File(home, ".config/evo-lights/release.properties")
    if (keyFile.exists()) {
        val key = Properties().apply { keyFile.inputStream().use { load(it) } }
        val release = signingConfigs.create("release") {
            storeFile = File(key.getProperty("storeFile"))
            storePassword = key.getProperty("storePassword")
            keyAlias = key.getProperty("keyAlias")
            keyPassword = key.getProperty("keyPassword")
        }
        buildTypes.getByName("release") {
            signingConfig = release
            isMinifyEnabled = false
        }
    }
    // The Evo is ARM: the release leaves out the emulator's x86 ONNX Runtime libraries (about 43 MB).
    buildTypes.getByName("release") {
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    // May the app speak plain http to the family's server? Only their build.
    family?.resolve("res")?.takeIf { it.isDirectory }?.let { sourceSets.getByName("release").res.directories.add(it.absolutePath) }
    buildFeatures { aidl = true; buildConfig = true }
    androidResources { noCompress += "onnx" }
    // Stockfish is a program (tools/stockfish/build.sh): it must lie on the device as a file, and is stripped already.
    packaging { jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/libstockfish*.so" } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isReturnDefaultValues = true; unitTests.all { it.systemProperty("maia.dir", rootDir.resolve("../../maia").absolutePath) } }
}

/** The Maia model comes straight from the repo's maia folder, as assets: the small one for advice, the medium one for the opponents. */
abstract class CopyModel : DefaultTask() {
    @get:InputFiles abstract val model: ConfigurableFileCollection
    @get:InputFiles abstract val texts: ConfigurableFileCollection
    @get:InputFiles abstract val sounds: ConfigurableFileCollection
    @get:InputFiles abstract val pieces: ConfigurableFileCollection
    @get:InputFiles abstract val evo: ConfigurableFileCollection
    @get:InputFiles abstract val table: ConfigurableFileCollection
    @get:InputFiles abstract val gpl: ConfigurableFileCollection
    @get:OutputDirectory abstract val assets: DirectoryProperty
    @get:Inject abstract val files: FileSystemOperations

    @TaskAction fun copy() {
        files.sync { from(model); from(texts) { into("texts") }; from(sounds) { into("sounds/default") }; from(table) { into("sounds/table") }; from(pieces) { into("pieces") }; from(evo) { into("pieces_evo") }; from(gpl) { into("licences"); rename { "gpl-3.0.txt" } }; into(assets) }
    }
}

androidComponents {
    onVariants { variant ->
        val copy = tasks.register<CopyModel>("copy${variant.name.replaceFirstChar { it.uppercase() }}Model") {
            model.from(rootDir.resolve("../../maia/maia3-5m.onnx"), rootDir.resolve("../../maia/maia3-23m-int8.onnx"))
            // Dungeon Master lines and rhymes (dungeon/texts/<lang>.json), as assets/texts/.
            texts.from(fileTree(rootDir.resolve("../texts")) { include("*.json") })
            gpl.from(rootDir.resolve("../../LICENSE"))
            // The built-in default sound set (sounds/dungeon-default), as assets/sounds/default.
            sounds.from(fileTree(rootDir.resolve("../../sounds/dungeon-default/pack")) { include("*.ogg", "pack.json", "LICENSES.md") })
            // The table and the animals (art/sound), as assets/sounds/table.
            table.from(fileTree(rootDir.resolve("../art/sound")) { include("*.ogg", "LICENSES.md"); exclude("example_*") })
            // The painted pieces and their board (art/look/pieces_flat), as assets/pieces. Other files under the same names: run tools/piece-bounds.py.
            pieces.from(fileTree(rootDir.resolve("../art/look/pieces_flat")) { include("*.webp") })
            // The large ones of a promotion (art/pieces3d/painted_big.py).
            pieces.from(fileTree(rootDir.resolve("../art/look/pieces_big")) { include("*.webp") })
            // The Evo set, small and large (art/pieces3d/evo_set.py), as assets/pieces_evo.
            evo.from(fileTree(rootDir.resolve("../art/look/pieces_evo")) { include("*.webp") })
        }
        variant.sources.assets?.addGeneratedSourceDirectory(copy, CopyModel::assets)
    }
}

val ort = "1.22.0"
dependencies {
    implementation("io.github.excusemi.evo:chesscore:0.1")
    // The exchange search plays on one board of its own ([Tactics]).
    implementation("com.github.bhlangonijr:chesslib:1.3.7")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:$ort")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // The JVM build of ONNX Runtime (with Linux natives) for the Maia unit test.
    testImplementation("com.microsoft.onnxruntime:onnxruntime:$ort")
}

// Unit tests run on the JVM: the Android ONNX Runtime classes have no natives there, the JVM one does.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
}

// The system Java is a JRE only; this picks a full JDK.
kotlin { jvmToolchain(21) }

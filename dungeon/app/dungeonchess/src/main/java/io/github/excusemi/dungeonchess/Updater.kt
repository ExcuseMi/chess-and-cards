package io.github.excusemi.dungeonchess

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Everybody's updates: update.json in the repository, the APK in its releases. version.json is for the app under its old package name (up to 0.15.20), which cannot install this one. */
internal const val GITHUB = "https://raw.githubusercontent.com/ExcuseMi/chess-and-cards/main/update.json"
/** The same file, at most a minute old instead of five; GitHub allows 60 questions an hour, so only for a check by hand. */
internal const val GITHUB_NOW = "https://api.github.com/repos/ExcuseMi/chess-and-cards/contents/update.json?ref=main"
internal const val RELEASES = "https://github.com/ExcuseMi/chess-and-cards/releases/download/"
/** The family's build only: the home server first; outside the house the tunnel, which wants the key. */
private val SERVERS = BuildConfig.HOME_SERVERS.split(",").filter { it.isNotBlank() }
/** The address of the new name first; the old one, which versions before 0.8 know, stays as the way back. */
internal fun versionUrls(servers: List<String> = SERVERS) = if (servers.isEmpty()) listOf(GITHUB) else listOf("chess", "dungeon").flatMap { d -> servers.map { "$it/$d/update.json" } }
/** A version to try asks GitHub first, so that the real one always wins, and then the place where it came from. */
internal fun withTrial(urls: List<String>, trial: String = BuildConfig.TRIAL) = if (trial.isEmpty()) urls else urls + (trial.trimEnd('/') + "/update.json")
private val MINE = UpdateInfo.trialOf(BuildConfig.VERSION_NAME)
/** Every time the home screen opens, but not more often than this. */
private val CHECK_EVERY_MS = if (SERVERS.isEmpty() && BuildConfig.TRIAL.isEmpty()) 6 * 3600_000L else 300_000L
/** Coming back from the Android settings within this time goes on with the download. */
private const val WAIT_MS = 600_000L
private const val TIMEOUT_MS = 5000

/** Fetches new versions from GitHub, or from the family's own server. Outlives the home screen, which listens for changes. */
object Updater {
    var listener: (() -> Unit)? = null
    /** Percent while downloading, else null. */
    var progress: Int? = null
        private set
    /** IDLE: nothing asked; the others are what the dialog says after a check by hand or during the installation. */
    enum class State { IDLE, CHECKING, LATEST, OFFLINE, READY, DOWNLOADING, ASKING, FAILED }
    @Volatile var state = State.IDLE
        private set(v) { field = v; listener?.invoke() }

    /** Install was tapped, but Android wants the permission first. */
    fun waiting(context: Context) = System.currentTimeMillis() - prefs(context).getLong("waiting", 0) in 0 until WAIT_MS
    fun wait(context: Context, on: Boolean) = prefs(context).edit().putLong("waiting", if (on) System.currentTimeMillis() else 0).commit()

    private fun prefs(context: Context) = context.getSharedPreferences("update", Context.MODE_PRIVATE)

    private fun installed(context: Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }

    /** The newer version seen at the last successful check. */
    fun available(context: Context): UpdateInfo? =
        prefs(context).getString("info", null)?.let(UpdateInfo::parse)?.takeIf { it.newerThan(installed(context), MINE) }

    internal fun open(url: URL) = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        useCaches = false
        if (sendsKey(url) && BuildConfig.EVO_KEY.isNotEmpty()) setRequestProperty("X-Evo-Key", BuildConfig.EVO_KEY)
    }

    /** The key goes only to our own server over https (code review 24). */
    internal fun sendsKey(url: URL, servers: List<String> = SERVERS) = url.protocol == "https" && servers.any { it == "https://${url.host}" }

    /** A download must come from the host that served update.json (no absolute URL to elsewhere), with GitHub from our own releases. */
    internal fun downloadUrl(base: String, rel: String): URL? = if (base == GITHUB) rel.takeIf { it.startsWith(RELEASES) && ".." !in it }?.let(::URL) else URL(URL(base), rel).takeIf { it.host == URL(base).host && it.protocol == URL(base).protocol }

    /** Test hook (debug builds only, extra skip_lan on SetupActivity): try only the tunnel. */
    var skipLan = false
        set(v) { field = v && BuildConfig.DEBUG }

    /** Test hook (debug builds only, extra update_url on SetupActivity): this server instead of ours, as the address of an update.json or as "http://host:port" with both folders. */
    var testUrl: String? = null
        set(v) { field = v?.takeIf { BuildConfig.DEBUG } }

    /** The update.json URL that answered last; kept, because the app may have been closed since. */
    private fun base(context: Context) = prefs(context).getString("base", null)?.takeIf { it in withTrial(versionUrls()) || testUrl != null } ?: versionUrls()[0]

    /** Where to ask, in this order. By hand the quicker address first: the usual one said "Je hebt de nieuwste versie" two minutes after a release (owner, 12-30). */
    internal fun asks(url: String, manual: Boolean) = if (manual && url == GITHUB) listOf(GITHUB_NOW, GITHUB) else listOf(url)

    private fun read(url: String): String? = runCatching { open(URL(url)).apply { if (url == GITHUB_NOW) setRequestProperty("Accept", "application/vnd.github.raw+json") }.inputStream.use { it.readBytes().decodeToString() } }.getOrNull()?.takeIf { UpdateInfo.parse(it) != null }

    private fun fetch(context: Context, manual: Boolean): String? {
        if (BuildConfig.TRIAL.isNotEmpty()) {
            val found = withTrial(versionUrls()).mapNotNull { u -> asks(u, manual).firstNotNullOfOrNull(::read)?.let { u to it } }
            val (u, _) = UpdateInfo.best(found.map { (u, t) -> u to UpdateInfo.parse(t)!! }, installed(context), MINE) ?: return null
            prefs(context).edit().putString("base", u).apply(); return found.first { it.first == u }.second
        }
        for (u in testUrl?.let { if (it.endsWith(".json")) listOf(it) else versionUrls(listOf(it.trimEnd('/'))) } ?: versionUrls(if (skipLan) SERVERS.drop(1) else SERVERS)) {
            val text = asks(u, manual).firstNotNullOfOrNull(::read)
            if (text != null) { prefs(context).edit().putString("base", u).apply(); return text }
        }
        return null
    }

    /** The last try, with or without an answer. */
    @Volatile private var tried = 0L
    private const val AGAIN_MS = 60_000L
    /** Now and then by itself and then silent; [manual]: at once, and [state] says how it went. */
    fun check(context: Context, manual: Boolean) {
        val now = System.currentTimeMillis()
        if (!manual && now - prefs(context).getLong("checked", 0) in 0 until CHECK_EVERY_MS) return
        if (busy || !manual && now - tried in 0 until AGAIN_MS) return
        tried = now
        if (manual) state = State.CHECKING
        thread {
            val text = fetch(context, manual)
            val info = text?.let(UpdateInfo::parse)
            // Without an answer nothing was checked: soon again.
            if (info != null) prefs(context).edit().putString("info", text).putLong("checked", now).apply()
            if (manual) state = if (info == null) State.OFFLINE else if (info.newerThan(installed(context), MINE)) State.READY else State.LATEST
            else if (info != null) listener?.invoke()
        }
    }

    private val busy get() = state == State.CHECKING || state == State.DOWNLOADING

    fun download(context: Context) {
        val info = available(context) ?: return
        if (busy) return
        progress = 0
        state = State.DOWNLOADING
        thread {
            runCatching {
                val file = File(context.cacheDir, "dungeonchess.apk")
                val connection = open(downloadUrl(base(context), info.url) ?: error("download host differs from update.json"))
                check(connection.responseCode == 200)
                val size = connection.contentLengthLong
                connection.inputStream.use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var done = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            done += n
                            val percent = if (size > 0) (done * 100 / size).toInt() else 0
                            if (percent != progress) {
                                progress = percent
                                listener?.invoke()
                            }
                        }
                        check(size < 0 || done == size)
                    }
                }
                if (base(context) == GITHUB || BuildConfig.TRIAL.isNotEmpty()) check(info.sha256 != null && sha256(file).equals(info.sha256, ignoreCase = true)) { "not the file that update.json promises" }
                install(context, file)
            }.onSuccess { progress = null; if (state == State.DOWNLOADING) state = State.ASKING }.onFailure { progress = null; state = State.FAILED }
        }
    }

    internal fun sha256(file: File): String {
        val d = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val buffer = ByteArray(65536); while (true) { val n = input.read(buffer); if (n < 0) break; d.update(buffer, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    private fun install(context: Context, file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("dungeonchess.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                // Mutable: the system adds the status to it.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val result = PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags)
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    /** The dialog opens from the home screen: an old answer no longer counts. */
    fun settle() { if (!busy) state = State.IDLE }

    /** Android's answer: refused by the user (ready again), or it did not work. */
    fun installDone(aborted: Boolean) { state = if (aborted) State.READY else State.FAILED }
}

/** Shows the system's "install this update?" question. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> Updater.installDone(aborted = status == PackageInstaller.STATUS_FAILURE_ABORTED)
        }
    }
}

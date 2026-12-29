package io.github.excusemi.dungeonchess.fx.sound

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import io.github.excusemi.dungeonchess.VariantRotation
import java.io.File
import java.nio.ByteOrder

/**
 * The app's own sounds: a folder with one audio file per event name, for example capture_queen.ogg, with optional
 * variants capture_queen_2.ogg, capture_queen_3.ogg picked at random. Files are decoded to mono 44.1 kHz in the background,
 * 16 bit, in a [ClipStore]: of every event the variant that comes next, and it stays ready until it was heard.
 */
class FileSet(private val dir: File, bags: android.content.SharedPreferences? = null) : SoundSet {
    override val id = dir.name
    private val files: Map<String, List<File>>
    private val byKey = HashMap<String, File>()
    /** What has been heard is remembered, also when the app starts again. */
    private val rotation = VariantRotation(load = { e -> bags?.getString("${dir.name}/$e", null)?.split('/') },
        save = { e, l -> bags?.edit()?.putString("${dir.name}/$e", l.joinToString("/"))?.apply() })
    private val next = HashMap<String, File>()

    init {
        val known = Sfx.entries.map { it.event }.toSet()
        val byName = (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.extension.lowercase() in EXTENSIONS }
            .groupBy { f ->
                val base = f.nameWithoutExtension.lowercase()
                val m = Regex("^(.*)_(\\d+)$").find(base)
                if (m != null && m.groupValues[1] in known) m.groupValues[1] else base
            }
            .filterKeys { it in known }
        files = byName + parseManifest(known)
        for (l in files.values) for (f in l) byKey[f.name] = f
    }

    /** Optional pack.json: {"events": {"crit": ["a.ogg", "b.ogg"], "fumble": {"sounds": ["f.ogg"]}}}; files must exist in the folder. */
    private fun parseManifest(known: Set<String>): Map<String, List<File>> {
        val f = File(dir, "pack.json")
        if (!f.isFile) return emptyMap()
        return runCatching {
            val root = org.json.JSONObject(f.readText())
            val ev = root.optJSONObject("events") ?: root
            val sounds = HashMap<String, List<File>>()
            fun list(a: org.json.JSONArray?) = (0 until (a?.length() ?: 0)).map { File(dir, File(a!!.getString(it)).name.lowercase()) }.filter { it.isFile }
            for (k in ev.keys()) {
                if (k !in known) continue
                val l = when (val v = ev.get(k)) {
                    is org.json.JSONArray -> list(v)
                    is org.json.JSONObject -> list(v.optJSONArray("sounds"))
                    is String -> listOf(File(dir, File(v).name.lowercase())).filter { it.isFile }
                    else -> emptyList()
                }
                if (l.isNotEmpty()) sounds[k] = l
            }
            sounds
        }.getOrDefault(emptyMap())
    }

    override fun has(event: String) = event in files

    /** Decodes what comes next of every event, the ones heard most first. */
    @Synchronized fun open() { for (e in files.keys) prepare(e) }

    private fun prepare(event: String) {
        val f = byKey[rotation.peek(event, files.getValue(event).map { it.name })] ?: return
        val was = next.put(event, f)
        if (was == f) return
        was?.let(store::release)
        store.want(f, rank(event))
    }

    /** What a game asks for first is decoded first. */
    private fun rank(event: String) = if (event in FIRST) 1 else if (FREQUENT.any { event.startsWith(it) }) 2 else 3

    /** The next variant (it goes on being the next until it was heard), or another one while that is not decoded yet. */
    @Synchronized override fun sample(event: String): Pcm? {
        val list = files[event] ?: return null
        val f = next[event]
        val h = f?.let(store::get) ?: run {
            if (f != null) { if (store.broken(f)) turn(event) else store.hurry(f, 0) }
            if (f != null) Log.d("SoundEngine", "not ready $id $event ${f.name}")
            return list.firstNotNullOfOrNull { o -> store.get(o)?.let { pcm(event, o, it) } }
        }
        return pcm(event, f!!, h)
    }

    private fun pcm(event: String, f: File, d: ShortArray) = Pcm(d) { thread.execute { synchronized(this) { if (next[event] == f) turn(event) } } }

    /** The next variant gets its turn. */
    private fun turn(event: String) { rotation.pick(event, files.getValue(event).map { it.name }); prepare(event) }

    companion object {
        val EXTENSIONS = setOf("ogg", "mp3", "wav", "m4a", "aac", "flac", "opus")
        /** No sound of the game is longer. */
        private const val MAX_S = 8
        /** What sounds in the first half minute: a slow device needs a minute for all of them. */
        private val FIRST = setOf("setup_start", "setup_done", "setup_progress", "deck_shuffle", "deal", "mana_gain", "fx_ding", "place", "lift_pawn", "lift_knight", "turn_change", "fx_tick", "bot_move_shown", "bot_move_done", "good_move")
        private val FREQUENT = listOf("lift_", "attack_", "capture_", "check", "place", "deal", "turn_change", "card_")
        private const val LIMIT = 40_000_000L
        private val thread = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread({ android.os.Process.setThreadPriority(5); r.run() }, "sound-decode") }
        private val store: ClipStore<File, ShortArray> = ClipStore(LIMIT, { it.size * 2L }, { f -> Kept.read(f) ?: runCatching { decode16(f, MAX_S) }.getOrNull()?.also { Kept.write(f, it) } }, ::work)
        private fun work() { thread.execute { store.next() } }
        /** Bytes of decoded sound now. */
        val decodedBytes get() = store.total

        /** Grows like a list without boxing. */
        private class ShortBuf { var a = ShortArray(1 shl 16); var size = 0
            fun add(v: Int) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = v.coerceIn(-32768, 32767).toShort() } }

        /** Decodes any Android-supported audio file to mono 16-bit samples at [Synth.RATE], the first [maxSeconds]. */
        fun decode16(f: File, maxSeconds: Int): ShortArray {
            val ex = MediaExtractor()
            ex.setDataSource(f.absolutePath)
            val track = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0)
            codec.start()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var float = false
            val out = ShortBuf()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            try {
                while (out.size < maxSeconds.toLong() * rate) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(5000)
                        if (i >= 0) {
                            val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                            if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                            else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 5000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val of = codec.outputFormat
                        rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        float = of.containsKey(MediaFormat.KEY_PCM_ENCODING) && of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    } else if (o >= 0) {
                        val b = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                        b.position(info.offset); b.limit(info.offset + info.size)
                        if (float) { val fb = b.asFloatBuffer(); while (fb.hasRemaining()) { var s = 0f; repeat(channels) { s += fb.get() }; out.add((s / channels * 32767f).toInt()) } }
                        else { val sb = b.asShortBuffer(); while (sb.remaining() >= channels) { var s = 0; repeat(channels) { s += sb.get() }; out.add(s / channels) } }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            } finally { codec.stop(); codec.release(); ex.release() }
            // Cut at the length asked for: a decoder hands out whole blocks.
            val n = minOf(out.size.toLong(), maxSeconds.toLong() * rate).toInt()
            return resample(out.a, n, rate)
        }

        private fun resample(x: ShortArray, size: Int, from: Int): ShortArray {
            if (from == Synth.RATE || size == 0) return x.copyOf(size)
            val step = from.toDouble() / Synth.RATE
            return ShortArray((size.toLong() * Synth.RATE / from).toInt()) { i ->
                val p = i * step; val k = p.toInt().coerceAtMost(size - 1); val f = (p - k).toFloat()
                (x[k] * (1 - f) + x[(k + 1).coerceAtMost(size - 1)] * f).toInt().toShort()
            }
        }
    }
}

/**
 * What was decoded, as plain samples in the app's own storage (22 MB for all): decoding the set kept a whole core busy for 45 seconds,
 * at every start of the app. Named by the file and its size, so a changed sound is decoded again.
 */
internal object Kept {
    @Volatile var dir: File? = null
    private fun of(f: File) = dir?.let { File(it, "${f.nameWithoutExtension}-${f.length()}.pcm") }
    fun read(f: File): ShortArray? = runCatching {
        val b = of(f)?.takeIf { it.isFile }?.readBytes() ?: return null
        if (b.size < 2 || b.size % 2 != 0) null else ShortArray(b.size / 2).also { java.nio.ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }.getOrNull()
    /** In one go under its own name: half a file never counts. */
    fun write(f: File, d: ShortArray) { runCatching {
        val to = of(f) ?: return; val tmp = File(to.path + ".tmp"); val b = java.nio.ByteBuffer.allocate(d.size * 2).order(ByteOrder.LITTLE_ENDIAN); b.asShortBuffer().put(d)
        tmp.writeBytes(b.array()); if (!tmp.renameTo(to)) tmp.delete()
    } }
    /** Takes away what belongs to none of [files]. */
    fun tidy(files: Array<File>) { val keep = files.map { of(it)?.name }.toSet(); dir?.listFiles()?.forEach { if (it.name !in keep) it.delete() } }
}

/**
 * The built-in default set (sounds/dungeon-default, bundled as assets/sounds/default): copied to app storage once per
 * app version, then decoded. Events it lacks come from the synth (SoundEngine's fallback).
 */
object BuiltInSounds {
    @Volatile var set: FileSet? = null
        private set

    fun prepare(context: Context) {
        val app = context.applicationContext
        Thread({
            runCatching {
                val dir = File(app.filesDir, "builtin/dungeon-default")
                val stamp = File(dir, ".version")
                val version = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime.toString()
                if (!stamp.isFile || stamp.readText() != version) {
                    dir.deleteRecursively(); dir.mkdirs()
                    for (name in app.assets.list("sounds/default") ?: emptyArray()) {
                        app.assets.open("sounds/default/$name").use { inp -> File(dir, name).outputStream().use { inp.copyTo(it) } }
                    }
                    stamp.writeText(version)
                }
                Kept.dir = File(app.filesDir, "builtin/pcm").apply { mkdirs() }; Kept.tidy(dir.listFiles() ?: emptyArray())
                set = FileSet(dir, app.getSharedPreferences("bags", Context.MODE_PRIVATE)).also { it.open() }
            }.onFailure { android.util.Log.w("BuiltInSounds", "built-in set not loaded", it) }
        }, "builtin-sounds").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** The default set, or the synth until it is ready. */
    fun orSynth(): SoundSet = set ?: SynthSet
}

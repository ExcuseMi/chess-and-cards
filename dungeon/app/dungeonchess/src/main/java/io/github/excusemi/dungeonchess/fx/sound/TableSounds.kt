package io.github.excusemi.dungeonchess.fx.sound

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * The sounds of the table and the animals the owner chose one by one (art/sound/README.md, assets/sounds/table), found by name: a missing
 * animal is silent, for the others the old sound stays.
 */
object TableSounds {
    private val pcm = ConcurrentHashMap<String, Pcm>()
    private var lastHit = 0

    fun prepare(context: Context) {
        val app = context.applicationContext
        Thread({
            for (f in app.assets.list("sounds/table") ?: emptyArray()) if (f.endsWith(".ogg")) runCatching {
                val file = File(app.cacheDir, "table_$f")
                app.assets.open("sounds/table/$f").use { i -> file.outputStream().use { i.copyTo(it) } }
                val h = FileSet.decode16(file, 4); file.delete()
                pcm[f.removeSuffix(".ogg")] = Pcm(FloatArray(h.size) { h[it] / 32768f })
            }.onFailure { android.util.Log.w("TableSounds", f, it) }
        }, "table-sounds").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    private fun play(name: String, instead: Sfx?, gain: Float, pitch: Float, delayMs: Int = 0, elseGain: Float = gain) {
        val d = pcm[name]
        if (d != null) SoundEngine.table(name, d, gain, pitch, delayMs) else if (instead != null) SoundEngine.play(instead, elseGain, delayMs)
    }

    /** One bounce with speed [v] (1 = the first): louder and a little lower the harder, never the same knock twice in a row. */
    fun hit(v: Float, wall: Boolean = false) {
        lastHit = (lastHit + 1 + Random.nextInt(HITS - 1)) % HITS
        play("die_hit_${lastHit + 1}", if (wall) Sfx.DICE_BOUNCE else Sfx.DICE_TUMBLE, v.coerceIn(0.05f, 1f), (0.92f + 0.16f * Random.nextFloat()) * (1f + 0.10f * (1f - v)), elseGain = 0.2f + 0.8f * v)
    }
    fun rest() = play("die_rest_1", Sfx.DICE_LAND, 0.8f, 1f, elseGain = 0.55f)
    fun cardDown(gain: Float = 1f, delayMs: Int = 0) = play("card_down_1", Sfx.PLACE, gain, 0.97f + 0.06f * Random.nextFloat(), delayMs, elseGain = 0.4f * gain)
    fun cardDraw() = play("card_draw_new", Sfx.DEAL, 0.8f, 0.96f + 0.08f * Random.nextFloat())

    /** The sound of a card, at the moment it does its work (art/sound/README.md); "": nothing yet, its own moment follows. */
    private fun fileOf(event: String) = when (event) {
        "ambush_spring" -> "animal_fox"; "card_effect_spy" -> "animal_mouse"
        "card_effect_marching_orders" -> "card_marching_orders"; "card_effect_shield", "shield_warn" -> "card_shield"
        "card_effect_treasure_chest", "chest_open" -> "card_treasure"
        "payday_gem" -> "card_payday"
        "card_effect_loose_pieces" -> "card_loose_pieces"; "card_effect_pick_a_card" -> "card_pick_a_card"; "card_effect_bigger_pouch" -> "card_bigger_pouch"; "card_effect_true_colors" -> "card_true_colors"
        "doors_open" -> "card_frogs_land"; "door_right", "door_wrong" -> "card_frogs_end"; "dragon_burn", "dragon_steal", "card_upgraded" -> "card_fire_dragon"; "ball_look" -> "card_crystal_ball"; "stake_set" -> "card_double_or_nothing"
        "card_effect_payday", "card_effect_three_doors", "card_effect_fire_dragon", "card_effect_crystal_ball", "card_effect_double_or_nothing", "card_effect_upgrade", "ball_answer", "weighed" -> ""
        else -> null
    }
    private var quietUntil = 0L
    /** True when [event] is taken care of here: then nothing else sounds for it. One at a time. */
    fun card(event: String): Boolean {
        val name = fileOf(event) ?: return false; if (name.isEmpty()) return true
        val whole = pcm[name] ?: return false
        // Closing the chest is only the lock, the first bit of what opens it.
        val d = if (event == "card_effect_treasure_chest") LOCK.let { n -> Pcm(FloatArray(minOf(n, whole.size)) { whole[it] * minOf(1f, (n - it) / 400f) }) } else whole
        val now = android.os.SystemClock.uptimeMillis(); if (now < quietUntil) return true
        quietUntil = now + d.ms + if (event == "payday_gem") GEMS_LAND else 0; SoundEngine.table(name, d, if (event == "stake_set") 0.5f else 0.85f, 1f, if (event == "payday_gem") GEMS_LAND else 0)
        return true
    }
    private val LOCK = Synth.RATE * 17 / 100
    /** The gems reach the pouch; the piece that was taken is heard before it. */
    private const val GEMS_LAND = 700
    private const val HITS = 5
}

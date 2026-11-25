package dev.jey.studydroid

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.random.Random

/**
 * Rich vibration patterns, timed to match the animations.
 * Uses haptic primitives (crisp, modern motors) if the phone supports all of them,
 * otherwise a few short, soft buzzes for the events that matter.
 */
class Haptics(context: Context) {
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) (context.getSystemService(VibratorManager::class.java))?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)

    private enum class P(val id: Int) {
        TICK(VibrationEffect.Composition.PRIMITIVE_TICK),
        CLICK(VibrationEffect.Composition.PRIMITIVE_CLICK),
        THUD(VibrationEffect.Composition.PRIMITIVE_THUD),
        QUICK_RISE(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE),
        SLOW_RISE(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE),
    }

    private data class Pulse(val p: P, val scale: Float, val delayMs: Int = 0)

    /**
     * All or nothing: either the phone has crisp haptic primitives and we use them,
     * or we play short plain buzzes. No half-supported mix.
     */
    private val rich: Boolean = Build.VERSION.SDK_INT >= 30 && vibrator != null &&
        vibrator.areAllPrimitivesSupported(*P.entries.map { it.id }.toIntArray())

    /** Off switch from the home screen. */
    var enabled = true

    /** How often to nudge on an idle question. Plain motors buzz, so much less often there. */
    val nudgeEveryMs: Long get() = if (rich) 2_400 else 9_000

    /**
     * [plain] is what a phone without primitives plays instead: a waveform of off/on
     * millis, or null to stay silent. Plain motors only buzz, so they skip the small
     * ticks and get one short, soft pulse where the rich pattern would be busy.
     */
    private fun play(plain: LongArray?, vararg pulses: Pulse) {
        val v = vibrator ?: return
        if (!enabled || !v.hasVibrator()) return
        if (rich && Build.VERSION.SDK_INT >= 30) {
            val c = VibrationEffect.startComposition()
            for (p in pulses) c.addPrimitive(p.p.id, p.scale.coerceIn(0f, 1f), p.delayMs)
            v.vibrate(c.compose())
            return
        }
        plain ?: return
        if (v.hasAmplitudeControl()) {
            val amps = IntArray(plain.size) { if (it % 2 == 1) SOFT else 0 }
            v.vibrate(VibrationEffect.createWaveform(plain, amps, -1))
        } else v.vibrate(VibrationEffect.createWaveform(plain, -1))
    }

    /** Light tick for taps on chips and options. */
    fun tap() = play(null, Pulse(P.TICK, 0.7f))

    /** Button press. */
    fun press() = play(null, Pulse(P.CLICK, 0.6f))

    /** First wrong try: short, dull knock. */
    fun miss() = play(longArrayOf(0, 25), Pulse(P.THUD, 0.6f), Pulse(P.TICK, 0.4f, 60))

    /** Correct: rise while the green circle grows, then a crisp double click when the word pops. */
    fun right() = play(longArrayOf(0, 20), Pulse(P.QUICK_RISE, 0.7f), Pulse(P.CLICK, 1f, 150), Pulse(P.CLICK, 0.6f, 70))

    /** Wrong after the second try: two heavy knocks while the red circle grows. */
    fun wrong() = play(longArrayOf(0, 30, 120, 30), Pulse(P.THUD, 1f), Pulse(P.THUD, 0.7f, 110))

    /** Crackling wood: irregular ticks and pops. Longer and stronger with a bigger combo. */
    fun crackle(combo: Int) {
        val n = (6 + combo * 2).coerceAtMost(22)
        val pulses = Array(n) {
            val pop = Random.nextFloat() < 0.18f
            Pulse(
                if (pop) P.CLICK else P.TICK,
                if (pop) Random.nextFloat() * 0.4f + 0.6f else Random.nextFloat() * 0.6f + 0.3f,
                if (it == 0) 0 else Random.nextInt(25, 140),
            )
        }
        play(null, *pulses)
    }

    /** Gentle swell to nudge when the question screen sits idle. */
    fun nudge() = play(longArrayOf(0, 15), Pulse(P.SLOW_RISE, 0.6f), Pulse(P.TICK, 0.8f, 40))

    /** One step of the XP counter rolling up. */
    fun xpTick() = play(null, Pulse(P.TICK, 0.35f))

    private companion object {
        /** Amplitude for plain buzzes, out of 255. */
        const val SOFT = 110
    }
}

val LocalHaptics = staticCompositionLocalOf<Haptics> { error("no Haptics") }

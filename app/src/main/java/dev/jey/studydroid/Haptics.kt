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
 * Uses haptic primitives (crisp, modern motors) where the phone supports them,
 * otherwise falls back to amplitude waveforms.
 */
class Haptics(context: Context) {
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) (context.getSystemService(VibratorManager::class.java))?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)

    private enum class P(val id: Int, val ms: Long, val amp: Int) {
        TICK(VibrationEffect.Composition.PRIMITIVE_TICK, 8, 90),
        CLICK(VibrationEffect.Composition.PRIMITIVE_CLICK, 18, 200),
        THUD(VibrationEffect.Composition.PRIMITIVE_THUD, 60, 255),
        QUICK_RISE(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 90, 180),
        SLOW_RISE(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE, 280, 140),
    }

    private data class Pulse(val p: P, val scale: Float, val delayMs: Int = 0)

    private val supported: Set<P> = if (Build.VERSION.SDK_INT >= 30 && vibrator != null) {
        P.entries.filter { vibrator.areAllPrimitivesSupported(it.id) }.toSet()
    } else emptySet()

    private fun play(vararg pulses: Pulse) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= 30 && pulses.all { it.p in supported }) {
            val c = VibrationEffect.startComposition()
            for (p in pulses) c.addPrimitive(p.p.id, p.scale.coerceIn(0f, 1f), p.delayMs)
            v.vibrate(c.compose())
            return
        }
        // Waveform fallback: pause, then a burst whose strength follows the scale.
        val timings = mutableListOf<Long>()
        val amps = mutableListOf<Int>()
        for (p in pulses) {
            timings += p.delayMs.toLong(); amps += 0
            if (p.p == P.QUICK_RISE || p.p == P.SLOW_RISE) {
                val steps = 5
                repeat(steps) { i ->
                    timings += p.p.ms / steps
                    amps += ((p.p.amp * p.scale) * (i + 1) / steps).toInt().coerceIn(1, 255)
                }
            } else {
                timings += p.p.ms; amps += (p.p.amp * p.scale).toInt().coerceIn(1, 255)
            }
        }
        val effect = if (v.hasAmplitudeControl()) VibrationEffect.createWaveform(timings.toLongArray(), amps.toIntArray(), -1)
        else VibrationEffect.createWaveform(timings.toLongArray(), -1)
        v.vibrate(effect)
    }

    /** Light tick for taps on chips and options. */
    fun tap() = play(Pulse(P.TICK, 0.7f))

    /** Button press. */
    fun press() = play(Pulse(P.CLICK, 0.6f))

    /** First wrong try: short, dull knock. */
    fun miss() = play(Pulse(P.THUD, 0.6f), Pulse(P.TICK, 0.4f, 60))

    /** Correct: rise while the green circle grows, then a crisp double click when the word pops. */
    fun right() = play(Pulse(P.QUICK_RISE, 0.7f), Pulse(P.CLICK, 1f, 150), Pulse(P.CLICK, 0.6f, 70))

    /** Wrong after the second try: two heavy knocks while the red circle grows. */
    fun wrong() = play(Pulse(P.THUD, 1f), Pulse(P.THUD, 0.7f, 110))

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
        play(*pulses)
    }

    /** Gentle swell to nudge when the question screen sits idle. */
    fun nudge() = play(Pulse(P.SLOW_RISE, 0.6f), Pulse(P.TICK, 0.8f, 40))

    /** One step of the XP counter rolling up. */
    fun xpTick() = play(Pulse(P.TICK, 0.35f))
}

val LocalHaptics = staticCompositionLocalOf<Haptics> { error("no Haptics") }

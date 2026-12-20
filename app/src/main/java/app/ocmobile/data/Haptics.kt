package app.ocmobile.data

import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import app.ocmobile.Graph

/**
 * The phone's few taps, short and dry, each with its own feel: a tick when a message goes, a firmer
 * click when the agent is done, a double knock on an error. A long press keeps the system's own.
 * All of them follow the "Haptic feedback" switch.
 */
object Haptics {
    fun send() = play(VibrationEffect.EFFECT_TICK, 12L)
    fun done() = play(VibrationEffect.EFFECT_CLICK, 20L)
    fun error() = play(VibrationEffect.EFFECT_DOUBLE_CLICK, 18L, twice = true)

    private fun play(effect: Int, ms: Long, twice: Boolean = false) {
        if (!Graph.prefs.haptics) return
        runCatching {
            val v = Graph.app.getSystemService(Vibrator::class.java) ?: return
            when {
                Build.VERSION.SDK_INT >= 29 -> v.vibrate(VibrationEffect.createPredefined(effect))
                twice -> v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, ms, 70, ms), -1))
                else -> v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }
}

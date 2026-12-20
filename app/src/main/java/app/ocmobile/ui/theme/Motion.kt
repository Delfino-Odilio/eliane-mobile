package app.ocmobile.ui.theme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope

/**
 * Whether endless motion is welcome: off when the system's animator scale is 0 (animations turned off
 * in developer or accessibility settings) or battery saver is on. Then breathing, blinking, shimmer,
 * spinners and rain show a still frame and transitions are a short fade.
 */
@Composable
fun rememberMotionEnabled(): Boolean {
    val ctx = LocalContext.current
    val scale = remember { runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) }
    val pm = remember { ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager }
    var saver by remember { mutableStateOf(pm?.isPowerSaveMode == true) }
    DisposableEffect(pm) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { saver = pm?.isPowerSaveMode == true }
        }
        ctx.registerReceiver(r, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        onDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
    return scale > 0f && !saver
}

/**
 * A timer loop (delay-based) that runs only while the app is on screen. Compose already stops frame
 * animations in the background; loops built on delay() don't stop by themselves.
 */
@Composable
fun WhileStarted(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, *keys) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED, block) }
}

/**
 * Seconds since it started, moved [hz] times a second on the screen's own frames. Slow decoration (snow, the
 * floating cloud) looks the same at 30 steps a second, and a 90 or 120 Hz phone then draws it three or four
 * times less, so it stays cool and keeps its battery. Stands still with motion off or the app in the background.
 */
@Composable
fun rememberSlowClock(hz: Int = 30): androidx.compose.runtime.State<Float> {
    val t = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    if (rememberMotionEnabled()) WhileStarted(hz) {
        val base = t.floatValue
        var start = -1L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now -> if (start < 0) start = now; t.floatValue = (base + (now - start) / 1e9f) % 3600f }
            awaitSlowTick(hz)
        }
    }
    return t
}

/**
 * Waits for the next 1/[hz] step of the uptime: every slow clock wakes at the same moments, so the snow, the cloud and
 * its flakes land in one frame together instead of three frames in a row.
 */
suspend fun awaitSlowTick(hz: Int = 30) {
    val step = 1000L / hz
    kotlinx.coroutines.delay(step - android.os.SystemClock.uptimeMillis() % step)
}

/** True while the app is in front (resumed): sensors and the like stop as soon as it goes to the background. */
@Composable
fun rememberResumed(): Boolean {
    val st by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return st.isAtLeast(Lifecycle.State.RESUMED)
}

/**
 * One set of durations and one curve for every move in the app (the PC app has the same numbers):
 * movement starts at once and slows down to a stop, with no overshoot. With animations turned off in
 * the system, Compose scales these to zero by itself.
 */
object Mo {
    /** A press, a hover, a switch knob, something leaving. */
    const val TAP = 100
    /** Something small appears, changes or goes: a check, a chip, a menu, a line of text. */
    const val SMALL = 140
    /** A block opens or closes: a sheet, a dialog, the details of a row. */
    const val MEDIUM = 200
    /** A screen or a tab takes the place of another. */
    const val SCREEN = 240
    val Out = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
}

/**
 * Whether the keyboard is up. Read through derivedStateOf, so the caller recomposes only when it opens or closes,
 * not on each of the frames the keyboard slides in (that redid the whole screen every frame and made it stutter).
 */
@Composable
fun rememberImeUp(): Boolean {
    val ime = androidx.compose.foundation.layout.WindowInsets.ime
    val density = androidx.compose.ui.platform.LocalDensity.current
    val up = remember(ime, density) { androidx.compose.runtime.derivedStateOf { ime.getBottom(density) > 0 } }
    return up.value
}

/**
 * Where the keyboard is heading: true from the first frame it starts to open, false from the first frame it
 * starts to close. Lets a change ride along with the keyboard instead of coming before or after it.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun rememberImeOpening(): Boolean {
    val target = androidx.compose.foundation.layout.WindowInsets.Companion.imeAnimationTarget
    val density = androidx.compose.ui.platform.LocalDensity.current
    val up = remember(target, density) { androidx.compose.runtime.derivedStateOf { target.getBottom(density) > 0 } }
    return up.value
}

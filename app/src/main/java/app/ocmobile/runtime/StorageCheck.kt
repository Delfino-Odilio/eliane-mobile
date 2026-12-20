package app.ocmobile.runtime

import app.ocmobile.BuildConfig
import app.ocmobile.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/**
 * After an update and then once a week the app counts the space it takes. People had 10 to 20 GB: build caches,
 * OpenCode's undo history, chats full of pictures. Past [BIG] (3 GB, a clean install is about 1.5) (or with more than [FREEABLE] that can go freely)
 * it shows what takes the space and offers the Storage screen. Nothing is deleted without a tap.
 */
object StorageCheck {
    private const val BIG = 3_000_000_000L
    private const val FREEABLE = 1_000_000_000L
    private const val WEEK = 7L * 24 * 3600_000

    /** What to show now; the card shows while it is set. */
    val offer = MutableStateFlow<SpaceMap?>(null)

    suspend fun maybe() {
        val p = Graph.prefs
        if (!Graph.paths.localSupported || !p.runtimeReady) return
        val updated = p.storageCheckedVersion != BuildConfig.VERSION_CODE.toLong()
        if (!updated && System.currentTimeMillis() - p.storageCheckedAt < WEEK) return
        // let the app settle first: counting a big Ubuntu takes a few seconds of disk
        delay(8000)
        val m = withContext(Dispatchers.IO) { Storage.map(Graph.paths) }
        p.storageCheckedVersion = BuildConfig.VERSION_CODE.toLong(); p.storageCheckedAt = System.currentTimeMillis()
        if (m.total > BIG || m.freeable > FREEABLE) offer.value = m
    }

    /** Clears every part that can go; undo history only if [undo] (it stops the server for a moment). */
    suspend fun free(m: SpaceMap, undo: Boolean) {
        withContext(Dispatchers.IO) {
            m.parts.filter { it.clearable && it.key != "undo" && it.key != "uploads" }.forEach { runCatching { Storage.clear(Graph.paths, it.key) } }
        }
        Graph.prefs.ocPrevVersion = ""
        if (undo && m.parts.any { it.key == "undo" }) Graph.runtime.clearUndoHistory()
        offer.value = null
    }
}

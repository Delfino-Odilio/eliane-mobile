package app.ocmobile.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.ocmobile.Graph
import app.ocmobile.api.EventHub
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.data.Catalog
import app.ocmobile.data.ChatHub
import app.ocmobile.data.Devices
import app.ocmobile.data.Prefs
import app.ocmobile.data.UsageTracker
import app.ocmobile.runtime.RuntimeController
import app.ocmobile.runtime.RuntimePaths
import app.ocmobile.ui.components.ComposerHost
import app.ocmobile.ui.components.ComposerState
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.OcTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Eliane input on a 1080px wide phone at 2.625 px per dp (a Pixel 9a), idle and open with a draft, to lay
 * next to the Claude app's screenshots pixel by pixel. Pictures go to app/build/shots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h923dp-420dpi")
class ComposerShotsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun wire() {
        val a = compose.activity.application
        Graph.app = a
        a.applicationInfo.nativeLibraryDir = a.filesDir.absolutePath
        Graph.prefs = Prefs(a).apply { colorMode = "dark"; modelId = "Sonnet 5.5"; providerId = "anthropic"; variant = "medium"; uiScale = "110" }
        Graph.paths = RuntimePaths(a)
        Graph.devices = Devices(Graph.prefs)
        Graph.api = OpenCodeApi(Graph.prefs)
        Graph.runtime = RuntimeController(a, Graph.paths, Graph.prefs, Graph.api)
        Graph.events = EventHub(Graph.api, Graph.runtime)
        Graph.chats = ChatHub(Graph.api, Graph.events, Graph.prefs)
        Graph.usage = UsageTracker(a, Graph.api, Graph.prefs, Graph.events)
        Graph.catalog = Catalog(Graph.api, Graph.prefs, Graph.events)
    }

    private fun shot(name: String, text: String) {
        wire()
        val state = ComposerState().apply { input = androidx.compose.ui.text.input.TextFieldValue(text) }
        compose.setContent {
            OcTheme {
                Column(Modifier.fillMaxWidth().background(Oc.c.bg)) {
                    Spacer(Modifier.height(20.dp))
                    ComposerHost(state, Nav(), busy = false, onSend = {}, onStop = {}, placeholder = "Ask Claude", onVoice = {})
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
        compose.waitForIdle()
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun idle() = shot("composer-idle", "")

    /** The install screen mid-way: the first stage done, the second running. */
    @Test fun setup() {
        wire()
        compose.setContent { OcTheme { app.ocmobile.ui.screens.SetupScreen(app.ocmobile.runtime.RuntimeState.Installing("Unpacking Ubuntu", 0.42f)) } }
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(1500)
        File("build/shots").mkdirs()
        File("build/shots/setup.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The opening, a frame every 16ms (60 Hz), as the Claude app's was taken apart from a screen recording. */
    @Test fun frames() {
        wire()
        val state = ComposerState()
        compose.setContent {
            OcTheme {
                Column(Modifier.fillMaxWidth().background(Oc.c.bg)) {
                    Spacer(Modifier.height(20.dp))
                    ComposerHost(state, Nav(), busy = false, onSend = {}, onStop = {}, placeholder = "Ask Claude", onVoice = {})
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        state.input = androidx.compose.ui.text.input.TextFieldValue("Hello")
        val dir = File("build/shots").apply { mkdirs() }
        for (i in 0..12) {
            compose.mainClock.advanceTimeByFrame()
            File(dir, "frame-%02d.png".format(i)).outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun open() = shot("composer-open", "Hello")
}

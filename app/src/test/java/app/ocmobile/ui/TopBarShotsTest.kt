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
import app.ocmobile.ui.components.ComposerState
import app.ocmobile.ui.screens.ComposerChips
import app.ocmobile.ui.screens.HomeTopBar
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
 * The home screen's top bar with a long model name, and the folder and branch over the input, at a narrow
 * phone width (360 dp) and an ordinary one (411 dp). Pictures go to app/build/shots. Graph gets only the
 * pieces the bar reads; nothing is started.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class TopBarShotsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun wire() {
        val a = compose.activity.application
        Graph.app = a
        a.applicationInfo.nativeLibraryDir = a.filesDir.absolutePath
        Graph.prefs = Prefs(a).apply { colorMode = "dark"; modelId = "DeepSeek V3.2 Exp Thinking Free"; providerId = "opencode" }
        Graph.paths = RuntimePaths(a)
        Graph.devices = Devices(Graph.prefs)
        Graph.api = OpenCodeApi(Graph.prefs)
        Graph.runtime = RuntimeController(a, Graph.paths, Graph.prefs, Graph.api)
        Graph.events = EventHub(Graph.api, Graph.runtime)
        Graph.chats = ChatHub(Graph.api, Graph.events, Graph.prefs)
        Graph.usage = UsageTracker(a, Graph.api, Graph.prefs, Graph.events)
        Graph.catalog = Catalog(Graph.api, Graph.prefs, Graph.events)
    }

    private fun shot(name: String) {
        wire()
        compose.setContent {
            OcTheme {
                Column(Modifier.fillMaxWidth().background(Oc.c.bg)) {
                    HomeTopBar(ComposerState(), Nav(), ghost = false, onMenu = {}) {}
                    Spacer(Modifier.height(24.dp))
                    ComposerChips("/home/work", git = false) {}
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        compose.waitForIdle()
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w360dp-h780dp-xxhdpi")
    fun narrow() = shot("topbar-360dp")

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun normal() = shot("topbar-411dp")
}

package app.ocmobile.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.ocmobile.ui.screens.VoiceMode
import app.ocmobile.ui.theme.OcTheme

/**
 * Entry point when Eliane is called as the phone's voice assistant
 * (ACTION_ASSIST, the assistant gesture/button, or the voice interaction session):
 * opens straight into the voice conversation, listening, and answers by voice.
 */
class AssistantActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Make sure the agent server is on its way up, like the main screen does.
        val s = app.ocmobile.Graph.runtime.state.value
        if (app.ocmobile.Graph.prefs.autoStartServer && !app.ocmobile.Graph.runtime.userStopped &&
            (s is app.ocmobile.runtime.RuntimeState.Crashed || s is app.ocmobile.runtime.RuntimeState.Stopped)
        ) app.ocmobile.Graph.runtime.startServer()
        setContent {
            OcTheme {
                VoiceMode(null) { finish() }
            }
        }
    }
}

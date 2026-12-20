package app.ocmobile.assistant

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.ocmobile.ui.screens.VoiceMode
import app.ocmobile.ui.theme.OcTheme

/**
 * Entry point when Eliane is called as the default assistant (ACTION_ASSIST /
 * VOICE_COMMAND, or from the voice interaction session): opens the app
 * directly in the voice chat, listening. Closing the voice chat closes this.
 */
class AssistantActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // called from the lock screen too: show over it and wake the screen
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        enableEdgeToEdge()
        setContent {
            OcTheme {
                VoiceMode(null) { finish() }
            }
        }
    }
}

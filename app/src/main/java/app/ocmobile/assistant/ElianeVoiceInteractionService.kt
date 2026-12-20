package app.ocmobile.assistant

import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/**
 * Eliane as the phone's default voice assistant: when the user picks Eliane in
 * Android Settings → Default apps → Digital assistant app, the assistant gesture /
 * button lands here and opens the voice conversation screen, already listening.
 */
class ElianeVoiceInteractionService : VoiceInteractionService() {
    override fun onLaunchVoiceAssistFromKeyguard() {
        startActivity(assistantIntent())
    }

    private fun assistantIntent(): Intent =
        Intent(this, AssistantActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}

class ElianeVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = ElianeSession(this)

    private inner class ElianeSession(context: android.content.Context) : VoiceInteractionSession(context) {
        override fun onShow(args: Bundle?, showFlags: Int) {
            super.onShow(args, showFlags)
            // The conversation itself is the existing voice mode screen: it listens,
            // sends the phrase to the agent and reads the reply aloud.
            context.startActivity(
                Intent(context, AssistantActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
            hide()
        }
    }
}

package app.ocmobile.assistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/**
 * Eliane as the phone's default assistant: being called (gesture, button or
 * long-press) opens the app straight into the voice chat, already listening.
 * That is the whole job here — the conversation itself is the app's VoiceMode.
 */
class ElianeVoiceInteractionService : VoiceInteractionService()

class ElianeVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = Session(this)

    private class Session(context: Context) : VoiceInteractionSession(context) {
        override fun onShow(args: Bundle?, showFlags: Int) {
            super.onShow(args, showFlags)
            openVoiceChat()
        }

        private fun openVoiceChat() {
            val intent = Intent(context, AssistantActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            runCatching { context.startActivity(intent) }
            finish()
        }
    }
}

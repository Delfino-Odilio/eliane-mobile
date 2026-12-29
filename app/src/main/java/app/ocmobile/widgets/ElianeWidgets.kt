package app.ocmobile.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import app.ocmobile.R
import app.ocmobile.voice.AssistantActivity

private fun pendingFlags(): Int =
    PendingIntent.FLAG_UPDATE_CURRENT or
        if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0

/** Home-screen widget: one tap opens Eliane straight into the voice conversation. */
class VoiceWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_voice)
        val open = PendingIntent.getActivity(
            context, 9101,
            Intent(context, AssistantActivity::class.java).setAction(Intent.ACTION_ASSIST)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            pendingFlags(),
        )
        views.setOnClickPendingIntent(R.id.widget_voice_root, open)
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}

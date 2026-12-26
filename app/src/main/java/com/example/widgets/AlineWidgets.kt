package com.example.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.local.AlineDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class QuickCaptureWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { widgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_quick_capture)

            views.setOnClickPendingIntent(R.id.widget_btn_text, launchActionIntent(context, 101, "ACTION_NEW_TEXT"))
            views.setOnClickPendingIntent(R.id.widget_btn_voice, launchActionIntent(context, 102, "ACTION_NEW_VOICE"))
            views.setOnClickPendingIntent(R.id.widget_btn_scan, launchActionIntent(context, 103, "ACTION_NEW_SCAN"))
            views.setOnClickPendingIntent(R.id.widget_btn_checklist, launchActionIntent(context, 104, "ACTION_NEW_CHECKLIST"))

            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    private fun launchActionIntent(context: Context, reqCode: Int, quickAction: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("quick_action", quickAction)
        }
        return PendingIntent.getActivity(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

class PinnedNoteWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AlineDatabase.getInstance(context)
                val notes = db.noteDao().getAllNotesSnapshot()
                    .filter { !it.isTrashed && !it.isArchived && !it.isLocked }
                val pinned = notes.firstOrNull { it.isPinned } ?: notes.firstOrNull()
                val title = pinned?.title?.ifBlank { "ALINE Notes" } ?: "ALINE Notes"
                val preview = pinned?.content?.take(140)?.ifBlank { "Tap to open ALINE Notes" } ?: "No pinned unlocked notes yet."

                appWidgetIds.forEach { widgetId ->
                    val views = RemoteViews(context.packageName, R.layout.widget_pinned_note)
                    views.setTextViewText(R.id.widget_pinned_title, title)
                    views.setTextViewText(R.id.widget_pinned_body, preview)
                    val openIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        if (pinned != null) putExtra("open_note_id", pinned.id)
                    }
                    val pi = PendingIntent.getActivity(
                        context,
                        widgetId + 500,
                        openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_pinned_root, pi)
                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

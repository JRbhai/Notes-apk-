package com.example.domain.reminders

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.data.local.AlineDatabase
import com.example.data.local.RepeatType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_TRIGGER = "com.example.ALINE_REMINDER_TRIGGER"
        const val ACTION_COMPLETE = "com.example.ALINE_REMINDER_COMPLETE"
        const val ACTION_SNOOZE = "com.example.ALINE_REMINDER_SNOOZE"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_NOTE_ID = "extra_note_id"
        const val EXTRA_TITLE = "extra_title"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID).orEmpty()
        val noteId = intent.getStringExtra(EXTRA_NOTE_ID).orEmpty()
        val fallbackTitle = intent.getStringExtra(EXTRA_TITLE) ?: "Note Reminder"

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AlineDatabase.getInstance(context)
                val nm = context.getSystemService(NotificationManager::class.java)
                val notifId = reminderId.hashCode()

                when (intent.action) {
                    ACTION_COMPLETE -> {
                        val rem = db.checklistReminderDao().getAllRemindersSnapshot().firstOrNull { it.id == reminderId }
                        if (rem != null) {
                            db.checklistReminderDao().upsertReminder(rem.copy(isCompleted = true))
                        }
                        nm?.cancel(notifId)
                    }
                    ACTION_SNOOZE -> {
                        val rem = db.checklistReminderDao().getAllRemindersSnapshot().firstOrNull { it.id == reminderId }
                        if (rem != null) {
                            val snoozed = rem.copy(
                                triggerAtMillis = System.currentTimeMillis() + 15 * 60 * 1000L,
                                isSnoozed = true
                            )
                            db.checklistReminderDao().upsertReminder(snoozed)
                            ReminderScheduler.scheduleReminder(context, snoozed)
                        }
                        nm?.cancel(notifId)
                    }
                    else -> {
                        ReminderScheduler.ensureChannels(context)
                        val note = db.noteDao().getNoteById(noteId)
                        // Security invariant: never expose locked note titles/contents in notifications!
                        val safeTitle = if (note?.isLocked == true) {
                            "Locked Note Reminder"
                        } else {
                            fallbackTitle.ifBlank { note?.title?.ifBlank { "ALINE Reminder" } ?: "ALINE Reminder" }
                        }
                        val safeBody = if (note?.isLocked == true) {
                            "Open ALINE Notes and unlock to view details."
                        } else {
                            "Tap to open note or complete task."
                        }

                        val hasPostNotif = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                        } else true

                        if (hasPostNotif && nm != null) {
                            val openIntent = Intent(context, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                putExtra("open_note_id", noteId)
                            }
                            val openPi = PendingIntent.getActivity(
                                context,
                                notifId + 1,
                                openIntent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )

                            val completeIntent = Intent(context, ReminderReceiver::class.java).apply {
                                action = ACTION_COMPLETE
                                putExtra(EXTRA_REMINDER_ID, reminderId)
                                putExtra(EXTRA_NOTE_ID, noteId)
                            }
                            val completePi = PendingIntent.getBroadcast(
                                context,
                                notifId + 2,
                                completeIntent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )

                            val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
                                action = ACTION_SNOOZE
                                putExtra(EXTRA_REMINDER_ID, reminderId)
                                putExtra(EXTRA_NOTE_ID, noteId)
                            }
                            val snoozePi = PendingIntent.getBroadcast(
                                context,
                                notifId + 3,
                                snoozeIntent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )

                            val notif = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_REMINDERS)
                                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                                .setContentTitle(safeTitle)
                                .setContentText(safeBody)
                                .setPriority(NotificationCompat.PRIORITY_HIGH)
                                .setAutoCancel(true)
                                .setContentIntent(openPi)
                                .addAction(0, "Complete", completePi)
                                .addAction(0, "Snooze 15m", snoozePi)
                                .build()

                            nm.notify(notifId, notif)
                        }

                        // Reschedule repeating reminders automatically
                        val rem = db.checklistReminderDao().getAllRemindersSnapshot().firstOrNull { it.id == reminderId }
                        if (rem != null && !rem.isCompleted && rem.repeatType != RepeatType.ONE_TIME.name) {
                            val nextStepMs = when (RepeatType.fromName(rem.repeatType)) {
                                RepeatType.DAILY -> 24L * 3600L * 1000L
                                RepeatType.WEEKLY -> 7L * 24L * 3600L * 1000L
                                RepeatType.MONTHLY -> 30L * 24L * 3600L * 1000L
                                RepeatType.CUSTOM -> rem.repeatIntervalDays.coerceAtLeast(1) * 24L * 3600L * 1000L
                                RepeatType.ONE_TIME -> 0L
                            }
                            if (nextStepMs > 0L) {
                                val nextRem = rem.copy(triggerAtMillis = System.currentTimeMillis() + nextStepMs, isSnoozed = false)
                                db.checklistReminderDao().upsertReminder(nextRem)
                                ReminderScheduler.scheduleReminder(context, nextRem)
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

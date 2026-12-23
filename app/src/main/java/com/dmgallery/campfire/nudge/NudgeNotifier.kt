package com.dmgallery.campfire.nudge

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.dmgallery.campfire.MainActivity

object NudgeNotifier {
    const val CHANNEL_GAMES = "nudge_games"
    const val CHANNEL_CALENDAR = "nudge_calendar"
    const val CHANNEL_PROJECTS = "nudge_projects"
    const val CHANNEL_FREE_DAY = "nudge_freeday"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(CHANNEL_GAMES, "Game nudges", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Optional invitations to play chess or resume a D&D campaign"
                setShowBadge(false)
            },
            NotificationChannel(CHANNEL_CALENDAR, "Calendar encouragement", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Short good-luck notes for select calendar events"
                setShowBadge(false)
            },
            NotificationChannel(CHANNEL_PROJECTS, "Project reminders", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Scheduled reminders for your personal projects"
                setShowBadge(false)
            },
            NotificationChannel(CHANNEL_FREE_DAY, "Free-day suggestions", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Single todo suggestion when your calendar is open"
                setShowBadge(false)
            }
        )
        channels.forEach { nm.createNotificationChannel(it) }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun channelFor(type: NudgeType): String = when (type) {
        NudgeType.CHESS, NudgeType.DND -> CHANNEL_GAMES
        NudgeType.CALENDAR -> CHANNEL_CALENDAR
        NudgeType.PROJECT -> CHANNEL_PROJECTS
        NudgeType.FREE_DAY -> CHANNEL_FREE_DAY
    }

    fun post(
        context: Context,
        type: NudgeType,
        sourceKey: String,
        targetId: String?,
        message: NudgeMessage,
        destination: NudgeDestination
    ): Boolean {
        if (!hasNotificationPermission(context)) return false
        createChannels(context)

        val notifId = (sourceKey.hashCode() and 0x0FFFFFFF).coerceAtLeast(1000)

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(NudgeDestination.EXTRA_DEST, NudgeDestination.encode(destination))
            putExtra(NudgeDestination.EXTRA_SOURCE_KEY, sourceKey)
            putExtra(NudgeDestination.EXTRA_NUDGE_TYPE, type.prefKey)
        }
        val tapPi = PendingIntent.getActivity(
            context,
            notifId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val deleteIntent = Intent(context, NudgeActionReceiver::class.java).apply {
            action = NudgeActionReceiver.ACTION_DISMISSED
            putExtra(NudgeActionReceiver.EXTRA_SOURCE_KEY, sourceKey)
            putExtra(NudgeActionReceiver.EXTRA_NUDGE_TYPE, type.prefKey)
            putExtra(NudgeActionReceiver.EXTRA_NOTIF_ID, notifId)
        }
        val deletePi = PendingIntent.getBroadcast(
            context,
            notifId + 1,
            deleteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, NudgeActionReceiver::class.java).apply {
            action = NudgeActionReceiver.ACTION_SNOOZE_1D
            putExtra(NudgeActionReceiver.EXTRA_SOURCE_KEY, sourceKey)
            putExtra(NudgeActionReceiver.EXTRA_NUDGE_TYPE, type.prefKey)
            putExtra(NudgeActionReceiver.EXTRA_TARGET_ID, targetId)
            putExtra(NudgeActionReceiver.EXTRA_NOTIF_ID, notifId)
        }
        val snoozePi = PendingIntent.getBroadcast(
            context,
            notifId + 2,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val muteIntent = Intent(context, NudgeActionReceiver::class.java).apply {
            action = NudgeActionReceiver.ACTION_MUTE
            putExtra(NudgeActionReceiver.EXTRA_SOURCE_KEY, sourceKey)
            putExtra(NudgeActionReceiver.EXTRA_NUDGE_TYPE, type.prefKey)
            putExtra(NudgeActionReceiver.EXTRA_TARGET_ID, targetId)
            putExtra(NudgeActionReceiver.EXTRA_NOTIF_ID, notifId)
        }
        val mutePi = PendingIntent.getBroadcast(
            context,
            notifId + 3,
            muteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelFor(type))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(tapPi)
            .setDeleteIntent(deletePi)

        if (type == NudgeType.FREE_DAY && !targetId.isNullOrBlank()) {
            val doneIntent = Intent(context, NudgeActionReceiver::class.java).apply {
                action = NudgeActionReceiver.ACTION_TODO_DONE
                putExtra(NudgeActionReceiver.EXTRA_SOURCE_KEY, sourceKey)
                putExtra(NudgeActionReceiver.EXTRA_NUDGE_TYPE, type.prefKey)
                putExtra(NudgeActionReceiver.EXTRA_TARGET_ID, targetId)
                putExtra(NudgeActionReceiver.EXTRA_NOTIF_ID, notifId)
            }
            val donePi = PendingIntent.getBroadcast(
                context,
                notifId + 4,
                doneIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Done", donePi)
            builder.addAction(0, "Not today", snoozePi)
        } else {
            builder.addAction(0, "Snooze 1d", snoozePi)
            builder.addAction(0, "Mute", mutePi)
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notifId, builder.build())
        return true
    }
}

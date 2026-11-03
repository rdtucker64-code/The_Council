package com.dmgallery.campfire

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.AlarmClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ReminderItem(
    val id: Long,
    val title: String,
    val epochMillis: Long
)

object ReminderStore {
    val LOCK = Any()
    private const val FILE_NAME = "reminders.json"

    fun getFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun getAll(context: Context): List<ReminderItem> = synchronized(LOCK) {
        val file = getFile(context)
        if (!file.exists()) return emptyList()
        return try {
            val text = file.readText()
            val array = JSONArray(text)
            val list = mutableListOf<ReminderItem>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    ReminderItem(
                        id = obj.getLong("id"),
                        title = obj.getString("title"),
                        epochMillis = obj.getLong("epochMillis")
                    )
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveAll(context: Context, items: List<ReminderItem>) = synchronized(LOCK) {
        val file = getFile(context)
        val array = JSONArray()
        for (item in items) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("epochMillis", item.epochMillis)
            }
            array.put(obj)
        }
        val tempFile = File(context.filesDir, "$FILE_NAME.tmp")
        tempFile.writeText(array.toString())
        tempFile.renameTo(file)
    }

    fun add(context: Context, item: ReminderItem) = synchronized(LOCK) {
        val list = getAll(context).toMutableList()
        list.add(item)
        saveAll(context, list)
    }

    fun remove(context: Context, id: Long): Boolean = synchronized(LOCK) {
        val list = getAll(context).toMutableList()
        val removed = list.removeAll { it.id == id }
        if (removed) saveAll(context, list)
        removed
    }
}

class AlarmTools(
    private val context: Context,
    private val turnGuard: TurnGuard? = null,
    private val onSources: (String) -> Unit = {}
) : ToolSet {

    @Tool(description = "Set an alarm on the device clock.")
    fun setAlarm(
        @ToolParam(description = "Time in 24h 'HH:mm' format, e.g. '07:30'") time: String,
        @ToolParam(description = "Alarm label/message, e.g. 'Work'") label: String,
        @ToolParam(description = "Days of week comma-separated, e.g. 'Monday,Wednesday,Friday' or empty for once") days: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            return "Refused: Web search was used in this turn. Creating alarms based on web content requires explicit user confirmation. Ask the user if they would like to set this alarm."
        }
        return try {
            val parts = time.trim().split(":")
            if (parts.size != 2) return "Invalid time format '$time'. Use 'HH:mm', e.g. '07:30'."
            val hour = parts[0].toInt()
            val minute = parts[1].toInt()

            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            onSources("Alarm requested for $time: $label")
            "Requested alarm for $time with label '$label'. The Clock app was triggered."
        } catch (t: Throwable) {
            "Could not set alarm: ${t.message}"
        }
    }

    @Tool(description = "Set a countdown timer on the device clock.")
    fun setTimer(
        @ToolParam(description = "Timer duration in seconds, e.g. 300 for 5 minutes") durationSeconds: Int,
        @ToolParam(description = "Timer label, e.g. 'Eggs'") label: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            return "Refused: Web search was used in this turn. Creating timers based on web content requires explicit user confirmation. Ask the user if they would like to set this timer."
        }
        if (durationSeconds <= 0) return "Duration must be greater than 0 seconds."
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, durationSeconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            onSources("Timer requested for ${durationSeconds}s: $label")
            "Requested $durationSeconds-second timer for '$label'. The Clock app was triggered."
        } catch (t: Throwable) {
            "Could not set timer: ${t.message}"
        }
    }

    @Tool(description = "Open device clock app to view alarms.")
    fun showAlarms(): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            "Opened clock app to show alarms."
        } catch (t: Throwable) {
            "Could not open clock app: ${t.message}"
        }
    }
}

class ReminderTools(
    private val context: Context,
    private val turnGuard: TurnGuard? = null,
    private val onSources: (String) -> Unit = {}
) : ToolSet {

    @Tool(description = "Add a reminder at a specific future date and time.")
    fun addReminder(
        @ToolParam(description = "Reminder title/text") title: String,
        @ToolParam(description = "Target date and time in 'yyyy-MM-dd HH:mm' format, e.g. '2026-11-03 14:30'") dateTime: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            return "Refused: Web search was used in this turn. Creating reminders based on web content requires explicit user confirmation. Ask the user if they would like to set this reminder."
        }
        return try {
            val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            val ldt = LocalDateTime.parse(dateTime.trim(), formatter)
            val zdt = ldt.atZone(ZoneId.systemDefault())
            val targetMillis = zdt.toInstant().toEpochMilli()
            val nowMillis = System.currentTimeMillis()

            if (targetMillis <= nowMillis) {
                return "Cannot set a reminder in the past. Specified time is $dateTime but current time is ${LocalDateTime.now().format(formatter)}."
            }

            val id = System.currentTimeMillis()
            val item = ReminderItem(id, title.trim(), targetMillis)
            ReminderStore.add(context, item)

            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra("REMINDER_ID", id)
                putExtra("REMINDER_TITLE", title.trim())
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                id.toInt(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val exactAllowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else true

            if (exactAllowed) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, targetMillis, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, targetMillis, pendingIntent)
            }

            val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else true

            val notifNote = if (!notifGranted) " (Note: Notification permission is disabled. Please enable notifications in settings to see alerts)." else ""
            val exactNote = if (!exactAllowed) " (Exact alarm permission is missing; delivery may be slightly windowed)." else ""

            onSources("Reminder added: '$title' at $dateTime")
            "Added reminder '$title' for $dateTime.$exactNote$notifNote"
        } catch (t: Throwable) {
            "Could not set reminder: ${t.message}"
        }
    }

    @Tool(description = "List all pending active reminders.")
    fun listReminders(): String {
        val all = ReminderStore.getAll(context).filter { it.epochMillis > System.currentTimeMillis() }
        if (all.isEmpty()) return "No pending reminders."
        val formatter = DateTimeFormatter.ofPattern("EEE MMM d, yyyy 'at' h:mm a", Locale.ENGLISH)
        val sb = StringBuilder("Pending reminders:\n")
        all.forEachIndexed { i, r ->
            val dtStr = Instant.ofEpochMilli(r.epochMillis).atZone(ZoneId.systemDefault()).format(formatter)
            sb.append("${i + 1}. [ID: ${r.id}] ${r.title} ($dtStr)\n")
        }
        return sb.toString().trimEnd()
    }

    @Tool(description = "Cancel a reminder by its ID.")
    fun cancelReminder(
        @ToolParam(description = "The numeric ID of the reminder to cancel, e.g. '1730474839000'") reminderId: String
    ): String {
        val idLong = reminderId.trim().toLongOrNull()
            ?: return "Invalid reminder ID '$reminderId'. Please specify the numeric reminder ID."
        val removed = ReminderStore.remove(context, idLong)
        if (removed) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, ReminderReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                idLong.toInt(),
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pendingIntent != null) {
                alarmManager.cancel(pendingIntent)
            }
            return "Cancelled reminder $idLong."
        } else {
            return "No reminder found with ID $idLong."
        }
    }
}

class SamsungNotesTools(
    private val context: Context,
    private val turnGuard: TurnGuard? = null,
    private val onSources: (String) -> Unit = {}
) : ToolSet {

    @Tool(description = "Save text to Samsung Notes (or phone notes app). Opens prefilled note for user confirmation.")
    fun saveToSamsungNotes(
        @ToolParam(description = "Note title") title: String,
        @ToolParam(description = "Note body text") body: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            return "Refused: Web search was used in this turn. Creating notes based on web content requires explicit user confirmation. Ask the user if they would like to save this note."
        }
        return try {
            val content = if (title.isNotBlank()) "# $title\n\n$body" else body
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, content)
                setPackage("com.samsung.android.app.notes")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val pm = context.packageManager
            if (sendIntent.resolveActivity(pm) != null) {
                context.startActivity(sendIntent)
                onSources("Samsung Notes opened: '$title'")
                "Opened Samsung Notes with prefilled title '$title'. The note requires user confirmation to save."
            } else {
                val chooser = Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    putExtra(Intent.EXTRA_TEXT, content)
                }, "Save Note").apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(chooser)
                onSources("Notes app chooser opened: '$title'")
                "Samsung Notes app not directly found. Opened system app chooser to save note."
            }
        } catch (t: Throwable) {
            "Could not open notes app: ${t.message}"
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val id = intent.getLongExtra("REMINDER_ID", -1L)
                val title = intent.getStringExtra("REMINDER_TITLE") ?: "Reminder"

                if (id != -1L) {
                    ReminderStore.remove(context, id)
                }

                val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val builder = NotificationCompat.Builder(context, "reminders_channel")
                    .setSmallIcon(android.R.drawable.ic_popup_reminder)
                    .setContentTitle("Reminder")
                    .setContentText(title)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)

                notificationManager.notify(id.toInt().coerceAtLeast(1), builder.build())
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val now = System.currentTimeMillis()
                val reminders = ReminderStore.getAll(context)

                for (r in reminders) {
                    if (r.epochMillis > now) {
                        val rIntent = Intent(context, ReminderReceiver::class.java).apply {
                            putExtra("REMINDER_ID", r.id)
                            putExtra("REMINDER_TITLE", r.title)
                        }
                        val pendingIntent = PendingIntent.getBroadcast(
                            context,
                            r.id.toInt(),
                            rIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarmManager.canScheduleExactAlarms()) {
                            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.epochMillis, pendingIntent)
                        } else {
                            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.epochMillis, pendingIntent)
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

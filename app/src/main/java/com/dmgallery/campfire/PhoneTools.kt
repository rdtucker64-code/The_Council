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
import com.dmgallery.campfire.assistant.OutwardActionKind
import com.dmgallery.campfire.assistant.PhoneActionGate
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
        java.nio.file.Files.move(tempFile.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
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
    private val onSources: (String) -> Unit = {},
    private val actionGate: PhoneActionGate? = null
) : ToolSet {

    private fun parseDaysOfWeek(daysStr: String): ArrayList<Int> {
        val days = ArrayList<Int>()
        val parts = daysStr.split(",", ";", " ")
        for (p in parts) {
            when (p.trim().lowercase()) {
                "monday", "mon" -> days.add(java.util.Calendar.MONDAY)
                "tuesday", "tue" -> days.add(java.util.Calendar.TUESDAY)
                "wednesday", "wed" -> days.add(java.util.Calendar.WEDNESDAY)
                "thursday", "thu" -> days.add(java.util.Calendar.THURSDAY)
                "friday", "fri" -> days.add(java.util.Calendar.FRIDAY)
                "saturday", "sat" -> days.add(java.util.Calendar.SATURDAY)
                "sunday", "sun" -> days.add(java.util.Calendar.SUNDAY)
            }
        }
        return days
    }

    @Tool(description = "Set an alarm on the device clock app.")
    fun setAlarm(
        @ToolParam(description = "Time in 24h 'HH:mm' format, e.g. '07:30'") time: String,
        @ToolParam(description = "Alarm label/message, e.g. 'Work'") label: String,
        @ToolParam(description = "Days of week comma-separated, e.g. 'Monday,Wednesday,Friday' or empty for once") days: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(OutwardActionKind.SET_ALARM, "", "Blocked by TurnGuard: $time $label")
            return "Refused: Web search was used in this turn. Creating alarms based on web content requires explicit user confirmation. Ask the user if they would like to set this alarm."
        }
        return try {
            val parts = time.trim().split(":")
            if (parts.size != 2) return "Invalid time format '$time'. Use 'HH:mm', e.g. '07:30'."
            val hour = parts[0].toInt()
            val minute = parts[1].toInt()

            val setAction: () -> String = {
                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
                    if (days.isNotBlank()) {
                        val dayList = parseDaysOfWeek(days)
                        if (dayList.isNotEmpty()) {
                            putExtra(AlarmClock.EXTRA_DAYS, dayList)
                        }
                    }
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
                onSources("Alarm requested for $time: $label")
                "Requested alarm for $time with label '$label'. The Clock app was triggered."
            }

            val gate = actionGate
                ?: return "Approval gate unavailable: cannot set alarm without explicit user approval."

            val detail = buildString {
                append("$time")
                if (label.isNotBlank()) append(" — ${label.trim()}")
                if (days.isNotBlank()) append(" (${days.trim()})")
            }
            gate.requestApproval(
                kind = OutwardActionKind.SET_ALARM,
                title = "Set Alarm",
                recipient = "Device Clock",
                content = detail,
                irreversible = false,
                irreversibilityLabel = "Reversible — can be toggled off or deleted in Clock",
                execute = setAction
            )
        } catch (t: Throwable) {
            "Could not set alarm: ${t.message}"
        }
    }

    fun dismissAlarm(): String = dismissAlarm("")

    @Tool(description = "Dismiss an active or ringing alarm on the device clock.")
    fun dismissAlarm(
        @ToolParam(description = "Alarm label to dismiss, or 'all' for any active alarm") label: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(OutwardActionKind.DISMISS_ALARM, "", "Blocked by TurnGuard: ${label.trim()}")
            return "Refused: Web search was used in this turn. Dismissing alarms based on web content requires explicit user confirmation."
        }
        val cleanLabel = if (label.trim().equals("all", ignoreCase = true)) "" else label.trim()
        val gate = actionGate
            ?: return "Approval gate unavailable: cannot dismiss alarm without explicit user approval."

        return try {
            val dismissAction: () -> String = {
                val intent = Intent(AlarmClock.ACTION_DISMISS_ALARM).apply {
                    if (cleanLabel.isNotBlank()) {
                        putExtra(AlarmClock.EXTRA_MESSAGE, cleanLabel)
                    }
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
                onSources("Alarm dismissal requested")
                "Requested dismissal of clock alarm."
            }
            gate.requestApproval(
                kind = OutwardActionKind.DISMISS_ALARM,
                title = "Dismiss Alarm",
                recipient = "Device Clock",
                content = if (cleanLabel.isNotBlank()) "Alarm: $cleanLabel" else "Active alarm",
                irreversible = false,
                irreversibilityLabel = "Dismisses matching alarm in Clock",
                execute = dismissAction
            )
        } catch (t: Throwable) {
            "Could not dismiss alarm: ${t.message}"
        }
    }

    @Tool(description = "Set a countdown timer on the device clock app.")
    fun setTimer(
        @ToolParam(description = "Timer duration in seconds, e.g. 300 for 5 minutes") durationSeconds: Int,
        @ToolParam(description = "Timer label, e.g. 'Eggs'") label: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(OutwardActionKind.SET_TIMER, "", "Blocked by TurnGuard: ${durationSeconds}s $label")
            return "Refused: Web search was used in this turn. Creating timers based on web content requires explicit user confirmation. Ask the user if they would like to set this timer."
        }
        if (durationSeconds <= 0) return "Duration must be greater than 0 seconds."
        return try {
            val setTimerAction: () -> String = {
                val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(AlarmClock.EXTRA_LENGTH, durationSeconds)
                    putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
                onSources("Timer requested for ${durationSeconds}s: $label")
                "Requested $durationSeconds-second timer for '$label'. The Clock app was triggered."
            }

            val gate = actionGate
                ?: return "Approval gate unavailable: cannot set timer without explicit user approval."

            gate.requestApproval(
                kind = OutwardActionKind.SET_TIMER,
                title = "Set Timer",
                recipient = "Device Clock",
                content = "${durationSeconds}s" + if (label.isNotBlank()) " — ${label.trim()}" else "",
                irreversible = false,
                irreversibilityLabel = "Reversible — can be cancelled in Clock",
                execute = setTimerAction
            )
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
    private val onSources: (String) -> Unit = {},
    private val actionGate: PhoneActionGate? = null
) : ToolSet {

    private fun getPrimaryCalendarId(): Long? {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return null
        return try {
            val projection = arrayOf(
                android.provider.CalendarContract.Calendars._ID,
                android.provider.CalendarContract.Calendars.IS_PRIMARY,
                android.provider.CalendarContract.Calendars.VISIBLE
            )
            context.contentResolver.query(
                android.provider.CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${android.provider.CalendarContract.Calendars.VISIBLE} = 1",
                null,
                null
            )?.use { cursor ->
                var fallback: Long? = null
                val idIdx = cursor.getColumnIndex(android.provider.CalendarContract.Calendars._ID)
                val primaryIdx = cursor.getColumnIndex(android.provider.CalendarContract.Calendars.IS_PRIMARY)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val isPrimary = if (primaryIdx >= 0) cursor.getInt(primaryIdx) == 1 else false
                    if (isPrimary) return id
                    if (fallback == null) fallback = id
                }
                fallback
            }
        } catch (_: Exception) {
            null
        }
    }

    @Tool(description = "Add a reminder at a specific future date and time. Schedules in the device's native Calendar & Reminders provider with system alerts, plus phone notification.")
    fun addReminder(
        @ToolParam(description = "Reminder title/text") title: String,
        @ToolParam(description = "Target date and time in 'yyyy-MM-dd HH:mm' format, e.g. '2026-11-03 14:30'") dateTime: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(OutwardActionKind.CALENDAR_REMINDER, "", "Blocked by TurnGuard: ${title.trim()} at ${dateTime.trim()}")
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

            val executeAdd: () -> String = {
                val id = System.currentTimeMillis()
                val item = ReminderItem(id, title.trim(), targetMillis)
                ReminderStore.add(context, item)

                // 1. Native device calendar reminder (syncs with Google Calendar / phone system reminders outside the app)
                var externalSyncNote = ""
                val hasWriteCal = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
                val calId = getPrimaryCalendarId()
                if (hasWriteCal && calId != null) {
                    try {
                        val eventValues = android.content.ContentValues().apply {
                            put(android.provider.CalendarContract.Events.DTSTART, targetMillis)
                            put(android.provider.CalendarContract.Events.DTEND, targetMillis + 15 * 60 * 1000L)
                            put(android.provider.CalendarContract.Events.TITLE, title.trim())
                            put(android.provider.CalendarContract.Events.DESCRIPTION, "Reminder created by Campfire Assistant")
                            put(android.provider.CalendarContract.Events.CALENDAR_ID, calId)
                            put(android.provider.CalendarContract.Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().id)
                            put(android.provider.CalendarContract.Events.HAS_ALARM, 1)
                        }
                        val eventUri = context.contentResolver.insert(android.provider.CalendarContract.Events.CONTENT_URI, eventValues)
                        val eventId = eventUri?.lastPathSegment?.toLongOrNull()
                        if (eventId != null) {
                            val remValues = android.content.ContentValues().apply {
                                put(android.provider.CalendarContract.Reminders.EVENT_ID, eventId)
                                put(android.provider.CalendarContract.Reminders.METHOD, android.provider.CalendarContract.Reminders.METHOD_ALERT)
                                put(android.provider.CalendarContract.Reminders.MINUTES, 0)
                            }
                            context.contentResolver.insert(android.provider.CalendarContract.Reminders.CONTENT_URI, remValues)
                            externalSyncNote = " (Scheduled in system Calendar with native alert)"
                        }
                    } catch (ce: Throwable) {
                        android.util.Log.w("ReminderTools", "Could not sync reminder to system calendar: ${ce.message}")
                    }
                }

                // 2. Local AlarmManager fallback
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

                onSources("Reminder added: '$title' at $dateTime$externalSyncNote")
                "Added reminder '$title' for $dateTime.$externalSyncNote"
            }

            val gate = actionGate
                ?: return "Approval gate unavailable: cannot add reminder without explicit user approval."

            gate.requestApproval(
                kind = OutwardActionKind.CALENDAR_REMINDER,
                title = "Add Reminder",
                recipient = "Reminders & Calendar",
                content = "${title.trim()} at ${dateTime.trim()}",
                irreversible = false,
                irreversibilityLabel = "Reversible — can be cancelled anytime",
                execute = executeAdd
            )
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
        val target = ReminderStore.getAll(context).firstOrNull { it.id == idLong }
            ?: return "No reminder found with ID $idLong."
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(OutwardActionKind.CANCEL_REMINDER, "", "Blocked by TurnGuard: reminder $idLong")
            return "Refused: Web search was used in this turn. Cancelling reminders based on web content requires explicit user confirmation."
        }
        val gate = actionGate
            ?: return "Approval gate unavailable: cannot cancel reminder without explicit user approval."

        return gate.requestApproval(
            kind = OutwardActionKind.CANCEL_REMINDER,
            title = "Cancel Reminder",
            recipient = "Reminders",
            content = "${target.title} (ID: $idLong)",
            irreversible = false,
            irreversibilityLabel = "Cancels scheduled reminder",
            execute = {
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
                    onSources("Cancelled reminder $idLong")
                    "Cancelled reminder $idLong."
                } else {
                    "No reminder found with ID $idLong."
                }
            }
        )
    }
}

class SamsungNotesTools(
    private val context: Context,
    private val turnGuard: TurnGuard? = null,
    private val onSources: (String) -> Unit = {},
    private val actionGate: PhoneActionGate? = null
) : ToolSet {

    @Tool(description = "Save text to Samsung Notes (or phone notes app). Opens prefilled note for user confirmation.")
    fun saveToSamsungNotes(
        @ToolParam(description = "Note title") title: String,
        @ToolParam(description = "Note body text") body: String
    ): String {
        if (turnGuard?.isWebSearchTurn == true) {
            actionGate?.recordBlocked(OutwardActionKind.SAVE_NOTE, "", "Blocked by TurnGuard: ${title.trim()}")
            return "Refused: Web search was used in this turn. Creating notes based on web content requires explicit user confirmation. Ask the user if they would like to save this note."
        }
        val openNotesAction: () -> String = {
            try {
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
        val gate = actionGate
            ?: return "Approval gate unavailable: cannot save note draft without explicit user approval."

        return gate.requestApproval(
            kind = OutwardActionKind.SAVE_NOTE,
            title = "Save Note Draft",
            recipient = "Samsung Notes",
            content = if (title.isNotBlank()) "$title\n$body" else body,
            irreversible = false,
            irreversibilityLabel = "Reversible — opens note draft for confirmation",
            execute = openNotesAction
        )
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
                com.dmgallery.campfire.nudge.NudgeScheduler.reconcileAll(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

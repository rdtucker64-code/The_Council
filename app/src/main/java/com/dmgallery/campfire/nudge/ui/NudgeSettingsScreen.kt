package com.dmgallery.campfire.nudge.ui

import android.Manifest
import android.app.ActivityManager
import android.app.TimePickerDialog
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.DatabaseProvider
import com.dmgallery.campfire.nudge.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NudgeSettingsScreen(
    onNavigateHome: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenTodos: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { DatabaseProvider.get(context) }

    var settings by remember { mutableStateOf(NudgePrefs.loadSettings(context)) }
    var hasNotifPerm by remember { mutableStateOf(NudgeNotifier.hasNotificationPermission(context)) }
    var hasCalPerm by remember { mutableStateOf(CalendarReader.hasCalendarPermission(context)) }
    var calendars by remember { mutableStateOf(if (hasCalPerm) CalendarReader.listVisibleCalendars(context) else emptyList()) }
    var enabledCalIds by remember { mutableStateOf(NudgePrefs.getEnabledCalendarIds(context)) }
    var keywordsText by remember { mutableStateOf(NudgePrefs.getCalendarKeywordsRaw(context)) }

    var briefEnabled by remember { mutableStateOf(NudgePrefs.isBriefEnabled(context)) }
    val feeds by db.briefFeedDao().observeAll().collectAsState(initial = emptyList())
    var showAddFeedDialog by remember { mutableStateOf(false) }

    var showBatteryTip by remember {
        mutableStateOf(
            Build.MANUFACTURER.equals("samsung", ignoreCase = true) &&
                !NudgePrefs.isBatteryTipShown(context)
        )
    }

    val isDebuggable = remember {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    var probeLog by remember { mutableStateOf("") }
    var workerRuns by remember { mutableStateOf(NudgePrefs.getWorkerRuns(context)) }
    var lastBrief by remember { mutableStateOf(NudgePrefs.getLastBriefStatus(context)) }

    fun refreshDiagnostics() {
        workerRuns = NudgePrefs.getWorkerRuns(context)
        lastBrief = NudgePrefs.getLastBriefStatus(context)
        if (isDebuggable) {
            val f = File(context.filesDir, "gpu_probe.log")
            probeLog = if (f.exists()) f.readText().takeLast(2000) else "No probe run yet."
        }
    }

    LaunchedEffect(Unit) {
        refreshDiagnostics()
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted || NudgeNotifier.hasNotificationPermission(context)
        if (hasNotifPerm) {
            NudgePrefs.setEnabled(context, true)
            settings = NudgePrefs.loadSettings(context)
            scope.launch(Dispatchers.IO) { NudgeScheduler.reconcileAll(context) }
        }
    }

    val calLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCalPerm = granted
        if (granted) {
            calendars = CalendarReader.listVisibleCalendars(context)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Nudges & Brief", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (showBatteryTip) {
                Surface(
                    shape = RoundedCornerShape(0.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Samsung battery settings can pause scheduled nudges if Campfire isn't opened for a few days. Add Campfire to \"Never sleeping apps\" if you want reliable background delivery.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                NudgePrefs.markBatteryTipShown(context)
                                showBatteryTip = false
                                openAppBatterySettings(context)
                            }) { Text("Battery settings") }
                            TextButton(onClick = {
                                NudgePrefs.markBatteryTipShown(context)
                                showBatteryTip = false
                            }) { Text("Dismiss") }
                        }
                    }
                }
            }

            // Master switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Proactive nudges", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Quiet, local reminders. No streaks or guilt.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.enabled,
                    onCheckedChange = { wantOn ->
                        if (wantOn && !hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            NudgePrefs.setEnabled(context, wantOn)
                            settings = NudgePrefs.loadSettings(context)
                            scope.launch(Dispatchers.IO) { NudgeScheduler.reconcileAll(context) }
                        }
                    }
                )
            }

            // Quick links to Projects & Todos
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onOpenProjects,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Text("Personal Projects")
                }
                OutlinedButton(
                    onClick = onOpenTodos,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Text("Free-Day Todos")
                }
            }

            HorizontalDivider()

            // Quiet hours & Cap
            Text("Limits & quiet hours", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = {
                        TimePickerDialog(
                            context,
                            { _, h, m ->
                                NudgePrefs.setQuietHours(context, h * 60 + m, settings.quietEndMin)
                                settings = NudgePrefs.loadSettings(context)
                            },
                            settings.quietStartMin / 60,
                            settings.quietStartMin % 60,
                            true
                        ).show()
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Text("Quiet from ${formatMin(settings.quietStartMin)}")
                }
                OutlinedButton(
                    onClick = {
                        TimePickerDialog(
                            context,
                            { _, h, m ->
                                NudgePrefs.setQuietHours(context, settings.quietStartMin, h * 60 + m)
                                settings = NudgePrefs.loadSettings(context)
                            },
                            settings.quietEndMin / 60,
                            settings.quietEndMin % 60,
                            true
                        ).show()
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Text("Until ${formatMin(settings.quietEndMin)}")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Daily nudge cap: ${settings.dailyCap}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Calendar good-luck and project reminders obey quiet hours without using this cap.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row {
                    TextButton(onClick = {
                        NudgePrefs.setDailyCap(context, (settings.dailyCap - 1).coerceAtLeast(1))
                        settings = NudgePrefs.loadSettings(context)
                    }) { Text("-") }
                    TextButton(onClick = {
                        NudgePrefs.setDailyCap(context, (settings.dailyCap + 1).coerceAtMost(5))
                        settings = NudgePrefs.loadSettings(context)
                    }) { Text("+") }
                }
            }

            HorizontalDivider()

            // Per-type mute & snooze
            Text("Nudge types", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            NudgeType.entries.forEach { type ->
                val isMuted = type in settings.mutedTypes
                val snoozedUntil = settings.typeSnoozedUntil[type] ?: 0L
                val isSnoozed = snoozedUntil > System.currentTimeMillis()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(type.label, style = MaterialTheme.typography.bodyMedium)
                        if (isSnoozed) {
                            Text(
                                "Snoozed until ${formatDateTime(snoozedUntil)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            val until = if (isSnoozed) 0L else System.currentTimeMillis() + 24L * 60 * 60 * 1000
                            NudgePrefs.snoozeType(context, type, until)
                            settings = NudgePrefs.loadSettings(context)
                        }) {
                            Text(if (isSnoozed) "Unsnooze" else "Snooze 1d")
                        }
                        Switch(
                            checked = !isMuted,
                            onCheckedChange = { active ->
                                NudgePrefs.setTypeMuted(context, type, !active)
                                settings = NudgePrefs.loadSettings(context)
                            }
                        )
                    }
                }
            }

            HorizontalDivider()

            // Calendar section
            Text("Calendar (local only)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (!hasCalPerm) {
                OutlinedButton(
                    onClick = { calLauncher.launch(Manifest.permission.READ_CALENDAR) },
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Text("Grant Calendar Permission")
                }
            } else {
                if (calendars.isNotEmpty()) {
                    Text("Included calendars:", style = MaterialTheme.typography.labelMedium)
                    calendars.forEach { cal ->
                        val checked = enabledCalIds == null || cal.id in enabledCalIds.orEmpty()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "${cal.displayName} (${cal.accountName})",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isOn ->
                                    val base = enabledCalIds ?: calendars.map { it.id }.toSet()
                                    val next = if (isOn) base + cal.id else base - cal.id
                                    NudgePrefs.setEnabledCalendarIds(context, next)
                                    enabledCalIds = next
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = keywordsText,
                    onValueChange = {
                        keywordsText = it
                        NudgePrefs.setCalendarKeywordsRaw(context, it)
                    },
                    label = { Text("Event keywords (comma-separated)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                    maxLines = 3
                )
            }

            HorizontalDivider()

            // Daily Brief section
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Daily Brief", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Uses the internet, charging and Wi-Fi only. Summarized locally by Gemma.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = briefEnabled,
                    onCheckedChange = { on ->
                        briefEnabled = on
                        NudgePrefs.setBriefEnabled(context, on)
                        scope.launch(Dispatchers.IO) { NudgeScheduler.reconcileAll(context) }
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("RSS / Atom feeds (${feeds.size})", style = MaterialTheme.typography.labelMedium)
                Row {
                    if (briefEnabled) {
                        TextButton(onClick = { NudgeScheduler.runBriefNow(context) }) {
                            Text("Run Brief now")
                        }
                    }
                    IconButton(onClick = { showAddFeedDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Add feed")
                    }
                }
            }

            feeds.forEach { feed ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(feed.title.ifBlank { feed.url }, style = MaterialTheme.typography.bodyMedium)
                        Text(feed.url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = feed.enabled,
                            onCheckedChange = { en ->
                                scope.launch(Dispatchers.IO) { db.briefFeedDao().setEnabled(feed.url, en) }
                            }
                        )
                        IconButton(onClick = {
                            scope.launch(Dispatchers.IO) { db.briefFeedDao().delete(feed.url) }
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete feed")
                        }
                    }
                }
            }

            HorizontalDivider()

            // Scheduling health diagnostics
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Scheduling health", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                TextButton(onClick = { refreshDiagnostics() }) { Text("Refresh") }
            }

            val healthText = remember(workerRuns, lastBrief) { buildHealthSummary(context, lastBrief) }
            Text(healthText, style = MaterialTheme.typography.bodySmall)

            if (workerRuns.isNotEmpty()) {
                val late = workerRuns.count { it.lagMinutes > 30 }
                if (late > 0) {
                    Text(
                        "Scheduled tasks are being delayed by battery settings ($late late run(s)).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    OutlinedButton(
                        onClick = { openAppBatterySettings(context) },
                        shape = RoundedCornerShape(0.dp)
                    ) { Text("Open battery settings") }
                }
                workerRuns.take(5).forEach { r ->
                    Text(
                        "• ${r.worker}: lag ${r.lagMinutes}m (${formatDateTime(r.actualAt)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isDebuggable) {
                HorizontalDivider()
                Text("Debug: Background GPU Probe", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            NudgeScheduler.runGpuProbe(context)
                        },
                        shape = RoundedCornerShape(0.dp)
                    ) { Text("Run GPU Probe") }
                    OutlinedButton(
                        onClick = { NudgeScheduler.runDailyPlanNow(context) },
                        shape = RoundedCornerShape(0.dp)
                    ) { Text("Plan Nudges Now") }
                }
                Text(probeLog, style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    if (showAddFeedDialog) {
        var title by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("https://") }
        AlertDialog(
            onDismissRequest = { showAddFeedDialog = false },
            title = { Text("Add RSS/Atom feed") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Label (optional)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("HTTPS Feed URL") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleanUrl = url.trim()
                        if (cleanUrl.startsWith("https://", ignoreCase = true)) {
                            scope.launch(Dispatchers.IO) {
                                db.briefFeedDao().upsert(BriefFeedEntity(url = cleanUrl, title = title.trim(), enabled = true))
                            }
                            showAddFeedDialog = false
                        }
                    }
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showAddFeedDialog = false }) { Text("Cancel") }
            }
        )
    }
}

private fun formatMin(min: Int): String {
    val h = (min / 60).coerceIn(0, 23)
    val m = (min % 60).coerceIn(0, 59)
    return "%02d:%02d".format(h, m)
}

private fun formatDateTime(millis: Long): String {
    if (millis <= 0L) return "Never"
    return SimpleDateFormat("MMM d HH:mm", Locale.getDefault()).format(Date(millis))
}

private fun buildHealthSummary(context: Context, lastBrief: Pair<Long, String>): String {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val bgRestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) am.isBackgroundRestricted else false
    val ignoringBattery = pm.isIgnoringBatteryOptimizations(context.packageName)
    val bucket = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        usm?.appStandbyBucket?.toString() ?: "unknown"
    } else "n/a"
    val briefLine = if (lastBrief.first > 0L) "${lastBrief.second} (${formatDateTime(lastBrief.first)})" else lastBrief.second
    return "Background restricted: $bgRestricted | Ignoring battery opt: $ignoringBattery | Standby bucket: $bucket\nLast Brief: $briefLine"
}

private fun openAppBatterySettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: Throwable) {}
}

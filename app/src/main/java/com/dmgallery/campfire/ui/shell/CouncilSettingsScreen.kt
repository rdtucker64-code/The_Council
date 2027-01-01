package com.dmgallery.campfire.ui.shell

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dmgallery.campfire.ChatViewModel
import com.dmgallery.campfire.CouncilRenameDialog
import com.dmgallery.campfire.assistant.AssistantMicPermission
import com.dmgallery.campfire.assistant.PhonePermissions
import com.dmgallery.campfire.keyboard.WhisperModelRegistry
import com.dmgallery.campfire.nudge.NudgeNotifier
import com.dmgallery.campfire.ui.theme.CardBorderSubtle

/**
 * Pure helper functions for checking default-app & permission status strings.
 * Kept pure so unit tests can verify assistant / keyboard matching without Robolectric.
 */
object PermissionsStatusHelper {
    fun isPackageSelectedInComponentSetting(settingValue: String?, packageName: String): Boolean {
        if (settingValue.isNullOrBlank() || packageName.isBlank()) return false
        val trimmed = settingValue.trim()
        return trimmed == packageName ||
            trimmed.startsWith("$packageName/") ||
            trimmed.startsWith("$packageName.")
    }

    fun isKeyboardEnabledInIds(enabledInputMethodIds: Collection<String>, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return enabledInputMethodIds.any { id ->
            isPackageSelectedInComponentSetting(id, packageName)
        }
    }
}

data class PermissionsDefaultsSnapshot(
    val isDefaultAssistant: Boolean?,
    val isKeyboardEnabled: Boolean,
    val isDefaultKeyboard: Boolean?,
    val hasMicPermission: Boolean,
    val hasNotificationPermission: Boolean,
    val hasCalendarPermission: Boolean,
    val isIgnoringBatteryOptimizations: Boolean,
    val hasReadContactsPermission: Boolean = false,
    val hasWriteContactsPermission: Boolean = false,
    val hasReadSmsPermission: Boolean = false,
    val hasSendSmsPermission: Boolean = false
)

fun inspectPermissionsDefaults(context: Context): PermissionsDefaultsSnapshot {
    val pkg = context.packageName
    val assistantSetting = runCatching {
        Settings.Secure.getString(context.contentResolver, "assistant")
            ?: Settings.Secure.getString(context.contentResolver, "voice_interaction_service")
    }.getOrNull()
    val isDefaultAssistant = if (assistantSetting != null) {
        PermissionsStatusHelper.isPackageSelectedInComponentSetting(assistantSetting, pkg)
    } else null

    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    val enabledImes = runCatching { imm?.enabledInputMethodList?.map { it.id }.orEmpty() }.getOrDefault(emptyList())
    val isKeyboardEnabled = PermissionsStatusHelper.isKeyboardEnabledInIds(enabledImes, pkg)
    val defaultIme = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
    }.getOrNull()
    val isDefaultKeyboard = if (defaultIme != null) {
        PermissionsStatusHelper.isPackageSelectedInComponentSetting(defaultIme, pkg)
    } else null

    val hasMic = AssistantMicPermission.hasRecordAudioPermission(context)
    val hasNotif = NudgeNotifier.hasNotificationPermission(context)
    val hasCal = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CALENDAR
    ) == PackageManager.PERMISSION_GRANTED
    val hasReadContacts = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED
    val hasWriteContacts = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.WRITE_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED
    val hasReadSms = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_SMS
    ) == PackageManager.PERMISSION_GRANTED
    val hasSendSms = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.SEND_SMS
    ) == PackageManager.PERMISSION_GRANTED
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val ignoringBattery = runCatching { pm?.isIgnoringBatteryOptimizations(pkg) == true }.getOrDefault(false)

    return PermissionsDefaultsSnapshot(
        isDefaultAssistant = isDefaultAssistant,
        isKeyboardEnabled = isKeyboardEnabled,
        isDefaultKeyboard = isDefaultKeyboard,
        hasMicPermission = hasMic,
        hasNotificationPermission = hasNotif,
        hasCalendarPermission = hasCal,
        isIgnoringBatteryOptimizations = ignoringBattery,
        hasReadContactsPermission = hasReadContacts,
        hasWriteContactsPermission = hasWriteContacts,
        hasReadSmsPermission = hasReadSms,
        hasSendSmsPermission = hasSendSms
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHomeScreen(
    vm: ChatViewModel,
    onBack: () -> Unit,
    onOpenUserData: () -> Unit,
    onOpenModelManager: () -> Unit,
    onOpenNudgesAndBrief: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenKokoroSpike: () -> Unit = {}
) {
    val context = LocalContext.current
    val preferredStt = remember(context) { WhisperModelRegistry.getPreferredModel(context) }
    val activeLlmLabel = vm.activeLoadedModelName.substringBeforeLast(".").ifBlank { "No LLM loaded" }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsMenuSectionCard(
                icon = Icons.Default.Person,
                title = "User Data",
                subtitle = "${vm.councilName} · Personas, personal notes & data controls",
                onClick = onOpenUserData
            )

            SettingsMenuSectionCard(
                icon = Icons.Default.Storage,
                title = "Model Manager",
                subtitle = "LLM: $activeLlmLabel · STT: ${preferredStt.label}",
                onClick = onOpenModelManager
            )

            SettingsMenuSectionCard(
                icon = Icons.Default.Notifications,
                title = "Nudges & Brief",
                subtitle = "Daily Brief RSS feeds, quiet hours, schedule & battery health",
                onClick = onOpenNudgesAndBrief
            )

            SettingsMenuSectionCard(
                icon = Icons.Default.Description,
                title = "Licenses",
                subtitle = "whisper.cpp (MIT), NOTICE & open-source attribution",
                onClick = onOpenLicenses
            )

            SettingsMenuSectionCard(
                icon = Icons.Default.Security,
                title = "Permissions & Defaults",
                subtitle = "Digital assistant, dictation keyboard, microphone & notifications",
                onClick = onOpenPermissions
            )

            SettingsMenuSectionCard(
                icon = Icons.Default.RecordVoiceOver,
                title = "Voice & Kokoro TTS",
                subtitle = "Kokoro / Piper toggle, saved voice blends, pauses & model download",
                onClick = onOpenKokoroSpike
            )

            Spacer(Modifier.height(8.dp))

            OutlinedButton(
                onClick = { vm.closeAndExitApp(context) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Close App & Unload Model", fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SettingsMenuSectionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    CouncilFeedCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserDataSettingsScreen(
    vm: ChatViewModel,
    onBack: () -> Unit,
    onOpenPersonas: () -> Unit,
    onOpenKnowledgeBases: () -> Unit
) {
    var showRenameDialog by remember { mutableStateOf(false) }

    if (showRenameDialog) {
        CouncilRenameDialog(
            currentName = vm.ownerName,
            onDismiss = { showRenameDialog = false },
            onSave = { newName ->
                vm.updateOwnerName(newName)
                showRenameDialog = false
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "User Data",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CouncilFeedCard(onClick = { showRenameDialog = true }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Profile & Council Name",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${vm.councilName} (${vm.ownerName.ifBlank { "Unset" }})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    CouncilVerbChip(verb = "Edit", accent = true)
                }
            }

            CouncilFeedCard(onClick = onOpenPersonas) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "AI Personas",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Manage assistant system prompts, voices, and tool defaults.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    CouncilVerbChip(verb = "Open")
                }
            }

            CouncilFeedCard(onClick = onOpenKnowledgeBases) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Personal Notes & Knowledge Base",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Inspect and edit local notes and offline Kiwix archives.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    CouncilVerbChip(verb = "Open")
                }
            }

            // Honest Phase 1 stubs for screens that do not exist yet
            Text(
                text = "COMING SOON (STUBBED)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 4.dp, top = 6.dp)
            )

            CouncilFeedCard(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "What the Assistant Knows",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    CouncilVerbChip(verb = "Stub")
                }
                Text(
                    text = "Not built yet. Phase 2 will add a local inspector and clear button for Home card-ranking logs and remembered assistant context.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            CouncilFeedCard(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Export & Delete All Local Data",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    CouncilVerbChip(verb = "Stub")
                }
                Text(
                    text = "Not built yet. One-tap JSON export and full local data wipe will be wired here in a later phase.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsDefaultsScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val snapshot = remember(refreshTick) { inspectPermissionsDefaults(context) }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshTick++ }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshTick++ }

    val calLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshTick++ }

    val contactsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshTick++ }

    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshTick++ }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Permissions & Defaults",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { refreshTick++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh status")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Digital Assistant
            PermissionStatusCard(
                title = "Digital Assistant (Side Button)",
                subtitle = "Lets Campfire respond when you hold the side button with auto-listen overlay.",
                statusLabel = when (snapshot.isDefaultAssistant) {
                    true -> "Active"
                    false -> "Not default"
                    null -> "Check in Android"
                },
                isHealthy = snapshot.isDefaultAssistant == true,
                actionLabel = "Assistant Settings",
                onAction = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.onFailure {
                        runCatching {
                            context.startActivity(AssistantMicPermission.buildAppSettingsIntent(context))
                        }
                    }
                }
            )

            // 2. Dictation Keyboard
            CouncilFeedCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Dictation Keyboard",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    StatusPill(
                        label = when {
                            snapshot.isDefaultKeyboard == true -> "Active"
                            snapshot.isKeyboardEnabled -> "Enabled"
                            else -> "Disabled"
                        },
                        isHealthy = snapshot.isKeyboardEnabled
                    )
                }
                Text(
                    text = "Offline Whisper voice dictation keyboard for typing into any Android app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Enable Keyboard", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.showInputMethodPicker()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Switch Keyboard", maxLines = 1)
                    }
                }
            }

            // 3. Microphone
            PermissionStatusCard(
                title = "Microphone",
                subtitle = "Required for tap-to-talk Whisper transcription in chat, overlay, and keyboard.",
                statusLabel = if (snapshot.hasMicPermission) "Granted" else "Denied",
                isHealthy = snapshot.hasMicPermission,
                actionLabel = if (snapshot.hasMicPermission) "App Settings" else "Grant Mic",
                onAction = {
                    if (snapshot.hasMicPermission) {
                        runCatching { context.startActivity(AssistantMicPermission.buildAppSettingsIntent(context)) }
                    } else {
                        micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            )

            // 4. Notifications
            PermissionStatusCard(
                title = "Notifications",
                subtitle = "Used for quiet proactive nudges, reminders, and model download progress.",
                statusLabel = if (snapshot.hasNotificationPermission) "Granted" else "Denied",
                isHealthy = snapshot.hasNotificationPermission,
                actionLabel = if (snapshot.hasNotificationPermission) "Notification Settings" else "Grant Notifications",
                onAction = {
                    if (!snapshot.hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        runCatching {
                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }.onFailure {
                            runCatching { context.startActivity(AssistantMicPermission.buildAppSettingsIntent(context)) }
                        }
                    }
                }
            )

            // 5. Contacts (Read & Write)
            val allContactsGranted = snapshot.hasReadContactsPermission && snapshot.hasWriteContactsPermission
            PermissionStatusCard(
                title = "Contacts (Read & Write)",
                subtitle = "Lets the assistant look up contacts (no card) and stage new/edited/deleted contacts for explicit approval.",
                statusLabel = when {
                    allContactsGranted -> "Granted"
                    snapshot.hasReadContactsPermission -> "Read only"
                    snapshot.hasWriteContactsPermission -> "Write only"
                    else -> "Not granted"
                },
                isHealthy = allContactsGranted,
                actionLabel = if (allContactsGranted) "App Settings" else "Grant Contacts",
                onAction = {
                    if (allContactsGranted) {
                        runCatching { context.startActivity(PhonePermissions.buildAppSettingsIntent(context)) }
                    } else {
                        contactsLauncher.launch(PhonePermissions.CONTACTS_PERMISSIONS)
                    }
                }
            )

            // 6. SMS Messages (Read & Send)
            val allSmsGranted = snapshot.hasReadSmsPermission && snapshot.hasSendSmsPermission
            PermissionStatusCard(
                title = "SMS Messages (Read & Send)",
                subtitle = "Lets the assistant read recent texts and stage outgoing SMS for explicit approval. Android limits SMS deletion to the default SMS app.",
                statusLabel = when {
                    allSmsGranted -> "Granted"
                    snapshot.hasReadSmsPermission -> "Read only"
                    snapshot.hasSendSmsPermission -> "Send only"
                    else -> "Not granted"
                },
                isHealthy = allSmsGranted,
                actionLabel = if (allSmsGranted) "App Settings" else "Grant SMS",
                onAction = {
                    if (allSmsGranted) {
                        runCatching { context.startActivity(PhonePermissions.buildAppSettingsIntent(context)) }
                    } else {
                        smsLauncher.launch(PhonePermissions.SMS_PERMISSIONS)
                    }
                }
            )

            // 7. Calendar (Local)
            PermissionStatusCard(
                title = "Calendar (Local Read)",
                subtitle = "Optional local-only access for calendar nudges and event summaries.",
                statusLabel = if (snapshot.hasCalendarPermission) "Granted" else "Not granted",
                isHealthy = snapshot.hasCalendarPermission,
                actionLabel = if (snapshot.hasCalendarPermission) "App Settings" else "Grant Calendar",
                onAction = {
                    if (snapshot.hasCalendarPermission) {
                        runCatching { context.startActivity(AssistantMicPermission.buildAppSettingsIntent(context)) }
                    } else {
                        calLauncher.launch(Manifest.permission.READ_CALENDAR)
                    }
                }
            )

            // 6. Battery Exemption
            PermissionStatusCard(
                title = "Battery Optimization Exemption",
                subtitle = "Keeps scheduled Daily Brief and quiet nudges from being delayed in background.",
                statusLabel = if (snapshot.isIgnoringBatteryOptimizations) "Unrestricted" else "Optimized",
                isHealthy = snapshot.isIgnoringBatteryOptimizations,
                actionLabel = "App Battery Settings",
                onAction = {
                    runCatching {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                }
            )

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun PermissionStatusCard(
    title: String,
    subtitle: String,
    statusLabel: String,
    isHealthy: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    CouncilFeedCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            StatusPill(label = statusLabel, isHealthy = isHealthy)
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(
            onClick = onAction,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, CardBorderSubtle)
        ) {
            Text(actionLabel)
        }
    }
}

@Composable
private fun StatusPill(
    label: String,
    isHealthy: Boolean
) {
    val bg = if (isHealthy) Color(0xFF1B3522) else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (isHealthy) Color(0xFF81C784) else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

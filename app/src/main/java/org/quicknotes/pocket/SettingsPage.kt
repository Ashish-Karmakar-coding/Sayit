package org.quicknotes.pocket

import android.app.StatusBarManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import android.app.role.RoleManager
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon as AndroidIcon
import androidx.core.net.toUri
import androidx.core.content.edit
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
fun SettingsPage(app: QuickNotes, back: () -> Unit) {
    val context = LocalContext.current
    var spoken by remember { mutableStateOf(app.preferences.getBoolean("spoken", true)) }
    var backup by rememberSaveable { mutableStateOf(false) }
    var licenses by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val roles = remember { context.getSystemService(RoleManager::class.java) }
    val assistant = RoleManager.ROLE_ASSISTANT
    val volumeActive by VolumeButtonService.active.collectAsState()
    var active by remember { mutableStateOf(roles.isRoleHeld(assistant)) }
    var microphone by remember { mutableStateOf(false) }
    var showManual by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        active = roles.isRoleHeld(assistant)
        microphone = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        onPauseOrDispose { }
    }
    val requestAssistant = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        active = roles.isRoleHeld(assistant)
        showManual = !active
    }
    fun open(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "Open this option from your phone’s Settings.", Toast.LENGTH_LONG).show()
        }
    }
    BackHandler(onBack = back)
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.safeDrawingPadding().enterPage().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.heightIn(min = 65.dp), verticalAlignment = Alignment.CenterVertically) {
                HeaderAction(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                Text("Settings", Modifier.padding(start = 10.dp), fontSize = 27.sp, letterSpacing = (-1).sp, fontWeight = FontWeight.Bold)
            }
            FilledTonalButton({backup=true},Modifier.fillMaxWidth().heightIn(min=48.dp).pressSpring(.97f)) {
                Text("Google Drive backup & restore")
            }
            RamCard()
            if (NativePlanner.available) LocalAgentSettings(app.planner)
            Text("Reminders", fontSize=21.sp, fontWeight=FontWeight.Medium)
            Column(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(22.dp)).padding(8.dp)) {
                AlertAccess()
                TextButton({ open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName)) }) { Text("Notification settings") }
            }
            Text("Hands-free capture", fontSize = 21.sp, letterSpacing = (-.5).sp, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (microphone) "Microphone allowed" else "Allow the microphone first",
                    Modifier.weight(1f), color = colors.onSurfaceVariant)
                TextButton({ open(context.captureIntent()) }) { Text(if (microphone) "Test voice" else "Start setup") }
            }
            ShortcutCard(if (volumeActive) "Volume buttons are on" else "Press both volume buttons",
                if (volumeActive) "Press both volume buttons together, then release. Wake the screen first if needed."
                else "Enable Quick Notes volume buttons in Accessibility. Leave the shortcut off. Other keys are ignored. Screenshots require a separate opt-in and a voice request.",
                if (volumeActive) "Manage volume buttons" else "Open accessibility") {
                open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            ShortcutCard(if (active) "Quick Notes is your assistant" else "Hold the power button",
                if (active) "In phone Settings → Gestures → Power key → Press & hold, select Digital assistant. Hold Power and wait for the vibration."
                else "Choose Quick Notes to replace your current digital assistant. You can switch back anytime under Default apps.",
                if (active || showManual || !roles.isRoleAvailable(assistant)) "Open default apps" else "Set as assistant") {
                if (active || showManual || !roles.isRoleAvailable(assistant)) {
                    open(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                } else {
                    runCatching { requestAssistant.launch(roles.createRequestRoleIntent(assistant)) }
                        .onFailure { showManual = true }
                }
            }
            if (showManual && !active) Text("Under Default apps, open Digital assistant app and select Quick Notes.",
                color = colors.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("Spoken prompts", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("Turn off for vibration only.", fontSize = 14.sp, color = colors.onSurfaceVariant)
                }
                Switch(spoken, {
                    spoken = it
                    app.preferences.edit { putBoolean("spoken", it) }
                })
            }
            ShortcutCard("Quick Settings tile",
                "Swipe down and tap Voice capture. You can also add the tile from the Edit menu in Quick Settings.",
                if (Build.VERSION.SDK_INT >= 33) "Add tile" else null) {
                if (Build.VERSION.SDK_INT >= 33) {
                    context.getSystemService(StatusBarManager::class.java).requestAddTileService(
                        ComponentName(context, CaptureTile::class.java), "Voice capture",
                        AndroidIcon.createWithResource(context, R.drawable.ic_mic), context.mainExecutor
                    ) { result ->
                        val message = when (result) {
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Tile added"
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Tile already added"
                            else -> "Add Voice capture from Quick Settings → Edit."
                        }
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            var screenshots by remember { mutableStateOf(app.preferences.getBoolean("screenshots", false)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("Voice screenshots", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("With volume buttons enabled, say “Take a screenshot” while unlocked. The image stays on this phone.",
                        fontSize = 14.sp, color = colors.onSurfaceVariant)
                }
                Switch(screenshots, {
                    screenshots = it
                    app.preferences.edit { putBoolean("screenshots", it) }
                })
            }
            Text("Privacy & open source", fontSize = 21.sp, letterSpacing = (-.5).sp, fontWeight = FontWeight.Medium)
            Text("Anyone with access to an enabled lock-screen shortcut can add an item. Saved entries stay behind your phone lock. Voice capture stops when you leave it. Audio is never saved.", color = colors.onSurfaceVariant)
            Text("Whisper Base English transcribes your speech offline. No account or internet access. Uninstalling clears local data. Back up in Settings first.", color = colors.onSurfaceVariant)
            TextButton({ open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:" + app.packageName).toUri())) }) {
                Text("App permissions")
            }
            TextButton({ licenses = true }) { Text("Open-source notices") }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (backup) DriveBackup { backup=false }
    if (licenses) {
        val text = remember { listOf("NOTICE", "LICENSE", "licenses/llama-cpp.txt").joinToString("\n\n") { file ->
            app.assets.open(file).bufferedReader().use { it.readText() }
        } }
        AlertDialog(onDismissRequest = { licenses = false }, title = { Text("Open-source notices") },
            text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({ licenses = false }) { Text("Close") } })
    }
}

@Composable
private fun LocalAgentSettings(planner: LocalPlanner) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf(planner.installed) }
    var enabled by remember { mutableStateOf(planner.enabled) }
    var message by remember { mutableStateOf("") }
    fun perform(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                operation()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "Check storage and choose the verified Qwen3-1.7B-Q4_K_M.gguf file." }
            finally {
                installed = planner.installed
                enabled = planner.enabled
                busy = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform { planner.install(uri) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Offline assistant · Beta", Modifier.weight(1f), fontSize=20.sp, fontWeight=FontWeight.Medium)
            if (installed) Switch(enabled, { enabled = it; planner.enabled = it }, enabled = !busy)
        }
        Text("Qwen3 1.7B · 1.11 GB · Apache 2.0", fontSize=14.sp)
        Text(if (busy) "Updating model…" else if (installed)
            "Try “Mark buy milk as done”. Review suggested changes before applying them."
            else "Import the Unsloth Q4_K_M model to try more voice commands. Basic commands work without it.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (message.isNotBlank()) Text(message,color=MaterialTheme.colorScheme.error)
        TextButton(enabled = !busy, onClick = {
            if (installed) perform { planner.remove() } else picker.launch(arrayOf("*/*"))
        }) { Text(if (installed) "Remove model" else "Import model") }
    }
}

@Composable
private fun ShortcutCard(title: String, detail: String, action: String?, click: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(22.dp)).padding(18.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Spacer(Modifier.height(7.dp))
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp, lineHeight = 22.sp)
        if (action != null) {
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(click, Modifier.pressSpring(.96f)) { Text(action) }
        }
    }
}

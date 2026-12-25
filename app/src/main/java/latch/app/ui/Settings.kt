package latch.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import latch.app.*
import latch.core.*
import java.time.LocalDate

@Composable
fun SettingsScreen(nav: Nav, vault: Vault) {
    val context = LocalContext.current
    val key = remember { BiometricKey(context.activity()) }
    var finger by remember { mutableStateOf(key.enabled) }
    var fills by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<String?>(null) }
    var file by remember { mutableStateOf<ByteArray?>(null) }
    LifecycleResumeEffect(Unit) { fills = isFillingOn(context); onPauseOrDispose {} }

    val backup = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if (uri != null && writeDocument(context, uri, Session.bytes())) Session.say("Backup saved. It opens with your master password.")
    }
    val csv = rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri ->
        val v = Session.vault
        if (uri != null && v == null) Session.say("Latch locked itself. Unlock and try again.")
        else if (uri != null && writeDocument(context, uri, Csv.export(v!!).toByteArray())) Session.say("Exported. Delete the file once you're done with it.")
    }
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        val bytes = uri?.let { readDocument(context, it) } ?: return@rememberLauncherForActivityResult
        if (VaultCrypto.isVault(bytes)) file = bytes else importCsv(bytes.decodeToString())
    }

    Page("Settings", nav::back) {
        item {
            Group("Unlocking") {
                Entry("Fingerprint or face", if (!key.available && !finger) "Not set up on this phone, or not secure enough for passwords" else null, Icons.Outlined.Fingerprint) {
                    Switch(finger, { on -> if (on) Session.opened?.let { o -> key.enable(o.key) { finger = it } } else { key.disable(); finger = false } }, enabled = finger || key.available)
                }
                Line()
                Entry("Change master password", icon = Icons.Outlined.Password, onClick = { ask = "password" })
            }
        }
        item {
            Group("Filling in") {
                Entry("Fill logins in other apps", if (fills) "On" else "Off. Choose Latch as your password service", Icons.Outlined.TouchApp, onClick = { openFillSettings(context) })
            }
        }
        item {
            Group("Backup") {
                Entry("Back up", "One encrypted file, passkeys included", Icons.Outlined.Backup, onClick = { backup.launch("Latch ${LocalDate.now()}.latch") })
                Line()
                Entry("Import", "A Latch file, or a CSV from Chrome, Apple Passwords, Bitwarden and others", Icons.Outlined.FileOpen, onClick = { open.launch(arrayOf("*/*")) })
                Line()
                Entry("Export as CSV", "Not encrypted, for moving to another app", Icons.Outlined.FileUpload, onClick = { ask = "csv" })
            }
        }
        item { Text("Latch keeps everything on this phone. If you lose the phone, only a backup brings your passwords back.", Modifier.padding(16.dp, 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    when (ask) {
        "csv" -> Confirm("Export without encryption?", "Anyone who opens this file can read every password in it. Passkeys and Wi-Fi networks aren't included.", "Export", true, { ask = null }) { csv.launch("Latch export.csv") }
        "password" -> ChangePassword { ask = null }
    }
    file?.let { bytes -> OpenShared(bytes) { file = null } }
}

private fun importCsv(text: String) {
    val found = Csv.import(text, System.currentTimeMillis()) ?: return Session.say("That file has no password column, so there's nothing to import.")
    var added = 0
    val ok = Session.update { v ->
        val known = v.active.map { Triple(it.username, it.password, it.sites) }.toSet()
        val new = found.items.filter { Triple(it.username, it.password, it.sites) !in known }
        added = new.size
        v.copy(items = v.items + new)
    }
    if (ok) Session.say("$added added, ${found.items.size - added} already here. Now delete the CSV file: anyone can read it.")
}

@Composable
private fun ChangePassword(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var oldError by remember { mutableStateOf<String?>(null) }
    var newError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun go() {
        newError = passwordProblem(new, again)
        if (newError != null || busy) return
        busy = true
        scope.launch {
            try {
                val changed = withContext(Dispatchers.Default) { VaultCrypto.changePassword(Session.open(old.toCharArray()), new.toCharArray()) }
                if (Session.replace(changed)) { onDismiss(); Session.say("Password changed. Older backups still open with the old one.") }
            } catch (e: WrongPassword) { oldError = "That's not your current password." } catch (e: DamagedVault) { oldError = e.message }
            busy = false
        }
    }
    AlertDialog(
        onDismiss, title = { Text("Change master password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PasswordField(old, { old = it; oldError = null }, "Current password", error = oldError)
                PasswordField(new, { new = it; newError = null }, "New password")
                PasswordField(again, { again = it; newError = null }, "New password again", error = newError, onDone = ::go)
            }
        },
        confirmButton = { TextButton(::go, enabled = !busy) { Text(if (busy) "Changing…" else "Change") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

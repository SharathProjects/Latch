package latch.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import latch.app.*
import latch.core.*
import kotlin.math.roundToInt

private fun day(at: Long): String = java.text.DateFormat.getDateInstance().format(at)

@Composable
fun LoginScreen(nav: Nav, vault: Vault, id: String) {
    val item = vault.find(id)
    if (item == null) { LaunchedEffect(Unit) { nav.back() }; return }
    val context = LocalContext.current
    var ask by remember { mutableStateOf<String?>(null) }
    val gone = item.deletedAt != null

    Page(item.name, nav::back, actions = {
        if (!gone) {
            IconButton({ ask = "share" }) { Icon(Icons.Outlined.Share, "Share") }
            IconButton({ nav.go(Screen.EditLogin(id)) }) { Icon(Icons.Outlined.Edit, "Edit") }
        }
    }) {
        val problems = Health.review(vault, Session.leaked)[id].orEmpty()
        if (problems.isNotEmpty()) item {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.errorContainer) {
                Text(when {
                    Problem.LEAKED in problems -> "This password is in a known data leak. Change it on the site, then update it here."
                    Problem.REUSED in problems -> "You use this password somewhere else too. Give each site its own."
                    else -> "This password is easy to guess. Replace it with a generated one."
                }, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        if (item.username.isNotEmpty() || item.password.isNotEmpty()) item {
            Group {
                if (item.username.isNotEmpty()) CopyRow("Username", item.username)
                if (item.username.isNotEmpty() && item.password.isNotEmpty()) Line()
                if (item.password.isNotEmpty()) SecretRow("Password", item.password)
            }
        }
        Totp.parse(item.totp)?.let { t -> item { Group { CodeRow("2FA code", "tap to copy", t) } } }
        if (item.sites.isNotEmpty() || item.apps.isNotEmpty()) item {
            Group("Websites and apps") {
                item.sites.forEachIndexed { n, s ->
                    if (n > 0) Line()
                    Entry(SiteMatch.host(s) ?: s, onClick = {
                        val url = if ("://" in s) s else "https://$s"
                        if (url.startsWith("http")) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    }) { Icon(Icons.Outlined.OpenInNew, "Open", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                item.apps.forEachIndexed { n, a -> if (n > 0 || item.sites.isNotEmpty()) Line(); Entry(appLabel(context, a.packageName), "App") }
            }
        }
        if (item.passkeys.isNotEmpty()) item {
            Group("Passkeys") {
                item.passkeys.forEachIndexed { n, p ->
                    if (n > 0) Line()
                    var remove by remember(p) { mutableStateOf(false) }
                    Entry(p.userName.ifEmpty { "Passkey" }, "${p.rpId} · ${day(p.createdAt)}", Icons.Outlined.PersonPin) { if (!gone) IconButton({ remove = true }) { Icon(Icons.Outlined.Delete, "Delete passkey") } }
                    if (remove) Confirm("Delete this passkey?", "It can't be brought back. Make sure you have another way to sign in to ${p.rpId}, and remove the passkey there too.", "Delete", true, { remove = false }) {
                        Session.update { it.save(item.copy(passkeys = item.passkeys - p), System.currentTimeMillis()) }
                    }
                }
            }
        }
        if (item.notes.isNotEmpty()) item { Group("Notes") { SelectionContainer { Text(item.notes, Modifier.padding(16.dp)) } } }
        if (item.history.isNotEmpty()) item {
            Group("Old passwords") { item.history.forEachIndexed { n, h -> if (n > 0) Line(); SecretRow("Until ${day(h.replacedAt)}", h.password) } }
        }
        item {
            Group {
                if (gone) {
                    Entry("Restore", icon = Icons.Outlined.RestoreFromTrash, onClick = { if (Session.update { it.restore(id, System.currentTimeMillis()) }) Session.say("Restored") })
                    Line()
                    Entry("Erase now", icon = Icons.Outlined.DeleteForever, danger = true, onClick = { ask = "erase" })
                } else Entry("Delete", icon = Icons.Outlined.Delete, danger = true, onClick = { ask = "delete" })
            }
        }
    }
    when (ask) {
        "delete" -> Confirm("Delete ${item.name}?", "It stays in Deleted for 30 days, then it's erased.", "Delete", true, { ask = null }) { if (Session.update { it.delete(id, System.currentTimeMillis()) }) nav.back() }
        "erase" -> Confirm("Erase ${item.name}?", "This can't be undone.", "Erase", true, { ask = null }) { if (Session.update { it.erase(id) }) nav.back() }
        "share" -> ShareDialog(item) { ask = null }
    }
}

@Composable
private fun SecretRow(label: String, secret: String) {
    var shown by remember(secret) { mutableStateOf(false) }
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable { copy(context, secret, "Password") }.padding(16.dp, 8.dp, 4.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (shown) Text(coloured(secret), style = Mono) else Text("••••••••••", style = Mono)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton({ shown = !shown }) { Icon(if (shown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (shown) "Hide" else "Show") }
    }
}

@Composable
private fun ShareDialog(item: Item, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val phrase = remember { Generator.passphrase() }
    val sealed by produceState<ByteArray?>(null) { value = withContext(Dispatchers.Default) { Share.seal(item, phrase) } }
    val qr = remember(sealed) { sealed?.let { Qr.image(Share.toQr(it)) } }
    AlertDialog(
        onDismiss, title = { Text("Share ${item.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                Text("They need Latch to open it. Tell them this passphrase yourself, not in the same message as the file:")
                Text(phrase, style = Mono, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                when {
                    sealed == null -> CircularProgressIndicator()
                    qr != null -> Image(qr.asImageBitmap(), "QR code to scan with Latch", Modifier.size(240.dp), filterQuality = FilterQuality.None)
                    else -> Text("This login is too long for a QR code, so send the file.")
                }
                if (item.passkeys.isNotEmpty()) Text("Passkeys aren't included.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton({ sealed?.let { Share.send(context, it) } }, enabled = sealed != null) { Text("Send file") } },
        dismissButton = { TextButton(onDismiss) { Text("Done") } },
    )
}

@Composable
fun EditLoginScreen(nav: Nav, vault: Vault, screen: Screen.EditLogin) {
    val start = remember {
        screen.id?.let { vault.find(it) } ?: Item(totp = screen.totp).let { new ->
            if (screen.totp.isEmpty()) new else Totp.label(screen.totp).let { (issuer, account) -> new.copy(title = issuer, username = account) }
        }
    }
    var draft by remember { mutableStateOf(start) }
    var sites by remember { mutableStateOf(start.sites.joinToString("\n")) }
    var generating by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val scan = rememberScan { if (Totp.parse(it) != null) draft = draft.copy(totp = it) else Session.say("That isn't a 2FA setup code."); null }
    val result = draft.copy(title = draft.title.trim(), sites = sites.lines().map { it.trim() }.filter { it.isNotEmpty() })
    val badCode = draft.totp.isNotBlank() && Totp.parse(draft.totp) == null
    val badSite = result.sites.any { SiteMatch.host(it) == null || ' ' in it }
    val empty = result.title.isEmpty() && result.sites.isEmpty() && result.username.isEmpty()
    val changed = result != start
    val leave = { if (changed) leaving = true else nav.back() }
    androidx.activity.compose.BackHandler(changed) { leaving = true }

    Page(if (screen.id == null) "New login" else "Edit login", leave, actions = {
        TextButton({
            if (Session.update { it.save(result, System.currentTimeMillis()) }) { if (screen.id == null) nav.swap(Screen.Login(result.id)) else nav.back() }
        }, enabled = !badCode && !badSite && !empty) { Text("Save", fontWeight = FontWeight.SemiBold) }
    }) {
        item { Field(draft.title, { draft = draft.copy(title = it) }, "Name") }
        item { Field(draft.username, { draft = draft.copy(username = it) }, "Username or email", type = KeyboardType.Email) }
        item {
            Column {
                PasswordField(draft.password, { draft = draft.copy(password = it) }, "Password")
                TextButton({ generating = true }) { Icon(Icons.Outlined.AutoAwesome, null); Spacer(Modifier.width(8.dp)); Text("Generate a strong password") }
            }
        }
        item { Field(sites, { sites = it }, "Websites, one per line", lines = 2, type = KeyboardType.Uri, error = badSite, help = if (badSite) "One of these isn't a web address." else null) }
        item {
            Field(draft.totp, { draft = draft.copy(totp = it) }, "2FA setup key", type = KeyboardType.Ascii, error = badCode,
                help = if (badCode) "This isn't a valid setup key." else "The key or QR code a site shows when you turn on 2FA",
                end = { IconButton({ scan {} }) { Icon(Icons.Outlined.QrCodeScanner, "Scan QR code") } })
        }
        item { Field(draft.notes, { draft = draft.copy(notes = it) }, "Notes", lines = 3) }
        if (draft.apps.isNotEmpty()) item {
            val context = LocalContext.current
            Group("Also fills in these apps") {
                draft.apps.forEachIndexed { n, a -> if (n > 0) Line(); Entry(appLabel(context, a.packageName)) { IconButton({ draft = draft.copy(apps = draft.apps - a) }) { Icon(Icons.Outlined.Close, "Stop filling in this app") } } }
            }
        }
    }
    if (generating) GeneratorSheet({ generating = false }) { draft = draft.copy(password = it) }
    if (leaving) Confirm("Discard changes?", "What you changed here won't be saved.", "Discard", true, { leaving = false }, nav::back)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GeneratorSheet(onDismiss: () -> Unit, onUse: (String) -> Unit) = ModalBottomSheet(onDismiss) { GeneratorPanel { onUse(it); onDismiss() } }

@Composable
fun GeneratorPanel(onUse: (String) -> Unit) {
    var length by remember { mutableIntStateOf(20) }
    var digits by remember { mutableStateOf(true) }
    var symbols by remember { mutableStateOf(true) }
    var round by remember { mutableIntStateOf(0) }
    val password = remember(length, digits, symbols, round) { Generator.generate(length, digits, symbols) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp), Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(coloured(password), Modifier.weight(1f).heightIn(min = 72.dp).wrapContentHeight(), style = Mono)
            IconButton({ round++ }) { Icon(Icons.Outlined.Refresh, "Make another") }
        }
        Text("Length: $length")
        Slider(length.toFloat(), { length = it.roundToInt() }, valueRange = 8f..40f)
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Digits", Modifier.weight(1f)); Switch(digits, { digits = it }) }
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Symbols", Modifier.weight(1f)); Switch(symbols, { symbols = it }) }
        Button({ onUse(password) }, Modifier.fillMaxWidth().height(52.dp)) { Text("Use this password") }
    }
}

fun appLabel(context: android.content.Context, packageName: String): String = try {
    context.packageManager.run { getApplicationLabel(getApplicationInfo(packageName, 0)).toString() }
} catch (e: android.content.pm.PackageManager.NameNotFoundException) { packageName }

package latch.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import latch.app.*
import latch.core.*
import java.io.IOException

@Composable
fun HomeScreen(nav: Nav, vault: Vault) {
    var query by remember { mutableStateOf("") }
    val problems = remember(vault, Session.leaked) { Health.review(vault, Session.leaked) }
    Page("Latch", null, actions = {
        IconButton(Session::lock) { Icon(Icons.Outlined.Lock, "Lock now") }
        IconButton({ nav.go(Screen.Settings) }) { Icon(Icons.Outlined.Settings, "Settings") }
    }, fab = { AddButton(nav) }) {
        item {
            Field(query, { query = it }, "Search logins", end = {
                if (query.isEmpty()) Icon(Icons.Outlined.Search, null) else IconButton({ query = "" }) { Icon(Icons.Outlined.Close, "Clear") }
            })
        }
        if (query.isNotBlank()) {
            val found = vault.search(query)
            val networks = vault.wifi.filter { it.ssid.contains(query.trim(), true) }
            if (found.isEmpty() && networks.isEmpty()) item { Empty(Icons.Outlined.SearchOff, "Nothing found", "Check the spelling, or search by website or username.") }
            if (found.isNotEmpty()) item { ItemGroup(found) { nav.go(Screen.Login(it.id)) } }
            if (networks.isNotEmpty()) item { WifiGroup(networks) { nav.go(Screen.Wifi(it.id)) } }
            return@Page
        }
        item { FinishSetup(nav) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tile(nav, Kind.ALL, Icons.Outlined.Key, vault.active.size)
                    Tile(nav, Kind.PASSKEYS, Icons.Outlined.PersonPin, vault.active.sumOf { it.passkeys.size })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tile(nav, Kind.CODES, Icons.Outlined.Timer, vault.active.count { it.totp.isNotEmpty() })
                    Tile(nav, Kind.WIFI, Icons.Outlined.Wifi, vault.wifi.size)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tile(nav, Kind.SECURITY, Icons.Outlined.Shield, problems.size, alert = problems.isNotEmpty())
                    Tile(nav, Kind.DELETED, Icons.Outlined.Delete, vault.deleted.size)
                }
            }
        }
        val recent = vault.active.sortedByDescending { it.modifiedAt }.take(5)
        if (recent.isNotEmpty()) item { ItemGroup(recent, "Recently changed") { nav.go(Screen.Login(it.id)) } }
    }
}

@Composable
private fun RowScope.Tile(nav: Nav, kind: Kind, icon: ImageVector, count: Int, alert: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Surface({ nav.go(Screen.Items(kind)) }, Modifier.weight(1f), shape = RoundedCornerShape(20.dp), color = if (alert) c.errorContainer else c.surfaceContainer) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(26.dp), tint = if (alert) c.error else c.primary)
                Text("$count", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(18.dp))
            Text(kind.title, fontWeight = FontWeight.Medium, color = if (alert) c.onErrorContainer else c.onSurface)
        }
    }
}

@Composable
private fun AddButton(nav: Nav) {
    var open by remember { mutableStateOf(false) }
    val scan = rememberScan { handleScan(it, nav) }
    var shared by remember { mutableStateOf<ByteArray?>(null) }
    Box {
        FloatingActionButton({ open = true }, containerColor = MaterialTheme.colorScheme.primary) { Icon(Icons.Outlined.Add, "Add") }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("New login") }, { open = false; nav.go(Screen.EditLogin(null)) }, leadingIcon = { Icon(Icons.Outlined.Key, null) })
            DropdownMenuItem({ Text("New Wi-Fi network") }, { open = false; nav.go(Screen.EditWifi(null)) }, leadingIcon = { Icon(Icons.Outlined.Wifi, null) })
            DropdownMenuItem({ Text("Scan a QR code") }, { open = false; scan { shared = it } }, leadingIcon = { Icon(Icons.Outlined.QrCodeScanner, null) })
        }
    }
    shared?.let { bytes -> OpenShared(bytes) { shared = null } }
}

/** Handles the three kinds of QR code Latch knows. Returns a sealed login when that is what was scanned. */
private fun handleScan(text: String, nav: Nav): ByteArray? {
    Share.fromQr(text)?.let { return it }
    val network = WifiQr.parse(text)
    when {
        network != null -> if (Session.update { it.copy(wifi = it.wifi.filter { w -> w.ssid != network.ssid } + network) }) nav.go(Screen.Wifi(network.id))
        text.startsWith("otpauth://", true) && Totp.parse(text) != null -> nav.go(Screen.EditLogin(null, text))
        else -> Session.say("Latch reads QR codes for Wi-Fi, 2FA setup and shared logins.")
    }
    return null
}

@Composable
fun OpenShared(bytes: ByteArray, onDismiss: () -> Unit) =
    AskPassword("Open file", "Enter its password. For a login someone shared with you, that's the passphrase they gave you.", onDismiss, { VaultCrypto.open(bytes, it) }) { other ->
        val count = other.vault.items.size
        if (Session.update { it.merge(other.vault) }) Session.say(if (count == 1) "1 login added" else "$count logins added or updated")
    }

@Composable
private fun FinishSetup(nav: Nav) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ui", 0) }
    var hidden by remember { mutableStateOf(prefs.getBoolean("setupHidden", false)) }
    var fills by remember { mutableStateOf(true) }
    val key = remember { BiometricKey(context.activity()) }
    var needsFinger by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { fills = isFillingOn(context); needsFinger = key.available && !key.enabled; onPauseOrDispose {} }
    if (hidden || (fills && !needsFinger)) return
    Group("Finish setting up") {
        if (needsFinger) Entry("Unlock with fingerprint", "Skip typing the master password", Icons.Outlined.Fingerprint, onClick = { Session.opened?.let { o -> key.enable(o.key) { needsFinger = !it } } })
        if (needsFinger && !fills) Line()
        if (!fills) Entry("Fill logins in other apps", "Choose Latch as your password service", Icons.Outlined.TouchApp, onClick = { openFillSettings(context) })
        Line()
        Entry("Not now", onClick = { hidden = true; prefs.edit().putBoolean("setupHidden", true).apply() })
    }
}

fun isFillingOn(context: android.content.Context) = context.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() == true

fun openFillSettings(context: android.content.Context) {
    val pkg = Uri.parse("package:" + context.packageName)
    val choices = listOfNotNull(
        Intent("android.settings.CREDENTIAL_PROVIDER", pkg).takeIf { Build.VERSION.SDK_INT >= 34 },
        Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, pkg), Intent(Settings.ACTION_SETTINGS),
    )
    for (i in choices) if (runCatching { context.startActivity(i) }.isSuccess) return
}

@Composable
fun ItemGroup(items: List<Item>, label: String? = null, note: (Item) -> String? = { null }, onClick: (Item) -> Unit) = Group(label) {
    items.forEachIndexed { n, i -> if (n > 0) Line(); ItemRow(i, note(i)) { onClick(i) } }
}

@Composable
private fun WifiGroup(networks: List<WifiNetwork>, onClick: (WifiNetwork) -> Unit) = Group("Wi-Fi") {
    networks.forEachIndexed { n, w -> if (n > 0) Line(); Entry(w.ssid, null, Icons.Outlined.Wifi, onClick = { onClick(w) }) }
}

@Composable
fun ItemsScreen(nav: Nav, vault: Vault, kind: Kind) {
    if (kind == Kind.SECURITY) return SecurityScreen(nav, vault)
    val fab: @Composable () -> Unit = {
        if (kind != Kind.DELETED && kind != Kind.PASSKEYS) FloatingActionButton({ nav.go(if (kind == Kind.WIFI) Screen.EditWifi(null) else Screen.EditLogin(null)) }, containerColor = MaterialTheme.colorScheme.primary) { Icon(Icons.Outlined.Add, "Add") }
    }
    Page(kind.title, nav::back, fab = fab) {
        val all = vault.search("")
        when (kind) {
            Kind.ALL -> {
                if (all.isEmpty()) item { Empty(Icons.Outlined.Key, "No logins yet", "Add one here, or bring them all over in Settings › Import.") }
                // Each row is its own list entry, so a vault with thousands of logins still scrolls smoothly.
                items(all, key = { it.id }) { i -> Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) { ItemRow(i) { nav.go(Screen.Login(i.id)) } } }
            }
            Kind.PASSKEYS -> all.filter { it.passkeys.isNotEmpty() }.let { list ->
                if (list.isEmpty()) item {
                    Empty(Icons.Outlined.PersonPin, "No passkeys yet", if (Build.VERSION.SDK_INT >= 34) "When a site offers to create a passkey, choose Latch." else "Passkeys need Android 14 or newer. This phone runs an older version.")
                } else item { ItemGroup(list, note = { i -> i.passkeys.joinToString { it.userName } }) { nav.go(Screen.Login(it.id)) } }
            }
            Kind.CODES -> {
                val list = all.mapNotNull { i -> Totp.parse(i.totp)?.let { i to it } }
                if (list.isEmpty()) item { Empty(Icons.Outlined.Timer, "No codes yet", "Edit a login to add its 2FA setup key, or scan the QR code the site shows you.") }
                else item { Group { list.forEachIndexed { n, (i, t) -> if (n > 0) Line(); CodeRow(i.name, i.username, t) { nav.go(Screen.Login(i.id)) } } } }
            }
            Kind.WIFI -> if (vault.wifi.isEmpty()) item { Empty(Icons.Outlined.Wifi, "No networks yet", "Add one by hand, or scan the Wi-Fi QR code from your phone's Wi-Fi settings.") }
                else item { Group { vault.wifi.sortedBy { it.ssid.lowercase() }.forEachIndexed { n, w -> if (n > 0) Line(); Entry(w.ssid, null, Icons.Outlined.Wifi, onClick = { nav.go(Screen.Wifi(w.id)) }) } } }
            Kind.DELETED -> {
                val now = System.currentTimeMillis()
                if (vault.deleted.isEmpty()) item { Empty(Icons.Outlined.Delete, "Nothing here", "Deleted logins stay for 30 days, so you can bring one back.") }
                else item {
                    ItemGroup(vault.deleted.sortedByDescending { it.deletedAt }, note = { i ->
                        val days = ((Vault.KEEP_DELETED_MS - (now - i.deletedAt!!)) / 86_400_000L).coerceAtLeast(0) + 1
                        if (days == 1L) "Erased within a day" else "Erased in $days days"
                    }) { nav.go(Screen.Login(it.id)) }
                }
            }
            Kind.SECURITY -> {}
        }
    }
}

@Composable
private fun SecurityScreen(nav: Nav, vault: Vault) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf<String?>(null) }
    var explain by remember { mutableStateOf(false) }
    val problems = remember(vault, Session.leaked) { Health.review(vault, Session.leaked) }

    fun check() {
        checking = true
        scope.launch {
            checked = try {
                Session.leaked = withContext(Dispatchers.IO) { findLeaked(vault) }
                if (Session.leaked.isEmpty()) "None of your passwords are in known leaks." else null
            } catch (e: IOException) { "Couldn't reach the leak service. Check your connection and try again." }
            checking = false
        }
    }
    LaunchedEffect(Unit) { if (vault.leakCheck) check() }

    Page("Security", nav::back) {
        if (problems.isEmpty()) item { Empty(Icons.Outlined.Shield, "No problems found", "Nothing here is easy to guess or used twice.") }
        fun section(problem: Problem, title: String, text: String) {
            val list = vault.search("").filter { problem in problems[it.id].orEmpty() }
            if (list.isNotEmpty()) item {
                Column { ItemGroup(list, title) { nav.go(Screen.Login(it.id)) }; Text(text, Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        section(Problem.LEAKED, "Leaked", "These passwords are in known data leaks. Change them first.")
        section(Problem.REUSED, "Used more than once", "If one site is broken into, the others open too.")
        section(Problem.WEAK, "Easy to guess", "Replace these with a generated password.")
        item {
            Group("Leak check") {
                Entry("Check for leaked passwords", if (checking) "Checking…" else checked ?: "Uses Have I Been Pwned", Icons.Outlined.TravelExplore) {
                    Switch(vault.leakCheck, { on -> if (on) explain = true else { Session.update { it.copy(leakCheck = false) }; Session.leaked = emptySet(); checked = null } })
                }
            }
        }
    }
    if (explain) Confirm("Turn on the leak check?", "Latch sends the first 5 characters of each password's scrambled fingerprint (its hash) to haveibeenpwned.com. That matches hundreds of passwords, so the site can't tell which is yours. It runs when you open this page.", "Turn on", onDismiss = { explain = false }) {
        if (Session.update { it.copy(leakCheck = true) }) check()
    }
}

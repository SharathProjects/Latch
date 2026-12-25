package latch.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import latch.app.*
import latch.core.*

@Composable
fun WifiScreen(nav: Nav, vault: Vault, id: String) {
    val w = vault.wifi.find { it.id == id }
    if (w == null) { LaunchedEffect(Unit) { nav.back() }; return }
    var deleting by remember { mutableStateOf(false) }
    val qr = remember(w) { Qr.image(WifiQr.format(w)) }
    Page(w.ssid, nav::back, actions = { IconButton({ nav.go(Screen.EditWifi(id)) }) { Icon(Icons.Outlined.Edit, "Edit") } }) {
        item { Group { CopyRow("Network", w.ssid); if (w.password.isNotEmpty()) { Line(); CopyRow("Password", w.password) } } }
        if (qr != null) item {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                Image(qr.asImageBitmap(), "Wi-Fi QR code", Modifier.size(220.dp), filterQuality = FilterQuality.None)
                Text("Scan with any phone's camera to join", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { Group { Entry("Delete", icon = Icons.Outlined.Delete, danger = true, onClick = { deleting = true }) } }
    }
    if (deleting) Confirm("Delete ${w.ssid}?", "Wi-Fi networks don't go to Deleted. This can't be undone.", "Delete", true, { deleting = false }) {
        if (Session.update { v -> v.copy(wifi = v.wifi.filter { it.id != id }) }) nav.back()
    }
}

@Composable
fun EditWifiScreen(nav: Nav, vault: Vault, id: String?) {
    var w by remember { mutableStateOf(vault.wifi.find { it.id == id } ?: WifiNetwork(ssid = "")) }
    Page(if (id == null) "New Wi-Fi network" else "Edit network", nav::back, actions = {
        TextButton({
            val saved = w.copy(security = if (w.password.isEmpty()) "nopass" else if (w.security == "nopass") "WPA" else w.security)
            if (Session.update { v -> v.copy(wifi = v.wifi.filter { it.id != saved.id } + saved) }) nav.back()
        }, enabled = w.ssid.isNotBlank()) { Text("Save", fontWeight = FontWeight.SemiBold) }
    }) {
        item { Field(w.ssid, { w = w.copy(ssid = it) }, "Network name") }
        item { PasswordField(w.password, { w = w.copy(password = it) }, "Password") }
        item { Group { Entry("Hidden network") { Switch(w.hidden, { w = w.copy(hidden = it) }) } } }
    }
}

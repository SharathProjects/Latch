package latch.app.autofill

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import latch.app.Session
import latch.app.ui.*
import latch.core.*

/** Saves a login the person just used, or updates the password of one already here. */
class SaveActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val (caller, username, password) = PendingSave.data ?: return finish()
        val label = caller.site?.let { SiteMatch.host(it) } ?: caller.app?.let { appLabel(this, it.packageName) } ?: ""
        show { Gate(fresh = true) { vault -> SaveForm(vault, caller, label, username, password, ::finish) } }
    }

    override fun onDestroy() { super.onDestroy(); if (isFinishing) PendingSave.data = null }
}

/** The saved login this one replaces, if any. */
fun existingLogin(vault: Vault, caller: Caller, username: String): Item? {
    val here = caller.matches(vault)
    return if (username.isEmpty()) here.singleOrNull() else here.find { it.username.equals(username, true) }
}

@Composable
private fun SaveForm(vault: Vault, caller: Caller, label: String, typedName: String, typedPassword: String, close: () -> Unit) {
    var username by remember { mutableStateOf(typedName) }
    var password by remember { mutableStateOf(typedPassword) }
    val old = existingLogin(vault, caller, username)
    LaunchedEffect(Unit) { if (old != null && old.password == typedPassword) { Session.say("Already saved in Latch"); close() } }
    Page(if (old == null) "Save login" else "Update password", close) {
        item { Text(if (old == null) "Save this login for $label?" else "Replace the saved password for ${old.name}? The old one stays in its history.") }
        item { Field(username, { username = it }, "Username or email") }
        item { PasswordField(password, { password = it }, "Password") }
        item {
            Button({
                val item = caller.link(old ?: Item(title = label)).copy(username = username.ifEmpty { old?.username.orEmpty() }, password = password)
                if (Session.update { it.save(item, System.currentTimeMillis()) }) { Session.say("Saved"); close() }
            }, Modifier.fillMaxWidth().height(52.dp), enabled = password.isNotEmpty()) { Text(if (old == null) "Save" else "Update") }
        }
    }
}

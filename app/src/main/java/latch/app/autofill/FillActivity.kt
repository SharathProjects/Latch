package latch.app.autofill

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.autofill.Dataset
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.*
import androidx.compose.runtime.*
import latch.app.R
import latch.app.Session
import latch.app.ui.*
import latch.core.*

/** Asks for a fingerprint, then fills the one matching login or lets the person choose. */
class FillActivity : ComponentActivity() {
    private lateinit var caller: Caller

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val packageName = intent.getStringExtra("package") ?: return finish()
        caller = Callers.identify(this, packageName, intent.getStringExtra("site"))
        val label = caller.site?.let { SiteMatch.host(it) } ?: appLabel(this, packageName)
        show { Gate(fresh = true) { vault -> Choose(vault, caller, label, ::fill, ::finish) } }
    }

    @Suppress("DEPRECATION")
    private fun fill(item: Item, remember: Boolean) {
        if (remember) Session.update { it.save(caller.link(item), System.currentTimeMillis()) }
        fun id(name: String) = intent.getParcelableExtra<AutofillId>(name)
        val values = listOf(
            id("username") to item.username, id("password") to item.password,
            id("code") to Totp.parse(item.totp)?.code(System.currentTimeMillis() / 1000).orEmpty(),
        ).filter { it.first != null && it.second.isNotEmpty() }
        if (values.isEmpty()) { Session.say("This login has nothing for these fields."); return }
        val data = Dataset.Builder(RemoteViews(packageName, R.layout.suggestion)).apply { values.forEach { (id, v) -> setValue(id!!, AutofillValue.forText(v)) } }.build()
        setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, data))
        finish()
    }

    companion object {
        fun intent(context: Context, form: Form, packageName: String): Intent = Intent(context, FillActivity::class.java)
            .putExtra("package", packageName).putExtra("site", form.site)
            .putExtra("username", form.username?.id).putExtra("password", form.password?.id).putExtra("code", form.code?.id)
    }
}

@Composable
fun Choose(vault: Vault, caller: Caller, label: String, fill: (Item, Boolean) -> Unit, close: () -> Unit) {
    val matches = remember { caller.matches(vault) }
    var query by remember { mutableStateOf("") }
    var other by remember { mutableStateOf<Item?>(null) }
    LaunchedEffect(Unit) { matches.singleOrNull()?.let { fill(it, false) } }
    if (matches.size == 1) return
    Page("Fill in $label", close) {
        if (matches.isNotEmpty()) item { ItemGroup(matches, "For $label") { fill(it, false) } }
        item { Field(query, { query = it }, if (matches.isEmpty()) "No login saved for $label. Search all" else "Search all logins") }
        val rest = vault.search(query) - matches.toSet()
        if (query.isNotBlank() && rest.isNotEmpty()) item { ItemGroup(rest.take(30)) { other = it } }
        else if (query.isNotBlank()) item { Empty(Icons.Outlined.Key, "Nothing found", "Try the website's name or your username.") }
    }
    other?.let { i ->
        val from = i.sites.firstOrNull()?.let { SiteMatch.host(it) } ?: i.name
        AlertDialog(
            { other = null }, title = { Text("Use your $from login here?") },
            text = { Text("You saved it for $from, but this is $label. Fake sites look like the real one, so only go on if you're sure." + if (caller.unknownBrowser) " Latch doesn't recognise this browser, so check the address bar yourself." else "") },
            confirmButton = {
                Column {
                    if (!caller.unknownBrowser) TextButton({ other = null; fill(i, true) }) { Text("Fill and remember for $label") }
                    TextButton({ other = null; fill(i, false) }) { Text("Fill once") }
                    TextButton({ other = null }) { Text("Cancel") }
                }
            },
        )
    }
}

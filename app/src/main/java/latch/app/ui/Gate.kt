package latch.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import latch.app.BiometricKey
import latch.app.R
import latch.app.Session
import latch.app.readDocument
import latch.core.*

/** Shows [content] only while unlocked. With [fresh], also asks again unless that just happened. */
@Composable
fun Gate(fresh: Boolean = false, content: @Composable (Vault) -> Unit) {
    var exists by remember { mutableStateOf(Session.exists()) }
    var passed by remember { mutableStateOf(!fresh || Session.recentlyVerified()) }
    val vault = Session.vault
    when {
        !exists && fresh -> Centered { Text("Open Latch and set a master password first.", textAlign = TextAlign.Center) }
        !exists -> SetupScreen { exists = true; passed = true }
        vault != null && passed -> content(vault)
        else -> UnlockScreen { passed = true }
    }
}

@Composable
private fun Centered(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().imePadding().padding(24.dp),
    Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Image(painterResource(R.drawable.ic_mark), null, Modifier.size(84.dp).clip(RoundedCornerShape(22.dp)).background(colorResource(R.color.pine)))
    Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally, content)
}

@Composable
private fun UnlockScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val key = remember { BiometricKey(context.activity()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun fingerprint() = key.unlock({ k ->
        try { Session.accept(Session.open(k)); onDone() } catch (e: DamagedVault) { key.disable(); message = "Use your master password this time." }
    }, { message = it })

    LaunchedEffect(Unit) { if (key.enabled) lifecycle.withResumed { fingerprint() } }

    fun submit() {
        if (password.isEmpty() || busy) return
        busy = true
        scope.launch {
            val typed = password.toCharArray()
            try {
                Session.accept(withContext(Dispatchers.Default) { Session.open(typed) })
                onDone()
            } catch (e: WrongPassword) { message = "That's not the right password." } catch (e: DamagedVault) { message = "The vault file is damaged. Restore your latest backup." }
            typed.fill('\u0000')
            busy = false
        }
    }
    Centered {
        Text("Latch is locked", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        PasswordField(password, { password = it; message = null }, "Master password", error = message, onDone = ::submit)
        Button(::submit, Modifier.fillMaxWidth().height(52.dp), enabled = !busy) { Text(if (busy) "Unlocking…" else "Unlock") }
        if (key.enabled) TextButton(::fingerprint) { Icon(Icons.Outlined.Fingerprint, null); Spacer(Modifier.width(8.dp)); Text("Use fingerprint") }
    }
}

/** What is wrong with a new master password, or null when it will do. */
fun passwordProblem(password: String, again: String): String? = when {
    password.length < 10 -> "Use at least 10 characters. Four unrelated words work well."
    Health.isWeak(password) -> "This one is easy to guess. Try four unrelated words."
    password != again -> "The two passwords don't match."
    else -> null
}

@Composable
private fun SetupScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var backup by remember { mutableStateOf<ByteArray?>(null) }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        val bytes = uri?.let { readDocument(context, it) } ?: return@rememberLauncherForActivityResult
        if (VaultCrypto.isVault(bytes)) backup = bytes else Session.say("That isn't a Latch backup.")
    }
    fun create() {
        error = passwordProblem(password, again)
        if (error != null || busy) return
        busy = true
        scope.launch {
            val typed = password.toCharArray()
            val made = withContext(Dispatchers.Default) { VaultCrypto.create(typed, Vault()) }
            typed.fill('\u0000')
            busy = false
            if (Session.replace(made)) onDone()
        }
    }
    Centered {
        Text("Set your master password", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text("It locks everything you save. Nobody can reset it, so write it down and keep it somewhere safe.", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        PasswordField(password, { password = it; error = null }, "Master password")
        PasswordField(again, { again = it; error = null }, "Type it again", error = error, onDone = ::create)
        Button(::create, Modifier.fillMaxWidth().height(52.dp), enabled = !busy) { Text(if (busy) "Setting up…" else "Create vault") }
        TextButton({ pick.launch(arrayOf("*/*")) }) { Text("Restore from a backup") }
    }
    backup?.let { bytes ->
        AskPassword("Restore backup", "Enter the master password this backup was made with.", { backup = null }, { VaultCrypto.open(bytes, it) }) {
            if (Session.replace(it)) onDone()
        }
    }
}

/** Asks for the password of a Latch file and opens it. */
@Composable
fun AskPassword(title: String, text: String, onDismiss: () -> Unit, open: (CharArray) -> Opened, onOpen: (Opened) -> Unit) {
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun go() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val o = withContext(Dispatchers.Default) { open(password.toCharArray()) }
                onDismiss(); onOpen(o)
            } catch (e: WrongPassword) { error = "That's not the right password." } catch (e: DamagedVault) { error = e.message }
            busy = false
        }
    }
    AlertDialog(
        onDismiss, title = { Text(title) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(text); PasswordField(password, { password = it; error = null }, "Password", error = error, onDone = ::go) } },
        confirmButton = { TextButton(::go, enabled = !busy) { Text(if (busy) "Opening…" else "Open") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

package latch.app.passkey

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.credentials.*
import androidx.credentials.exceptions.*
import androidx.credentials.provider.PendingIntentHandler
import latch.app.Session
import latch.app.autofill.existingLogin
import latch.app.ui.*
import latch.core.*
import java.util.concurrent.atomic.AtomicInteger

/** The step after picking Latch in Android's sign-in sheet: confirm it's you, then sign in or save. */
@RequiresApi(34)
class PasskeyActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        show {
            Gate(fresh = true) { vault ->
                when (intent.getStringExtra("mode")) {
                    UNLOCK -> LaunchedEffect(Unit) { unlocked(vault) }
                    SIGN_IN, PASSWORD -> LaunchedEffect(Unit) { signIn(vault) }
                    CREATE -> CreateForm(vault)
                    else -> LaunchedEffect(Unit) { finish() }
                }
            }
        }
    }

    private fun reply(fill: Intent.() -> Unit) { setResult(RESULT_OK, Intent().apply(fill)); finish() }

    private fun unlocked(vault: Vault) {
        val request = PendingIntentHandler.retrieveBeginGetCredentialRequest(intent) ?: return finish()
        reply { PendingIntentHandler.setBeginGetCredentialResponse(this, ProviderService.entries(this@PasskeyActivity, request, vault)) }
    }

    private fun signIn(vault: Vault) = try {
        val request = PendingIntentHandler.retrieveProviderGetCredentialRequest(intent) ?: throw WebAuthnError("The request is missing")
        val item = vault.active.find { it.id == intent.getStringExtra("item") } ?: throw WebAuthnError("That login is no longer here")
        val credential = if (intent.getStringExtra("mode") == PASSWORD) {
            if (item !in ProviderService.caller(this, request.callingAppInfo).matches(vault)) throw WebAuthnError("That login is for somewhere else")
            PasswordCredential(item.username, item.password)
        } else {
            val option = request.credentialOptions.filterIsInstance<GetPublicKeyCredentialOption>().first()
            val (_, key) = WebAuthn.candidates(option.requestJson, vault).first { it.second.credentialId == intent.getStringExtra("passkey") }
            PublicKeyCredential(WebAuthn.signIn(option.requestJson, key, ProviderService.origin(this, request.callingAppInfo), request.callingAppInfo.packageName, option.clientDataHash))
        }
        reply { PendingIntentHandler.setGetCredentialResponse(this, GetCredentialResponse(credential)) }
    } catch (e: Exception) {
        Session.say(e.message ?: "Couldn't sign in")
        reply { PendingIntentHandler.setGetCredentialException(this, GetCredentialUnknownException(e.message)) }
    }

    @androidx.compose.runtime.Composable
    private fun CreateForm(vault: Vault) {
        val request = PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent) ?: return finish()
        val passkey = request.callingRequest is CreatePublicKeyCredentialRequest
        val from = runCatching { ProviderService.origin(this, request.callingAppInfo) }.getOrNull()
        val label = from?.takeIf { it.startsWith("http") }?.let { SiteMatch.host(it) } ?: appLabel(this, request.callingAppInfo.packageName)
        Page(if (passkey) "Save passkey" else "Save login", ::cancel) {
            item { Text(if (passkey) "Create a passkey for $label? You'll sign in there with your fingerprint instead of a password." else "Save this login for $label?") }
            item { Button({ create(vault, request) }, Modifier.fillMaxWidth().height(52.dp)) { Text(if (passkey) "Create passkey" else "Save") } }
        }
    }

    private fun cancel() = reply { PendingIntentHandler.setCreateCredentialException(this, CreateCredentialCancellationException()) }

    private fun create(vault: Vault, request: androidx.credentials.provider.ProviderCreateCredentialRequest) {
        val now = System.currentTimeMillis()
        try {
            val caller = ProviderService.caller(this, request.callingAppInfo)
            val response: CreateCredentialResponse
            val item: Item
            when (val r = request.callingRequest) {
                is CreatePublicKeyCredentialRequest -> {
                    val made = WebAuthn.create(r.requestJson, ProviderService.origin(this, request.callingAppInfo), request.callingAppInfo.packageName, r.clientDataHash, vault.active.flatMap { it.passkeys }, now)
                    val site = "https://" + made.passkey.rpId
                    val home = SiteMatch.find(vault, site).find { it.username.equals(made.passkey.userName, true) } ?: Item(title = made.rpName, username = made.passkey.userName, sites = listOf(site))
                    // Making a passkey for the same account again replaces the old one, as the site does.
                    item = home.copy(passkeys = home.passkeys.filterNot { it.rpId == made.passkey.rpId && it.userHandle == made.passkey.userHandle } + made.passkey)
                    response = CreatePublicKeyCredentialResponse(made.responseJson)
                }
                is CreatePasswordRequest -> {
                    item = caller.link(existingLogin(vault, caller, r.id) ?: Item(title = appLabel(this, request.callingAppInfo.packageName))).copy(username = r.id, password = r.password)
                    response = CreatePasswordResponse()
                }
                else -> throw WebAuthnError("Latch can't save this kind of sign-in")
            }
            if (!Session.update { it.save(item, now) }) throw WebAuthnError("Couldn't save")
            reply { PendingIntentHandler.setCreateCredentialResponse(this, response) }
        } catch (e: AlreadyRegistered) {
            Session.say(e.message!!)
            reply { PendingIntentHandler.setCreateCredentialException(this, androidx.credentials.exceptions.publickeycredential.CreatePublicKeyCredentialDomException(androidx.credentials.exceptions.domerrors.InvalidStateError(), e.message)) }
        } catch (e: Exception) {
            Session.say(e.message ?: "Couldn't save")
            reply { PendingIntentHandler.setCreateCredentialException(this, CreateCredentialUnknownException(e.message)) }
        }
    }

    companion object {
        const val UNLOCK = "unlock"; const val SIGN_IN = "signIn"; const val PASSWORD = "password"; const val CREATE = "create"
        private val counter = AtomicInteger()

        /** Mutable because Android adds the full request to it. It names our own private activity. */
        fun open(context: Context, mode: String, item: String? = null, passkey: String? = null): PendingIntent = PendingIntent.getActivity(
            context, counter.incrementAndGet(), Intent(context, PasskeyActivity::class.java).putExtra("mode", mode).putExtra("item", item).putExtra("passkey", passkey),
            PendingIntent.FLAG_MUTABLE,
        )
    }
}

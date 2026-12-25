package latch.app.passkey

import android.content.Context
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.provider.*
import latch.app.Session
import latch.app.autofill.Caller
import latch.app.autofill.Callers
import latch.app.ui.name
import latch.core.AppLink
import latch.core.Vault
import latch.core.WebAuthn
import latch.core.WebAuthnError

/** Plugs Latch into Android's own sign-in sheet (Android 14 and newer). */
@RequiresApi(34)
class ProviderService : CredentialProviderService() {
    override fun onBeginGetCredentialRequest(request: BeginGetCredentialRequest, signal: CancellationSignal, callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>) {
        val vault = Session.vault
        callback.onResult(
            if (!Session.exists()) BeginGetCredentialResponse()
            else if (vault == null) BeginGetCredentialResponse(authenticationActions = listOf(AuthenticationAction("Unlock Latch", PasskeyActivity.open(this, PasskeyActivity.UNLOCK))))
            else entries(this, request, vault)
        )
    }

    override fun onBeginCreateCredentialRequest(request: BeginCreateCredentialRequest, signal: CancellationSignal, callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>) {
        if (!Session.exists() || (request !is BeginCreatePublicKeyCredentialRequest && request !is BeginCreatePasswordCredentialRequest))
            return callback.onError(CreateCredentialUnknownException("Nothing to save"))
        callback.onResult(BeginCreateCredentialResponse(listOf(CreateEntry("Latch", PasskeyActivity.open(this, PasskeyActivity.CREATE)))))
    }

    override fun onClearCredentialStateRequest(request: ProviderClearCredentialStateRequest, signal: CancellationSignal, callback: OutcomeReceiver<Void?, ClearCredentialException>) = callback.onResult(null)

    companion object {
        /** The logins and passkeys that fit a request. Each one opens [PasskeyActivity], which checks it all again. */
        fun entries(context: Context, request: BeginGetCredentialRequest, vault: Vault): BeginGetCredentialResponse {
            val caller = request.callingAppInfo?.let { runCatching { caller(context, it) }.getOrNull() }
            val list = request.beginGetCredentialOptions.flatMap { option ->
                when (option) {
                    is BeginGetPublicKeyCredentialOption -> try {
                        WebAuthn.candidates(option.requestJson, vault).map { (item, p) ->
                            PublicKeyCredentialEntry.Builder(context, p.userName.ifEmpty { item.name }, PasskeyActivity.open(context, PasskeyActivity.SIGN_IN, item.id, p.credentialId), option).setDisplayName(item.name).build()
                        }
                    } catch (e: WebAuthnError) { emptyList() }
                    is BeginGetPasswordOption -> caller?.matches(vault).orEmpty().filter { it.password.isNotEmpty() && (option.allowedUserIds.isEmpty() || it.username in option.allowedUserIds) }.map {
                        PasswordCredentialEntry.Builder(context, it.username.ifEmpty { it.name }, PasskeyActivity.open(context, PasskeyActivity.PASSWORD, it.id), option).setDisplayName(it.name).build()
                    }
                    else -> emptyList()
                }
            }
            return BeginGetCredentialResponse(credentialEntries = list)
        }

        /** Throws when an app claims to speak for a website without being a known browser. */
        fun caller(context: Context, info: CallingAppInfo): Caller {
            val origin = info.getOrigin(Callers.allowlist(context))
            val cert = Callers.certificate(info.signingInfo) ?: throw IllegalStateException("The app is not signed")
            return if (origin != null) Caller(origin, null) else Caller(null, AppLink(info.packageName, Callers.hex(cert)))
        }

        fun origin(context: Context, info: CallingAppInfo): String = info.getOrigin(Callers.allowlist(context))?.trimEnd('/')
            ?: ("android:apk-key-hash:" + WebAuthn.b64(Callers.certificate(info.signingInfo) ?: throw IllegalStateException("The app is not signed")))
    }
}

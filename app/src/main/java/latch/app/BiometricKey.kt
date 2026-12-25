package latch.app

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps a copy of the vault key wrapped by a key in the phone's secure hardware, which only works
 * after a fingerprint or face match and is destroyed when fingerprints are added.
 */
class BiometricKey(private val activity: Activity) {
    private val file = File(activity.filesDir, "unlock")
    private val keystore get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    val enabled get() = file.exists()

    val available: Boolean get() {
        val m = activity.getSystemService(BiometricManager::class.java) ?: return false
        val state = if (Build.VERSION.SDK_INT >= 30) m.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        else @Suppress("DEPRECATION") m.canAuthenticate()
        return state == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun disable() {
        file.delete()
        runCatching { keystore.deleteEntry(ALIAS) }
    }

    fun enable(vaultKey: ByteArray, done: (Boolean) -> Unit) {
        val cipher = try {
            cipher().apply { init(Cipher.ENCRYPT_MODE, newKey()) }
        } catch (e: GeneralSecurityException) { return done(false) }
        ask("Turn on fingerprint unlock", "Cancel", cipher, { done(false) }) {
            val sealed = it.doFinal(vaultKey)
            file.writeBytes(it.iv + sealed)
            done(true)
        }
    }

    /** [failed] gets a message to show, or null when the person simply chose the password. */
    fun unlock(done: (ByteArray) -> Unit, failed: (String?) -> Unit) {
        val saved = runCatching { file.readBytes() }.getOrNull()?.takeIf { it.size > 12 } ?: return failed(null)
        val cipher = try {
            val key = keystore.getKey(ALIAS, null) as SecretKey?
            cipher().apply { init(Cipher.DECRYPT_MODE, key ?: throw GeneralSecurityException(), GCMParameterSpec(128, saved, 0, 12)) }
        } catch (e: GeneralSecurityException) {
            disable()
            return failed("Your phone's fingerprints changed. Use your master password, then turn fingerprint unlock on again in Settings.")
        }
        ask("Unlock Latch", "Use password", cipher, failed) { done(it.doFinal(saved, 12, saved.size - 12)) }
    }

    private fun ask(title: String, cancel: String, cipher: Cipher, failed: (String?) -> Unit, ok: (Cipher) -> Unit) {
        val prompt = BiometricPrompt.Builder(activity).setTitle(title)
            .setNegativeButton(cancel, activity.mainExecutor) { _, _ -> failed(null) }
            .apply { if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG) }
            .build()
        prompt.authenticate(BiometricPrompt.CryptoObject(cipher), CancellationSignal(), activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    try { ok(result.cryptoObject!!.cipher!!) } catch (e: GeneralSecurityException) { failed("That didn't work. Use your master password.") }
                }
                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    val quiet = code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                    failed(if (quiet) null else message.toString())
                }
            })
    }

    private fun newKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256)
            .setUserAuthenticationRequired(true).setInvalidatedByBiometricEnrollment(true)
            .apply { if (Build.VERSION.SDK_INT >= 30) setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG) }
            .build())
        generateKey()
    }

    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")
    private companion object { const val ALIAS = "unlock" }
}

package latch.core

import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

class WebAuthnError(message: String) : Exception(message)
class AlreadyRegistered : Exception("A passkey for this account is already saved")

/** Creates passkeys and signs in with them (WebAuthn level 3, ES256, no attestation). */
object WebAuthn {
    class Created(val passkey: Passkey, val rpName: String, val responseJson: String)

    private const val PRESENT = 0x01
    private const val VERIFIED = 0x04
    private const val BACKED_UP = 0x08 or 0x10
    private const val HAS_KEY = 0x40

    /**
     * [origin] is the web origin when a trusted browser asks, otherwise android:apk-key-hash:....
     * A browser sends [clientDataHash] because it builds the client data itself.
     */
    fun create(requestJson: String, origin: String, packageName: String, clientDataHash: ByteArray?, existing: List<Passkey>, now: Long): Created {
        val request = obj(requestJson)
        val rp = request["rp"]!!.jsonObject
        val user = request["user"]!!.jsonObject
        val rpId = rp.text("id") ?: webHost(origin) ?: throw WebAuthnError("The site did not say who it is")
        checkOrigin(origin, rpId)
        val algorithms = request["pubKeyCredParams"]?.jsonArray.orEmpty().map { it.jsonObject["alg"]?.jsonPrimitive?.intOrNull }
        if (algorithms.isNotEmpty() && -7 !in algorithms) throw WebAuthnError("The site needs a kind of passkey Latch does not support")
        val excluded = ids(request["excludeCredentials"])
        if (existing.any { it.rpId == rpId && it.credentialId in excluded }) throw AlreadyRegistered()

        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val id = ByteArray(32).also(SecureRandom()::nextBytes)
        val authData = authData(rpId, PRESENT or VERIFIED or BACKED_UP or HAS_KEY) +
            ByteArray(16) + byteArrayOf(0, id.size.toByte()) + id + cose(pair.public as ECPublicKey)
        val clientData = clientData("webauthn.create", request, origin, packageName)
        val passkey = Passkey(
            b64(id), rpId, user.text("id") ?: throw WebAuthnError("The site did not name an account"),
            user.text("name").orEmpty().ifEmpty { user.text("displayName").orEmpty() }, b64(pair.private.encoded), now,
        )
        val response = buildJsonObject {
            put("id", b64(id)); put("rawId", b64(id)); put("type", "public-key")
            put("authenticatorAttachment", "platform")
            putJsonObject("response") {
                put("clientDataJSON", b64(clientData))
                put("attestationObject", b64(attestation(authData)))
                put("authenticatorData", b64(authData))
                put("publicKey", b64(pair.public.encoded))
                put("publicKeyAlgorithm", -7)
                putJsonArray("transports") { add("internal"); add("hybrid") }
            }
            putJsonObject("clientExtensionResults") { putJsonObject("credProps") { put("rk", true) } }
        }
        return Created(passkey, rp.text("name").orEmpty().ifEmpty { rpId }, response.toString())
    }

    /** Saved passkeys that could answer this request. */
    fun candidates(requestJson: String, vault: Vault): List<Pair<Item, Passkey>> {
        val request = obj(requestJson)
        val rpId = request.text("rpId") ?: return emptyList()
        val allowed = ids(request["allowCredentials"])
        return vault.active.flatMap { i -> i.passkeys.map { i to it } }
            .filter { (_, p) -> p.rpId == rpId && (allowed.isEmpty() || p.credentialId in allowed) }
    }

    fun signIn(requestJson: String, passkey: Passkey, origin: String, packageName: String, clientDataHash: ByteArray?): String {
        val request = obj(requestJson)
        val rpId = request.text("rpId") ?: webHost(origin)
        if (rpId != passkey.rpId) throw WebAuthnError("This passkey belongs to ${passkey.rpId}")
        checkOrigin(origin, passkey.rpId)
        val authData = authData(passkey.rpId, PRESENT or VERIFIED or BACKED_UP)
        val clientData = clientData("webauthn.get", request, origin, packageName)
        val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(unb64(passkey.privateKey)))
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(authData)
            update(clientDataHash ?: sha256(clientData))
            sign()
        }
        return buildJsonObject {
            put("id", passkey.credentialId); put("rawId", passkey.credentialId); put("type", "public-key")
            put("authenticatorAttachment", "platform")
            putJsonObject("response") {
                put("clientDataJSON", b64(clientData))
                put("authenticatorData", b64(authData))
                put("signature", b64(signature))
                put("userHandle", passkey.userHandle)
            }
            putJsonObject("clientExtensionResults") {}
        }.toString()
    }

    /** A website may only use passkeys for itself or a parent domain that it really belongs to. */
    private fun checkOrigin(origin: String, rpId: String) {
        if (origin.startsWith("android:")) return // the website checks the app's signature
        val host = webHost(origin)
        val local = host == "localhost"
        val inside = host == rpId || (host != null && host.endsWith(".$rpId") && SiteMatch.registrable(rpId) != null)
        if (!inside || !(origin.startsWith("https://") || local)) throw WebAuthnError("$origin may not use passkeys for $rpId")
    }

    private fun webHost(origin: String) = if (origin.startsWith("http")) SiteMatch.host(origin) else null

    private fun authData(rpId: String, flags: Int) = sha256(rpId.toByteArray()) + flags.toByte() + ByteArray(4)

    private fun clientData(type: String, request: JsonObject, origin: String, packageName: String) = buildJsonObject {
        put("type", type)
        put("challenge", request.text("challenge") ?: throw WebAuthnError("The request has no challenge"))
        put("origin", origin)
        put("crossOrigin", false)
        if (origin.startsWith("android:")) put("androidPackageName", packageName)
    }.toString().toByteArray()

    private fun cose(key: ECPublicKey): ByteArray = hex("a5010203262001215820") + fixed(key.w.affineX) + hex("225820") + fixed(key.w.affineY)

    /** CBOR for {"fmt": "none", "attStmt": {}, "authData": bytes}. */
    private fun attestation(authData: ByteArray) = ByteArrayOutputStream().apply {
        write(0xa3)
        write(0x63); write("fmt".toByteArray()); write(0x64); write("none".toByteArray())
        write(0x67); write("attStmt".toByteArray()); write(0xa0)
        write(0x68); write("authData".toByteArray())
        if (authData.size < 256) { write(0x58); write(authData.size) } else { write(0x59); write(authData.size shr 8); write(authData.size and 0xff) }
        write(authData)
    }.toByteArray()

    private fun fixed(n: BigInteger): ByteArray {
        val raw = n.toByteArray()
        return if (raw.size >= 32) raw.copyOfRange(raw.size - 32, raw.size) else ByteArray(32 - raw.size) + raw
    }

    private fun ids(list: JsonElement?) = (list as? JsonArray).orEmpty().mapNotNull { it.jsonObject.text("id")?.trimEnd('=') }.toSet()
    private fun obj(json: String) = try { Json.parseToJsonElement(json).jsonObject } catch (e: IllegalArgumentException) { throw WebAuthnError("The request could not be read") }
    private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
    fun b64(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    fun unb64(s: String): ByteArray = Base64.getUrlDecoder().decode(s.trimEnd('='))
}

package latch.core

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger
import java.security.*
import java.security.interfaces.ECPublicKey
import java.security.spec.*

class WebAuthnTest {
    private fun createReq(alg: Int = -7, exclude: String = "", rp: String = "example.com") =
        """{"rp":{"id":"$rp","name":"Example"},"user":{"id":"dXNlcg","name":"me@x","displayName":"Me"},"challenge":"Y2hhbGw","pubKeyCredParams":[{"type":"public-key","alg":$alg}],"excludeCredentials":[$exclude]}"""
    private fun getReq(allow: String = "", rp: String = "example.com") = """{"rpId":"$rp","challenge":"Z2V0","allowCredentials":[$allow]}"""
    private fun make(req: String = createReq(), origin: String = "https://login.example.com", existing: List<Passkey> = emptyList()) =
        WebAuthn.create(req, origin, "pkg", null, existing, 1)
    private fun part(json: String, name: String) = WebAuthn.unb64(Json.parseToJsonElement(json).jsonObject["response"]!!.jsonObject[name]!!.jsonPrimitive.content)
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)

    @Test fun signInVerifiesAgainstAttestedKey() = repeat(20) {
        val made = make()
        val att = part(made.responseJson, "attestationObject")
        val auth = part(made.responseJson, "authenticatorData")
        assertEquals("a363666d74646e6f6e656761747453746d74a068617574684461746158", att.copyOf(29).joinToString("") { "%02x".format(it) })
        assertEquals(auth.size, att[29].toInt() and 0xff); assertArrayEquals(auth, att.copyOfRange(30, att.size))
        assertArrayEquals(sha("example.com".toByteArray()), auth.copyOf(32)); assertEquals(0x5d, auth[32].toInt())
        assertEquals(made.passkey.credentialId, WebAuthn.b64(auth.copyOfRange(55, 87)))
        // Rebuild the public key from the CBOR, as a website would.
        val cose = auth.copyOfRange(87, auth.size); assertEquals(77, cose.size)
        val kf = KeyFactory.getInstance("EC")
        val params = (kf.generatePublic(X509EncodedKeySpec(part(made.responseJson, "publicKey"))) as ECPublicKey).params
        val key = kf.generatePublic(ECPublicKeySpec(ECPoint(BigInteger(1, cose.copyOfRange(10, 42)), BigInteger(1, cose.copyOfRange(45, 77))), params))

        val got = WebAuthn.signIn(getReq(), made.passkey, "https://example.com", "pkg", null)
        val ad = part(got, "authenticatorData"); assertEquals(0x1d, ad[32].toInt()); assertEquals(37, ad.size)
        val cd = part(got, "clientDataJSON")
        assertEquals("""{"type":"webauthn.get","challenge":"Z2V0","origin":"https://example.com","crossOrigin":false}""", String(cd))
        assertTrue(verify(key, ad + sha(cd), part(got, "signature"))); assertEquals("user", String(part(got, "userHandle")))
        val hash = ByteArray(32) { 7 }
        assertTrue(verify(key, ad + hash, part(WebAuthn.signIn(getReq(), made.passkey, "https://example.com", "pkg", hash), "signature")))
    }

    private fun verify(k: PublicKey, data: ByteArray, sig: ByteArray) = Signature.getInstance("SHA256withECDSA").run { initVerify(k); update(data); verify(sig) }

    @Test fun refusals() {
        assertThrows(WebAuthnError::class.java) { make(createReq(alg = -257)) }
        val p = make().passkey
        assertThrows(AlreadyRegistered::class.java) { make(createReq(exclude = """{"id":"${p.credentialId}","type":"public-key"}"""), existing = listOf(p)) }
        for (o in listOf("https://evil.com", "https://notexample.com", "https://example.com.evil.com", "http://example.com")) {
            assertThrows(o, WebAuthnError::class.java) { make(origin = o) }
            assertThrows(o, WebAuthnError::class.java) { WebAuthn.signIn(getReq(), p, o, "pkg", null) }
        }
        assertThrows(WebAuthnError::class.java) { make(createReq(rp = "co.uk"), "https://a.co.uk") }
        assertThrows(WebAuthnError::class.java) { WebAuthn.signIn(getReq(rp = "other.com"), p, "https://other.com", "pkg", null) }
        assertThrows(WebAuthnError::class.java) { make("nonsense") }
        assertTrue(String(part(make(origin = "android:apk-key-hash:abc").responseJson, "clientDataJSON")).contains("\"androidPackageName\":\"pkg\""))
    }

    @Test fun candidates() {
        val p = make().passkey
        val v = Vault(listOf(Item("1", passkeys = listOf(p)), Item("2", passkeys = listOf(p.copy(rpId = "other.com")))))
        assertEquals(listOf("1"), WebAuthn.candidates(getReq(), v).map { it.first.id })
        assertTrue(WebAuthn.candidates(getReq("""{"id":"AAAA","type":"public-key"}"""), v).isEmpty())
        assertEquals(1, WebAuthn.candidates(getReq("""{"id":"${p.credentialId}","type":"public-key"}"""), v).size)
    }
}

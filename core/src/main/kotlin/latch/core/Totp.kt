package latch.core

import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Time-based one-time codes (RFC 6238). */
class Totp(private val secret: ByteArray, val algorithm: String = "SHA1", val digits: Int = 6, val period: Int = 30) {
    fun code(epochSeconds: Long): String {
        val mac = Mac.getInstance("Hmac$algorithm").apply { init(SecretKeySpec(secret, "RAW")) }
        val hash = mac.doFinal(ByteBuffer.allocate(8).putLong(epochSeconds / period).array())
        val at = hash.last().toInt() and 0xf
        val number = ByteBuffer.wrap(hash, at, 4).int and 0x7fffffff
        var mod = 1
        repeat(digits) { mod *= 10 }
        return (number % mod).toString().padStart(digits, '0')
    }

    fun secondsLeft(epochSeconds: Long) = period - (epochSeconds % period).toInt()

    companion object {
        /** Accepts an otpauth:// link or a bare setup key. Returns null when it is neither. */
        fun parse(text: String): Totp? {
            val t = text.trim()
            if (!t.startsWith("otpauth://", true)) return base32(t)?.let { Totp(it) }
            if (!t.startsWith("otpauth://totp/", true)) return null
            val q = query(t)
            val secret = base32(q["secret"] ?: return null) ?: return null
            val algorithm = (q["algorithm"] ?: "SHA1").uppercase().replace("-", "")
            val digits = (q["digits"] ?: "6").toIntOrNull() ?: return null
            val period = (q["period"] ?: "30").toIntOrNull() ?: return null
            if (algorithm !in setOf("SHA1", "SHA256", "SHA512") || digits !in 6..8 || period !in 1..3600) return null
            return Totp(secret, algorithm, digits, period)
        }

        /** The service and account named in an otpauth:// link. */
        fun label(uri: String): Pair<String, String> {
            val path = decode(uri.substringAfter("otpauth://totp/", "").substringBefore('?'))
            val issuer = query(uri)["issuer"] ?: path.substringBefore(':', "")
            return issuer.trim() to path.substringAfter(':').trim()
        }

        private fun query(uri: String) = uri.substringAfter('?', "").split('&').filter { '=' in it }
            .associate { it.substringBefore('=').lowercase() to decode(it.substringAfter('=')) }

        private fun decode(s: String) = try { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (e: IllegalArgumentException) { s }

        private fun base32(text: String): ByteArray? {
            val clean = text.uppercase().filter { it != ' ' && it != '-' && it != '=' }
            if (clean.length < 8) return null
            val out = ByteArrayOutputStream()
            var buffer = 0
            var bits = 0
            for (c in clean) {
                val v = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c)
                if (v < 0) return null
                buffer = (buffer shl 5 or v) and 0xfff
                bits += 5
                if (bits >= 8) { bits -= 8; out.write(buffer shr bits and 0xff) }
            }
            return out.toByteArray()
        }
    }
}

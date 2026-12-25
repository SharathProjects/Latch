package latch.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.BarcodeFormat
import latch.core.*
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

private const val MAX_FILE = 32 * 1024 * 1024

fun readDocument(context: Context, uri: Uri): ByteArray? = try {
    context.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MAX_FILE) }
} catch (e: IOException) { unreadable() } catch (e: SecurityException) { unreadable() }

private fun unreadable(): ByteArray? { Session.say("Couldn't read that file."); return null }

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        out.write(buffer, 0, n)
        if (out.size() > max) throw IOException("Too large")
    }
}

fun writeDocument(context: Context, uri: Uri, bytes: ByteArray): Boolean = try {
    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }; true
} catch (e: IOException) { Session.say("Couldn't write that file."); false } catch (e: SecurityException) { Session.say("Couldn't write that file."); false }

/** One login, sealed with its own passphrase in the same format as a backup. */
object Share {
    private const val QR = "LATCH1:"

    /** History and passkeys stay behind: the other person needs the login, not its past or your passkeys. */
    fun seal(item: Item, passphrase: String, rounds: Int = VaultCrypto.ROUNDS): ByteArray {
        val copy = item.copy(id = UUID.randomUUID().toString(), history = emptyList(), passkeys = emptyList(), apps = emptyList())
        return VaultCrypto.seal(VaultCrypto.create(passphrase.toCharArray(), Vault(listOf(copy)), rounds))
    }

    fun toQr(sealed: ByteArray) = QR + WebAuthn.b64(sealed)
    fun fromQr(text: String) = if (text.startsWith(QR)) runCatching { WebAuthn.unb64(text.removePrefix(QR)) }.getOrNull() else null

    fun send(context: Context, sealed: ByteArray) {
        val file = File(context.cacheDir, "shared/login.latch").apply { parentFile!!.mkdirs(); writeBytes(sealed) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val intent = Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Send login"))
    }
}

object Qr {
    /** Null when the text is too long for one code. */
    fun image(text: String): Bitmap? = try {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 3, EncodeHintType.CHARACTER_SET to "UTF-8"))
        Bitmap.createBitmap(IntArray(m.width * m.height) { if (m[it % m.width, it / m.width]) 0xFF000000.toInt() else -1 }, m.width, m.height, Bitmap.Config.ARGB_8888)
    } catch (e: com.google.zxing.WriterException) { null }

    fun read(source: LuminanceSource): String? = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
    } catch (e: ReaderException) { null }
}

/** Asks Have I Been Pwned about each password by the first 5 characters of its hash. Call off the main thread. */
fun findLeaked(vault: Vault): Set<String> = vault.active.filter { it.password.isNotEmpty() }.groupBy { it.password }.flatMap { (password, items) ->
    val c = URL("https://api.pwnedpasswords.com/range/" + LeakCheck.prefix(password)).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 10_000; c.readTimeout = 10_000
        c.setRequestProperty("Add-Padding", "true")
        if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
        if (LeakCheck.countIn(c.inputStream.bufferedReader().readText(), password) > 0) items.map { it.id } else emptyList()
    } finally { c.disconnect() }
}.toSet()

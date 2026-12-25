package latch.core

import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class WrongPassword : Exception("Wrong password")
class DamagedVault(message: String = "This file is damaged or is not a Latch file") : Exception(message)

/** An unlocked vault: its contents, its key, and the header that lets the password open it again. */
class Opened internal constructor(val vault: Vault, val key: ByteArray, internal val header: ByteArray) {
    fun with(vault: Vault) = Opened(vault, key, header)
}

/**
 * File layout: "LTCH" | version 1 | rounds (4) | salt (16) | nonce (12) | wrapped key (48) || nonce (12) | sealed JSON.
 * A random key seals the contents; the password only wraps that key. Everything before || is
 * authenticated along with the contents.
 */
object VaultCrypto {
    const val ROUNDS = 600_000
    private val MAGIC = "LTCH".toByteArray() + 1
    private const val SALT = 16
    private const val NONCE = 12
    private const val WRAPPED = 48
    private val WRAP_START = MAGIC.size + 4 + SALT
    private val HEADER = WRAP_START + NONCE + WRAPPED
    private const val MAX_ROUNDS = 5_000_000
    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()

    fun isVault(bytes: ByteArray) = bytes.size > HEADER + NONCE && bytes.copyOf(MAGIC.size).contentEquals(MAGIC)

    fun create(password: CharArray, vault: Vault, rounds: Int = ROUNDS): Opened {
        val key = bytes(32)
        return Opened(vault, key, header(password, key, rounds))
    }

    fun changePassword(opened: Opened, password: CharArray, rounds: Int = ROUNDS) =
        Opened(opened.vault, opened.key, header(password, opened.key, rounds))

    fun open(file: ByteArray, password: CharArray): Opened {
        if (!isVault(file)) throw DamagedVault()
        val rounds = ByteBuffer.wrap(file, MAGIC.size, 4).int
        if (rounds !in 1..MAX_ROUNDS) throw DamagedVault()
        val salt = file.copyOfRange(MAGIC.size + 4, WRAP_START)
        val key = try {
            decrypt(derive(password, salt, rounds), file.copyOfRange(WRAP_START, HEADER), file.copyOf(WRAP_START))
        } catch (e: GeneralSecurityException) {
            throw WrongPassword()
        }
        return openWithKey(file, key)
    }

    fun openWithKey(file: ByteArray, key: ByteArray): Opened {
        if (!isVault(file)) throw DamagedVault()
        val header = file.copyOf(HEADER)
        val text = try {
            decrypt(key, file.copyOfRange(HEADER, file.size), header)
        } catch (e: GeneralSecurityException) {
            throw DamagedVault()
        }
        return Opened(json.decodeFromString<Vault>(text.decodeToString()), key, header)
    }

    fun seal(opened: Opened): ByteArray =
        opened.header + encrypt(opened.key, json.encodeToString(Vault.serializer(), opened.vault).toByteArray(), opened.header)

    private fun header(password: CharArray, key: ByteArray, rounds: Int): ByteArray {
        val salt = bytes(SALT)
        val start = MAGIC + ByteBuffer.allocate(4).putInt(rounds).array() + salt
        return start + encrypt(derive(password, salt, rounds), key, start)
    }

    private fun derive(password: CharArray, salt: ByteArray, rounds: Int): ByteArray {
        // The same letters can be typed as different code points on different keyboards.
        val normal = Normalizer.normalize(String(password), Normalizer.Form.NFKC).toCharArray()
        val spec = PBEKeySpec(normal, salt, rounds, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            normal.fill('\u0000')
        }
    }

    private fun encrypt(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
        val nonce = bytes(NONCE)
        return nonce + cipher(Cipher.ENCRYPT_MODE, key, nonce, aad).doFinal(plain)
    }

    private fun decrypt(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray =
        cipher(Cipher.DECRYPT_MODE, key, sealed.copyOf(NONCE), aad).doFinal(sealed, NONCE, sealed.size - NONCE)

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray) =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(aad)
        }

    private fun bytes(n: Int) = ByteArray(n).also(random::nextBytes)
}

/** Saves so that a crash or a full disk leaves the previous vault untouched. */
class VaultStore(private val file: File) {
    fun exists() = file.exists()
    fun read(): ByteArray = file.readBytes()

    fun write(bytes: ByteArray) {
        val temp = File(file.path + ".new")
        FileOutputStream(temp).use { it.write(bytes); it.fd.sync() }
        Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }
}

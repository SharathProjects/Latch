package latch.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VaultTest {
    private val pw = "correct horse".toCharArray()
    private val vault = Vault(listOf(Item(id = "1", title = "Mail", username = "me", password = "s3cret-marker")))
    private fun sealed(rounds: Int = 1000) = VaultCrypto.seal(VaultCrypto.create(pw, vault, rounds))

    @Test fun roundTripAtFullStrength() = assertEquals(vault, VaultCrypto.open(sealed(VaultCrypto.ROUNDS), pw).vault)

    @Test fun wrongPassword() { assertThrows(WrongPassword::class.java) { VaultCrypto.open(sealed(), "correct horsf".toCharArray()) } }

    @Test fun everyByteIsProtected() {
        val opened = VaultCrypto.create(pw, vault, 1)
        val good = VaultCrypto.seal(opened)
        for (i in good.indices) {
            val bad = good.clone().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertThrows("byte $i", DamagedVault::class.java) { VaultCrypto.openWithKey(bad, opened.key) }
        }
    }

    @Test fun shortOrForeignFiles() {
        for (n in listOf(0, 3, 50, 90, 101)) assertThrows(DamagedVault::class.java) { VaultCrypto.open(sealed().copyOf(n), pw) }
        assertThrows(DamagedVault::class.java) { VaultCrypto.open(ByteArray(500), pw) }
    }

    @Test fun nothingReadableAndNeverTheSameTwice() {
        val o = VaultCrypto.create(pw, vault, 1000)
        assertFalse(String(VaultCrypto.seal(o), Charsets.ISO_8859_1).contains("marker"))
        assertFalse(VaultCrypto.seal(o).contentEquals(VaultCrypto.seal(o)))
    }

    @Test fun passwordChange() {
        val changed = VaultCrypto.seal(VaultCrypto.changePassword(VaultCrypto.open(sealed(), pw), "new".toCharArray(), 1000))
        assertEquals(vault, VaultCrypto.open(changed, "new".toCharArray()).vault)
        assertThrows(WrongPassword::class.java) { VaultCrypto.open(changed, pw) }
    }

    @Test fun samePasswordTypedDifferently() {
        val f = VaultCrypto.seal(VaultCrypto.create("caf\u00e9".toCharArray(), vault, 1000))
        assertEquals(vault, VaultCrypto.open(f, "cafe\u0301".toCharArray()).vault)
    }

    @Test fun interruptedSaveKeepsOldVault() {
        val dir = Files.createTempDirectory("v").toFile()
        val file = File(dir, "vault")
        val store = VaultStore(file)
        store.write(sealed())
        File(dir, "vault.new").writeBytes(ByteArray(10)) // a crash part-way through the next save
        assertEquals(vault, VaultCrypto.open(store.read(), pw).vault)
        store.write(sealed()); assertEquals(listOf("vault"), dir.list()!!.toList())
        File(dir, "vault.new").mkdir() // the disk refuses the write
        assertThrows(java.io.IOException::class.java) { store.write(ByteArray(5)) }
        assertEquals(vault, VaultCrypto.open(store.read(), pw).vault)
    }

    @Test fun historyDeleteRestorePurge() {
        var v = vault.save(vault.items[0].copy(password = "next"), 100)
        assertEquals(listOf(OldPassword("s3cret-marker", 100)), v.items[0].history)
        v = v.save(v.items[0].copy(notes = "x"), 200)
        assertEquals(1, v.items[0].history.size)
        v = v.delete("1", 1000)
        assertTrue(v.active.isEmpty() && v.search("").isEmpty())
        assertEquals(1, v.purge(1000 + Vault.KEEP_DELETED_MS - 1).deleted.size)
        assertEquals(0, v.purge(1000 + Vault.KEEP_DELETED_MS).items.size)
        assertEquals(1, v.restore("1", 5).active.size)
    }

    @Test fun mergeKeepsNewer() {
        val a = Vault(listOf(Item("1", "old", modifiedAt = 1), Item("2", "mine", modifiedAt = 9)))
        val b = Vault(listOf(Item("1", "new", modifiedAt = 5), Item("2", "theirs", modifiedAt = 3), Item("3", "extra")))
        assertEquals(listOf("new", "mine", "extra"), a.merge(b).items.map { it.title })
    }
}

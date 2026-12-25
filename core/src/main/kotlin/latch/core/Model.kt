package latch.core

import kotlinx.serialization.Serializable
import java.util.UUID

/** An Android app a login belongs to. The certificate stops a look-alike app reusing the name. */
@Serializable
data class AppLink(val packageName: String, val certSha256: String)

@Serializable
data class OldPassword(val password: String, val replacedAt: Long)

@Serializable
data class Passkey(
    val credentialId: String,
    val rpId: String,
    val userHandle: String,
    val userName: String,
    val privateKey: String,
    val createdAt: Long,
)

@Serializable
data class Item(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val username: String = "",
    val password: String = "",
    val sites: List<String> = emptyList(),
    val apps: List<AppLink> = emptyList(),
    val notes: String = "",
    val totp: String = "",
    val history: List<OldPassword> = emptyList(),
    val passkeys: List<Passkey> = emptyList(),
    val modifiedAt: Long = 0,
    val deletedAt: Long? = null,
)

@Serializable
data class WifiNetwork(
    val id: String = UUID.randomUUID().toString(),
    val ssid: String,
    val password: String = "",
    val security: String = "WPA",
    val hidden: Boolean = false,
)

@Serializable
data class Vault(
    val items: List<Item> = emptyList(),
    val wifi: List<WifiNetwork> = emptyList(),
    val leakCheck: Boolean = false,
) {
    val active get() = items.filter { it.deletedAt == null }
    val deleted get() = items.filter { it.deletedAt != null }

    fun find(id: String) = items.find { it.id == id }

    /** Adds or replaces an item. A replaced password moves into its history. */
    fun save(item: Item, now: Long): Vault {
        val old = find(item.id) ?: return copy(items = items + item.copy(modifiedAt = now))
        val history = if (old.password.isNotEmpty() && old.password != item.password)
            listOf(OldPassword(old.password, now)) + old.history else old.history
        return replace(item.copy(history = history, modifiedAt = now))
    }

    fun delete(id: String, now: Long) = edit(id) { it.copy(deletedAt = now) }
    fun restore(id: String, now: Long) = edit(id) { it.copy(deletedAt = null, modifiedAt = now) }
    fun erase(id: String) = copy(items = items.filter { it.id != id })
    fun purge(now: Long) = copy(items = items.filter { it.deletedAt == null || now - it.deletedAt < KEEP_DELETED_MS })

    fun search(query: String): List<Item> {
        val q = query.trim()
        return active.filter { i ->
            q.isEmpty() || i.title.contains(q, true) || i.username.contains(q, true) ||
                i.notes.contains(q, true) || i.sites.any { it.contains(q, true) }
        }.sortedBy { it.title.lowercase() }
    }

    /** Brings in another vault's contents. For the same item, the newer edit wins. */
    fun merge(other: Vault): Vault {
        val byId = items.associateByTo(LinkedHashMap()) { it.id }
        for (i in other.items) {
            val mine = byId[i.id]
            if (mine == null || maxOf(i.modifiedAt, i.deletedAt ?: 0) > maxOf(mine.modifiedAt, mine.deletedAt ?: 0)) byId[i.id] = i
        }
        val known = wifi.map { it.ssid to it.password }.toSet()
        return copy(items = byId.values.toList(), wifi = wifi + other.wifi.filter { (it.ssid to it.password) !in known })
    }

    private fun edit(id: String, f: (Item) -> Item) = copy(items = items.map { if (it.id == id) f(it) else it })
    private fun replace(item: Item) = edit(item.id) { item }

    companion object { const val KEEP_DELETED_MS = 30L * 24 * 60 * 60 * 1000 }
}

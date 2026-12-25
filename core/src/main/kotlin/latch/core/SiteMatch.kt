package latch.core

import java.net.IDN

/** Decides whether a saved site and the page asking are the same website. */
object SiteMatch {
    private val rules: Set<String> by lazy {
        SiteMatch::class.java.getResourceAsStream("/latch/suffixes.txt")!!.bufferedReader().useLines { lines ->
            lines.mapNotNullTo(HashSet(16_000)) { rule ->
                val mark = rule.takeWhile { it == '!' || it == '*' || it == '.' }
                ascii(rule.drop(mark.length))?.let { mark + it }
            }
        }
    }

    fun host(site: String): String? {
        val host = site.trim().substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').let { if (it.startsWith("[")) it.substringBefore(']') + "]" else it.substringBefore(':') }
            .trimEnd('.')
        return if (host.startsWith("[")) host.lowercase() else ascii(host)?.takeIf { it.isNotEmpty() }
    }

    /** "accounts.example.co.in" gives "example.co.in". Null for bare suffixes and addresses. */
    fun registrable(host: String): String? {
        if (host.startsWith("[") || host.all { it.isDigit() || it == '.' }) return null
        val labels = host.split('.')
        if (labels.size < 2 || labels.any { it.isEmpty() }) return null
        var suffix = 1
        for (i in labels.indices) {
            val name = labels.drop(i).joinToString(".")
            if ("!$name" in rules) { suffix = labels.size - i - 1; break }
            if (name in rules || (i + 1 < labels.size && "*." + labels.drop(i + 1).joinToString(".") in rules)) { suffix = labels.size - i; break }
        }
        return if (labels.size > suffix) labels.takeLast(suffix + 1).joinToString(".") else null
    }

    fun matches(saved: String, requested: String): Boolean {
        // An unencrypted page only gets a login that was saved for an unencrypted page.
        if (requested.startsWith("http://", true) && !saved.startsWith("http://", true)) return false
        val a = host(saved) ?: return false
        val b = host(requested) ?: return false
        return a == b || registrable(a).let { it != null && it == registrable(b) }
    }

    fun find(vault: Vault, requested: String) = vault.active.filter { i -> i.sites.any { matches(it, requested) } }
    fun find(vault: Vault, app: AppLink) = vault.active.filter { app in it.apps }

    private fun ascii(host: String) = try { IDN.toASCII(host, IDN.ALLOW_UNASSIGNED).lowercase() } catch (e: IllegalArgumentException) { null }
}

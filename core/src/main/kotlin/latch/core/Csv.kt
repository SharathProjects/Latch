package latch.core

class CsvImport(val items: List<Item>, val skipped: Int)

/** Reads exports from Chrome, Google, Apple Passwords, Bitwarden and similar; writes Apple's columns. */
object Csv {
    private val COLUMNS = mapOf(
        "title" to setOf("title", "name", "account"),
        "url" to setOf("url", "login_uri", "website", "urls", "uri"),
        "username" to setOf("username", "login_username", "login", "user", "email"),
        "password" to setOf("password", "login_password"),
        "notes" to setOf("notes", "note", "extra", "comments"),
        "totp" to setOf("otpauth", "login_totp", "totp", "otp", "otpsecret"),
    )

    /** Returns null when the file has no password column. */
    fun import(text: String, now: Long): CsvImport? {
        val rows = parse(text.removePrefix("\uFEFF"))
        val head = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return null
        val at = COLUMNS.mapValues { (_, names) -> head.indexOfFirst { it in names } }
        if (at.getValue("password") < 0) return null
        var skipped = 0
        val items = rows.drop(1).mapNotNull { row ->
            fun cell(name: String) = row.getOrNull(at.getValue(name)).orEmpty()
            val url = cell("url").trim()
            val item = Item(
                title = cell("title").ifBlank { SiteMatch.host(url).orEmpty() },
                username = cell("username"),
                password = cell("password"),
                sites = if (url.isEmpty() || url.startsWith("android://")) emptyList() else url.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                notes = cell("notes"),
                totp = cell("totp").takeIf { Totp.parse(it) != null }.orEmpty(),
                modifiedAt = now,
            )
            if (item.password.isEmpty() && item.totp.isEmpty() && item.username.isEmpty()) { skipped++; null } else item
        }
        return CsvImport(items, skipped)
    }

    fun export(vault: Vault): String = buildString {
        append("Title,URL,Username,Password,Notes,OTPAuth\r\n")
        for (i in vault.active) {
            val otp = if (i.totp.isEmpty() || i.totp.startsWith("otpauth:")) i.totp else "otpauth://totp/?secret=" + i.totp.filter { it.isLetterOrDigit() }
            listOf(i.title, i.sites.joinToString(","), i.username, i.password, i.notes, otp)
                .joinTo(this, ",", postfix = "\r\n") { '"' + it.replace("\"", "\"\"") + '"' }
        }
    }

    internal fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { row += cell.toString(); cell.clear() }
        fun endRow() { endCell(); if (row.size > 1 || row[0].isNotEmpty()) rows += row; row = mutableListOf() }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> cell.append(c)
                c == '"' && cell.isEmpty() -> quoted = true
                c == ',' -> endCell()
                c == '\n' -> endRow()
                c == '\r' -> if (text.getOrNull(i + 1) != '\n') endRow()
                else -> cell.append(c)
            }
            i++
        }
        endRow()
        return rows
    }
}

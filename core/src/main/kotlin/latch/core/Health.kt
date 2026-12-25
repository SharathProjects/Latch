package latch.core

import java.security.MessageDigest
import kotlin.math.ln

enum class Problem { LEAKED, REUSED, WEAK }

object Health {
    private val COMMON = ("password passw0rd admin welcome letmein login master qwerty qwertyuiop asdfgh asdfghjkl zxcvbn zxcvbnm " +
        "iloveyou monkey dragon football baseball cricket sunshine princess shadow superman batman trustno abc abcdef " +
        "abcdefgh abcd changeme secret hello freedom whatever starwars computer michael jordan india krishna ganesh " +
        "qazwsx qweasd test guest root default access flower lovely jesus ninja mustang charlie donald")
        .split(' ').sortedByDescending { it.length }
    private val RUNS = listOf("abcdefghijklmnopqrstuvwxyz", "01234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm")
        .flatMap { listOf(it, it.reversed()) }

    private val LEET = mapOf('0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't', '@' to 'a', '$' to 's')

    fun isWeak(password: String) = password.isNotEmpty() && bits(password) < 45

    /** Rough guessing cost: words, runs and repeats count as a single choice, not as many letters. */
    internal fun bits(password: String): Double {
        var p = password.lowercase().map { LEET[it] ?: it }.joinToString("")
        var bits = 0.0
        for (w in COMMON) if (w in p) { p = p.replaceFirst(w, ""); bits += 8 }
        val raw = if (p.length == password.length) password else p
        var pool = 0
        if (raw.any { it.isLowerCase() }) pool += 26
        if (raw.any { it.isUpperCase() }) pool += 26
        if (raw.any { it.isDigit() }) pool += 10
        if (raw.any { !it.isLetterOrDigit() }) pool += 20
        val low = raw.lowercase()
        var fresh = 0
        for (i in low.indices) {
            val follows = i > 0 && (low[i] == low[i - 1] || RUNS.any { it.contains(low.substring(i - 1, i + 1)) })
            if (!follows) fresh++
        }
        return bits + fresh * ln(pool.coerceAtLeast(2).toDouble()) / ln(2.0) + (low.length - fresh)
    }

    /** Problems for each active login that has any. [leaked] holds ids found by the leak check. */
    fun review(vault: Vault, leaked: Set<String> = emptySet()): Map<String, Set<Problem>> {
        val withPassword = vault.active.filter { it.password.isNotEmpty() }
        val counts = withPassword.groupingBy { it.password }.eachCount()
        return withPassword.associate { i ->
            i.id to buildSet {
                if (i.id in leaked) add(Problem.LEAKED)
                if (counts.getValue(i.password) > 1) add(Problem.REUSED)
                if (isWeak(i.password)) add(Problem.WEAK)
            }
        }.filterValues { it.isNotEmpty() }
    }
}

/** Have I Been Pwned range lookup: the service only ever sees [prefix]. */
object LeakCheck {
    private fun hash(password: String) = MessageDigest.getInstance("SHA-1").digest(password.toByteArray())
        .joinToString("") { "%02X".format(it) }

    fun prefix(password: String) = hash(password).take(5)

    fun countIn(response: String, password: String): Int {
        val rest = hash(password).drop(5)
        return response.lineSequence().firstOrNull { it.startsWith("$rest:", true) }?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
    }
}

package latch.core

import java.security.SecureRandom

object Generator {
    private val random = SecureRandom()
    private const val LOWER = "abcdefghijkmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val DIGITS = "23456789"
    private const val SYMBOLS = "!@#$%&*-_+=?."

    fun generate(length: Int = 20, digits: Boolean = true, symbols: Boolean = true): String {
        val sets = listOfNotNull(LOWER, UPPER, DIGITS.takeIf { digits }, SYMBOLS.takeIf { symbols })
        require(length >= sets.size)
        val all = sets.joinToString("")
        // Drawing until every kind appears keeps all allowed passwords equally likely.
        while (true) {
            val p = pick(all, length)
            if (sets.all { set -> p.any { it in set } }) return p
        }
    }

    /** Easy to read out or retype, for sharing: about 78 bits. */
    fun passphrase() = List(4) { pick("abcdefghjkmnpqrstuvwxyz23456789", 4) }.joinToString("-")

    private fun pick(from: String, n: Int) = String(CharArray(n) { from[random.nextInt(from.length)] })
}

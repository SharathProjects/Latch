package latch.core

/** The WIFI: text that phones put in Wi-Fi QR codes. */
object WifiQr {
    fun parse(text: String): WifiNetwork? {
        if (!text.startsWith("WIFI:", true)) return null
        val fields = HashMap<String, String>()
        val part = StringBuilder()
        var key: String? = null
        var i = 5
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' && i + 1 < text.length -> part.append(text[++i])
                c == ':' && key == null -> { key = part.toString().uppercase(); part.clear() }
                c == ';' -> { key?.let { fields[it] = part.toString() }; key = null; part.clear() }
                else -> part.append(c)
            }
            i++
        }
        val ssid = fields["S"]?.takeIf { it.isNotEmpty() } ?: return null
        return WifiNetwork(ssid = ssid, password = fields["P"].orEmpty(), security = fields["T"]?.ifEmpty { null } ?: "nopass", hidden = fields["H"].equals("true", true))
    }

    fun format(w: WifiNetwork) = "WIFI:T:${w.security};S:${esc(w.ssid)};" +
        (if (w.password.isEmpty()) "" else "P:${esc(w.password)};") + (if (w.hidden) "H:true;" else "") + ";"

    private fun esc(s: String) = s.replace(Regex("""([\\;,:"])"""), """\\$1""")
}

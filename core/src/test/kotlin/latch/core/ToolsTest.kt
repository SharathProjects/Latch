package latch.core

import org.junit.Assert.*
import org.junit.Test

class ToolsTest {
    @Test fun rfc6238() {
        val seed = "1234567890".repeat(7)
        val expect = mapOf(
            "SHA1" to (20 to listOf("94287082", "07081804", "14050471", "89005924", "69279037", "65353130")),
            "SHA256" to (32 to listOf("46119246", "68084774", "67062674", "91819424", "90698825", "77737706")),
            "SHA512" to (64 to listOf("90693936", "25091201", "99943326", "93441116", "38618901", "47863826")),
        )
        val times = listOf(59L, 1111111109, 1111111111, 1234567890, 2000000000, 20000000000)
        for ((alg, e) in expect) times.forEachIndexed { i, t ->
            assertEquals("$alg $t", e.second[i], Totp(seed.take(e.first).toByteArray(), alg, 8).code(t))
        }
    }

    @Test fun totpInputs() {
        assertEquals("287082", Totp.parse("gezd gnbv gy3t qojq gezd gnbv gy3t qojq")!!.code(59))
        val t = Totp.parse("otpauth://totp/Acme%20Co:me@x.com?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Acme%20Co&digits=8&period=30")!!
        assertEquals("94287082", t.code(59)); assertEquals(1, t.secondsLeft(59))
        assertEquals("Acme Co" to "me@x.com", Totp.label("otpauth://totp/Acme%20Co:me@x.com?secret=AAAAAAAA&issuer=Acme%20Co"))
        for (bad in listOf("", "hello!", "not base32 1890", "otpauth://hotp/x?secret=GEZDGNBVGY3TQOJQ", "otpauth://totp/x?secret=GEZDGNBVGY3TQOJQ&period=0", "otpauth://totp/x")) assertNull(bad, Totp.parse(bad))
    }

    @Test fun generator() {
        repeat(300) {
            val p = Generator.generate(12)
            assertEquals(12, p.length)
            assertTrue(p.any { it.isLowerCase() } && p.any { it.isUpperCase() } && p.any { it.isDigit() } && p.any { !it.isLetterOrDigit() })
            assertTrue(Generator.generate(8, digits = false, symbols = false).all { it.isLetter() })
            assertFalse(p, Health.isWeak(Generator.generate(16)))
        }
        assertEquals(200, List(200) { Generator.passphrase() }.toSet().size)
    }

    @Test fun weakAndReused() {
        for (w in listOf("password", "P@ssw0rd123", "123456789012", "qwertyuiop", "aaaaaaaaaaaaaaaa", "sharath1", "Cricket@2024", "abcdefgh1234")) assertTrue(w, Health.isWeak(w))
        for (s in listOf("tR9!kQz2#mLp", "violet-anchor-mosaic-train", "hx7Kp-2mQvn-9sLd")) assertFalse(s, Health.isWeak(s))
        val v = Vault(listOf(Item("a", password = "tR9!kQz2#mLp"), Item("b", password = "tR9!kQz2#mLp"), Item("c", password = "x"), Item("d"), Item("e", password = "x", deletedAt = 1)))
        assertEquals(mapOf("a" to setOf(Problem.LEAKED, Problem.REUSED), "b" to setOf(Problem.REUSED), "c" to setOf(Problem.WEAK)), Health.review(v, setOf("a")))
    }

    @Test fun leakLookup() {
        assertEquals("5BAA6", LeakCheck.prefix("password"))
        val body = "003D68EB55068C33ACE09247EE4C639306B:3\r\n1E4C9B93F3F0682250B6CF8331B7EE68FD8:9545824\r\n"
        assertEquals(9545824, LeakCheck.countIn(body, "password")); assertEquals(0, LeakCheck.countIn(body, "other"))
    }

    @Test fun sites() {
        fun yes(a: String, b: String) = assertTrue("$a ~ $b", SiteMatch.matches(a, b))
        fun no(a: String, b: String) = assertFalse("$a !~ $b", SiteMatch.matches(a, b))
        yes("google.com", "https://accounts.google.com/x"); yes("https://www.sbi.co.in/login", "https://online.sbi.co.in")
        yes("192.168.1.1", "https://192.168.1.1:8080/"); yes("http://router.lan", "http://router.lan"); yes("münchen.de", "https://xn--mnchen-3ya.de")
        no("google.com", "https://google.com.evil.com"); no("google.com", "https://notgoogle.com"); no("google.com", "https://evil.com/google.com")
        no("google.com", "https://google.com@evil.com"); no("a.github.io", "https://b.github.io"); no("a.co.in", "https://b.co.in")
        no("192.168.1.1", "https://10.168.1.1"); no("bank.com", "http://bank.com"); no("", "https://a.com"); no("https://gооgle.com", "https://google.com")
        assertNull(SiteMatch.registrable("co.uk")); assertEquals("example.co.uk", SiteMatch.registrable("a.b.example.co.uk"))
        assertEquals("b.c.kobe.jp", SiteMatch.registrable("a.b.c.kobe.jp")); assertEquals("city.kobe.jp", SiteMatch.registrable("www.city.kobe.jp"))
    }

    @Test fun csvFromEachApp() {
        val chrome = Csv.import("name,url,username,password,note\nX,https://x.com/login,me,p,hi\n,android://abc@com.app/,a,b,\n", 5)!!.items
        assertEquals(Item(chrome[0].id, "X", "me", "p", listOf("https://x.com/login"), notes = "hi", modifiedAt = 5), chrome[0])
        assertTrue(chrome[1].sites.isEmpty())
        val apple = Csv.import("Title,URL,Username,Password,Notes,OTPAuth\nx.com (me),https://x.com/,me,p,,otpauth://totp/x?secret=GEZDGNBVGY3TQOJQ\n", 0)!!.items[0]
        assertNotNull(Totp.parse(apple.totp))
        val bw = Csv.import("folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n,,login,B,n,,0,https://b.com,u,p,\n,,note,N,text,,0,,,,\n", 0)!!
        assertEquals("u" to 1, bw.items.single().username to bw.skipped)
        assertNull(Csv.import("a,b\n1,2", 0)); assertNull(Csv.import("", 0))
    }

    @Test fun csvAwkwardTextSurvives() {
        val odd = Item("1", "He said \"hi\", ok", "ü,ser", "p\"a,\r\nss ", listOf("https://a.com", "https://b.com"), notes = "l1\nl2")
        val back = Csv.import("\uFEFF" + Csv.export(Vault(listOf(odd))), 0)!!.items.single()
        assertEquals(odd, back.copy(id = "1"))
    }

    @Test fun wifi() {
        val w = WifiNetwork("1", "Home; \"net\"", "a:b;c\\d,e", "WPA", true)
        assertEquals(w, WifiQr.parse(WifiQr.format(w))!!.copy(id = "1"))
        assertEquals("nopass", WifiQr.parse("WIFI:S:Cafe;;")!!.security); assertNull(WifiQr.parse("https://x")); assertNull(WifiQr.parse("WIFI:T:WPA;;"))
    }
}

package latch.app

import android.content.Context
import android.graphics.Bitmap
import android.text.InputType
import android.view.autofill.AutofillId
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.google.zxing.RGBLuminanceSource
import latch.app.autofill.*
import latch.app.ui.*
import latch.core.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val pw = "violet anchor mosaic train"
    private val now = System.currentTimeMillis()

    private val sample = Vault(
        items = listOf(
            Item("1", "GitHub", "sam@example.com", "tR9!kQz2#mLp-Vw8", listOf("github.com"), totp = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", modifiedAt = now, notes = "Recovery codes are in the drawer.",
                history = listOf(OldPassword("oldSecret77", now)), passkeys = listOf(Passkey("abc", "github.com", "dXNlcg", "sam@example.com", "", now))),
            Item("2", "Netflix", "sam@example.com", "Cricket@2024", listOf("netflix.com"), modifiedAt = now - 1),
            Item("3", "IRCTC", "sam_k", "Cricket@2024", listOf("irctc.co.in"), modifiedAt = now - 2),
            Item("4", "Swiggy", "98xxxxxx10", "hx7Kp-2mQvn-9sLd", listOf("swiggy.com"), modifiedAt = now - 3),
            Item("5", "Old forum", "sam", "zz", deletedAt = now, modifiedAt = 0),
        ),
        wifi = listOf(WifiNetwork("w", "Home 5G", "monsoon-window-42")),
    )

    @Before fun reset() { Session.lock(); context.filesDir.listFiles()!!.forEach { it.deleteRecursively() } }
    @After fun lock() = Session.lock()

    private fun unlocked(v: Vault = sample) { assertTrue(Session.replace(VaultCrypto.create(pw.toCharArray(), v, 1000))) }
    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = File("build/shots").apply { mkdirs() }
        val roots = rule.onAllNodes(isRoot())
        val last = roots.fetchSemanticsNodes().size - 1
        val view = (roots.fetchSemanticsNodes()[last].root as androidx.compose.ui.platform.ViewRootForTest).view
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnIdle { view.draw(android.graphics.Canvas(image)) }
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun setUpLockAndUnlock() {
        rule.setContent { LatchTheme(false) { Gate { v -> App(Nav(), v) } } }
        shot("setup")
        rule.onNodeWithText("Master password").performTextInput("password12345")
        rule.onNodeWithText("Type it again").performTextInput("password12345")
        rule.onNodeWithText("Create vault").performClick()
        rule.onNodeWithText("easy to guess", substring = true).assertExists()
        assertFalse(Session.exists())
        rule.onNodeWithText("Master password").performTextReplacement(pw)
        rule.onNodeWithText("Type it again").performTextReplacement(pw)
        rule.onNodeWithText("Create vault").performClick()
        rule.waitUntil(20_000) { Session.vault != null }
        rule.onNodeWithText("Search logins").assertExists()
        rule.runOnIdle { Session.lock() }
        rule.onNodeWithText("Search logins").assertDoesNotExist()
        rule.onNodeWithText("Master password").performTextInput("wrong password")
        rule.onNodeWithText("Unlock").performClick()
        rule.waitUntil(20_000) { rule.onAllNodesWithText("not the right password", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("unlock")
        rule.onNodeWithText("Master password").performTextReplacement(pw)
        rule.onNodeWithText("Unlock").performClick()
        rule.waitUntil(20_000) { Session.vault != null }
    }

    @Test fun addEditDeleteRestore() {
        unlocked(Vault())
        val nav = Nav()
        rule.setContent { LatchTheme(false) { Gate { v -> App(nav, v) } } }
        rule.runOnIdle { nav.go(Screen.EditLogin(null)) }
        rule.onNodeWithText("Name").performTextInput("Zomato")
        rule.onNodeWithText("Username or email").performTextInput("me")
        rule.onNodeWithText("Password").performTextInput("first-Pass9!")
        rule.onNodeWithText("Websites, one per line").performTextInput("zomato.com")
        rule.onNodeWithText("Save").performClick(); rule.waitForIdle()
        val id = Session.vault!!.items.single().id
        assertEquals(Screen.Login(id), nav.top)
        assertEquals("first-Pass9!", VaultCrypto.open(Session.bytes(), pw.toCharArray()).vault.items.single().password)
        rule.onNodeWithContentDescription("Edit").performClick()
        rule.onNodeWithText("Password").performTextReplacement("second-Pass9!")
        rule.onNodeWithText("Save").performClick(); rule.waitForIdle()
        assertEquals("first-Pass9!", Session.vault!!.items.single().history.single().password)
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Delete"))
        rule.onNodeWithText("Delete").performClick()
        rule.onAllNodesWithText("Delete").onLast().performClick(); rule.waitForIdle()
        assertEquals(1, Session.vault!!.deleted.size); assertEquals(Screen.Home, nav.top)
        rule.runOnIdle { nav.go(Screen.Login(id)) }
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Restore"))
        rule.onNodeWithText("Restore").performClick(); rule.waitForIdle()
        assertEquals(1, Session.vault!!.active.size)
    }

    private fun screen(name: String, s: Screen?, dark: Boolean = false) {
        unlocked()
        val nav = Nav().apply { if (s != null) go(s) }
        rule.setContent { LatchTheme(dark) { Gate { v -> App(nav, v) } } }
        shot(name)
    }
    @Test fun home() = screen("home", null)
    @Test fun homeDark() = screen("home-dark", null, true)
    @Test fun login() = screen("login", Screen.Login("1"))
    @Test fun loginDark() = screen("login-dark", Screen.Login("1"), true)
    @Test fun codes() = screen("codes", Screen.Items(Kind.CODES))
    @Test fun all() = screen("all", Screen.Items(Kind.ALL))
    @Test fun security() = screen("security", Screen.Items(Kind.SECURITY))
    @Test fun deleted() = screen("deleted", Screen.Items(Kind.DELETED))
    @Test fun wifi() = screen("wifi", Screen.Wifi("w"))
    @Test fun settings() = screen("settings", Screen.Settings)
    @Test fun edit() = screen("edit", Screen.EditLogin("1"))
    @Test fun generator() { rule.setContent { LatchTheme(false) { GeneratorPanel {} } }; shot("generator") }
    @Test fun chooseLogin() { rule.setContent { LatchTheme(false) { Choose(sample, Caller("https://example.org", null), "example.org", { _, _ -> fail("filled a login for another site") }, {}) } }; shot("choose") }

    @Test fun changedFingerprintsFallBackToPassword() {
        unlocked()
        val before = Session.bytes()
        File(context.filesDir, "unlock").writeBytes(ByteArray(60)) // its hardware key no longer exists
        val a = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).create().get()
        var message: String? = null
        BiometricKey(a).unlock({ fail() }, { message = it })
        assertTrue(message!!.contains("master password")); assertFalse(BiometricKey(a).enabled)
        assertArrayEquals(before, Session.bytes())
        assertEquals(sample, Session.open(pw.toCharArray()).vault)
    }

    @Test fun restoreMergeShareAndQr() {
        unlocked(); val backup = Session.bytes()
        reset(); assertFalse(Session.exists())
        assertTrue(Session.replace(VaultCrypto.open(backup, pw.toCharArray())))
        assertEquals(sample, Session.vault)
        val sealed = Share.seal(sample.items[0], "abcd-efgh")
        val image = Qr.image(Share.toQr(sealed))!!
        val big = Bitmap.createScaledBitmap(image, image.width * 4, image.height * 4, false)
        val px = IntArray(big.width * big.height).also { big.getPixels(it, 0, big.width, 0, 0, big.width, big.height) }
        val back = Share.fromQr(Qr.read(RGBLuminanceSource(big.width, big.height, px))!!)!!
        assertThrows(WrongPassword::class.java) { VaultCrypto.open(back, "abcd-efgx".toCharArray()) }
        val got = VaultCrypto.open(back, "abcd-efgh".toCharArray()).vault.items.single()
        assertEquals("tR9!kQz2#mLp-Vw8", got.password); assertTrue(got.passkeys.isEmpty() && got.history.isEmpty())
        assertNull(Share.fromQr("https://x")); assertNull(Share.fromQr("LATCH1:%%%"))
    }

    // Autofill
    private var n = 0
    private fun id() = AutofillId::class.java.getDeclaredConstructor(Int::class.java).apply { isAccessible = true }.newInstance(++n)
    private fun web(type: String, name: String, site: String = "https://a.com", focused: Boolean = false, auto: String = "") =
        Node(id(), htmlTag = "input", html = mapOf("type" to type, "name" to name, "autocomplete" to auto), editable = true, site = site, focused = focused)
    private fun app(type: Int, name: String, hints: List<String> = emptyList()) = Node(id(), hints, inputType = type, name = name, editable = true)

    @Test fun findsLoginFields() {
        val pass = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val f = FormParser.find(listOf(web("text", "q-search"), web("email", "email"), web("password", "pw"), web("submit", "go")))!!
        assertEquals("email" to "pw", f.username!!.html["name"] to f.password!!.html["name"])
        val plain = FormParser.find(listOf(app(1, "field1"), app(pass, "field2")))!!
        assertEquals("field1" to "field2", plain.username!!.name to plain.password!!.name)
        assertNotNull(FormParser.find(listOf(app(1, "x", listOf("username"))))!!.username)
        val otp = FormParser.find(listOf(web("text", "x", auto = "one-time-code")))!!
        assertTrue(otp.code != null && otp.username == null && otp.password == null)
        assertNull(FormParser.find(listOf(web("text", "search"), app(1, "comment box")))); assertNull(FormParser.find(emptyList()))
        val signup = FormParser.find(listOf(web("email", "email"), web("password", "p1"), web("password", "p2")))!!
        assertEquals("p1", signup.password!!.html["name"])
    }

    @Test fun framesFromOtherSitesAreLeftOut() {
        val f = FormParser.find(listOf(web("email", "email", focused = true), web("password", "pw", site = "https://ads.evil.com")))!!
        assertEquals("https://a.com", f.site); assertNull(f.password)
    }

    @Test fun fakeBrowserCannotNameAWebsite() {
        assertFalse(Callers.isBrowser(context, AppLink("com.android.chrome", "00".repeat(32))))
        assertTrue(Callers.isBrowser(context, AppLink("com.android.chrome", "F0FD6C5B410F25CB25C3B53346C8972FAE30F8EE7411DF910480AD6B2D60DB83")))
        assertFalse(Callers.isBrowser(context, AppLink("com.evil", "F0FD6C5B410F25CB25C3B53346C8972FAE30F8EE7411DF910480AD6B2D60DB83")))
        val c = Callers.identify(context, "com.not.installed", "https://github.com")
        assertNull(c.site); assertTrue(c.matches(sample).isEmpty())
        val unknown = Caller(null, AppLink("b", "c"), unknownBrowser = true)
        assertEquals(sample.items[0], unknown.link(sample.items[0]))
    }

    @Test fun savingFindsTheLoginItReplaces() {
        val site = Caller("https://www.github.com", null)
        assertEquals("1", existingLogin(sample, site, "SAM@example.com")!!.id); assertNull(existingLogin(sample, site, "other"))
        val mine = AppLink("com.bank", "AA")
        val linked = Vault(listOf(Caller(null, mine).link(Item("9", "Bank"))))
        assertEquals(1, Caller(null, mine).matches(linked).size)
        assertEquals(0, Caller(null, mine.copy(certSha256 = "BB")).matches(linked).size)
    }
}

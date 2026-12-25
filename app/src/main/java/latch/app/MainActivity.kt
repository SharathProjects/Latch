package latch.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import latch.app.ui.*
import latch.core.Vault

sealed interface Screen {
    data object Home : Screen
    data class Items(val kind: Kind) : Screen
    data class Login(val id: String) : Screen
    /** A null id starts a new login; [totp] pre-fills a scanned code. */
    data class EditLogin(val id: String?, val totp: String = "") : Screen
    data class Wifi(val id: String) : Screen
    data class EditWifi(val id: String?) : Screen
    data object Settings : Screen
}

enum class Kind(val title: String) { ALL("All"), PASSKEYS("Passkeys"), CODES("Codes"), WIFI("Wi-Fi"), SECURITY("Security"), DELETED("Deleted") }

class Nav {
    private val stack = mutableStateListOf<Screen>(Screen.Home)
    val top get() = stack.last()
    val canGoBack get() = stack.size > 1
    fun go(s: Screen) { stack.add(s) }
    fun back() { if (canGoBack) stack.removeAt(stack.lastIndex) }
    fun swap(s: Screen) { back(); go(s) }
}

class MainActivity : ComponentActivity() {
    private val nav = Nav()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show { Gate { vault -> App(nav, vault) } }
    }
}

@Composable
fun App(nav: Nav, vault: Vault) {
    BackHandler(nav.canGoBack, nav::back)
    androidx.compose.runtime.key(nav.top) {
        when (val s = nav.top) {
            Screen.Home -> HomeScreen(nav, vault)
            is Screen.Items -> ItemsScreen(nav, vault, s.kind)
            is Screen.Login -> LoginScreen(nav, vault, s.id)
            is Screen.EditLogin -> EditLoginScreen(nav, vault, s)
            is Screen.Wifi -> WifiScreen(nav, vault, s.id)
            is Screen.EditWifi -> EditWifiScreen(nav, vault, s.id)
            Screen.Settings -> SettingsScreen(nav, vault)
        }
    }
}

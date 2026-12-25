package latch.app

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import latch.core.Opened
import latch.core.Vault
import latch.core.VaultCrypto
import latch.core.VaultStore
import java.io.File
import java.io.IOException

/** The one place that holds the unlocked vault. Everything in the app reads and saves through it. */
object Session {
    private const val FRESH_MS = 30_000L
    private lateinit var app: Context
    private lateinit var store: VaultStore
    private var verifiedAt = Long.MIN_VALUE / 2

    var opened by mutableStateOf<Opened?>(null)
        private set
    /** Ids of logins found by the last leak check. Not saved. */
    var leaked by mutableStateOf<Set<String>>(emptySet())

    val vault get() = opened?.vault
    fun start(context: Context) { app = context; store = VaultStore(File(context.filesDir, "vault")) }
    fun exists() = store.exists()
    fun bytes(): ByteArray = store.read()
    fun recentlyVerified() = opened != null && SystemClock.elapsedRealtime() - verifiedAt < FRESH_MS

    /** Slow on purpose: call off the main thread, then [accept] the result on it. */
    fun open(password: CharArray) = VaultCrypto.open(store.read(), password)
    fun open(key: ByteArray) = VaultCrypto.openWithKey(store.read(), key)

    fun accept(o: Opened) {
        opened = o
        verifiedAt = SystemClock.elapsedRealtime()
        if (o.vault.purge(System.currentTimeMillis()) != o.vault) update { it.purge(System.currentTimeMillis()) }
    }

    /** First run, restore, or a new master password. */
    fun replace(o: Opened): Boolean = write(o).also { if (it) accept(o) }

    /** Saves to disk first, so the screen never shows something that was not kept. */
    fun update(change: (Vault) -> Vault): Boolean {
        val now = opened ?: return false.also { say("Latch is locked. Unlock and try again.") }
        val next = now.with(change(now.vault))
        return write(next).also { if (it) opened = next }
    }

    fun lock() { opened = null; leaked = emptySet(); verifiedAt = Long.MIN_VALUE / 2 }
    fun say(text: String) = Toast.makeText(app, text, Toast.LENGTH_LONG).show()

    private fun write(o: Opened) = try {
        store.write(VaultCrypto.seal(o)); true
    } catch (e: IOException) {
        say("Couldn't save. Is the phone's storage full?"); false
    }
}

class LatchApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Session.start(this)
        File(cacheDir, "shared").deleteRecursively()
        registerActivityLifecycleCallbacks(AutoLock)
        registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = Session.lock()
        }, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }
}

/** Locks two minutes after leaving. The time is checked again on return, as Android may pause timers. */
object AutoLock : Application.ActivityLifecycleCallbacks {
    const val DELAY_MS = 120_000L
    private val handler = Handler(Looper.getMainLooper())
    private val lock = Runnable { Session.lock() }
    private var visible = 0
    private var leftAt = 0L

    override fun onActivityStarted(a: Activity) {
        handler.removeCallbacks(lock)
        if (visible++ == 0 && leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > DELAY_MS) Session.lock()
    }
    override fun onActivityStopped(a: Activity) {
        if (--visible == 0) { leftAt = SystemClock.elapsedRealtime(); handler.postDelayed(lock, DELAY_MS) }
    }
    override fun onActivityCreated(a: Activity, b: Bundle?) {}
    override fun onActivityResumed(a: Activity) {}
    override fun onActivityPaused(a: Activity) {}
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
    override fun onActivityDestroyed(a: Activity) {}
}

package latch.app

import android.app.Activity
import android.os.Looper
import latch.core.Vault
import latch.core.VaultCrypto
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutoLockTest {
    @Test fun locksTwoMinutesAfterLeaving() {
        Session.replace(VaultCrypto.create("x".toCharArray(), Vault(), 1000))
        val screen = Robolectric.buildActivity(Activity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(300)); assertNotNull(Session.vault)
        screen.pause().stop()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(100)); assertNotNull(Session.vault)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30)); assertNull(Session.vault)
    }
}

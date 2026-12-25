package latch.app.ui

import android.app.Activity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Light = lightColorScheme(
    primary = Color(0xFF17503F), onPrimary = Color.White, primaryContainer = Color(0xFFCFE6DB), onPrimaryContainer = Color(0xFF0B3529),
    secondary = Color(0xFF8A5B0C), onSecondary = Color.White, secondaryContainer = Color(0xFFF5E3BF), onSecondaryContainer = Color(0xFF4A3000),
    background = Color(0xFFF3F5F0), onBackground = Color(0xFF17201C), surface = Color(0xFFF3F5F0), onSurface = Color(0xFF17201C),
    surfaceVariant = Color(0xFFE4E9E2), onSurfaceVariant = Color(0xFF51605A), outline = Color(0xFF7C8A84), outlineVariant = Color(0xFFD9DFD8),
    surfaceContainer = Color.White, surfaceContainerLow = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE4E9E2),
    error = Color(0xFFA8321F), errorContainer = Color(0xFFF9DDD6), onErrorContainer = Color(0xFF5E150A),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF93D3B9), onPrimary = Color(0xFF06291E), primaryContainer = Color(0xFF1F4A3C), onPrimaryContainer = Color(0xFFCFEBDF),
    secondary = Color(0xFFE8B95C), onSecondary = Color(0xFF3A2600), secondaryContainer = Color(0xFF4B3711), onSecondaryContainer = Color(0xFFF8E2B6),
    background = Color(0xFF0F1512), onBackground = Color(0xFFE5EBE6), surface = Color(0xFF0F1512), onSurface = Color(0xFFE5EBE6),
    surfaceVariant = Color(0xFF29332E), onSurfaceVariant = Color(0xFFA5B3AC), outline = Color(0xFF7B8983), outlineVariant = Color(0xFF2B3530),
    surfaceContainer = Color(0xFF1A221E), surfaceContainerLow = Color(0xFF1A221E), surfaceContainerHigh = Color(0xFF202925), surfaceContainerHighest = Color(0xFF29332E),
    error = Color(0xFFF2A392), onError = Color(0xFF52130A), errorContainer = Color(0xFF5E2216), onErrorContainer = Color(0xFFFBDCD5),
)

val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 17.sp, fontWeight = FontWeight.Medium)

@Composable
fun LatchTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    MaterialTheme(if (dark) Dark else Light) { Surface(color = MaterialTheme.colorScheme.background, content = content) }

/** Every Latch window goes through here, so none can be captured in screenshots or recents. */
fun ComponentActivity.show(content: @Composable () -> Unit) {
    window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
    window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    enableEdgeToEdge()
    setContent { LatchTheme(content = content) }
}

fun android.content.Context.activity(): Activity {
    var c = this
    while (c !is Activity) c = (c as android.content.ContextWrapper).baseContext
    return c
}

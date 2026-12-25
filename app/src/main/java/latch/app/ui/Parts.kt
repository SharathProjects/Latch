package latch.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import latch.app.Session
import latch.core.Item
import latch.core.Totp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(title: String, back: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}, fab: @Composable () -> Unit = {}, content: LazyListScope.() -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
                actions = actions,
            )
        },
        floatingActionButton = fab,
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding(),
            contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
        )
    }
}

/** A rounded block that groups related rows. */
@Composable
fun Group(label: String? = null, content: @Composable ColumnScope.() -> Unit) = Column {
    if (label != null) Text(label, Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) { Column(Modifier.fillMaxWidth(), content = content) }
}

@Composable
fun Line() = HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
fun Entry(title: String, subtitle: String? = null, icon: ImageVector? = null, danger: Boolean = false, onClick: (() -> Unit)? = null, end: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        if (icon != null) Icon(icon, null, tint = tint)
        Column(Modifier.weight(1f)) {
            Text(title, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        end()
    }
}

@Composable
fun ItemRow(item: Item, note: String? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    Monogram(item.name)
    Column(Modifier.weight(1f)) {
        Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
        val sub = note ?: item.username
        if (sub.isNotEmpty()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

val Item.name get() = title.ifBlank { sites.firstOrNull()?.let { latch.core.SiteMatch.host(it) } ?: username.ifBlank { "Untitled" } }

private val TINTS = listOf(0xFF2F6F8F, 0xFF7A4E8A, 0xFF9A4B3C, 0xFF3E7350, 0xFF8A6A1F, 0xFF4A5FA5, 0xFF8C3F63).map { Color(it) }

/** A letter tile. Site icons would mean telling a server which sites are saved. */
@Composable
fun Monogram(name: String, size: Int = 40) = Box(
    Modifier.size(size.dp).clip(RoundedCornerShape((size / 4).dp)).background(TINTS[Math.floorMod(name.lowercase().hashCode(), TINTS.size)]), Alignment.Center,
) { Text(name.take(1).uppercase(), color = Color.White, fontSize = (size * 0.45).sp, fontWeight = FontWeight.SemiBold) }

@Composable
fun PasswordField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, error: String? = null, onDone: (() -> Unit)? = null) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, isError = error != null,
        supportingText = error?.let { { Text(it) } }, shape = RoundedCornerShape(14.dp),
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        trailingIcon = { IconButton({ shown = !shown }) { Icon(if (shown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (shown) "Hide" else "Show") } },
    )
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, lines: Int = 1, type: KeyboardType = KeyboardType.Text, help: String? = null, error: Boolean = false, end: (@Composable () -> Unit)? = null) = OutlinedTextField(
    value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = lines == 1, minLines = lines, shape = RoundedCornerShape(14.dp),
    keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false), supportingText = help?.let { { Text(it) } }, isError = error, trailingIcon = end,
)

/** Digits and symbols get their own colours, so 0/O and 1/l are easy to tell apart. */
@Composable
fun coloured(password: String): AnnotatedString {
    val digit = MaterialTheme.colorScheme.secondary
    val symbol = MaterialTheme.colorScheme.error
    return buildAnnotatedString {
        for (c in password) when {
            c.isDigit() -> withStyle(SpanStyle(digit)) { append(c) }
            !c.isLetter() -> withStyle(SpanStyle(symbol)) { append(c) }
            else -> append(c)
        }
    }
}

@Composable
fun rememberSeconds(): State<Long> = produceState(System.currentTimeMillis() / 1000) {
    while (true) { delay(1000 - System.currentTimeMillis() % 1000); value = System.currentTimeMillis() / 1000 }
}

@Composable
fun CodeRow(title: String, subtitle: String, totp: Totp, onOpen: (() -> Unit)? = null) {
    val now by rememberSeconds()
    val context = LocalContext.current
    val code = totp.code(now)
    val left = totp.secondsLeft(now)
    Row(Modifier.fillMaxWidth().clickable { copy(context, code, "Code") }.padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (onOpen != null) Box(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Open login", onClick = onOpen)) { Monogram(title) }
        Column(Modifier.weight(1f)) {
            Text(if (subtitle.isEmpty()) title else "$title · $subtitle", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(code.chunked(if (code.length == 8) 4 else 3).joinToString(" "), style = Mono.copy(fontSize = 26.sp), color = MaterialTheme.colorScheme.primary)
        }
        Box(contentAlignment = Alignment.Center) {
            val colour = if (left <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
            CircularProgressIndicator({ left / totp.period.toFloat() }, Modifier.size(34.dp), color = colour, strokeWidth = 3.dp, trackColor = MaterialTheme.colorScheme.outlineVariant)
            Text("$left", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun Confirm(title: String, text: String, action: String, danger: Boolean = false, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismiss, title = { Text(title) }, text = { Text(text) },
    confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(action, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) } },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
)

@Composable
fun Empty(icon: ImageVector, title: String, text: String) = Column(Modifier.fillMaxWidth().padding(24.dp, 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.outline)
    Spacer(Modifier.height(16.dp))
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(text, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

@Composable
fun CopyRow(label: String, value: String) {
    val context = LocalContext.current
    Entry(value, label, onClick = { copy(context, value, label) }) { Icon(Icons.Outlined.ContentCopy, "Copy", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

private val clear = Handler(Looper.getMainLooper())

/** Marks the text as sensitive so keyboards hide it, and clears it after a minute. */
fun copy(context: Context, text: String, label: String) {
    val board = context.applicationContext.getSystemService(ClipboardManager::class.java)
    board.setPrimaryClip(ClipData.newPlainText("Latch", text).apply {
        description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    })
    clear.removeCallbacksAndMessages(null)
    clear.postDelayed({ runCatching { board.clearPrimaryClip() } }, 60_000)
    Session.say("$label copied")
}

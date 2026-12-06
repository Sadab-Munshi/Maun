package org.maun.messenger.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maun.messenger.Avatars
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.math.floor
import org.maun.messenger.crypto.QrCodec

/**
 * The tick that says Maun's administrators have checked who this account is.
 *
 * It is drawn only when the relay says so, and it is a different thing from
 * the safety number having been checked. Tapping it says what it does and does
 * not mean, in as many words, because a tick invites more trust than it carries.
 *
 * [explainable] is false where a tap belongs to something else: in a list of
 * chats, a tap on the row opens the conversation, so the tick must not take
 * that tap and do nothing with it. There it is a mark, not a button.
 */
@Composable
fun VerifiedBadge(verified: Boolean, modifier: Modifier = Modifier, explainable: Boolean = true) {
    if (!verified) return
    var explaining by remember { mutableStateOf(false) }
    // Keep the familiar seal, but always pair it with a visible status label:
    // the color/icon is not the only way this security state is conveyed.
    Row(
        modifier = if (explainable) modifier.clickable(onClickLabel = "What this tick means") { explaining = true } else modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Image(
            painter = rememberVectorPainter(MaunIcons.Verified),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Text("Verified by Maun", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (explainable && explaining) {
        AlertDialog(
            onDismissRequest = { explaining = false },
            icon = {
                Image(
                    painter = rememberVectorPainter(MaunIcons.Verified),
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                )
            },
            title = { Text("Verified by Maun") },
            text = {
                Text(
                    "Maun's administrators checked this account and gave it this tick. It means the account " +
                        "is run by whoever the administrators know it to be.\n\n" +
                        "It is not a security check: it says nothing about the phone, the keys or the " +
                        "encryption, and nothing about what the person tells you. The safety number is the " +
                        "separate check for that, and only the two of you can do it.",
                )
            },
            confirmButton = { TextButton(onClick = { explaining = false }) { Text("Close") } },
        )
    }
}

/**
 * The page layout every screen shares: a bar with the title and a way back,
 * then the content, which scrolls. A screen with nothing to go back to shows
 * its title large instead.
 */
@Composable
fun ScreenFrame(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(modifier = Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                if (onBack != null) TopBar(title = title, onBack = onBack, actions = actions)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = QuietSpace.screenInset, vertical = QuietSpace.x4),
                    verticalArrangement = Arrangement.spacedBy(QuietSpace.x4),
                ) {
                    if (onBack == null) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    content()
                }
            }
        }
    }
}

/** The bar across the top of a screen: back arrow, title, and whatever [actions] adds on the right. */
@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(MaunIcons.Back, contentDescription = "Back") }
        } else {
            Spacer(modifier = Modifier.width(16.dp))
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

/**
 * Changes when a profile picture does, so that every avatar on screen redraws
 * at once without each of them asking the disk again.
 */
val LocalAvatarRevision = staticCompositionLocalOf { 0 }

/**
 * A person's picture, or the circle that stands in for one: their initial on
 * their own colour. Someone without a name (a message request) gets a grey "?".
 * A picture is read once and kept in memory; it never leaves this phone.
 */
@Composable
fun Avatar(id: String, name: String?, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val context = LocalContext.current
    val revision = LocalAvatarRevision.current
    // Only the picture a person shared from their own phone is drawn. Nothing
    // chosen on this phone takes its place: their face is their own.
    var picture by remember(id) { mutableStateOf(Avatars.cachedShared(id)) }
    LaunchedEffect(id, revision) {
        if (!Avatars.hasShared(context, id)) {
            picture = null
            return@LaunchedEffect
        }
        val known = Avatars.cachedShared(id)
        picture = known ?: withContext(Dispatchers.IO) { Avatars.loadShared(context, id) }
    }
    val shown = picture
    val known = !name.isNullOrBlank()
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (known) avatarColor(id) else MaterialTheme.colorScheme.surfaceContainerHighest)
            // Decoration: the name next to it is what a screen reader should say.
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        if (shown != null) {
            Image(
                bitmap = shown.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = initialOf(name),
                color = if (known) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/** The small coloured heading above a group of rows. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
fun BodyText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** A Maun ID split into groups of four so that two people can compare it by eye. */
fun groupedId(id: String): String =
    id.chunked(4).chunked(4).joinToString("\n") { it.joinToString(" ") }

/**
 * A moment the way the phone's language writes it: just the time for today,
 * date and time for anything older.
 */
fun formatWhen(atMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val zone = ZoneId.systemDefault()
    val format = if (dayOf(atMillis, zone) == dayOf(nowMillis, zone)) {
        DateFormat.getTimeInstance(DateFormat.SHORT)
    } else {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    }
    return format.format(Date(atMillis))
}

/** The time of day alone. In a conversation the date stands on its own line above. */
fun formatTime(atMillis: Long): String = shortTime().format(Date(atMillis))

// Made once per language rather than once per bubble: a conversation redraws
// its bubbles constantly, and building a formatter — with its locale lookup —
// each time was pure churn. Composition and the screens call this on the main
// thread only, so one instance per language is enough.
private var timeLocale: Locale? = null
private var timeFormatter: DateFormat? = null
private var dateLocale: Locale? = null
private var dateFormatter: DateFormat? = null

private fun shortTime(): DateFormat {
    val locale = Locale.getDefault()
    synchronized(::formatTime) {
        val made = timeFormatter
        if (made != null && timeLocale == locale) return made
        return DateFormat.getTimeInstance(DateFormat.SHORT, locale).also {
            timeLocale = locale
            timeFormatter = it
        }
    }
}

/** The short date, made once per language. */
fun shortDate(atMillis: Long): String {
    val locale = Locale.getDefault()
    val formatter = synchronized(::formatTime) {
        val made = dateFormatter
        if (made != null && dateLocale == locale) {
            made
        } else {
            DateFormat.getDateInstance(DateFormat.SHORT, locale).also {
                dateLocale = locale
                dateFormatter = it
            }
        }
    }
    return formatter.format(Date(atMillis))
}

/** For the list of chats, where there is little room: the time today, "Yesterday", or a short date. */
fun formatListTime(atMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val zone = ZoneId.systemDefault()
    val day = dayOf(atMillis, zone)
    val today = dayOf(nowMillis, zone)
    return when (day) {
        today -> formatTime(atMillis)
        today.minusDays(1) -> "Yesterday"
        else -> shortDate(atMillis)
    }
}

/** The first and last few characters, enough to tell contacts apart in a list. */
fun shortId(id: String): String = if (id.length <= 12) id else "${id.take(6)}…${id.takeLast(6)}"

@Composable
fun IdText(id: String, modifier: Modifier = Modifier) {
    Text(
        text = groupedId(id),
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * Draws [text] as a QR code. Always black on white with a clear border,
 * whatever the theme, because that is what cameras read best.
 */
@Composable
fun QrImage(text: String, description: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { QrCodec.encode(text) }
    Canvas(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .semantics { contentDescription = description },
    ) {
        val modules = matrix.width
        val quietZone = 4
        // Whole pixels per module, so neighbouring modules meet without gaps.
        val cell = floor(size.minDimension / (modules + 2 * quietZone))
        if (cell < 1f) return@Canvas
        val left = floor((size.width - cell * modules) / 2)
        val top = floor((size.height - cell * modules) / 2)
        for (y in 0 until modules) {
            var x = 0
            while (x < modules) {
                if (!matrix[x, y]) {
                    x++
                    continue
                }
                var end = x
                while (end + 1 < modules && matrix[end + 1, y]) end++
                drawRect(
                    color = Color.Black,
                    topLeft = Offset(left + x * cell, top + y * cell),
                    size = Size((end - x + 1) * cell, cell),
                )
                x = end + 1
            }
        }
    }
}

/**
 * What Maun keeps and who can see it: the plain statement the login screen used
 * to spell out in full. It stays one tap away there, and sits in Settings under
 * About, so it is still read before signing up and findable afterwards.
 */
@Composable
internal fun PrivacyNote(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Privacy") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Your messages and files stay on your phone, locked with keys only your phone holds. " +
                        "Whoever runs the server that carries them, and anyone else in between, sees only " +
                        "scrambled data.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "To let you in, the service keeps your email address, your username, your Maun ID, " +
                        "and which phone you use: its make, model, and a fingerprint of the app's install. " +
                        "It keeps nothing you write or send, and your contacts' names stay on your phone.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Signing out deletes this phone's copy and its keys. Nothing here is used for " +
                        "advertising and nothing is sold or shared with anyone else.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

package org.maun.messenger.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** Quiet Signal dimensions: 4dp rhythm, 48dp minimum controls, 56dp prominent actions. */
object QuietSpace {
    val x1 = 4.dp; val x2 = 8.dp; val x3 = 12.dp; val x4 = 16.dp
    val x6 = 24.dp; val x8 = 32.dp; val x10 = 40.dp; val x12 = 48.dp
    val screenInset = 20.dp
    val listRowMin = 72.dp
    val touchTarget = 48.dp
    val prominentTarget = 56.dp
    val inputMin = 56.dp
    val buttonMin = 48.dp
    val cardRadius = 16.dp
    val modalRadius = 24.dp
    val bubbleRadius = 18.dp
}

/** Material typography follows system font scale; these base sizes match §4. */
@Composable
fun quietTypography() = Typography(
    displayLarge = MaterialTheme.typography.displayLarge.copy(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = MaterialTheme.typography.headlineMedium.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelLarge = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun QuietAppBar(title: String, modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = QuietSpace.screenInset, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) leading()
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        if (trailing != null) Row(content = trailing)
    }
}

@Composable
fun QuietListRow(title: String, supporting: String? = null, leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    val content: @Composable RowScope.() -> Unit = {
        if (leading != null) { Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { leading() }; Spacer(Modifier.width(QuietSpace.x3)) }
        Column(Modifier.weight(1f).padding(vertical = QuietSpace.x3)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) { Spacer(Modifier.width(QuietSpace.x2)); Box(Modifier.defaultMinSize(minWidth = QuietSpace.touchTarget, minHeight = QuietSpace.touchTarget), contentAlignment = Alignment.Center) { trailing() } }
    }
    if (onClick != null) Surface(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = QuietSpace.listRowMin), color = Color.Transparent) {
        Row(verticalAlignment = Alignment.CenterVertically, content = content)
    } else Row(modifier.fillMaxWidth().heightIn(min = QuietSpace.listRowMin), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
fun QuietMessageBubble(text: String, outgoing: Boolean, modifier: Modifier = Modifier, metadata: String? = null) {
    val colors = LocalChatColors.current
    Column(modifier.fillMaxWidth(), horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start) {
        Surface(color = if (outgoing) colors.outgoingBubble else colors.incomingBubble, contentColor = if (outgoing) colors.outgoingContent else colors.incomingContent, shape = RoundedCornerShape(QuietSpace.bubbleRadius), modifier = Modifier.fillMaxWidth(.78f)) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(text, style = MaterialTheme.typography.bodyLarge)
                if (metadata != null) Text(metadata, Modifier.align(Alignment.End).padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, color = if (outgoing) colors.outgoingMeta else colors.incomingMeta)
            }
        }
    }
}

@Composable
fun QuietStatusCard(title: String, message: String, stateLabel: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(QuietSpace.cardRadius), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(QuietSpace.x4), verticalArrangement = Arrangement.spacedBy(QuietSpace.x2)) {
            Text(stateLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (action != null) action()
        }
    }
}

@Composable
fun QuietPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, destructive: Boolean = false, prominent: Boolean = false) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = if (prominent) QuietSpace.prominentTarget else QuietSpace.buttonMin), shape = RoundedCornerShape(14.dp), colors = if (destructive) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors()) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun QuietSwitchRow(title: String, supporting: String? = null, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    QuietListRow(title, supporting, trailing = {
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.semantics { contentDescription = "$title, ${if (checked) "on" else "off"}" })
    }, modifier = modifier)
}

@Composable
fun QuietTextInput(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, supporting: String? = null, isError: Boolean = false) {
    Column(modifier.fillMaxWidth()) {
        OutlinedTextField(value, onValueChange, modifier = Modifier.fillMaxWidth().heightIn(min = QuietSpace.inputMin), label = { Text(label) }, supportingText = supporting?.let { { Text(it) } }, isError = isError, shape = RoundedCornerShape(14.dp), singleLine = true)
    }
}

@Composable
fun QuietConfirmDialog(
    title: String,
    consequence: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    destructive: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(consequence, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = { QuietPrimaryButton(confirmLabel, onConfirm, destructive = destructive) },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = QuietSpace.touchTarget)) { Text("Cancel") } },
        shape = RoundedCornerShape(QuietSpace.modalRadius),
        containerColor = MaterialTheme.colorScheme.surface,
    )
}

@Composable
fun QuietModalSurface(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = QuietSpace.modalRadius, topEnd = QuietSpace.modalRadius), color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = QuietSpace.x6, vertical = QuietSpace.x4), content = content)
    }
}

/** A review fixture showing both semantic themes side-by-side at a 2x font scale. */
@Composable
fun QuietSignalReviewPreview() {
    Row(Modifier.fillMaxSize().background(Color(0xFF808080))) {
        ReviewColumn(dark = false, Modifier.weight(1f))
        ReviewColumn(dark = true, Modifier.weight(1f))
    }
}

@Composable
private fun ReviewColumn(dark: Boolean, modifier: Modifier = Modifier) {
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(androidx.compose.ui.platform.LocalDensity.current.density, 2f)) {
        androidx.compose.material3.MaterialTheme(colorScheme = if (dark) darkColorScheme(
            primary = Color(0xFF83C9A7), onPrimary = Color(0xFF0E1511), background = Color(0xFF0E1511), onBackground = Color(0xFFF0F5F1), surface = Color(0xFF151E18), onSurface = Color(0xFFF0F5F1), surfaceVariant = Color(0xFF24332A), onSurfaceVariant = Color(0xFFB3C0B7), outlineVariant = Color(0xFF2B3931), error = Color(0xFFFFB4AB), onError = Color(0xFF601410)
        ) else lightColorScheme(primary = Color(0xFF2E7058), onPrimary = Color.White, background = Color(0xFFF7F6F1), onBackground = Color(0xFF17211B), surface = Color.White, onSurface = Color(0xFF17211B), surfaceVariant = Color(0xFFE9E6DD), onSurfaceVariant = Color(0xFF5F6B63), outlineVariant = Color(0xFFE0DED5), error = Color(0xFFB3261E), onError = Color.White), content = {
            Column(modifier.fillMaxHeight().background(MaterialTheme.colorScheme.background).padding(QuietSpace.x2), verticalArrangement = Arrangement.spacedBy(QuietSpace.x2)) {
                Text(if (dark) "Dark · 200%" else "Light · 200%", style = MaterialTheme.typography.titleLarge)
                QuietAppBar("Conversation")
                QuietStatusCard("Verified by Maun", "Messages are end-to-end encrypted.", "✓ Verified")
                QuietMessageBubble("A calm, readable message at larger text size.", outgoing = false)
                QuietMessageBubble("Thanks — I can read this clearly.", outgoing = true, metadata = "Delivered · 10:42")
                QuietPrimaryButton("Reply", {}, modifier = Modifier.fillMaxWidth())
            }
        })
    }
}

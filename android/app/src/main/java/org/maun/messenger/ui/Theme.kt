package org.maun.messenger.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val Forest = Color(0xFF14342B)
private val Moss = Color(0xFF2E7058)
private val Mint = Color(0xFF83C9A7)
private val Paper = Color(0xFFF7F6F1)
private val Ink = Color(0xFF17211B)
private val Night = Color(0xFF0E1511)

// Every colour Material draws with is named here. Whatever is left out falls
// back to Material's own purple, which shows up in menus and dialogs.
private val LightColors = lightColorScheme(
    primary = Moss,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCECE3),
    onPrimaryContainer = Forest,
    inversePrimary = Mint,
    secondary = Color(0xFF5F6B63),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCECE3),
    onSecondaryContainer = Color(0xFF17211B),
    tertiary = Color(0xFF3C6472),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC9E6F1),
    onTertiaryContainer = Color(0xFF0A2A35),
    background = Paper,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFE9E6DD),
    onSurfaceVariant = Color(0xFF5F6B63),
    surfaceTint = Moss,
    inverseSurface = Color(0xFF2D322F),
    inverseOnSurface = Color(0xFFEEF1ED),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    outline = Color(0xFF778179),
    outlineVariant = Color(0xFFE0DED5),
    scrim = Color.Black,
    surfaceBright = Paper,
    surfaceDim = Color(0xFFDDD8CC),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0EEE7),
    surfaceContainer = Color(0xFFF0EEE7),
    surfaceContainerHigh = Color(0xFFE9E6DD),
    surfaceContainerHighest = Color(0xFFE9E6DD),
)

private val DarkColors = darkColorScheme(
    primary = Mint,
    onPrimary = Forest,
    primaryContainer = Color(0xFF203A2D),
    onPrimaryContainer = Color(0xFFDCECE3),
    inversePrimary = Moss,
    secondary = Color(0xFFB3C0B7),
    onSecondary = Color(0xFF151E18),
    secondaryContainer = Color(0xFF203A2D),
    onSecondaryContainer = Color(0xFFDCECE3),
    tertiary = Color(0xFFA4CDDD),
    onTertiary = Color(0xFF053542),
    tertiaryContainer = Color(0xFF234C5A),
    onTertiaryContainer = Color(0xFFC9E6F1),
    background = Night,
    onBackground = Color(0xFFF0F5F1),
    surface = Color(0xFF151E18),
    onSurface = Color(0xFFF0F5F1),
    surfaceVariant = Color(0xFF24332A),
    onSurfaceVariant = Color(0xFFB3C0B7),
    surfaceTint = Mint,
    inverseSurface = Color(0xFFE3E7E3),
    inverseOnSurface = Color(0xFF2D322F),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    outline = Color(0xFF8F9C93),
    outlineVariant = Color(0xFF2B3931),
    scrim = Color.Black,
    surfaceBright = Color(0xFF333D39),
    surfaceDim = Night,
    surfaceContainerLowest = Color(0xFF0A0F0D),
    surfaceContainerLow = Color(0xFF151E18),
    surfaceContainer = Color(0xFF1D2922),
    surfaceContainerHigh = Color(0xFF24332A),
    surfaceContainerHighest = Color(0xFF24332A),
)

/** Colours Material does not name: check results, and the ticks of a message that was read. */
@Immutable
data class StatusColors(val passed: Color, val warning: Color, val failed: Color, val read: Color)

val LocalStatusColors = staticCompositionLocalOf {
    StatusColors(
        passed = Color.Unspecified,
        warning = Color.Unspecified,
        failed = Color.Unspecified,
        read = Color.Unspecified,
    )
}

/** Conversation surfaces for the wallpaper, bubbles, and composer. */
@Immutable
data class ChatColors(
    val wallpaper: Color,
    val patternTint: Color,
    val incomingBubble: Color,
    val incomingContent: Color,
    val incomingMeta: Color,
    val outgoingBubble: Color,
    val outgoingContent: Color,
    val outgoingMeta: Color,
    val composerPill: Color,
    val actionButton: Color,
    val onActionButton: Color,
)

val LocalChatColors = staticCompositionLocalOf {
    ChatColors(
        wallpaper = Color.Unspecified,
        patternTint = Color.Unspecified,
        incomingBubble = Color.Unspecified,
        incomingContent = Color.Unspecified,
        incomingMeta = Color.Unspecified,
        outgoingBubble = Color.Unspecified,
        outgoingContent = Color.Unspecified,
        outgoingMeta = Color.Unspecified,
        composerPill = Color.Unspecified,
        actionButton = Color.Unspecified,
        onActionButton = Color.Unspecified,
    )
}

/**
 * Backgrounds for the circles that stand in for a picture of a person. All
 * are dark enough for white letters, in the light theme and the dark one.
 */
private val AvatarColors = listOf(
    Color(0xFF2E7058),
    Color(0xFF3C6472),
    Color(0xFF7A5C2E),
    Color(0xFF8A4B4B),
    Color(0xFF5B5A8C),
    Color(0xFF3F7A7A),
    Color(0xFF8A5A7A),
    Color(0xFF55703A),
)

/** The same person always gets the same colour: it is chosen by their ID. */
fun avatarColor(id: String): Color = AvatarColors[avatarIndex(id, AvatarColors.size)]

@Composable
fun MaunTheme(darkOverride: Boolean? = null, content: @Composable () -> Unit) {
    val dark = darkOverride ?: isSystemInDarkTheme()
    val status = if (dark) {
        StatusColors(
            passed = Color(0xFF8AD2AE),
            warning = Color(0xFFF3C66D),
            failed = Color(0xFFFFB4AB),
            read = Color(0xFF6CC3F5),
        )
    } else {
        StatusColors(
            passed = Color(0xFF216B4F),
            warning = Color(0xFF8A5600),
            failed = Color(0xFFB3261E),
            read = Color(0xFF1479C9),
        )
    }
    val chat = if (dark) {
        ChatColors(
            wallpaper = Color(0xFF0E1511),
            patternTint = Color(0xFF9FD8C0).copy(alpha = 0.045f),
            incomingBubble = Color(0xFF1A2720),
            incomingContent = Color(0xFFF0F5F1),
            incomingMeta = Color(0xFFB3C0B7),
            outgoingBubble = Color(0xFF243B49),
            outgoingContent = Color(0xFFF0F5F1),
            outgoingMeta = Color(0xFFB3C0B7),
            composerPill = Color(0xFF24332A),
            actionButton = Mint,
            onActionButton = Night,
        )
    } else {
        ChatColors(
            wallpaper = Color(0xFFF7F6F1),
            patternTint = Color(0xFF2E7058).copy(alpha = 0.065f),
            incomingBubble = Color.White,
            incomingContent = Ink,
            incomingMeta = Color(0xFF5F6B63),
            outgoingBubble = Color(0xFFDCEBF2),
            outgoingContent = Color(0xFF17211B),
            outgoingMeta = Color(0xFF5F6B63),
            composerPill = Color.White,
            actionButton = Color(0xFF2E7058),
            onActionButton = Color.White,
        )
    }
    CompositionLocalProvider(
        LocalStatusColors provides status,
        LocalChatColors provides chat,
        LocalQuietSignalPalette provides quietSignalPalette(dark),
    ) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = quietTypography(), content = content)
    }
}

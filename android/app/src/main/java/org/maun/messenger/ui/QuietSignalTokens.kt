package org.maun.messenger.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme

/** Explicit semantic palette, kept separate from feature-specific UI decisions. */
@Immutable
data class QuietSignalPalette(
    val textTertiary: Color,
    val outgoingMessage: Color,
    val incomingMessage: Color,
    val outline: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val brandContainer: Color,
    val surfaceRaised: Color,
    val surfaceInset: Color,
)

val LocalQuietSignalPalette = androidx.compose.runtime.staticCompositionLocalOf {
    QuietSignalPalette(Color.Unspecified, Color.Unspecified, Color.Unspecified, Color.Unspecified,
        Color.Unspecified, Color.Unspecified, Color.Unspecified, Color.Unspecified, Color.Unspecified, Color.Unspecified)
}

@Composable
fun quietSignalPalette(dark: Boolean): QuietSignalPalette = if (dark) QuietSignalPalette(
    textTertiary = Color(0xFF8F9C93), outgoingMessage = Color(0xFF243B49), incomingMessage = Color(0xFF1A2720),
    outline = Color(0xFF2B3931), success = Color(0xFF8AD2AE), warning = Color(0xFFF3C66D), danger = Color(0xFFFFB4AB),
    brandContainer = Color(0xFF203A2D), surfaceRaised = Color(0xFF1D2922), surfaceInset = Color(0xFF24332A),
) else QuietSignalPalette(
    // The proposed #778179 is only 4.04:1 against white; this darker refinement
    // preserves the warm green-gray hue while meeting AA for normal text.
    textTertiary = Color(0xFF6B756D), outgoingMessage = Color(0xFFDCEBF2), incomingMessage = Color.White,
    outline = Color(0xFFE0DED5), success = Color(0xFF216B4F), warning = Color(0xFF8A5600), danger = Color(0xFFB3261E),
    brandContainer = Color(0xFFDCECE3), surfaceRaised = Color(0xFFF0EEE7), surfaceInset = Color(0xFFE9E6DD),
)

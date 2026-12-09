package com.voicelogger.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.voicelogger.app.recorder.Phase

// Brand colours
val Indigo = Color(0xFF4F46E5)
val IndigoLight = Color(0xFF818CF8)

// One colour per recorder state, used everywhere (orb, pills, notification…)
val ListeningTeal = Color(0xFF0D9488)
val VoiceAmber = Color(0xFFF59E0B)
val RecordingRed = Color(0xFFE11D48)
val SavingViolet = Color(0xFF7C3AED)
val PausedSlate = Color(0xFF64748B)
val SuccessGreen = Color(0xFF16A34A)

fun phaseColor(phase: Phase): Color = when (phase) {
    Phase.LISTENING -> ListeningTeal
    Phase.VOICE_DETECTED -> VoiceAmber
    Phase.RECORDING -> RecordingRed
    Phase.SAVING -> SavingViolet
    Phase.PAUSED_CALL -> PausedSlate
    Phase.STARTING -> IndigoLight
    Phase.ERROR -> RecordingRed
    Phase.STOPPED -> Indigo
}

val LightColors = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = ListeningTeal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF042F2E),
    tertiary = Color(0xFFDB2777),
    background = Color(0xFFF4F5FA),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFF4F5FA),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE7E9F2),
    onSurfaceVariant = Color(0xFF5B6275),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF0F1F7),
    surfaceContainerHighest = Color(0xFFE9EBF3),
    outline = Color(0xFFC3C7D4),
    outlineVariant = Color(0xFFE2E4ED),
    error = Color(0xFFDC2626),
)

val DarkColors = darkColorScheme(
    primary = IndigoLight,
    onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(0xFF312E81),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF042F2E),
    secondaryContainer = Color(0xFF134E4A),
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = Color(0xFFF472B6),
    background = Color(0xFF0E1016),
    onBackground = Color(0xFFE5E7EB),
    surface = Color(0xFF0E1016),
    onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF232733),
    onSurfaceVariant = Color(0xFF9CA3B4),
    surfaceContainerLowest = Color(0xFF12151C),
    surfaceContainerLow = Color(0xFF171A22),
    surfaceContainer = Color(0xFF171A22),
    surfaceContainerHigh = Color(0xFF1E222C),
    surfaceContainerHighest = Color(0xFF262A35),
    outline = Color(0xFF4B5263),
    outlineVariant = Color(0xFF262A35),
    error = Color(0xFFF87171),
)

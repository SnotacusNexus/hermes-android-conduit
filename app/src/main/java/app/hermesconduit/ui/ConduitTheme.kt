package app.hermesconduit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Conduit design tokens ported from the iOS app's `Conduit/Theme.swift` (see
 * docs/IOS_UI_REFERENCE.md). iOS picks its accent in Settings > Appearance (#697) from six
 * presets (amber default) or a custom colour; the shades below are the sRGB literals from
 * `ConduitAccentChoice.color(dark:)` / `softColor(dark:)`.
 */
enum class ConduitAccentChoice(
    val key: String,
    val label: String,
    val lightAccent: Color,
    val darkAccent: Color,
    val lightSoft: Color,
    val darkSoft: Color,
) {
    Amber("amber", "Amber", Color(0xFF8C5E21), Color(0xFFE0AB47), Color(0xFFAB7D47), Color(0xFFFAD47A)),
    Blue("blue", "Blue", Color(0xFF1F5CCC), Color(0xFF5494FA), Color(0xFF457AD9), Color(0xFF94C2FF)),
    Green("green", "Green", Color(0xFF177845), Color(0xFF4CB878), Color(0xFF368F5E), Color(0xFF8ADBA3)),
    Teal("teal", "Teal", Color(0xFF0A7382), Color(0xFF38B2BF), Color(0xFF298C99), Color(0xFF80DBE3)),
    Purple("purple", "Purple", Color(0xFF6E47CC), Color(0xFF9E7AF5), Color(0xFF8A69D9), Color(0xFFC9B2FF)),
    Pink("pink", "Pink", Color(0xFFC23070), Color(0xFFED6BA3), Color(0xFFD4598F), Color(0xFFFFA6C9));

    fun accent(dark: Boolean): Color = if (dark) darkAccent else lightAccent
    fun soft(dark: Boolean): Color = if (dark) darkSoft else lightSoft

    companion object {
        val default = Amber
        fun fromKey(key: String?): ConduitAccentChoice =
            entries.firstOrNull { it.key == key } ?: default
    }
}

/** Fixed iOS tokens that are not part of the accent pick (Theme.swift, lines 56-78, 657-661). */
object ConduitColors {
    /** ConduitBackdrop.base — dark / light. */
    val BackdropDark = Color(0xFF0B0D12)
    val BackdropLight = Color(0xFFF0F2FA)
    /** conduitAura: the blue drifting glow (fixed, not accent-derived). */
    val Aura = Color(0xFF6194FA)

    val AttentionDark = Color(0xFFF5A63D)
    val AttentionLight = Color(0xFF995405)
    val SuccessDark = Color(0xFF61CC80)
    val SuccessLight = Color(0xFF218745)
    val ScheduledDark = Color(0xFFAB8FFA)
    val ScheduledLight = Color(0xFF7052CC)
    val VoiceDark = Color(0xFFBD87FA)
    val VoiceLight = Color(0xFF824FD1)

    // iOS system red: #D70015 (light, readable on white) / #FF453A (dark).
    val ErrorDark = Color(0xFFFF453A)
    val ErrorLight = Color(0xFFD70015)
    val ErrorContainerDark = Color(0xFF5C1A15)
    val OnErrorContainerDark = Color(0xFFFFDAD6)
    val ErrorContainerLight = Color(0xFFFFDAD6)
    val OnErrorContainerLight = Color(0xFF410002)

    // Elevated surfaces (iOS secondarySystemBackground #1C1C1E / #F2F2F7, shifted to the
    // backdrop's blue-black hue for dark mode).
    val SurfaceDark = Color(0xFF10131A)
    val SurfaceVariantDark = Color(0xFF1A1E27)
    val OnSurfaceDark = Color(0xFFF2F3F7)
    val OnSurfaceVariantDark = Color(0xFF9A9FAD)
    val OutlineDark = Color(0xFF353A46)
    val OutlineVariantDark = Color(0xFF232833)

    val SurfaceLight = Color(0xFFFFFFFF)
    val SurfaceVariantLight = Color(0xFFF2F2F7)
    val OnSurfaceLight = Color(0xFF111318)
    val OnSurfaceVariantLight = Color(0xFF5F6470)
    val OutlineLight = Color(0xFFC9CDD8)
    val OutlineVariantLight = Color(0xFFE1E4ED)

    /**
     * ConduitAccentChoice.markColor(on:): black or white, whichever has the higher WCAG
     * contrast (they cross at a relative luminance of about 0.179).
     */
    fun markColor(on: Color): Color = if (on.luminance() > 0.179f) Color.Black else Color.White

    /** iOS sent-bubble gradient stop: the light-mode accent at 80 % brightness, opaque. */
    fun bubbleShade(accentLight: Color): Color =
        Color(red = accentLight.red * 0.8f, green = accentLight.green * 0.8f, blue = accentLight.blue * 0.8f, alpha = 1f)
}

/**
 * Material 3 ColorScheme built from the iOS tokens.
 *
 * - primary = accent (light shade in light mode, dark shade in dark mode); onPrimary = markColor.
 * - primaryContainer = the sent-bubble fill (iOS always uses the *light* accent so white text
 *   keeps 4.5:1), onPrimaryContainer = white.
 * - secondary / secondaryContainer = accentSoft / the quiet assistant bubble card.
 * - surfaceVariant = tool/system cards (conduitSurface).
 * - tertiary = conduitVoice (Hermes speaking violet).
 * - background = transparent so the [ConduitBackdrop] shows through every Scaffold; onBackground
 *   still carries the primary text colour.
 */
fun conduitColorScheme(
    dark: Boolean,
    choice: ConduitAccentChoice = ConduitAccentChoice.default,
): ColorScheme {
    val accent = choice.accent(dark)
    val soft = choice.soft(dark)
    val bubble = choice.lightAccent // iOS bubbleColor = color(dark: false) in both modes
    return if (dark) {
        darkColorScheme(
            primary = accent,
            onPrimary = ConduitColors.markColor(accent),
            primaryContainer = bubble,
            onPrimaryContainer = Color.White,
            inversePrimary = accent,
            secondary = soft,
            onSecondary = ConduitColors.markColor(soft),
            secondaryContainer = Color(0xFF141821),
            onSecondaryContainer = ConduitColors.OnSurfaceDark,
            tertiary = ConduitColors.VoiceDark,
            onTertiary = ConduitColors.markColor(ConduitColors.VoiceDark),
            tertiaryContainer = Color(0xFF2C1B44),
            onTertiaryContainer = Color(0xFFE9D7FF),
            background = Color.Transparent,
            onBackground = ConduitColors.OnSurfaceDark,
            surface = ConduitColors.SurfaceDark,
            onSurface = ConduitColors.OnSurfaceDark,
            surfaceVariant = ConduitColors.SurfaceVariantDark,
            onSurfaceVariant = ConduitColors.OnSurfaceVariantDark,
            surfaceTint = accent,
            inverseSurface = Color(0xFFEDEEF3),
            inverseOnSurface = Color(0xFF15171C),
            error = ConduitColors.ErrorDark,
            onError = ConduitColors.markColor(ConduitColors.ErrorDark),
            errorContainer = ConduitColors.ErrorContainerDark,
            onErrorContainer = ConduitColors.OnErrorContainerDark,
            outline = ConduitColors.OutlineDark,
            outlineVariant = ConduitColors.OutlineVariantDark,
            scrim = Color.Black,
            surfaceBright = Color(0xFF262B37),
            surfaceDim = ConduitColors.BackdropDark,
            surfaceContainerLowest = ConduitColors.BackdropDark,
            surfaceContainerLow = Color(0xFF10131A),
            surfaceContainer = Color(0xFF141821),
            surfaceContainerHigh = Color(0xFF1A1E28),
            surfaceContainerHighest = Color(0xFF212633),
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = ConduitColors.markColor(accent),
            primaryContainer = bubble,
            onPrimaryContainer = Color.White,
            inversePrimary = choice.darkAccent,
            secondary = soft,
            onSecondary = ConduitColors.markColor(soft),
            secondaryContainer = ConduitColors.SurfaceVariantLight,
            onSecondaryContainer = ConduitColors.OnSurfaceLight,
            tertiary = ConduitColors.VoiceLight,
            onTertiary = ConduitColors.markColor(ConduitColors.VoiceLight),
            tertiaryContainer = Color(0xFFEFE0FF),
            onTertiaryContainer = Color(0xFF2B1452),
            background = Color.Transparent,
            onBackground = ConduitColors.OnSurfaceLight,
            surface = ConduitColors.SurfaceLight,
            onSurface = ConduitColors.OnSurfaceLight,
            surfaceVariant = ConduitColors.SurfaceVariantLight,
            onSurfaceVariant = ConduitColors.OnSurfaceVariantLight,
            surfaceTint = accent,
            inverseSurface = Color(0xFF2A2C33),
            inverseOnSurface = ConduitColors.SurfaceVariantLight,
            error = ConduitColors.ErrorLight,
            onError = ConduitColors.markColor(ConduitColors.ErrorLight),
            errorContainer = ConduitColors.ErrorContainerLight,
            onErrorContainer = ConduitColors.OnErrorContainerLight,
            outline = ConduitColors.OutlineLight,
            outlineVariant = ConduitColors.OutlineVariantLight,
            scrim = Color.Black,
            surfaceBright = Color.White,
            surfaceDim = Color(0xFFE2E5EF),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFF8F9FC),
            surfaceContainer = Color(0xFFF2F3F7),
            surfaceContainerHigh = Color(0xFFECEEF5),
            surfaceContainerHighest = Color(0xFFE5E8F0),
        )
    }
}

/** SF Pro sizes observed in the iOS V2 views (docs/IOS_UI_REFERENCE.md §3), on Roboto here. */
private fun ts(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = weight,
)

val ConduitTypography = Typography(
    headlineMedium = ts(26, 32, FontWeight.SemiBold),
    headlineSmall = ts(24, 30, FontWeight.SemiBold),
    titleLarge = ts(22, 28, FontWeight.SemiBold), // TopAppBar screen title
    titleMedium = ts(16, 22, FontWeight.SemiBold), // section header / list row title
    titleSmall = ts(15, 20, FontWeight.Medium),
    bodyLarge = ts(16, 23),
    bodyMedium = ts(15, 21), // transcript body
    bodySmall = ts(13, 18), // previews, captions
    labelLarge = ts(15, 20, FontWeight.SemiBold), // buttons
    labelMedium = ts(13, 18, FontWeight.Medium),
    labelSmall = ts(11, 15, FontWeight.Medium),
)

/** iOS radii: cards/list rows 13-20, glass controls 18-22, tab capsule 28, pills 8-12. */
val ConduitShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * The iOS "living canvas" (ConduitBackdrop, Theme.swift ~525-750): backdrop base
 * (#0B0D12 dark / #F0F2FA light), a 5 % accent wash in light mode, a warm accent glow drifting
 * top-left, the blue aura near the bottom right, and a black bottom shade in dark mode.
 * Screens draw on top because the scheme's `background` is transparent.
 */
@Composable
fun ConduitBackdrop(
    dark: Boolean,
    accent: Color,
    content: @Composable () -> Unit,
) {
    val base = if (dark) ConduitColors.BackdropDark else ConduitColors.BackdropLight
    Box(
        Modifier
            .fillMaxSize()
            .background(base)
            .drawBehind {
                val w = size.width
                val h = size.height
                if (!dark) drawRect(accent.copy(alpha = 0.05f))
                // Warm glow: upper left, accent at 0.20 dark / 0.24 light (Theme.swift 642).
                val warmCenter = Offset(w * 0.08f, h * 0.06f)
                val warmRadius = w * 0.95f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = if (dark) 0.20f else 0.24f), accent.copy(alpha = 0f)),
                        center = warmCenter,
                        radius = warmRadius,
                    ),
                    radius = warmRadius,
                    center = warmCenter,
                )
                // Blue aura: bottom right, 0.14 dark / 0.10 light (Theme.swift 643).
                val auraCenter = Offset(w * 0.92f, h * 0.86f)
                val auraRadius = w * 0.90f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ConduitColors.Aura.copy(alpha = if (dark) 0.14f else 0.10f),
                            ConduitColors.Aura.copy(alpha = 0f),
                        ),
                        center = auraCenter,
                        radius = auraRadius,
                    ),
                    radius = auraRadius,
                    center = auraCenter,
                )
                // Bottom shade: black 0.18 from centre to bottom edge in dark mode.
                if (dark) {
                    drawRect(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.18f)),
                            startY = h * 0.5f,
                            endY = h,
                        )
                    )
                }
            },
    ) { content() }
}

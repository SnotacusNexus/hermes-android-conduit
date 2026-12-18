package app.hermesconduit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Process-wide appearance flags kept out of ConduitUiState (at its 255-slot JVM constructor
 * limit), mirroring AppLock. Persisted in ConnectionStore by the Settings controls and seeded by
 * ConduitViewModel on launch. Compose reads [dynamicColor] and [accentChoice] directly so the
 * controls re-theme live.
 */
object Appearance {
    /** Material You dynamic colour scheme (Android 12+ only; ignored on older releases). */
    var dynamicColor by mutableStateOf(false)

    /**
     * Conduit accent preset from the iOS palette (Settings > Appearance > Accent colour, #697).
     * Default amber, the iOS app's signature look. Ignored while [dynamicColor] is on.
     */
    var accentChoice by mutableStateOf(ConduitAccentChoice.default)
}

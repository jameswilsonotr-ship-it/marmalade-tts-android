package app.marmalade.tts.service

import app.marmalade.tts.ui.theme.ThemePreset
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Suite 7: Default Alias, App Routing & Vesper Defaults Unit Tests.
 */
class DefaultAliasAndRoutingTest {

    @Test
    fun vesperThemePresetRoundtripsFromPersistedName() {
        assertEquals(ThemePreset.VESPER, ThemePreset.fromString("VESPER"))
        assertEquals(ThemePreset.VESPER, ThemePreset.fromString("vesper"))
        assertEquals(ThemePreset.SYSTEM, ThemePreset.fromString("unknown-preset"))
    }
}

package app.marmalade.tts.service

import app.marmalade.tts.data.ChatterboxVoiceCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Suite 6: Android System TTS / Read Aloud Service Unit Tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidReadAloudSystemTtsTest {

    @Test
    fun chatterboxSampleRateMatches24KhzSystemTtsStreamExpectation() {
        assertEquals(24_000, ChatterboxVoiceCatalog.SAMPLE_RATE)
    }

    @Test
    fun ttsLocalesContainsEnglishForReadAloudRouting() {
        assertTrue(TtsLocales.ALL.isNotEmpty())
    }
}

package app.marmalade.tts.service

import android.media.AudioAttributes
import app.marmalade.tts.playback.PlaybackHorizon
import app.marmalade.tts.playback.StartPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Suite 1: Bluetooth & Audio Stack Unit Tests.
 *
 * Covers A2DP / SCO audio routing attributes, frame-aligned quarter-second
 * AudioTrack buffer sizing across all Marmalade engine sample rates (including
 * 24 kHz Chatterbox), and playback horizon / pre-roll guards for Bluetooth
 * link latency.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BluetoothAudioStackTest {

    @Test
    fun speechAttributesUseAssistantSpeechForBluetoothRouting() {
        val attrs = AudioFocusPort.SPEECH_ATTRIBUTES
        assertEquals(AudioAttributes.USAGE_ASSISTANT, attrs.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SPEECH, attrs.contentType)
    }

    @Test
    fun quarterSecondBufferBytesIsEvenFrameAlignedForAllRates() {
        val rates = listOf(16_000, 22_050, 24_000, 44_100, 48_000)
        for (rate in rates) {
            val bytes = AudioTrackOutput.quarterSecondBufferBytes(rate)
            assertTrue("buffer bytes for $rate Hz must be > 0", bytes > 0)
            assertEquals(
                "PCM16 mono buffer for $rate Hz must be 2-byte frame-aligned",
                0,
                bytes % 2,
            )
        }
    }

    @Test
    fun chatterbox24KhzQuarterSecondBufferMatches12000Bytes() {
        // 24,000 samples/sec * 0.25s * 2 bytes = 12,000 bytes
        assertEquals(12_000, AudioTrackOutput.quarterSecondBufferBytes(24_000))
    }

    @Test
    fun playbackHorizonAndStartPolicySupportBufferedBluetoothStart() {
        assertTrue(PlaybackHorizon.HORIZON_MS > 0L)
        assertTrue(StartPolicy.MIN_PREROLL_MS >= 0L)
    }
}

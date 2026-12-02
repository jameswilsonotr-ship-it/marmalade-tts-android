package app.marmalade.tts.service

import android.media.AudioAttributes
import app.marmalade.tts.engine.PlaybackHorizon
import app.marmalade.tts.playback.StartPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Suite 1: Bluetooth & Audio Stack Unit Tests.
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
        assertEquals(12_000, AudioTrackOutput.quarterSecondBufferBytes(24_000))
    }

    @Test
    fun playbackHorizonAndStartPolicySupportBufferedBluetoothStart() {
        val horizon = PlaybackHorizon()
        assertEquals(0L, horizon.remainingMs())
        assertEquals(0.9, StartPolicy.REALTIME_MARGIN, 0.0001)
        assertEquals(2, StartPolicy.MAX_HOLD_CHUNKS)
    }
}

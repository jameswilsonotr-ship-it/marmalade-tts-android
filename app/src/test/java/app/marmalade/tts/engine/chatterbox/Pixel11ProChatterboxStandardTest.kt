package app.marmalade.tts.engine.chatterbox

import androidx.test.core.app.ApplicationProvider
import app.marmalade.tts.data.ChatterboxVoiceCatalog
import app.marmalade.tts.install.EngineCatalog
import app.marmalade.tts.perf.CpuClusterDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Suite 2: Pixel 11 Pro x Chatterbox ONNX (Standard) Unit Tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Pixel11ProChatterboxStandardTest {

    @Test
    fun tensorG6ClusterTopologyExcludesLonePrimeCoreWhenTwoPerfRemain() {
        // Simulated Pixel 11 Pro Tensor-style 1 + 3 + 4 cluster layout
        val clusters = listOf(
            CpuClusterDetector.Cluster(maxFreqKhz = 1_950_000L, cpuCount = 4), // efficiency
            CpuClusterDetector.Cluster(maxFreqKhz = 2_850_000L, cpuCount = 3), // perf
            CpuClusterDetector.Cluster(maxFreqKhz = 3_400_000L, cpuCount = 1), // prime
        )
        assertEquals(3, CpuClusterDetector.threadsFor(clusters))
    }

    @Test
    fun chatterboxStandardDescriptorAndFilesAreComplete() {
        val desc = EngineCatalog.byName(ChatterboxVoiceCatalog.ENGINE)
        assertNotNull(desc)
        val files = desc!!.archive.remoteFiles
        assertTrue(files.any { it.relativePath.contains("speech_encoder") })
        assertTrue(files.any { it.relativePath.contains("embed_tokens") })
        assertTrue(files.any { it.relativePath.contains("language_model") })
        assertTrue(files.any { it.relativePath.contains("conditional_decoder") })
        assertTrue(files.any { it.relativePath == "tokenizer.json" })
        assertTrue(files.any { it.relativePath == "default_voice.wav" })
    }

    @Test
    fun chatterboxDirectEngineInitializesCleanlyUninstalled() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val engine = ChatterboxDirectEngine(ctx)
        assertEquals(ChatterboxVoiceCatalog.ENGINE, engine.engineName)
        assertEquals(24_000, engine.sampleRate)
    }
}

package app.marmalade.tts.engine.chatterbox

import app.marmalade.tts.data.ChatterboxVoiceCatalog
import app.marmalade.tts.install.EngineCatalog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Suite 5: All-Android x Chatterbox Turbo ONNX Unit Tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34])
class AllAndroidChatterboxTurboTest {

    @Test
    fun turboUsesCpuCompatibleFp32ActivationsAcrossAllApiLevels() {
        val desc = EngineCatalog.byName(ChatterboxVoiceCatalog.TURBO_ENGINE)!!
        assertTrue(desc.archive.remoteFiles.none { it.relativePath.contains("f16", ignoreCase = true) })
        assertTrue(desc.archive.remoteFiles.all { it.url.startsWith("https://huggingface.co/") })
        assertTrue(desc.archive.remoteFiles.all { it.sizeBytes > 0L })
    }

    @Test
    fun turboVoicesAreIsolatedFromStandardVoices() {
        val turboVoices = ChatterboxVoiceCatalog.voicesForEngine(ChatterboxVoiceCatalog.TURBO_ENGINE)
        assertTrue(turboVoices.isNotEmpty())
        assertFalse(turboVoices.any { it.engine == ChatterboxVoiceCatalog.ENGINE })
    }
}

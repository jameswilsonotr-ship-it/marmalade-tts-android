package app.marmalade.tts.engine.chatterbox

import androidx.test.core.app.ApplicationProvider
import app.marmalade.tts.data.ChatterboxVoiceCatalog
import app.marmalade.tts.install.EngineCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Suite 3: Pixel 11 Pro x Chatterbox Turbo ONNX Unit Tests.
 *
 * Regression guard for the Pixel 11 Pro BiasGelu(float16) CPUExecutionProvider
 * failure: ensures Chatterbox Turbo pulls FP32-activation q4 ONNX models
 * rather than q4f16 ONNX models.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Pixel11ProChatterboxTurboTest {

    @Test
    fun turboDoesNotUseFloat16ActivationsThatFailBiasGeluOnCpuEp() {
        val desc = EngineCatalog.byName(ChatterboxVoiceCatalog.TURBO_ENGINE)
        assertNotNull(desc)
        val onnxPaths = desc!!.archive.remoteFiles.map { it.relativePath }
        assertTrue(onnxPaths.isNotEmpty())
        for (path in onnxPaths) {
            assertFalse(
                "Turbo must not ship f16 ONNX ($path) because CPUExecutionProvider lacks BiasGelu(float16)",
                path.contains("f16", ignoreCase = true),
            )
        }
        assertTrue(onnxPaths.any { it.endsWith("_q4.onnx") })
    }

    @Test
    fun turboEngineSampleRateAndIdentityMatchCatalog() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val engine = ChatterboxTurboEngine(ctx)
        assertEquals(ChatterboxVoiceCatalog.TURBO_ENGINE, engine.engineName)
        assertEquals(24_000, engine.sampleRate)
    }
}

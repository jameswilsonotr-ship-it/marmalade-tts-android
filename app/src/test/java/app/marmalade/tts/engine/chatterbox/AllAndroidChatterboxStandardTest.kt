package app.marmalade.tts.engine.chatterbox

import app.marmalade.tts.data.ChatterboxVoiceCatalog
import app.marmalade.tts.install.EngineCatalog
import app.marmalade.tts.perf.CpuClusterDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Suite 4: All-Android x Chatterbox ONNX (Standard) Unit Tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34])
class AllAndroidChatterboxStandardTest {

    @Test
    fun cpuClusterDetectorHandlesLegacyAndDualClusterDevices() {
        val singleTier = listOf(CpuClusterDetector.Cluster(1_800_000L, 4))
        assertEquals(3, CpuClusterDetector.threadsFor(singleTier))

        val dualTier = listOf(
            CpuClusterDetector.Cluster(1_800_000L, 4),
            CpuClusterDetector.Cluster(2_400_000L, 4),
        )
        assertEquals(4, CpuClusterDetector.threadsFor(dualTier))
    }

    @Test
    fun allStandardChatterboxVoicesBelongToChatterboxEngine() {
        val voices = ChatterboxVoiceCatalog.voicesForEngine(ChatterboxVoiceCatalog.ENGINE)
        assertTrue(voices.isNotEmpty())
        assertTrue(voices.all { it.engine == ChatterboxVoiceCatalog.ENGINE })
    }

    @Test
    fun standardChatterboxMetaKeyIsDeterministicAcrossAndroidVersions() {
        val desc = EngineCatalog.byName(ChatterboxVoiceCatalog.ENGINE)!!
        assertTrue(desc.archive.effectiveMetaKey().startsWith("remote:"))
        assertTrue(desc.archive.holdsSameFiles(desc.archive.effectiveMetaKey()))
    }
}

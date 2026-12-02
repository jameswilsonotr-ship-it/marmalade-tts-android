package app.marmalade.tts.data

import app.marmalade.tts.data.db.VoiceMeta

/**
 * Static catalog for the on-device Chatterbox ONNX engines
 * (`chatterbox-onnx` and `chatterbox-turbo-onnx`), served by
 * [app.marmalade.tts.engine.chatterbox.ChatterboxDirectEngine] and
 * [app.marmalade.tts.engine.chatterbox.ChatterboxTurboEngine].
 */
object ChatterboxVoiceCatalog {

    const val ENGINE = "chatterbox-onnx"
    const val TURBO_ENGINE = "chatterbox-turbo-onnx"
    const val SAMPLE_RATE = 24000

    const val DEFAULT_VOICE_KEY = "default"
    const val DEFAULT_VOICE_ID = "$ENGINE:$DEFAULT_VOICE_KEY"
    const val TURBO_DEFAULT_VOICE_ID = "$TURBO_ENGINE:$DEFAULT_VOICE_KEY"

    val CREDIT = VoiceCredit(source = "Resemble AI", license = "MIT")

    val standardVoices: List<VoiceMeta> = listOf(
        VoiceMeta(
            id = DEFAULT_VOICE_ID,
            engine = ENGINE,
            displayName = "Chatterbox Default",
            languageCode = "en-US",
            sampleRate = SAMPLE_RATE,
            gender = "female",
            isInstalled = false,
            sortOrder = 0,
        ),
    )

    val turboVoices: List<VoiceMeta> = listOf(
        VoiceMeta(
            id = TURBO_DEFAULT_VOICE_ID,
            engine = TURBO_ENGINE,
            displayName = "Chatterbox Turbo Default",
            languageCode = "en-US",
            sampleRate = SAMPLE_RATE,
            gender = "female",
            isInstalled = false,
            sortOrder = 0,
        ),
    )

    val voices: List<VoiceMeta> = standardVoices + turboVoices
}

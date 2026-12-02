package app.marmalade.tts.engine.chatterbox

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import app.marmalade.tts.audio.TextChunker
import app.marmalade.tts.data.ChatterboxVoiceCatalog
import app.marmalade.tts.engine.EngineNotInstalledException
import app.marmalade.tts.engine.SynthAudio
import app.marmalade.tts.engine.TtsEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Direct ONNX Runtime engine for 4-session Chatterbox models (`speech_encoder`,
 * `embed_tokens`, `language_model`, `conditional_decoder`) at 24 kHz mono PCM16.
 */
@Singleton
open class ChatterboxDirectEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) : TtsEngine {

    override val engineName: String = ChatterboxVoiceCatalog.ENGINE
    override val sampleRate: Int = ChatterboxVoiceCatalog.SAMPLE_RATE
    override val maxInputChars: Int = DEFAULT_MAX_CHARS
    override val supportsNativeSpeed: Boolean = false

    private val engineDir: File
        get() = File(context.filesDir, "engines/$engineName")

    private val loadLock = Mutex()
    private val synthLock = Mutex()

    @Volatile
    private var loaded: Boolean = false

    private var ortEnv: OrtEnvironment? = null
    private val sessions = LinkedHashMap<String, OrtSession>()
    private var tokenizer: ChatterboxTokenizer? = null
    private var cachedRefSamples: FloatArray? = null

    override fun isInstalled(): Boolean {
        val dir = engineDir
        if (!dir.isDirectory) return false
        val files = collectModelFiles(dir)
        val onnxFiles = files.filter { it.name.endsWith(".onnx", ignoreCase = true) && it.length() > 0L }
        val hasTokenizer = files.any { it.name.equals("tokenizer.json", ignoreCase = true) && it.length() > 0L }
        if (!hasTokenizer || onnxFiles.isEmpty()) return false
        return REQUIRED_COMPONENTS.all { component ->
            onnxFiles.any { it.nameWithoutExtension.contains(component, ignoreCase = true) }
        }
    }

    override fun isLoaded(): Boolean = loaded

    override fun ensureModelLoaded() {
        if (loaded) return
        runBlocking(Dispatchers.IO) {
            loadLock.withLock {
                if (loaded) return@withLock
                if (!isInstalled()) {
                    throw EngineNotInstalledException(engineName)
                }

                val files = collectModelFiles(engineDir)
                val onnxFiles = files.filter { it.name.endsWith(".onnx", ignoreCase = true) && it.length() > 0L }
                val env = OrtEnvironment.getEnvironment()
                val threadCount = min(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
                val sessionOpts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(threadCount)
                    setInterOpNumThreads(1)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    addConfigEntry("session.intra_op.allow_spinning", "1")
                }

                try {
                    val tok = ChatterboxTokenizer.fromModelFiles(files)
                    val opened = LinkedHashMap<String, OrtSession>(onnxFiles.size)
                    try {
                        for (onnxFile in onnxFiles) {
                            val key = onnxFile.nameWithoutExtension.lowercase()
                            opened[key] = env.createSession(onnxFile.absolutePath, sessionOpts)
                        }
                    } catch (t: Throwable) {
                        opened.values.forEach { runCatching { it.close() } }
                        throw IllegalStateException("ONNX Runtime failed to load $engineName: ${t.message}", t)
                    }

                    ortEnv = env
                    sessions.clear()
                    sessions.putAll(opened)
                    tokenizer = tok
                    cachedRefSamples = loadOrGenerateDefaultSpeakerPcm(engineDir, files)
                    loaded = true
                } finally {
                    runCatching { sessionOpts.close() }
                }
            }
        }
    }

    override fun release() {
        loaded = false
        runBlocking(Dispatchers.IO) {
            loadLock.withLock {
                synthLock.withLock {
                    loaded = false
                    sessions.values.forEach { runCatching { it.close() } }
                    sessions.clear()
                    tokenizer = null
                    cachedRefSamples = null
                    ortEnv = null
                }
            }
        }
    }

    override suspend fun synthesize(
        text: String,
        voiceId: String,
        speed: Float,
        phonemizationLanguage: String?,
        expressiveness: Float?,
        sentencePauseMs: Int,
    ): SynthAudio = withContext(Dispatchers.Default) {
        ensureModelLoaded()
        val chunks = TextChunker.chunk(text, maxChars = maxInputChars)
        if (chunks.isEmpty()) {
            return@withContext SynthAudio(pcm = ShortArray(0), sampleRate = sampleRate)
        }

        val pauseSamples = if (sentencePauseMs > 0) (sampleRate * sentencePauseMs) / 1000 else 0
        val rendered = ArrayList<ShortArray>(chunks.size)
        var addedSilence = 0

        synthLock.withLock {
            val exaggeration = (expressiveness ?: DEFAULT_EXAGGERATION).coerceIn(0f, 1.5f)
            chunks.forEachIndexed { idx, chunkText ->
                currentCoroutineContext().ensureActive()
                val floats = synthesizeChunkLocked(chunkText, exaggeration)
                rendered.add(floatsToPcm16(floats))
                if (pauseSamples > 0 && idx < chunks.lastIndex) {
                    rendered.add(ShortArray(pauseSamples))
                    addedSilence += pauseSamples
                }
            }
        }

        val totalSize = rendered.sumOf { it.size }
        val out = ShortArray(totalSize)
        var offset = 0
        for (piece in rendered) {
            piece.copyInto(out, destinationOffset = offset)
            offset += piece.size
        }
        SynthAudio(pcm = out, sampleRate = sampleRate, addedSilence = addedSilence)
    }

    override fun synthesizeStream(
        text: String,
        voiceId: String,
        speed: Float,
        phonemizationLanguage: String?,
        playbackRate: Float,
        expressiveness: Float?,
        sentencePauseMs: Int,
    ): Flow<SynthAudio> = flow {
        ensureModelLoaded()
        val chunks = TextChunker.chunk(text, maxChars = maxInputChars)
        if (chunks.isEmpty()) return@flow

        val pauseSamples = if (sentencePauseMs > 0) (sampleRate * sentencePauseMs) / 1000 else 0
        val exaggeration = (expressiveness ?: DEFAULT_EXAGGERATION).coerceIn(0f, 1.5f)

        chunks.forEachIndexed { idx, chunkText ->
            currentCoroutineContext().ensureActive()
            val pcm = synthLock.withLock {
                floatsToPcm16(synthesizeChunkLocked(chunkText, exaggeration))
            }
            if (pauseSamples > 0 && idx < chunks.lastIndex) {
                val withPause = ShortArray(pcm.size + pauseSamples)
                pcm.copyInto(withPause)
                emit(
                    SynthAudio(
                        pcm = withPause,
                        sampleRate = sampleRate,
                        resumePoint = true,
                        addedSilence = pauseSamples,
                    ),
                )
            } else {
                emit(SynthAudio(pcm = pcm, sampleRate = sampleRate, resumePoint = true))
            }
        }
    }.flowOn(Dispatchers.Default)

    private suspend fun synthesizeChunkLocked(
        chunkText: String,
        exaggeration: Float,
    ): FloatArray {
        val env = ortEnv ?: throw IllegalStateException("$engineName is not loaded.")
        val speechEncoder = findSession("speech_encoder")
        val embedTokens = findSession("embed_tokens")
        val languageModel = findSession("language_model")
        val condDecoder = findSession("conditional_decoder")
        val activeTok = tokenizer ?: ChatterboxTokenizer.fromJsonStrings(null)
        val refPcm = cachedRefSamples ?: generateSyntheticSpeakerPcm()

        val textTokenIds = activeTok.encode(chunkText, addSpecialTokens = true)
        val isTurboStyle = !embedTokens.inputNames.any { it.contains("exag", ignoreCase = true) }
        val repPenalty = activeTok.defaultRepetitionPenalty ?: DEFAULT_REPETITION_PENALTY

        val encInputs = LinkedHashMap<String, OnnxTensor>(1)
        var encResult: OrtSession.Result? = null
        var prevLmResult: OrtSession.Result? = null
        val initialPastTensors = ArrayList<OnnxTensor>()

        try {
            val audioInputName = speechEncoder.inputNames.firstOrNull() ?: "audio_values"
            encInputs[audioInputName] = createFloatTensor(env, refPcm, longArrayOf(1L, refPcm.size.toLong()))
            encResult = speechEncoder.run(encInputs)
            encInputs.values.forEach { runCatching { it.close() } }
            encInputs.clear()

            val condEmbTensor = encResult[0] as OnnxTensor
            val promptTokenTensor = encResult[1] as OnnxTensor
            val speakerEmbTensor = encResult[2] as OnnxTensor
            val speakerFeatTensor = encResult[3] as OnnxTensor

            val promptTokens = extractLongArray(promptTokenTensor)
            val lmInputInfo = languageModel.inputInfo
            val lmInputNames = languageModel.inputNames
            val lmNeedsPositionIds = lmInputNames.contains("position_ids")

            val pastEntries = lmInputNames.filter { it.startsWith("past_key_values.") }
            val currentPastMap = LinkedHashMap<String, OnnxTensor>(pastEntries.size)
            for (pastName in pastEntries) {
                val info = lmInputInfo[pastName]?.info as? TensorInfo
                val rawShape = info?.shape
                val numHeads = rawShape?.getOrNull(1)?.takeIf { it > 0L } ?: 16L
                val headDim = rawShape?.getOrNull(3)?.takeIf { it > 0L } ?: 64L
                val javaType = info?.type ?: OnnxJavaType.FLOAT
                val emptyKv = createEmptyKvTensor(env, longArrayOf(1L, numHeads, 0L, headDim), javaType)
                initialPastTensors.add(emptyKv)
                currentPastMap[pastName] = emptyKv
            }

            val generatedSpeechTokens = ArrayList<Long>(MAX_SPEECH_TOKENS + 1)
            generatedSpeechTokens.add(START_SPEECH_TOKEN)

            var activeInputIds = textTokenIds
            var seqLenTotal = 0L
            var turboLastPos = 0L
            val embedNeedsExag = embedTokens.inputNames.any { it.contains("exag", ignoreCase = true) }
            val embedNeedsPos = embedTokens.inputNames.any { it.contains("position_ids", ignoreCase = true) }

            for (step in 0 until MAX_SPEECH_TOKENS) {
                currentCoroutineContext().ensureActive()

                val embedInputs = LinkedHashMap<String, OnnxTensor>(3)
                var embedResult: OrtSession.Result? = null
                var combinedEmbedTensor: OnnxTensor? = null
                var attnMaskTensor: OnnxTensor? = null
                var lmPosIdsTensor: OnnxTensor? = null

                try {
                    val idsName = embedTokens.inputNames.firstOrNull { it.contains("input_id", ignoreCase = true) }
                        ?: "input_ids"
                    embedInputs[idsName] = createLongTensor(env, activeInputIds, longArrayOf(1L, activeInputIds.size.toLong()))

                    if (embedNeedsPos) {
                        val posArr = if (step == 0) {
                            LongArray(activeInputIds.size) { idx ->
                                if (activeInputIds[idx] >= START_SPEECH_TOKEN) 0L else idx.toLong() - 1L
                            }
                        } else {
                            longArrayOf((step + 1).toLong())
                        }
                        embedInputs["position_ids"] = createLongTensor(env, posArr, longArrayOf(1L, posArr.size.toLong()))
                    }

                    if (embedNeedsExag) {
                        embedInputs["exaggeration"] = createFloatTensor(env, floatArrayOf(exaggeration), longArrayOf(1L))
                    }

                    embedResult = embedTokens.run(embedInputs)
                    val textEmbedTensor = embedResult[0] as OnnxTensor

                    val lmEmbedTensor: OnnxTensor = if (step == 0) {
                        combinedEmbedTensor = concatEmbeddingsAxis1(env, condEmbTensor, textEmbedTensor)
                        combinedEmbedTensor
                    } else {
                        textEmbedTensor
                    }

                    val embedShape = (lmEmbedTensor.info as TensorInfo).shape
                    val stepSeqLen = embedShape.getOrNull(1) ?: 1L
                    seqLenTotal += stepSeqLen

                    val maskArray = LongArray(seqLenTotal.toInt()) { 1L }
                    attnMaskTensor = createLongTensor(env, maskArray, longArrayOf(1L, seqLenTotal))

                    val lmInputs = LinkedHashMap<String, OnnxTensor>(currentPastMap.size + 4)
                    lmInputs["inputs_embeds"] = lmEmbedTensor
                    lmInputs["attention_mask"] = attnMaskTensor

                    if (lmNeedsPositionIds) {
                        val posArr = if (step == 0) {
                            turboLastPos = seqLenTotal - 1L
                            LongArray(seqLenTotal.toInt()) { it.toLong() }
                        } else {
                            turboLastPos += 1L
                            longArrayOf(turboLastPos)
                        }
                        lmPosIdsTensor = createLongTensor(env, posArr, longArrayOf(1L, posArr.size.toLong()))
                        lmInputs["position_ids"] = lmPosIdsTensor
                    }

                    lmInputs.putAll(currentPastMap)

                    val nextLmResult = languageModel.run(lmInputs)
                    prevLmResult?.close()
                    prevLmResult = nextLmResult

                    val logitsTensor = nextLmResult[0] as OnnxTensor
                    val lastLogits = extractLastTokenLogits(logitsTensor)
                    val nextToken = selectNextTokenWithRepetitionPenalty(
                        logits = lastLogits,
                        generatedTokens = generatedSpeechTokens,
                        penalty = repPenalty,
                    )
                    generatedSpeechTokens.add(nextToken)

                    if (nextToken == STOP_SPEECH_TOKEN ||
                        (nextToken != START_SPEECH_TOKEN && nextToken in activeTok.eosTokenIds && step > 4)
                    ) {
                        break
                    }

                    activeInputIds = longArrayOf(nextToken)

                    val resultSize = nextLmResult.size()
                    for ((idx, pastKey) in pastEntries.withIndex()) {
                        val outIdx = idx + 1
                        if (outIdx < resultSize) {
                            currentPastMap[pastKey] = nextLmResult[outIdx] as OnnxTensor
                        }
                    }
                } finally {
                    embedInputs.values.forEach { runCatching { it.close() } }
                    runCatching { combinedEmbedTensor?.close() }
                    runCatching { embedResult?.close() }
                    runCatching { attnMaskTensor?.close() }
                    runCatching { lmPosIdsTensor?.close() }
                }
            }

            runCatching { prevLmResult?.close() }
            prevLmResult = null
            initialPastTensors.forEach { runCatching { it.close() } }
            initialPastTensors.clear()

            val bodyEnd = if (generatedSpeechTokens.size > 1 && generatedSpeechTokens.last() == STOP_SPEECH_TOKEN) {
                generatedSpeechTokens.size - 1
            } else {
                generatedSpeechTokens.size
            }
            val generatedBody = if (bodyEnd > 1) {
                generatedSpeechTokens.subList(1, bodyEnd)
            } else {
                emptyList()
            }

            val extraSilence = if (isTurboStyle) 3 else 0
            val fullSpeechTokens = LongArray(promptTokens.size + generatedBody.size + extraSilence)
            var cursor = 0
            for (t in promptTokens) fullSpeechTokens[cursor++] = t
            for (t in generatedBody) fullSpeechTokens[cursor++] = t
            for (s in 0 until extraSilence) fullSpeechTokens[cursor++] = SILENCE_TOKEN

            val decInputs = LinkedHashMap<String, OnnxTensor>(3)
            var speechTokensTensor: OnnxTensor? = null
            try {
                speechTokensTensor = createLongTensor(env, fullSpeechTokens, longArrayOf(1L, fullSpeechTokens.size.toLong()))
                val decNames = condDecoder.inputNames.toList()
                for ((idx, name) in decNames.withIndex()) {
                    val lower = name.lowercase()
                    when {
                        lower.contains("speech_token") || lower.contains("token") || idx == 0 ->
                            decInputs[name] = speechTokensTensor
                        lower.contains("embed") || idx == 1 ->
                            decInputs[name] = speakerEmbTensor
                        else ->
                            decInputs[name] = speakerFeatTensor
                    }
                }
                condDecoder.run(decInputs).use { decOut ->
                    val audio = extractFirstFloatArray(decOut)
                    if (audio != null && audio.isNotEmpty()) return audio
                    throw IllegalStateException("Chatterbox conditional_decoder returned no audio tensor.")
                }
            } finally {
                runCatching { speechTokensTensor?.close() }
            }
        } finally {
            encInputs.values.forEach { runCatching { it.close() } }
            runCatching { prevLmResult?.close() }
            initialPastTensors.forEach { runCatching { it.close() } }
            runCatching { encResult?.close() }
        }
    }

    private fun findSession(keyword: String): OrtSession =
        sessions.entries.firstOrNull { it.key.contains(keyword, ignoreCase = true) }?.value
            ?: throw IllegalStateException("Missing required ONNX component session: $keyword")

    private fun collectModelFiles(dir: File): List<File> =
        dir.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.toList()

    private fun loadOrGenerateDefaultSpeakerPcm(dir: File, files: List<File>): FloatArray {
        val speakerFile = files.firstOrNull { it.name.equals("default_speaker.wav", ignoreCase = true) }
            ?: files.firstOrNull { it.name.equals("default_voice.wav", ignoreCase = true) }
            ?: files.firstOrNull { it.name.endsWith(".wav", ignoreCase = true) }
        if (speakerFile != null) {
            decodeWavTo24kMono(speakerFile)?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val synthetic = generateSyntheticSpeakerPcm()
        runCatching {
            val outWav = File(dir, "default_speaker.wav")
            if (!outWav.exists()) {
                outWav.writeBytes(encodeWav24kMono16Bit(synthetic))
            }
        }
        return synthetic
    }

    companion object {
        private const val DEFAULT_MAX_CHARS = 180
        private const val DEFAULT_EXAGGERATION = 0.55f
        private const val DEFAULT_REPETITION_PENALTY = 1.2f
        private const val START_SPEECH_TOKEN = 6561L
        private const val STOP_SPEECH_TOKEN = 6562L
        private const val SILENCE_TOKEN = 4299L
        private const val MAX_SPEECH_TOKENS = 256
        private val REQUIRED_COMPONENTS = listOf(
            "speech_encoder",
            "embed_tokens",
            "language_model",
            "conditional_decoder",
        )

        private fun floatsToPcm16(samples: FloatArray): ShortArray {
            val out = ShortArray(samples.size)
            for (i in samples.indices) {
                val scaled = (samples[i].coerceIn(-1f, 1f) * 32767f).roundToInt()
                out[i] = scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            return out
        }

        private fun generateSyntheticSpeakerPcm(): FloatArray {
            val sr = ChatterboxVoiceCatalog.SAMPLE_RATE
            val numSamples = sr * 3
            val out = FloatArray(numSamples)
            val fadeSamples = (sr * 0.08).toInt()
            for (i in 0 until numSamples) {
                val t = i.toDouble() / sr.toDouble()
                val env = when {
                    i < fadeSamples -> i.toDouble() / fadeSamples
                    i > numSamples - fadeSamples -> (numSamples - i).toDouble() / fadeSamples
                    else -> 1.0
                }
                val tone = 0.60 * sin(2.0 * PI * 195.0 * t) +
                    0.28 * sin(2.0 * PI * 390.0 * t) +
                    0.12 * sin(2.0 * PI * 585.0 * t)
                out[i] = (tone * env * 0.14).toFloat()
            }
            return out
        }

        private fun encodeWav24kMono16Bit(samples: FloatArray): ByteArray {
            val pcm = floatsToPcm16(samples)
            val dataBytes = pcm.size * 2
            val bb = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("RIFF".toByteArray(Charsets.US_ASCII))
            bb.putInt(36 + dataBytes)
            bb.put("WAVE".toByteArray(Charsets.US_ASCII))
            bb.put("fmt ".toByteArray(Charsets.US_ASCII))
            bb.putInt(16)
            bb.putShort(1.toShort())
            bb.putShort(1.toShort())
            bb.putInt(ChatterboxVoiceCatalog.SAMPLE_RATE)
            bb.putInt(ChatterboxVoiceCatalog.SAMPLE_RATE * 2)
            bb.putShort(2.toShort())
            bb.putShort(16.toShort())
            bb.put("data".toByteArray(Charsets.US_ASCII))
            bb.putInt(dataBytes)
            for (s in pcm) bb.putShort(s)
            return bb.array()
        }

        private fun decodeWavTo24kMono(file: File): FloatArray? = runCatching {
            val bytes = file.readBytes()
            if (bytes.size < 44) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val riff = String(bytes, 0, 4, Charsets.US_ASCII)
            val wave = String(bytes, 8, 4, Charsets.US_ASCII)
            if (riff != "RIFF" || wave != "WAVE") return null

            var offset = 12
            var audioFormat = 1
            var channels = 1
            var sampleRate = ChatterboxVoiceCatalog.SAMPLE_RATE
            var bitsPerSample = 16
            var dataOffset = -1
            var dataSize = 0

            while (offset + 8 <= bytes.size) {
                val id = String(bytes, offset, 4, Charsets.US_ASCII)
                val size = bb.getInt(offset + 4).coerceAtLeast(0)
                val bodyStart = offset + 8
                if (id == "fmt " && bodyStart + 16 <= bytes.size) {
                    audioFormat = bb.getShort(bodyStart).toInt() and 0xFFFF
                    channels = bb.getShort(bodyStart + 2).toInt().coerceAtLeast(1)
                    sampleRate = bb.getInt(bodyStart + 4).coerceAtLeast(1)
                    bitsPerSample = bb.getShort(bodyStart + 14).toInt() and 0xFFFF
                } else if (id == "data") {
                    dataOffset = bodyStart
                    dataSize = min(size, bytes.size - bodyStart)
                    break
                }
                offset = bodyStart + size + (size and 1)
            }

            if (dataOffset < 0 || dataSize <= 0) return null
            val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
            val frameCount = dataSize / (bytesPerSample * channels)
            if (frameCount <= 0) return null

            val mono = FloatArray(frameCount)
            for (f in 0 until frameCount) {
                var sum = 0f
                for (c in 0 until channels) {
                    val pos = dataOffset + (f * channels + c) * bytesPerSample
                    val sample = when {
                        audioFormat == 3 && bitsPerSample == 32 -> bb.getFloat(pos)
                        bitsPerSample == 16 -> bb.getShort(pos).toFloat() / 32768f
                        bitsPerSample == 32 -> bb.getInt(pos).toFloat() / 2147483648f
                        else -> ((bytes[pos].toInt() and 0xFF) - 128) / 128f
                    }
                    sum += sample
                }
                mono[f] = (sum / channels).coerceIn(-1f, 1f)
            }

            if (sampleRate == ChatterboxVoiceCatalog.SAMPLE_RATE) {
                mono
            } else {
                val ratio = sampleRate.toDouble() / ChatterboxVoiceCatalog.SAMPLE_RATE.toDouble()
                val outLen = (mono.size / ratio).toInt().coerceAtLeast(1)
                FloatArray(outLen) { i ->
                    val srcPos = i * ratio
                    val idx0 = srcPos.toInt().coerceIn(0, mono.lastIndex)
                    val idx1 = (idx0 + 1).coerceIn(0, mono.lastIndex)
                    val frac = (srcPos - idx0).toFloat()
                    mono[idx0] * (1f - frac) + mono[idx1] * frac
                }
            }
        }.getOrNull()

        private fun createLongTensor(env: OrtEnvironment, values: LongArray, shape: LongArray): OnnxTensor {
            val bb = ByteBuffer.allocateDirect(values.size * 8).order(ByteOrder.nativeOrder())
            val lb = bb.asLongBuffer()
            lb.put(values)
            lb.rewind()
            return OnnxTensor.createTensor(env, lb, shape)
        }

        private fun createFloatTensor(env: OrtEnvironment, values: FloatArray, shape: LongArray): OnnxTensor {
            val bb = ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder())
            val fb = bb.asFloatBuffer()
            fb.put(values)
            fb.rewind()
            return OnnxTensor.createTensor(env, fb, shape)
        }

        private fun createEmptyKvTensor(env: OrtEnvironment, shape: LongArray, javaType: OnnxJavaType): OnnxTensor {
            return if (javaType == OnnxJavaType.FLOAT16) {
                val bb = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
                OnnxTensor.createTensor(env, bb, shape, OnnxJavaType.FLOAT16)
            } else {
                val fb = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder()).asFloatBuffer()
                OnnxTensor.createTensor(env, fb, shape)
            }
        }

        private fun concatEmbeddingsAxis1(env: OrtEnvironment, condEmb: OnnxTensor, textEmb: OnnxTensor): OnnxTensor {
            val condInfo = condEmb.info as TensorInfo
            val textInfo = textEmb.info as TensorInfo
            val condSeq = (condInfo.shape.getOrNull(1) ?: 0L).toInt()
            val textSeq = (textInfo.shape.getOrNull(1) ?: 0L).toInt()
            val hidden = (condInfo.shape.getOrNull(2) ?: textInfo.shape.getOrNull(2) ?: 1024L).toInt()
            val outShape = longArrayOf(1L, (condSeq + textSeq).toLong(), hidden.toLong())

            return if (condInfo.type == OnnxJavaType.FLOAT16 || textInfo.type == OnnxJavaType.FLOAT16) {
                val totalBytes = (condSeq + textSeq) * hidden * 2
                val outBuf = ByteBuffer.allocateDirect(totalBytes).order(ByteOrder.nativeOrder())
                appendTensorBytesAsFp16(condEmb, outBuf)
                appendTensorBytesAsFp16(textEmb, outBuf)
                outBuf.rewind()
                OnnxTensor.createTensor(env, outBuf, outShape, OnnxJavaType.FLOAT16)
            } else {
                val totalFloats = (condSeq + textSeq) * hidden
                val outBuf = ByteBuffer.allocateDirect(totalFloats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                outBuf.put(extractFloatBuffer(condEmb))
                outBuf.put(extractFloatBuffer(textEmb))
                outBuf.rewind()
                OnnxTensor.createTensor(env, outBuf, outShape)
            }
        }

        private fun appendTensorBytesAsFp16(tensor: OnnxTensor, dst: ByteBuffer) {
            val info = tensor.info as TensorInfo
            if (info.type == OnnxJavaType.FLOAT16) {
                val src = tensor.byteBuffer.duplicate()
                src.rewind()
                dst.put(src)
            } else {
                val floats = extractFloatBuffer(tensor)
                while (floats.hasRemaining()) {
                    dst.putShort(floatToHalf(floats.get()))
                }
            }
        }

        private fun extractFloatBuffer(tensor: OnnxTensor): FloatBuffer {
            val info = tensor.info as TensorInfo
            return if (info.type == OnnxJavaType.FLOAT) {
                tensor.floatBuffer.duplicate().apply { rewind() }
            } else {
                val flat = flattenFloats(tensor.value) ?: FloatArray(0)
                FloatBuffer.wrap(flat)
            }
        }

        private fun extractLastTokenLogits(logitsTensor: OnnxTensor): FloatArray {
            val info = logitsTensor.info as TensorInfo
            val shape = info.shape
            val seqLen = (shape.getOrNull(1) ?: 1L).toInt().coerceAtLeast(1)
            val vocabSize = (shape.lastOrNull() ?: 0L).toInt().coerceAtLeast(1)

            return if (info.type == OnnxJavaType.FLOAT16) {
                val bb = logitsTensor.byteBuffer.duplicate().order(ByteOrder.nativeOrder())
                val startElem = (seqLen - 1) * vocabSize
                bb.position(startElem * 2)
                FloatArray(vocabSize) { halfToFloat(bb.short) }
            } else {
                val fb = logitsTensor.floatBuffer.duplicate()
                val startElem = (seqLen - 1) * vocabSize
                fb.position(startElem)
                val arr = FloatArray(vocabSize)
                fb.get(arr)
                arr
            }
        }

        private fun selectNextTokenWithRepetitionPenalty(
            logits: FloatArray,
            generatedTokens: List<Long>,
            penalty: Float,
        ): Long {
            val seen = HashSet<Int>(generatedTokens.size)
            for (tok in generatedTokens) {
                if (tok in 0 until logits.size) seen.add(tok.toInt())
            }
            var bestIdx = 0
            var bestScore = Float.NEGATIVE_INFINITY
            for (i in logits.indices) {
                var score = logits[i]
                if (i in seen && penalty > 0f && penalty != 1.0f) {
                    score = if (score < 0f) score * penalty else score / penalty
                }
                if (score > bestScore) {
                    bestScore = score
                    bestIdx = i
                }
            }
            return bestIdx.toLong()
        }

        private fun extractLongArray(tensor: OnnxTensor): LongArray {
            val info = tensor.info as TensorInfo
            return if (info.type == OnnxJavaType.INT64) {
                val lb = tensor.longBuffer.duplicate()
                lb.rewind()
                LongArray(lb.remaining()) { lb.get() }
            } else {
                LongArray(0)
            }
        }

        private fun extractFirstFloatArray(result: OrtSession.Result): FloatArray? {
            for (entry in result) {
                val flattened = flattenFloats(entry.value.value)
                if (flattened != null && flattened.isNotEmpty()) return flattened
            }
            return null
        }

        private fun flattenFloats(value: Any?): FloatArray? = when (value) {
            is FloatArray -> value
            is Array<*> -> {
                val chunks = value.mapNotNull { flattenFloats(it) }
                if (chunks.isEmpty()) null else {
                    val total = chunks.sumOf { it.size }
                    val out = FloatArray(total)
                    var pos = 0
                    for (c in chunks) {
                        c.copyInto(out, destinationOffset = pos)
                        pos += c.size
                    }
                    out
                }
            }
            else -> null
        }

        private fun halfToFloat(hbits: Short): Float {
            val bits = hbits.toInt() and 0xFFFF
            var mant = bits and 0x03FF
            var exp = bits and 0x7C00
            if (exp == 0x7C00) {
                exp = 0x3FC00
            } else if (exp != 0) {
                exp += 0x1C000
                if (mant == 0 && exp > 0x1C400) {
                    return java.lang.Float.intBitsToFloat(((bits and 0x8000) shl 16) or (exp shl 13) or 0x3FF)
                }
            } else if (mant != 0) {
                exp = 0x1C400
                do {
                    mant = mant shl 1
                    exp -= 0x400
                } while ((mant and 0x400) == 0)
                mant = mant and 0x3FF
            }
            return java.lang.Float.intBitsToFloat(((bits and 0x8000) shl 16) or ((exp or mant) shl 13))
        }

        private fun floatToHalf(value: Float): Short {
            val fbits = java.lang.Float.floatToIntBits(value)
            val sign = (fbits ushr 16) and 0x8000
            var valExp = (fbits and 0x7FFFFFFF) + 0x1000
            if (valExp >= 0x47800000) {
                return if ((fbits and 0x7FFFFFFF) >= 0x47800000) {
                    if (valExp < 0x7F800000) (sign or 0x7C00).toShort()
                    else (sign or 0x7C00 or ((fbits and 0x007FFFFF) ushr 13)).toShort()
                } else {
                    (sign or 0x7BFF).toShort()
                }
            }
            if (valExp >= 0x38800000) {
                return (sign or ((valExp - 0x38000000) ushr 13)).toShort()
            }
            if (valExp < 0x33000000) return sign.toShort()
            valExp = (fbits and 0x7FFFFFFF) ushr 23
            return (sign or (((fbits and 0x7FFFFF) or 0x800000) + (0x800000 ushr (valExp - 102)) ushr (126 - valExp))).toShort()
        }
    }
}

/**
 * Chatterbox Turbo 350M (`chatterbox-turbo-onnx`) — shares the 4-session
 * Chatterbox ONNX runtime with [ChatterboxDirectEngine] under its own
 * install directory and catalog ID.
 */
@Singleton
class ChatterboxTurboEngine @Inject constructor(
    @ApplicationContext context: Context,
) : ChatterboxDirectEngine(context) {
    override val engineName: String = ChatterboxVoiceCatalog.TURBO_ENGINE
}

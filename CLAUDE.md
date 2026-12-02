# Marmalade TTS Android — Agent & Build Guardrails

- **Gradle Commands**:
  - Unit tests: `./gradlew testFdroidDebugUnitTest --no-daemon`
  - Debug APK: `./gradlew assembleFdroidDebug --no-daemon`
- **ABI Constraints**:
  - Release / device builds target `arm64-v8a` and `armeabi-v7a` (note: KVM emulator CI uses `x86_64`).
- **ONNX Runtime CPU ExecutionProvider Rules**:
  - Android `CPUExecutionProvider` does **not** implement `com.microsoft.BiasGelu(1)` for `tensor(float16)`.
  - Always use FP32-activation quantized models (`*_q4.onnx`) and **never** `*_q4f16.onnx` for Chatterbox Turbo.
- **System TTS vs In-App**:
  - `EngineRegistry` / `ChatterboxDirectEngine` power in-app synthesis; `MarmaladeTtsService.kt` handles Android system `TextToSpeechService` (Read Aloud) at 24 kHz for Chatterbox.

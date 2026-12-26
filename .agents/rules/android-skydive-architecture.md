# Android Mobile Use ("Skydive-Android") Architectural Rules

## Target Environment & Stack
- Language: 100% Kotlin, Jetpack Compose (Material 3), Kotlin Coroutines + StateFlow.
- Min SDK: 31 (Android 12) | Target SDK: 36 (Android 16) | Compile SDK: 36.
- Test Hardware: POCO F6 — Qualcomm Snapdragon 8s Gen 3 (SM8635), Adreno 735 GPU, 8 GB RAM (running in Second Space sandbox).
- Primary AI Architecture: **Laptop-as-Server Thin Client** (`AgentBrain` -> local `Ollama` / OpenAI-compatible server on `http://127.0.0.1:11434/v1` via `adb reverse tcp:11434 tcp:11434` or LAN IP, running `qwen3.5:4b` / `qwen3-vl:4b`), with optional on-device `LiteRT-LM` and cloud `Gemini Live` backends behind the same `AgentBrain` interface.
- Safe Peak Process RSS Ceiling: 3.00 GB. Never retain uncompressed Bitmap histories in memory; always close `ImageReader` frames immediately.

## Non-Negotiable Android 14-17 API Rules

### 1. MediaProjection
- Manifest MUST declare `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION`, and `POST_NOTIFICATIONS`.
- Service MUST declare `android:foregroundServiceType="mediaProjection"` and invoke `startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)`.
- NEVER reuse a `MediaProjection` consent `Intent` or call `createVirtualDisplay()` twice on one `MediaProjection` token.
- ALWAYS register `MediaProjection.Callback` BEFORE `createVirtualDisplay()`.
- ALWAYS handle `onStop()` (status-bar chip tap or screen lock) and `onCapturedContentVisibilityChanged(isVisible)` (`FLAG_SECURE` pause).
- ALWAYS obtain display bounds via `WindowMetrics` and density via `Configuration.densityDpi`. NEVER use deprecated `Display.getRealMetrics()`.

### 2. AccessibilityService & Overlays
- Overlay windows MUST use `WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY` obtained from the `AccessibilityService` context (trusted window exempt from Android 12+ untrusted-touch blocking).
- Split overlays into TWO separate windows (plus one transient watcher when running):
  1. Full-screen Annotation Canvas: `FLAG_NOT_TOUCHABLE or FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN`, `PixelFormat.TRANSPARENT`.
  2. Compact Floating Control/Stop Pill: `FLAG_NOT_FOCUSABLE` (NEVER omit `FLAG_NOT_FOCUSABLE` or the soft keyboard and Back button will break).
  3. Transient `1×1 FLAG_WATCH_OUTSIDE_TOUCH` watcher (`FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE`): attached ONLY while an orchestrator task is actively running and no confirmation modal is open, for TalkBack-independent user touch override.

### 3. Laptop-Server & Optional On-Device/Cloud Brain Rules
- **Laptop Local Server (`LocalServerBrain` - Default, Zero API Key):**
  - OpenAI-compatible `/v1/chat/completions` client over OkHttp targeting configurable base URL (default `http://127.0.0.1:11434/v1` via `adb reverse tcp:11434 tcp:11434`) and configurable model ID (default `qwen3.5:4b`, switchable to `qwen3-vl:4b` or `gemma4:e2b`).
  - Disable extended thinking / set `think: false` where supported for fast UI steps; constrain image payloads to 540 px short-edge JPEG.
  - Every proposed tool call MUST pass synchronously through `SafetyGateEngine` before reaching `GestureExecutor` (zero auto-execution).
  - Support optional on-device Android `SpeechRecognizer` / `TextToSpeech` (or laptop-hosted STT/TTS) so voice works offline with zero cloud API keys.
- **Optional On-Device LiteRT-LM Rules (only if enabled):**
  - Manifest `<application>` MUST include `<uses-native-library android:name="libvndksupport.so" android:required="false"/>` and `<uses-native-library android:name="libOpenCL.so" android:required="false"/>`.
  - ALWAYS call `engine.initialize()` on `Dispatchers.IO`, never on Main thread.
  - ALWAYS try `Backend.GPU()` first and fall back unconditionally to `Backend.CPU()` on init failure; keep `audioBackend = Backend.CPU()`.
  - ALWAYS set `automaticToolCalling = false` on `ConversationConfig`.

### 4. Full-Duplex / Voice Audio Rules
- Input: `AudioRecord` with `MediaRecorder.AudioSource.VOICE_COMMUNICATION`, 16000 Hz, `CHANNEL_IN_MONO`, `ENCODING_PCM_16BIT`, attached to `AcousticEchoCanceler.create(sessionId)` if available.
- Output: `AudioTrack` at 24000 Hz, `CHANNEL_OUT_MONO`, `ENCODING_PCM_16BIT`, `USAGE_VOICE_COMMUNICATION`.
- On barge-in, immediately `pause(); flush(); play()`.

### 5. Coding Discipline
- Never one-shot multiple phases. Implement ONLY the files scoped to the active `/plan`.
- Write JVM unit tests for pure logic (`UiTreePruner`, Coordinate Mapper, `SafetyGateEngine`, tool JSON parsing) and run `./gradlew testDebugUnitTest assembleDebug` before finishing every turn.

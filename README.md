# Drago Ascends (`com.drago.ascends`)

**ForgeHacks Dec 2026 — AI for Social Good**

**Drago Ascends** is a hands-free, free/offline-capable, zero-chime voice Android accessibility assistant with safety-first guardrails. Built in 100% Kotlin + Jetpack Compose (Material 3) for Android 12–16 (API 31–36), it runs locally against your own laptop **Ollama** (`qwen3.5:4b`) with zero required cloud API keys, or optionally connects to OpenAI-compatible cloud backends (**Adaption**, **Gemini**, **OpenRouter**, **OpenAI**, **Groq**) using hardware-backed Android Keystore (`AES/GCM/NoPadding`) encryption.

> **ForgeHacks Dec 20–27 Timeline Note:** Environment setup and early scaffolding began Dec 18–20 morning IST. The main git repository, tri-mode voice engine, hybrid brain & Adaption support, safety fixes (incl. Issue #1), PRs #2/#3/#5, and Sprint 1+ closed-loop vision hardening were built during Dec 20–27.

> **No API keys are stored in this repository.** Local Laptop Ollama (`http://127.0.0.1:11434`, `qwen3.5:4b`) is the default backend, and optional Cloud API keys entered at runtime are encrypted on-device via Android Keystore (`AES/GCM/NoPadding`).

---

## Architecture

```mermaid
flowchart TD
    UI["Drago Ascends Home (Compose UI)\nHero Voice Button · Local/API Chip · Diagnostics"] -->|"observes StateFlows"| Holder["AgentRuntimeHolder\n(App/Service-Scoped Singleton)"]
    A11ySvc["MobileUseAccessibilityService\n(Vol-Down x2 Kill Switch · WindowMetrics)"] <--> Holder
    Holder --> Voice["LocalVoiceEngine\n(Vosk Streaming | API Voice STT | Android STT)"]
    Holder --> Orch["MobileUseOrchestrator\n(FIFO Queue · Anti-Loop Breaker · 1-Turn Tutor)"]
    Orch --> Perc["HybridPerception\n(Pruned UI Tree + 540px JPEG)"]
    Orch --> Port{"BrainProviderMode"}
    Port -->|"LOCAL_OLLAMA (default)"| Local["LaptopOllamaBrain\n(/api/chat · qwen3.5:4b)"]
    Port -->|"CLOUD_API (optional)"| Cloud["CloudOpenAiBrain\n(/chat/completions · Keystore AES-GCM)"]
    Orch --> Gate["SafetyGateEngine (Synchronous)\nHard Blocks · 5s Amber Modal · PromptSanitizer"]
    Gate --> Exec["GestureExecutor & AppLaunchResolver\n(ACTION_CLICK · Gestures · open_app)"]
    A11ySvc --> Overlays["Dual TYPE_ACCESSIBILITY_OVERLAY Windows\nAnnotationCanvasView + ControlPillView"]
    Orch --> Trace["TraceLogger\n(Metadata-Only JSONL, Latest 20 Files)"]
```

---

## Core Features

- **Hybrid Brain Mode (Local Default + Optional Cloud API)**
  - **Local Ollama (`LOCAL_OLLAMA`, default):** Talks to `http://127.0.0.1:11434/api/chat` over `adb reverse tcp:11434 tcp:11434` (or LAN IP) running `qwen3.5:4b` (switchable to `qwen3-vl:4b`) with zero API keys and `think: false` for fast steps.
  - **Optional Cloud API (`CLOUD_API`):** OpenAI-compatible `POST {baseUrl}/chat/completions` client (`CloudOpenAiBrain`) supporting JSON responses and SSE `text/event-stream`, static prefix caching (`system` prompt + `tools` always at index 0), image gating on `FLAG_SECURE`, and editable presets (**Gemini** `gemini-3.5-flash-lite`, **Adaption** `https://api.prod.adaptionlabs.ai/api/v1` · `qwen4-35b-a3b`, **OpenRouter**, **OpenAI**, **Groq**).
  - Both backends share the exact same **9-tool schema** (`MobileUseToolSchema`, including `tap_som(mark_id)`), `PromptSanitizer`, `SafetyGateEngine`, and `TraceLogger`.
  - **Level 0 vs Level 1 Perception Escalation:** Screens with `>= 4` enabled, labeled interactive nodes (and no opaque canvas surface) use the tree-only fast path (Level 0, 0 visual tokens, 0 OCR). `TreeRichnessScorer` escalates to Level 1 (540 px JPEG + on-device ML Kit OCR Set-of-Mark targets `[1..N]` for `tap_som(mark_id)`) when fewer than 4 enabled, labeled interactive nodes are present **or** when an opaque surface node (`WebView`, `SurfaceView`, `GLSurfaceView`, or `FlutterView`, case-insensitive suffix match) is present—even with 4+ labeled clickable nodes—while keeping `FLAG_SECURE` pause and `<untrusted_screen_ui_data>` wrapping for all OCR text.
- **True Constant Listening & Tri-Mode Voice Engine (`ContinuousEngineMode`)**
  - **Local Vosk Streaming (`VOSK_STREAMING`, default):** Single continuously open `16 kHz` mono `PCM_16BIT` `AudioRecord` (`VOICE_RECOGNITION`) feeding offline `vosk-android:0.3.75` + `jna:5.18.1@aar` (16 KB page-aligned) with zero mic restarts and zero repeated system chimes. Lazily downloads and zip-slip-safely unpacks `vosk-model-small-en-us-0.15` (~40 MB) once into `filesDir/vosk/` (also detects `adb push` side-loads).
  - **API Voice STT (`CLOUD_STT_API`, optional):** Reuses the same single open `AudioRecord` stream with an RMS hysteresis VAD (`EnergyVadSegmenter`, default `220.0` enter / `132.0` keep-speaking, `200 ms` min speech, live `Low 160` / `Normal 220` / `High 350` chips + 1/sec RMS diagnostics in Developer Diagnostics). Encodes utterances with `PcmWavEncoder` and transcribes sequentially off-thread on `Dispatchers.IO` via `GeminiAudioTranscriber` (`gemini-3.5-flash-lite`, `x-goog-api-key` header using the existing Android Keystore key — never in URLs or logs). When the local Vosk model is on disk, it co-runs strictly as a zero-latency offline speech-presence & emergency stop-word gate so noise bumps never hit the API.
  - **Android STT fallback (`ANDROID_STT`):** On-device `SpeechRecognizer` loop with ~300 ms restart backoff (available in Developer Diagnostics).
  - **TTS defaults to OFF (`speakReplies = false`, `ttsMuted = true`)** so spoken output never pauses the mic with echo-guard cooldowns; when manually enabled in streaming modes, frames are gated during playback + 350 ms cooldown while `AudioRecord` stays open. Feedback uses crisp auto-fading floating caption pills + subtle `VibratorManager` haptics (`TICK` / `CLICK` / `HEAVY_CLICK`).
  - **Closed-Loop Visual Settle & Auto Stuck-Touch Recovery:** `FrameDiffer` masks out the PR #5 edge-docked control handle bounds (`OverlayController.exclusionRects`) and pauses transmission on black/`FLAG_SECURE` frames (`>60%` non-excluded grid cells with `luma < 2`). When `ScreenCaptureService` is active, `VisualSettleEvaluator` polls at `50 ms` using UI tree fingerprints, 64-bit `dHash`, and `160×160` ROI luma (returning `SETTLED` early or `POST_ACTION_NO_OP` after `600 ms`); 2 consecutive no-ops trigger `GestureExecutor.resetStuckTouch()` (`STUCK_TOUCH_RESET` trace) and stop cleanly without burning another LLM call.
  - **Mid-task FIFO Queue or Instant Steer Toggle:** Non-stop voice commands spoken while a task is running default to FIFO queueing (`Queue commands`), with a persisted Developer Diagnostics toggle for `Steer immediately` (plus toggleable `Vosk speech gate` for `CLOUD_STT_API`).
  - **Instant Voice Stop Words:** Pure-Kotlin ICU-safe `VoiceCommandClassifier` checks both partial and final transcripts for stop phrases (`"stop"`, `"wait wait"`, `"hold on"`, `"cancel"`, `"abort"`, etc.) while ignoring false positives like `"search stop motion"`.
- **Dual Trusted `TYPE_ACCESSIBILITY_OVERLAY` Windows (+ transient touch watcher)**
  - Window 1 (`AnnotationCanvasView`): Full-screen, non-touchable, non-focusable (`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN`) canvas rendering 3.5 s Astral Cyan highlight boxes, curved bezier arrows, auto-fading Obsidian glass captions, and high-contrast **pre-dispatch** Emerald touch ripples.
  - Window 2 (`ControlPillView`): Sleek compact draggable Draconic pill (`FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN` so keyboard & Back keep working) with 6 neon states, segmented collapsed edge handle, 1-tap Mic, Text-Command sheet trigger, and crimson `STOP`.
  - Window 3 (transient `1×1` watcher): Transparent `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE | FLAG_WATCH_OUTSIDE_TOUCH` overlay attached **only** while a task is actively running with no confirmation modal open so physical touches anywhere cancel cleanly even without TalkBack.
  - **User-Always-Wins Touch Override:** Physical touches outside `GestureExecutor`'s `±150 ms` dispatch window cancel the active task and queue immediately (voice stays on), showing `"You have control"` for `2.5 s` before yielding cleanly to `IDLE`.
- **App/Service-Scoped Runtime (`AgentRuntimeHolder`)**
  - Owns `MobileUseOrchestrator`, `LocalVoiceEngine`, brains, `ApiKeySecureStore`, and `TraceLogger`. Pressing `GlobalAction(BACK)`, Home, or minimizing Drago Ascends keeps active tasks and Continuous Voice Mode alive over any app.
- **`open_app(app_name)` & Deterministic Automation**
  - Android 16 (`API 36`) `<queries>` visibility for `ACTION_MAIN` / `CATEGORY_LAUNCHER` resolves installed apps via aliases/exact/prefix/substring matching.
  - Mandatory pre-execution `SafetyGateEngine` check blocks sensitive packages (`packageinstaller`, `permissioncontroller`, `miui.securitycenter`, banking/UPI apps, etc.) before launching.
  - **Deterministic 1-turn Tutor Mode:** `annotate_circle` completes immediately with `preserveAnnotations = true` instead of re-circling.
  - **Anti-Loop Circuit Breaker:** 64-bit FNV-1a screen fingerprint stops cleanly (`IDLE`) after 2 consecutive identical actions on an unchanged screen, and exact single-navigation goals (`"go back"`, `"go home"`, `"open notifications"`, `"quick settings"`, `"recents"`) finish in 1 turn.
- **Security & Privacy**
  - **Keystore Encryption:** Optional Cloud API keys are encrypted at rest with Android Keystore **AES-256-GCM** (`ApiKeySecureStore`) — zero fallback keys, masked UI input, never logged, and scrubbed from error strings and JSONL traces.
  - **Prompt Injection Defense:** Screen text is wrapped in `<untrusted_screen_ui_data>` after stripping control/bidi chars and neutralizing tag breakouts (`PromptSanitizer`).
  - **Password & `FLAG_SECURE` Protection:** Password fields redact as `[REDACTED_PASSWORD]`, password/UPI/installer/security apps are hard-blocked, `FLAG_SECURE` pauses capture/interaction, high-risk keywords (`pay`, `transfer`, `delete`, `uninstall`, `send`, `confirm`) require a fail-closed 5-second Amber Confirmation Modal, and **Volume Down ×2** (≤500 ms) triggers immediate emergency stop + 2-finger `resetStuckTouch()`.
  - **Metadata-Only Traces:** Written to `context.filesDir/traces/` (auto-pruned to latest 20 `.jsonl` files) with no raw images, base64 payloads, raw audio, or secrets.

---

## Quick Start

### Prerequisites
- **JDK 21** (e.g., Temurin 21)
- **Android SDK 36** (`minSdk = 31`, `compileSdk = 36`, `targetSdk = 36`)
- **Physical Android device or emulator** with USB debugging enabled
- **Ollama** installed locally with `qwen3.5:4b` (or `qwen3-vl:4b`) pulled for default zero-key mode

### 1. Start Laptop Ollama & USB Reverse Tunnel
```powershell
ollama pull qwen3.5:4b
# On Windows, adapt paths inside start-laptop-brain.ps1 or run directly:
ollama serve
adb reverse tcp:11434 tcp:11434
```
*(Remember to re-run `adb reverse tcp:11434 tcp:11434` whenever USB reconnects or ADB restarts.)*

### 2. Build & Run Unit Tests
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk`.

### 3. Install to Android (Second Space / Secondary User Isolation)
If testing on a device with a sandboxed secondary profile (e.g., Xiaomi/HyperOS Second Space, user ID `10`):
```powershell
# Confirm available user IDs
adb shell pm list users
adb shell am get-current-user

# Install strictly to user 10 so personal profile (user 0) stays untouched
adb install --no-streaming -r --user 10 app/build/outputs/apk/debug/app-debug.apk

# Verify isolation
adb shell pm list packages --user 0 com.drago.ascends   # should be empty
adb shell pm list packages --user 10 com.drago.ascends  # package:com.drago.ascends
```
*(Note: On HyperOS `OS3.0`, keep First Space active when running `adb install --no-streaming -r --user 10` so the install confirmation dialog appears, then switch back to Second Space to launch.)*

### 4. First Launch on Device
1. Open **Drago Ascends** and expand **Developer Diagnostics** to enable **Drago Ascends** in Accessibility Settings and grant **RECORD_AUDIO** (and **POST_NOTIFICATIONS** if using MediaProjection capture).
2. *(Optional)* To use a Cloud API provider instead of Local Ollama, tap the **`Local`** chip on **Drago Ascends Home** (or open **Developer Diagnostics → Brain Provider**), select a preset (`Gemini`, `Adaption`, `OpenRouter`, `OpenAI`, `Groq`), edit Base URL / Model ID as needed, paste your key, tap **Save Key** (stored in Android Keystore), and tap **Test API**.
3. Tap the **Hero Voice Button** on **Drago Ascends Home** (or the floating pill Mic button over any app) to start hands-free voice control. Switch quickly between **`Local Vosk`** (default offline streaming; one-time ~40 MB download) and **`API Voice`** (`CLOUD_STT_API` using your saved Gemini Keystore key) right on **Drago Ascends Home**, or pick **`Android STT`** fallback and tune live VAD sensitivity inside **Developer Diagnostics**.
4. *(Optional)* To start/stop listening without reopening the dashboard, grant microphone permission and enable **Drago Ascends** accessibility, then tap the **Add Quick Settings Tile** button in **Developer Diagnostics → System & Permissions** (Android 13+, or add the **Drago Ascends** tile from Control Center / Quick Settings → **Edit**). It uses the selected voice engine, shows a startup state during Local Vosk's one-time ~40 MB model download, and requires a saved Gemini key for API Voice. See [Quick Settings voice tile](docs/quick-settings-voice-tile.md).

---

## Safety & Repository Notes

- **Debug vs Release Cleartext:** Debug builds allow loopback/LAN cleartext (`app/src/debug/res/xml/network_security_config.xml`) for local Ollama development; release builds forbid cleartext traffic globally.
- **No Secrets Committed:** Do not commit `local.properties`, `.env*`, keystores, APKs, `traces/`, or `*.jsonl` files — all are excluded in `.gitignore`.
- **Android ICU Regex Safety:** All `Regex(...)` patterns in `app/src` avoid unescaped `{` / `}` braces for Android ICU compatibility.

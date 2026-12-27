<div align="center">

<img src="app/src/main/res/drawable-nodpi/drago_crest_onboarding.webp" width="112" alt="Drago Ascends dragon crest">

# Drago Ascends

**Operate Android apps by voice or text. Stay in control of every task.**

ForgeHacks · December 2026 &nbsp; / &nbsp; Android 12+ &nbsp; / &nbsp; Kotlin & Jetpack Compose

[**Download v0.5 APK**](https://github.com/Aware-Aniket/Drago-Ascends/releases/download/v0.5/Drago-Ascends-v0.5.apk) &nbsp; · &nbsp; [Release notes and checksum](https://github.com/Aware-Aniket/Drago-Ascends/releases/tag/v0.5) &nbsp; · &nbsp; [Set up a live task](#try-a-live-task)

</div>

Drago Ascends is for moments when navigating a touchscreen is difficult. Say “Open Clock” or type a goal. Drago reads the current screen, asks a model for one action, checks that action on the phone and shows you what is happening. You can interrupt, change the goal or take over.

## For ForgeHacks judges

**The easiest way to test is to download `Drago-Ascends-v0.5.apk` from [GitHub Releases](https://github.com/Aware-Aniket/Drago-Ascends/releases/tag/v0.5) and install it on an Android test device.** No source build is required. Version 0.5 uses the new package `com.drago.ascends` and installs separately from earlier builds. Set up permissions and keys again.

**Start with the offline demo.** Choose **Explore first → Safety demo**. It uses the same decision engine as live commands on three simulated controls. No key, network, microphone or Accessibility permission is required. No gesture or payment is performed.

| Select | Expected result | Why |
| --- | --- | --- |
| View details | **Allow** | An ordinary, labeled control passes inspection. |
| Pay ₹500 | **Ask first** | A sensitive action needs one-time approval. |
| Password | **Block** | Drago refuses to interact with a password field. |

<p align="center">
  <img src="docs/screenshots/launch.png" width="30%" alt="First launch explaining the two permissions">
  <img src="docs/screenshots/home.png" width="30%" alt="Drago Ascends Home with typed commands and the Open Clock example">
  <img src="docs/screenshots/demo.png" width="30%" alt="The on-device safety demo asking for approval on a simulated payment">
</p>

## Try a live task

Use a test profile without sensitive data. The selected provider receives your command and eligible screen content. You can do this entire walkthrough by typing.

1. **Enable Accessibility.** On first launch, tap **Accessibility**, or open **Settings → Accessibility** in Drago. Review the Android prompt and enable **Drago Ascends** if you agree. Return to the app.
2. **Connect a model.** Tap **Connect AI** during onboarding or **AI connection** on Home. Select **Cloud API → Gemini**. Paste your own [Gemini API key](https://aistudio.google.com/apikey). Keep the suggested model if your account supports it, or enter a model ID with tool calling enabled.
3. **Test before saving.** Tap **Test API**, check for a successful response, then tap **Save key**. The test sends a short request to the provider. Usage limits and billing depend on your account. No key is bundled.
4. **Run the example.** Return Home and tap **Open Clock** on a device with a Clock app. Watch the task status, then the Clock app should open. For another example, type **Go home** and tap the arrow. The side handle opens controls over other apps.

**Stop at any time** with the Stop button, by holding the side handle, or by pressing Volume Down twice quickly while Accessibility is connected. During voice input, you can also say “Stop”. For sensitive actions, the confirmation expires after five seconds and defaults to denial.

> **If Android blocks Accessibility** or disconnects it during a task, respect the system warning. Use **Explore first → Safety demo** or try another test device. We are tracking reports from Android 17 and manufacturer-specific builds in [issue #4](https://github.com/Aware-Aniket/Drago-Ascends/issues/4).

### Optional voice and vision

- **Voice** — Tap the dragon to listen. If Android asks for microphone access, grant it and tap the dragon again. **Local Vosk** downloads an English speech model of about 40 MB on first use. **API Voice** sends speech to Gemini and requires a Gemini key, even if another provider plans the task. **Android** uses the device's speech recognizer when available.
- **Background controls** — Add the [Quick Settings tile](docs/quick-settings-voice-tile.md) to start or stop a session. Under **Settings → Voice and sound**, choose whether a new command queues or redirects the current task.
- **Screen sharing** — Under **Settings → Developer diagnostics → Vision test**, choose **Start Screen Capture** and review Android's consent prompt. A shared frame can help with sparse or custom interfaces. Use a vision-capable model. End sharing with **Stop capture** on Home or Android's sharing indicator. Stopping a task and ending screen sharing are separate controls.

### Prefer a laptop model?

**Local Ollama** is the default provider. It requires a computer running Ollama. Local speech recognition alone does not provide a task model.

1. Install [Ollama](https://ollama.com/download) and [Android Platform-Tools](https://developer.android.com/tools/releases/platform-tools). Connect the test phone by USB and authorize debugging.
2. If Ollama is not already running, start `ollama serve`. In a second terminal, run `ollama pull qwen3.5:4b`.
3. Run `adb reverse tcp:11434 tcp:11434`. Repeat after reconnecting USB. On Windows, [the PowerShell helper](start-laptop-brain.ps1) can start the server and forward the port after the model is installed.
4. In **AI connection → Local Ollama**, use `http://127.0.0.1:11434` and `qwen3.5:4b`. Choose **Test server → Save**. Return Home and try **Open Clock**.

The USB connection keeps the model endpoint on loopback. Remote endpoints require HTTPS. Other cloud presets and custom OpenAI-compatible chat endpoints are available in **Cloud API**. Their model IDs and access requirements vary.

## How it works

| Stage | Implementation |
| --- | --- |
| Understand the request | Typed input or speech enters [AgentRuntimeHolder](app/src/main/java/com/drago/ascends/runtime/AgentRuntimeHolder.kt). The service keeps a task alive as you switch apps. |
| Read the screen | [HybridPerceptionProvider](app/src/main/java/com/drago/ascends/orchestrator/HybridPerception.kt) prunes the Accessibility tree. With screen sharing active, it can add a scaled JPEG and use ML Kit to label text targets on sparse screens. |
| Propose one action | The [model clients](app/src/main/java/com/drago/ascends/brain) request one typed tool call at a time. Screen text is delimited as untrusted data. |
| Decide locally | [SafetyGateEngine](app/src/main/java/com/drago/ascends/safety/SafetyGateEngine.kt) evaluates the app, action and target. [SafetyActionExecutor](app/src/main/java/com/drago/ascends/safety/SafetyActionExecutor.kt) rechecks the live screen before dispatching a gesture. |
| Observe and adapt | [MobileUseOrchestrator](app/src/main/java/com/drago/ascends/orchestrator/MobileUseOrchestrator.kt) checks for screen changes, handles interruptions and limits repeated actions. The default task budget is 12 steps. |

### Privacy and limits

- A live task can expose visible app text and, when sharing is active, screenshots to your chosen provider. Use a trusted endpoint. Password fields and known sensitive packages have additional checks, but app labels and screen detection can be incomplete. Avoid private conversations, payments and account changes.
- API keys are encrypted using Android Keystore and scoped to the provider's HTTPS origin. Choose the provider and tap **Remove saved key** to delete a key. App backups are disabled.
- Up to 20 recent diagnostic traces are stored in app-private storage. They can include package names, action summaries and errors. Use **Clear Traces** under developer diagnostics to remove them.
- This is a hackathon prototype. Model decisions can be wrong. Keep **Supervised** pacing enabled and watch each action. Some devices lack speech services, Google Play services for OCR, or support for sideloaded Accessibility services.

## Build and verify

Use JDK 21 and Android SDK 36. The app targets API 36 and supports API 31 and later.

For v0.5, we installed the signed APK on Android 15 and 17 AOSP emulators, enabled Accessibility through Settings and opened Clock using local Ollama with `qwen3.5:4b`. Manufacturer-specific permission handling can differ on physical devices.

```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
./gradlew testReleaseUnitTest assembleRelease lintRelease
```

On Windows use `./gradlew.bat`. The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. Local release builds are unsigned. The signed APK and its SHA-256 checksum are attached to [v0.5](https://github.com/Aware-Aniket/Drago-Ascends/releases/tag/v0.5).

## Team

Built for **ForgeHacks December 2026** by [Aware-Aniket](https://github.com/Aware-Aniket) and [Aryan Mukundchand Gupta](https://github.com/Hackerop777).

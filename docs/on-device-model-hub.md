# On-Device Model Hub & LiteRT-LM (Reference Prototype)

> **Reference-Only Notice:** This implementation is a **reference prototype** demonstrating an extensible, Google AI Edge Gallery–style download menu backed by LiteRT-LM. The repository owner is explicitly encouraged to review, benchmark, and optimize model selection, download handling, memory budgets, and prompt/tool formatting for target devices.

## Goals

- Let users run **open-weight models directly on Android** without requiring a laptop Ollama server or cloud API key.
- Keep **large model weights outside the APK** (`filesDir/models/`).
- Make adding new models (including **sub-1B / million-parameter agentic models** such as `FunctionGemma 270M` or `Qwen3 0.6B`, as well as multimodal `Gemma 4 E2B`/`E4B`) a **JSON-only change** with zero UI rewrites.
- Preserve every safety invariant: **`automaticToolCalling = false`**, untrusted UI data wrapped via `PromptSanitizer`, and all proposed tool calls routed through `SafetyGateEngine`.

## Concept UI Mockups

> *Note: The images below are **AI-generated concept UI mockups** illustrating the download menu design and feasibility — they are **not** screenshots captured from a physical Android device (on-device testing is pending upstream issue #4).*

| Download Catalog & Progress | Installed Models, RAM Warning & Extensible Catalog |
| --- | --- |
| ![On-Device Model Hub download menu concept mockup](assets/model-hub-download-mockup.jpg) | ![On-Device Model Hub ready state and custom catalog concept mockup](assets/model-hub-ready-mockup.jpg) |

## Architecture

| File | Responsibility |
| --- | --- |
| `app/src/main/assets/model_catalog.json` | Bundled JSON model catalog (works offline out of the box). |
| `core/modelhub/ModelCatalogModels.kt` | Pure-Kotlin `@Serializable` schema (`ModelCatalog`, `ModelCatalogEntry`, `ModelCategory`, `ModelItemState`). |
| `core/modelhub/ModelCatalogRepository.kt` | JSON parsing, safe filename & HTTPS checks, RAM eligibility, byte formatting, and custom local `.litertlm` discovery. |
| `core/modelhub/OnDeviceModelManager.kt` | Resumable HTTPS downloader (`Range`), free-space check, optional SHA-256 verification, optional in-memory HF token for gated repos, remote catalog refresh, and delete/select state. |
| `brain/ondevice/LiteRtLmToolAdapter.kt` | Adapts `MobileUseToolSchema` to LiteRT-LM `OpenApiTool` JSON specs, wraps screen observations via `PromptSanitizer`, and parses native/fallback tool calls. |
| `brain/ondevice/LiteRtLmBrain.kt` | Implements `AgentBrain` on a single-thread executor with off-main-thread `initialize()`, GPU→CPU fallback, `automaticToolCalling = false`, and close-once lifecycle handling. |
| `ui/ModelHubSection.kt` | Collapsible AI Edge Gallery–style card with category filters (`All`, `Sub-1B Agentic`, `Text LLM`, `Vision + Text`), RAM warnings, download progress, custom catalog URL, HF token input, and local rescan. |

## How to Add Any Model (Gemma, Qwen, LFM, Sub-1B Agentic, etc.)

Append a new entry to `app/src/main/assets/model_catalog.json` (or host an updated JSON over HTTPS and enter its URL in the Model Hub's advanced section):

```json
{
  "id": "my-tiny-agent-350m",
  "displayName": "My Tiny Agent 350M",
  "family": "Custom",
  "parameterCountLabel": "350M",
  "category": "SMALL_AGENTIC",
  "description": "Compact sub-1B model optimized for fast UI tree tool calls.",
  "format": "litertlm",
  "downloadUrl": "https://example.com/models/my-tiny-agent-350m.litertlm",
  "fileName": "my-tiny-agent-350m.litertlm",
  "sizeBytes": 350000000,
  "estimatedPeakRamMb": 950,
  "minDeviceRamGb": 4,
  "supportsVision": false,
  "supportsToolCalling": true,
  "supportsThinking": false,
  "requiresHfToken": false,
  "defaultTopK": 40,
  "defaultTopP": 0.95,
  "defaultTemperature": 0.2,
  "defaultMaxTokens": 512,
  "preferredAccelerator": "CPU",
  "licenseName": "Apache 2.0",
  "licenseUrl": "https://huggingface.co/...",
  "recommended": false,
  "enabledForDirectDownload": true,
  "sha256": null,
  "tags": ["sub-1b", "agentic"]
}
```

### Side-loading any `.litertlm` file without editing JSON

Drop any `.litertlm` file into the app's `files/models/` directory (shown inside the Model Hub under **Custom catalog URL / HF token / local files**), then tap **Rescan local .litertlm files**:

```bash
adb push my-model.litertlm /data/local/tmp/my-model.litertlm
adb shell run-as com.skydive.mobileuse mkdir -p files/models
adb shell run-as com.skydive.mobileuse cp /data/local/tmp/my-model.litertlm files/models/
adb shell rm /data/local/tmp/my-model.litertlm
```

## Notes for the Owner to Optimize

- **Model compatibility & LiteRT-LM version:** Different `.litertlm` exports require matching runtime versions (for example, newer GPU composite exports in `Qwen3-0.6B` require newer `litertlm-android` builds). Pin tested Hugging Face commit hashes and SHA-256 digests in `model_catalog.json`.
- **Sub-1B prompt tuning:** Million-parameter models (e.g. `FunctionGemma 270M`) often work best with task-specific system prompts, tighter node budgets, and constrained tool schemas rather than the full general prompt.
- **Background download resilience:** Consider upgrading `OnDeviceModelManager`'s coroutine downloader to `WorkManager` or `DownloadManager` with foreground progress notifications for multi-GB downloads.
- **Per-model sampling & thinking defaults:** `LiteRtLmBrain` currently uses conservative defaults (`topK=40`, `topP=0.95`, `temperature=0.2`); wire `ModelCatalogEntry.default*` fields directly into `ConversationConfig` once per-model profiles are benchmarked.
- **Memory lifecycle:** Consider unloading the LiteRT-LM `Engine` on `onTrimMemory()` / idle timeout so 8 GB phones can keep target apps alive alongside Skydive.
- **APK size / ABI splits:** `litertlm-android` adds native `.so` binaries; enable ABI splits (`arm64-v8a`) for release builds.
- **Android 17 Accessibility issue:** On-device inference is independent of the Android 17 Accessibility revocation bug tracked in upstream issue #4.

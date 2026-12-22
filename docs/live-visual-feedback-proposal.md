# Proposal: Live Visual Feedback for Screen-Grounded Actions

## Purpose

Evaluate an optional visual-first mode where a multimodal model receives recent screen frames during an active task. This could help Skydive recognize visible controls that are absent from Android's accessibility hierarchy and verify whether an action changed the screen.

This is an architectural proposal, not a request to remove accessibility support or weaken the deterministic safety gate. It does not claim that live visual input alone fixes the coordinate-tap safety issue reported in [issue #1](https://github.com/Aware-Aniket/Drago-Ascends/issues/1).

## Current behavior

- `ScreenCaptureService` uses MediaProjection to capture and encode frames. Capture is event-driven and rate-limited; the README describes updates at up to about one frame per second.
- `HybridPerceptionProvider` combines the pruned Android accessibility tree with the latest captured frame. It attaches the frame when vision mode is enabled or the tree is sparse.
- The brain processes observations in turns. It does not currently receive an ongoing frame stream throughout a task.
- Consequently, visual perception depends on whether a frame is attached and whether the selected model can interpret it. The accessibility hierarchy remains the structured source for named controls and node-based taps.

Relevant implementation:

- [`HybridPerception.kt`](../app/src/main/java/com/skydive/mobileuse/orchestrator/HybridPerception.kt)
- [`ScreenCaptureService.kt`](../app/src/main/java/com/skydive/mobileuse/service/ScreenCaptureService.kt)
- [`MobileUseOrchestrator.kt`](../app/src/main/java/com/skydive/mobileuse/orchestrator/MobileUseOrchestrator.kt)

## Potential approach

1. **Add an opt-in streaming brain mode.** Keep the existing request/response and local modes working. Expose a persistent live-vision session behind the existing brain/provider boundary.
2. **Reuse screen capture.** Pass timestamped, resized frames from the existing MediaProjection path to the live session. Use a bounded latest-frame queue and configurable frame-rate limits so slow inference cannot create an unbounded memory backlog.
3. **Evaluate live multimodal providers.** Examples include the [OpenAI Live API](https://developers.openai.com/api/docs/guides/live) and [Gemini Live](https://aistudio.google.com/docs/live-api/live-interactions). These are options to investigate, not a provider decision. Live APIs commonly accept image frames as a sequence rather than raw high-frame-rate video; measure practical latency, cost, data use, and Android integration before choosing.
4. **Keep the model advisory.** The model may return a target description and proposed screen coordinates, but every action must still pass through `SafetyGateEngine` and `SafetyActionExecutor`. Treat model confidence as advisory, not authorization. Require explicit confirmation or fail closed for ambiguous targets and high-risk actions.
5. **Verify after actions.** Use a newer frame to check whether the intended state change occurred before continuing. Reject stale frames and stop the session when the task ends, capture stops, or the user invokes STOP.
6. **Preserve privacy and platform protections.** Do not transmit frames while secure or hidden content is active. Keep API credentials out of the APK; use an appropriately trusted backend or short-lived credentials when required.

## Acceptance criteria for a future implementation

- An opt-in mode can use successive screen frames during a task, including when a visible target is missing from the accessibility tree.
- Existing accessibility-based behavior and provider choices continue to work when live vision is disabled or unavailable.
- Every proposed action passes the deterministic safety funnel. Ambiguous, stale, blocked, or high-risk actions cannot execute solely because a vision model proposed them.
- The system checks action results against a subsequent frame, handles capture/API interruptions without continuing on stale state, and stops frame transmission when the task or capture session ends.
- Frame rate, resolution, provider requirements, privacy/data flow, and visual-grounding limitations are documented.
- Tests cover stream lifecycle, frame backpressure/staleness, safety-gate enforcement, and fallback to the current mode.

## Scope and limitations

This document proposes an investigation and implementation direction only. It does not select a vendor, promise that visual grounding will always identify a target correctly, or replace the separate fix needed for the safety edge case in issue #1. A user/tester can validate a prototype with cases where controls are visually present but missing from the accessibility tree, and report misidentification or unsafe behavior.

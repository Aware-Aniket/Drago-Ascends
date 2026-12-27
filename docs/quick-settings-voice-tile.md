# Quick Settings voice tile

Drago Ascends's Quick Settings tile is an optional shortcut for starting and stopping its continuous voice-command session without opening the dashboard on each use.

## Why add this

Before this tile, users had to open Drago Ascends and tap its voice control (or use the floating control pill) to start hands-free commands. The tile adds a system-level shortcut for this repeated action; it does not change how the agent interprets commands or interacts with apps.

## Permissions and one-time setup

The tile does not grant Android permissions on the user's behalf.

1. Open Drago Ascends and grant the runtime **Microphone** permission (`RECORD_AUDIO`).
2. Enable **Drago Ascends** in Android Accessibility settings. Drago Ascends needs this service to inspect the screen and safely perform actions.
3. Open Android Quick Settings, choose **Edit**, and add the **Drago Ascends** tile.

The app also declares the microphone foreground-service permissions in its manifest. These are platform requirements, not additional permission dialogs. On Android 13 and later, notification permission affects whether the ongoing notification appears in the notification drawer; it is not required for the tile itself.

If microphone permission or Accessibility setup is missing when the tile is tapped, it opens Drago Ascends and displays a setup prompt instead of starting the microphone. After setup, ordinary start/stop use does not open the dashboard.

## Before and expected behavior

| Situation | Before the tile | Expected with the tile |
| --- | --- | --- |
| Start hands-free commands | Open the dashboard or use the floating control pill, then start voice. | Tap **Drago Ascends** in Quick Settings; a brief transparent handoff starts listening without showing the dashboard. |
| Stop listening | Return to Drago Ascends or use the existing stop control/voice stop phrase. | Tap the tile again, tap **Stop** in the notification, or use a recognized stop phrase. |
| Microphone or Accessibility not set up | Existing voice controls require setup before voice can work. | Tile opens Drago Ascends with a setup prompt; it does not bypass either requirement. |

## Behavior

- Tap while inactive to start continuous voice mode. A brief transparent handoff starts the microphone foreground service without showing the dashboard; Android posts an ongoing notification with a Stop action (notification-drawer visibility depends on notification permission).
- The tile uses the voice engine currently selected in Drago Ascends. The default Local Vosk engine may download its approximately 40 MB model the first time; the tile shows **Starting voice…** until the audio stream is ready. API Voice requires a saved Gemini API key and reports a setup message if that key is missing.
- Tap again, use the notification's **Stop** action, or say a recognized stop phrase to end the voice session and any active agent task.
- Tile state is refreshed from the runtime's voice state. If listening stops unexpectedly, the foreground service and tile are stopped as well.
- The tile does not request MediaProjection consent or begin screen capture. Screen capture remains a separate, user-approved capability.

## Expected user-visible output

These are states and messages implemented in code; they are expected behavior, **not claims of successful physical-device testing**.

- Ready: tile subtitle **“Tap to start listening”**.
- Missing setup: tile subtitle **“Open Drago Ascends to set up”** and a prompt to grant microphone permission and enable Drago Ascends Accessibility.
- Starting: tile subtitle **“Starting voice…”** while the selected engine initializes (including the first Local Vosk model download).
- Start succeeds: tile subtitle **“Listening · tap to stop”** and an ongoing notification titled **“Drago Ascends voice session active”** with a **Stop** action. The dashboard should not appear.
- API Voice selected without a saved Gemini key: the session does not remain active and Drago Ascends displays **“API Voice needs a saved Gemini API key. Configure it in Drago Ascends or switch to Local Vosk.”**
- While a voice command is being processed or spoken: tile subtitle **“Voice active · tap to stop”**.
- An agent task is active: tile subtitle **“Agent running · tap to stop”**.
- Stop succeeds: continuous voice and any active agent task stop, the foreground notification is removed, and the tile returns to ready/inactive.
- Start fails: Drago Ascends displays **“Drago Ascends could not start listening.”** Notification-drawer visibility can be restricted when Android notification permission is denied; the tile remains the direct stop control.

## Implementation notes

`QuickSettingsTileService` is a thin entry point into the existing runtime; `QuickSettingsVoiceEntryActivity` briefly brings the app into the foreground to satisfy Android's while-in-use microphone restrictions without opening the dashboard. `QuickSettingsVoiceService` supplies the microphone foreground-service lifetime and visible Stop notification while reusing the existing `AgentRuntimeHolder`, continuous-voice, command-routing, and emergency-stop behavior.

The microphone permission and accessibility service must be configured before hands-free operation. Android OEMs may vary in how they present user-added tiles and foreground-service notifications, so the feature should be verified on supported Android versions and representative devices.

## Manual verification

- On Android 12 and Android 14 or later, add the tile, grant the required permissions, tap it, and confirm listening starts without displaying the dashboard.
- With Local Vosk selected and its model absent, verify the tile shows **Starting voice…** during download and changes to **Listening · tap to stop** once the stream opens.
- With API Voice selected but no saved Gemini key, tap the tile and verify it shows the configuration message and does not leave an active tile or foreground notification.
- Speak a simple, reversible command and confirm it follows the existing agent and safety flow.
- Stop from the tile, the notification action, and a recognized voice stop phrase; verify the microphone and foreground notification stop.
- Revoke microphone permission or disable Drago Ascends Accessibility, then tap the tile and confirm it directs the user to setup instead of starting.
- Deny notification permission on Android 13 or later and verify the tile still starts/stops, while documenting that notification-drawer visibility is restricted by Android.

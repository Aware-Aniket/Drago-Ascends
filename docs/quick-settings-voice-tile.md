# Quick Settings voice tile

Skydive's Quick Settings tile is an optional shortcut for starting and stopping its continuous voice-command session without opening the dashboard on each use.

## One-time setup

1. Open Skydive and grant microphone permission.
2. Enable **Skydive Mobile Use** in Android Accessibility settings. Skydive needs this service to inspect the screen and safely perform actions.
3. Open Android Quick Settings, choose **Edit**, and add the **Skydive** tile.

If either permission is missing when the tile is tapped, it opens Skydive to finish setup. Once setup is complete, subsequent taps can start or stop listening directly from Quick Settings.

## Behavior

- Tap while inactive to start continuous voice mode. A brief transparent handoff starts the microphone foreground service without showing the dashboard; Android posts an ongoing notification with a Stop action (notification-drawer visibility depends on notification permission).
- Tap again, use the notification's **Stop** action, or say a recognized stop phrase to end the voice session and any active agent task.
- Tile state is refreshed from the runtime's voice state. If listening stops unexpectedly, the foreground service and tile are stopped as well.
- The tile does not request MediaProjection consent or begin screen capture. Screen capture remains a separate, user-approved capability.

## Implementation notes

`QuickSettingsTileService` is a thin entry point into the existing runtime; `QuickSettingsVoiceEntryActivity` briefly brings the app into the foreground to satisfy Android's while-in-use microphone restrictions without opening the dashboard. `QuickSettingsVoiceService` supplies the microphone foreground-service lifetime and visible Stop notification while reusing the existing `AgentRuntimeHolder`, continuous-voice, command-routing, and emergency-stop behavior.

The microphone permission and accessibility service must be configured before hands-free operation. Android OEMs may vary in how they present user-added tiles and foreground-service notifications, so the feature should be verified on supported Android versions and representative devices.

## Manual verification

- On Android 12 and Android 14 or later, add the tile, grant the required permissions, tap it, and confirm listening starts without displaying the dashboard.
- Speak a simple, reversible command and confirm it follows the existing agent and safety flow.
- Stop from the tile, the notification action, and a recognized voice stop phrase; verify the microphone and foreground notification stop.
- Revoke microphone permission or disable Skydive Accessibility, then tap the tile and confirm it directs the user to setup instead of starting.
- Deny notification permission on Android 13 or later and verify the tile still starts/stops, while documenting that notification-drawer visibility is restricted by Android.

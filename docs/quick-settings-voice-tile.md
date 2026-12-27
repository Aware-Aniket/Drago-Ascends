# Drago Ascends in Quick Settings

The tile starts continuous listening without opening the dashboard. If a task or a voice session is active, tapping the tile stops it.

## Set it up

1. Open **Settings → AI connection** in Drago Ascends. Test and save a provider.
2. Open **Settings → Accessibility**. Review the access Android describes and enable Drago Ascends on a test device if appropriate.
3. Pick a speech engine under **Voice and sound**. Tap the dragon on Home to grant microphone access. For Local Vosk, allow time for the first model download. API Voice uses a Gemini key even when the task provider is different.
4. Select **Settings → Quick Settings tile** to ask Android to add the tile. On Android 12 or if the prompt is unavailable, use **Edit** in the Quick Settings shade.

## What to expect

| Tile state | What to do |
| --- | --- |
| Open app to set up | Check microphone permission and Accessibility. |
| Reconnect Accessibility | The service is enabled but disconnected. Check Android settings. If the system restricts access, use the offline safety demo. |
| Tap to start listening | Tap once. A brief activity starts the microphone service. |
| Starting voice… | Wait for the model to load or tap again to stop. |
| Listening · tap to stop | Say your command. Tap the tile again to end listening. |
| Agent running · tap to stop | Tap once to cancel the task and its queue. |

The microphone service posts a notification with a **Stop** action. Android may hide the notification if notification permission is off. The floating controls and the tile remain available. Double-pressing Volume Down is another stop option while the Accessibility service receives hardware key events.

## Verification

On a test device, confirm that a missing permission opens setup, an active session can be stopped from the tile, and revoking Accessibility during startup ends the session. Check that the microphone indicator disappears after stopping. Test voice with a harmless command such as **Open Clock**.

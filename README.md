<h1 align="center">Sayit</h1>

<p align="center">
  Capture notes, to-dos, and screenshots by voice, even in airplane mode.
</p>

<p align="center">
  <strong>Android 12+</strong> &nbsp;·&nbsp; English &nbsp;·&nbsp; v2.2 &nbsp;·&nbsp; <a href="LICENSE">Apache 2.0</a>
</p>

<p align="center">
  <img src="docs/images/entries.png" width="30%" alt="Notes organized by day">
  <img src="docs/images/tasks.png" width="30%" alt="To-dos with category and reminder filters">
  <img src="docs/images/home-dark.png" width="30%" alt="Quick Notes in dark mode">
</p>

## Quick start

1. [Build and install Sayit](#build-and-install). On your phone, open **Quick Notes**.
2. Tap the microphone, allow microphone access, and wait for the vibration.
3. Say **“Take a note, the meeting starts at eight.”** Pause or tap the checkmark to save.

You can also say **“Take a note”** first and dictate after the next vibration. To discard a recording, tap × or say **“Cancel”** on its own.

## Voice commands

| Say | What happens |
| --- | --- |
| “Add a task, pick up coffee.” | Adds an item to **To-dos**. |
| “Remind me every Monday at 9 AM to send the report.” | Schedules a weekly reminder. |
| “Create a note called Python.” | Starts a named collection. |
| “Take a screenshot and add it to Python.” | Attaches the current screen to that note. |
| “Take another screenshot with the caption loops.” | Adds a captioned image to the active collection. |
| “Finish this note.” | Ends the collection session. |

Collections stay active for 30 minutes after the last addition. You can edit captions and reorder screenshots in the note. Sayit suggests categories from text and captions. Select a different category in the editor or choose **Auto** to restore suggestions.

### Optional controls

- **Volume buttons** — Open **Settings → Open accessibility → Quick Notes volume buttons**. Enable the service and leave the shortcut off. Press both volume keys together and release. If your phone ignores the buttons while asleep, wake the screen first.
- **Screenshots** — Enable the volume button service, unlock your phone, and approve **Allow & capture** on first use. Visible notifications may appear in the image. Protected content may be blank.
- **Reminders** — Enable notifications under **Settings → Reminders**. Allow precise timing for time-sensitive alerts. You can complete a task or snooze it for ten minutes from the notification.

## Privacy

The app has no internet permission. Speech recognition runs on your phone, audio stays in memory, and notes and screenshots stay in a private SQLite database. Lock-screen capture lets someone holding your phone add an entry without viewing your notebook.

> [!IMPORTANT]
> Cloud backup and device transfer are disabled. Uninstalling Quick Notes or clearing its storage erases your entries and attachments.

## Architecture

The microphone, volume buttons, Quick Settings tile, and assistant shortcut all open the same [capture panel](app/src/main/java/org/quicknotes/pocket/CaptureActivity.kt).

| Stage | Implementation |
| --- | --- |
| [Speech](app/src/main/java/org/quicknotes/pocket/OfflineSpeech.kt) | Android AudioRecord captures 16 kHz mono audio. Silero VAD detects pauses. Whisper Base English (INT8) transcribes each turn through sherpa-onnx. |
| [Commands](app/src/main/java/org/quicknotes/pocket/Commands.kt) | Two logistic regression models identify the action and separate the command from the dictated text. [VoicePlans](app/src/main/java/org/quicknotes/pocket/VoicePlans.kt) parses collection names and reminder times. |
| [Organization](app/src/main/java/org/quicknotes/pocket/Categories.kt) | A TF-IDF classifier suggests categories and leaves uncertain entries uncategorized. |
| [Storage and UI](app/src/main/java/org/quicknotes/pocket/Notebook.kt) | Kotlin coroutines handle SQLite updates. StateFlow delivers changes to the Jetpack Compose and Material 3 interface. |
| [Reminders](app/src/main/java/org/quicknotes/pocket/Alerts.kt) | AlarmManager schedules local notifications. A broadcast receiver restores schedules after reboot. |

## Build and install

Use **JDK 21**, **Android SDK Platform 36.1**, and **Build Tools 36.0.0**. Set `JAVA_HOME` and `ANDROID_HOME` or configure Android Studio. The first build downloads and [verifies the model files](app/build.gradle) before bundling them in the APK.

```sh
git clone https://github.com/Ashish-Karmakar-coding/Sayit.git
cd Sayit
```

Run the build, [unit tests](app/src/test/java/org/quicknotes/pocket), and lint with the included Gradle wrapper.

**Windows**

```powershell
.\gradlew.bat :app:assemblePersonal :app:testDebugUnitTest :app:lintDebug
```

**macOS and Linux**

```sh
sh gradlew :app:assemblePersonal :app:testDebugUnitTest :app:lintDebug
```

Install on an authorized device using Android SDK Platform Tools.

```sh
adb install -r app/build/outputs/apk/personal/app-personal.apk
```

Keep the same signing key for updates. On Windows, [Phone updates.cmd](Phone%20updates.cmd) can install future builds on an enrolled phone after the checks pass.

## License

[Apache License 2.0](LICENSE) · [Third-party notices](NOTICE)

<h1 align="center">Sayit</h1>

<p align="center">
  Take notes, set reminders, and save screenshots to folders by voice. Speech recognition works offline.
</p>

<p align="center">
  <a href="https://github.com/Ashish-Karmakar-coding/Sayit/releases/latest"><strong>Download APK</strong></a> &nbsp;·&nbsp; Android 12+ &nbsp;·&nbsp; ARM64 &nbsp;·&nbsp; English
</p>

<p align="center">
  <img src="docs/images/entries.png" width="30%" alt="A formatted note on dotted paper">
  <img src="docs/images/tasks.png" width="30%" alt="To-dos with category and reminder filters">
  <img src="docs/images/folders-dark.png" width="30%" alt="Picture folders in dark mode">
</p>

## About

Sayit is an open-source Android app that appears on your phone as **Quick Notes**. Press both volume buttons to capture an idea without leaving the app you’re using. Whisper transcribes English speech on your device. No account is required.

**[Quick Notes 2.9.5](https://github.com/Ashish-Karmakar-coding/Sayit/releases/tag/v2.9.5)** brings a sketchbook layout to Notes, To-dos and Pictures. Handwritten text sits on dotted paper in light and dark modes. As you scroll, cards fade beneath the category filters.

## Quick start

1. Install the [latest APK](https://github.com/Ashish-Karmakar-coding/Sayit/releases/latest) or [build from source](#build-and-install). Open **Quick Notes**.
2. Choose **Notes**, **To-dos** or **Pictures** and tap **+** to create a note, task or folder.
3. For voice capture, open **Settings → Start setup**, allow microphone access and wait for the vibration. Say **“Take a note, the meeting starts at eight.”** Pause or tap the checkmark to save.

You can also say **“Take a note”** first and dictate after the next vibration. To discard a recording, tap × or say **“Cancel”** on its own.

## Writing and reminders

<p align="center">
  <img src="docs/images/formatted-editor.png" width="28%" alt="Note editor with heading, bold, italic and underline controls">
  <img src="docs/images/task-editor-dark.png" width="28%" alt="To-do editor with a reminder button">
  <img src="docs/images/calendar-dark.png" width="33%" alt="Reminder calendar with scrolling time wheels">
</p>

**Notes** · Select text and tap **H** for a heading, **B** for bold, **I** for italic or **U** for underline. With no selection, **H** formats the current line. You can also choose a style before typing. Formatting appears on saved note cards.

**To-dos** · Tap **Set reminder**, swipe between months and roll the hour, minute and AM/PM wheels. Confirm the time, then save the task. Use **Upcoming** and **Overdue** to find scheduled tasks.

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

The floating voice panel expands from a circle, follows your voice level and folds away without dimming the screen.

### Optional controls

- **Volume buttons** — Open **Settings → Open accessibility → Quick Notes volume buttons**. Enable the service and leave the shortcut off. Press both volume keys together and release. If your phone ignores the buttons while asleep, wake the screen first.
- **Screenshots** — Enable the volume button service, unlock your phone, and approve **Allow & capture** on first use. Visible notifications may appear in the image. Protected content may be blank.
- **Reminders** — Enable notifications under **Settings → Reminders**. Allow precise timing for time-sensitive alerts. You can complete a task or snooze it for ten minutes from the notification.

## Pictures

Open **Pictures**, tap **+** and name a folder. Choose **Add photos** to import selected images up to 32 MB each, or **From notes** to copy a screenshot. Removing a picture from a folder leaves the original untouched.

Say **folder** to save directly to Pictures, even when a note is active.

| Say | What happens |
| --- | --- |
| “Take a screenshot and create a folder named Travel Ideas.” | Creates the folder and saves the screenshot. Reuses a matching folder. |
| “Take a screenshot and save it to the Receipts folder.” | Saves to Receipts. If the folder is missing, nothing is captured. |
| “Take another screenshot and save it to this folder.” | Uses the last folder you opened or saved to by voice within 30 minutes. |

## Manual backup and restore

Open **Settings → Google Drive backup & restore → Back up to Drive or Files**. Select your account and a private folder in Drive, or save locally. Android handles account selection. Check Drive for the completed upload.

Choose **Restore from file** to merge a trusted `.qnotes` backup into your library. Backups include formatted notes, to-dos, reminders, categories, screenshots and picture folders. Version 2.9.5 also reads older plain-text backups. Check notification permissions on a new phone.

## Privacy

The app has no internet permission. Speech recognition runs on your phone, audio stays in memory, and notes and screenshots stay in a private SQLite database. Lock-screen capture lets someone holding your phone add an entry without viewing your notebook.

> [!IMPORTANT]
> Automatic Android backup and device transfer are disabled. Back up before uninstalling or clearing storage. Keep backup files private. They are unencrypted and can include original photo location data.

## Architecture

The volume buttons, Quick Settings tile, assistant shortcut and **Test voice** in Settings open the same [capture panel](app/src/main/java/org/quicknotes/pocket/CaptureActivity.kt).

| Stage | Implementation |
| --- | --- |
| [Speech](app/src/main/java/org/quicknotes/pocket/OfflineSpeech.kt) | Android AudioRecord captures 16 kHz mono audio. Silero VAD detects pauses. Whisper Base English (INT8) transcribes each turn through sherpa-onnx. |
| [Commands](app/src/main/java/org/quicknotes/pocket/Commands.kt) | Two logistic regression models identify the action and separate the command from the dictated text. [VoicePlans](app/src/main/java/org/quicknotes/pocket/VoicePlans.kt) parses folder requests, collection names and reminder times. |
| [Organization](app/src/main/java/org/quicknotes/pocket/Categories.kt) | A TF-IDF classifier suggests categories and leaves uncertain entries uncategorized. |
| [Storage and UI](app/src/main/java/org/quicknotes/pocket/Notebook.kt) | Kotlin coroutines handle SQLite updates. StateFlow delivers changes to the Jetpack Compose and Material 3 interface. |
| [Reminders](app/src/main/java/org/quicknotes/pocket/Alerts.kt) | AlarmManager schedules local notifications. A broadcast receiver restores schedules after reboot. |
| [Pictures](app/src/main/java/org/quicknotes/pocket/Pictures.kt) | Android’s photo picker imports selected images. A single database transaction saves a voice screenshot and its new folder together. |
| [Backups](app/src/main/java/org/quicknotes/pocket/Backup.kt) | The [Android file picker](app/src/main/java/org/quicknotes/pocket/DriveBackup.kt) handles local and Drive files. Restore merges the compressed archive in a transaction so a failed import rolls back. |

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

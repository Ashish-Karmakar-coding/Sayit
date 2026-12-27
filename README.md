<h1 align="center">Sayit</h1>

<p align="center">
  Capture notes, to-dos and screenshots without leaving the app on your screen.<br>
  Offline English voice commands for Android 12+ · ARM64 · Apache 2.0
</p>

<p align="center">
  <a href="https://github.com/Ashish-Karmakar-coding/Sayit/releases/download/v3.0.0-alpha5/Quick-Notes-3.0.0-alpha5.apk"><strong>Download 3.0 Alpha 5 APK</strong></a> &nbsp;·&nbsp;
  <a href="https://github.com/Ashish-Karmakar-coding/Sayit/releases/tag/v3.0.0-alpha5">Release notes</a> &nbsp;·&nbsp;
  <a href="https://github.com/Ashish-Karmakar-coding/Sayit/releases/latest">Stable release</a>
</p>

<p align="center">
  <img src="docs/images/entries.png" width="30%" alt="Notes on dotted paper">
  <img src="docs/images/tasks.png" width="30%" alt="To-dos with upcoming and overdue filters">
  <img src="docs/images/folders-dark.png" width="30%" alt="Picture folders in dark mode">
</p>

## Get started

1. Install the APK and open **Quick Notes**, the name Sayit uses on Android. Tap **+** in Notes, To-dos or Pictures to create an item.
2. Open **Settings → Start setup** and allow microphone access. Try **“Take a note”**, wait for the next vibration, then dictate. Pause or tap the checkmark to finish.
3. To start from another app, open **Settings → Open accessibility → Quick Notes volume buttons**. Enable the service and leave the accessibility shortcut off. Press both volume buttons together and release. Wake the screen first if needed.

The **Alpha 5** voice panel expands from a circle, follows your voice and folds away without dimming the screen. Questions and confirmations appear above it. Tap × or say “Cancel” to stop.

<p align="center">
  <img src="docs/images/voice-panel.gif" width="520" alt="The voice panel expands into a waveform and folds back into a circle">
</p>

## What you can say

| Try saying | Result |
| --- | --- |
| “Write a note the meeting starts at eight.” | Saves the dictated text. |
| “Make a to-do list and add pick up coffee.” | Adds a task called Pick up coffee. |
| “Add a task, call Alex and set a reminder of 8:50 PM.” | Saves the task with a reminder. |
| “Add a task and set a reminder in ten minutes.” | Asks for the task name and keeps the time. |
| “Remind me every Monday at 9 AM to send the report.” | Schedules a weekly reminder. |
| “Take a screenshot and write check the price.” | Starts a new note with the screenshot and caption. |
| “Create a note called Python.” | Starts a named collection. |
| “Take a screenshot and add it to Python.” | Attaches the screen to that note. |
| “Screenshot it and save it to the Receipts folder.” | Reuses the folder or creates it when saving. |

These commands work without the optional LLM. Collections and recent picture folders stay active for 30 minutes. Say “Finish this note” to end a collection.

## Inside the app

<p align="center">
  <img src="docs/images/formatted-editor.png" width="30%" alt="Editor with heading, bold, italic and underline controls">
  <img src="docs/images/calendar-dark.png" width="30%" alt="Dark calendar with scrolling time wheels">
  <img src="docs/images/ram-settings.png" width="30%" alt="Settings showing a sample RAM breakdown">
</p>

- **Notes** support headings, bold, italic and underline. Tap an underlined web address to open it from the editor or a saved note. Edit captions and reorder screenshots within a collection.
- **To-dos** support reminders, recurring schedules and a ten-minute snooze. Pick a date and roll the time wheels. Enable notifications and precise timing in Settings.
- **Pictures** stores screenshots and imported photos in folders. Use **Add photos** or **From notes**. Sayit suggests categories for notes and tasks, and you can override them.
- **Settings → RAM** estimates Sayit’s memory use, other apps and Android combined, and available phone memory. Readings refresh every three seconds while Settings is active. Screenshots use test data.

## Optional offline assistant

Alpha 5 includes an ARM64 inference engine. The **Qwen3-1.7B Q4_K_M** weights are a separate 1.11 GB file. The assistant requires a compatible ARM processor with dot-product support.

1. Download the [verified Unsloth GGUF file](https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/resolve/d7f544eead698dbd1f15126ef60b45a1e1933222/Qwen3-1.7B-Q4_K_M.gguf) to your phone.
2. Open **Settings → Offline assistant → Import model** and select the file. Sayit checks its size and SHA-256 before enabling it.
3. Unlock your phone and try “Mark buy groceries as done,” “Rename the folder Ideas to Inspiration,” or “Find my notes about Android.”

The assistant handles one operation per request. It can search, propose new notes and tasks, append text, complete or reopen tasks, reschedule one-time reminders, and create or rename folders. Use unique names for existing items. **Review every suggested change before tapping Apply.** The model can misunderstand a command. It has no tools for deletion or screen capture.

<p align="center">
  <img src="docs/images/voice-message.png" width="45%" alt="Note dictation question above the voice panel">
  <img src="docs/images/time-message.png" width="45%" alt="Dark mode prompt asking for a reminder time">
</p>

## How the voice agent works

```mermaid
flowchart TD
    A[Voice panel] --> B[AudioRecord and Silero VAD]
    B --> C[Whisper Base English]
    C --> D{Command routing}
    D -->|Direct command| E[Rules and intent classifiers]
    D -->|Eligible request on unlocked phone| F[Qwen3 via llama.cpp]
    F --> G[Constrained JSON]
    G --> H{Kotlin tool validation}
    H -->|Invalid or ambiguous| I[Ask for clarification]
    H -->|Search| J[Show matching titles]
    H -->|Change| K[Review and apply]
    E --> L[Notebook and Android services]
    K --> L
    L --> M[SQLite and AlarmManager]
    M --> N[StateFlow and Jetpack Compose]
```

| Component | Implementation |
| --- | --- |
| [Speech](app/src/main/java/org/quicknotes/pocket/OfflineSpeech.kt) | Silero detects speech in 16 kHz mono audio. Whisper Base.en INT8 runs through sherpa-onnx and releases its recognizer after each turn. |
| [Routing](app/src/main/java/org/quicknotes/pocket/CaptureActivity.kt) | [Commands](app/src/main/java/org/quicknotes/pocket/Commands.kt) combines explicit patterns with intent and boundary classifiers. [VoicePlans](app/src/main/java/org/quicknotes/pocket/VoicePlans.kt) handles times, collections and folders. |
| [Local LLM](app/src/main/java/org/quicknotes/pocket/LocalPlanner.kt) | Kotlin calls [llama.cpp through JNI](native/bridge.cpp). The [grammar](native/planner.cpp) limits output to a tool, target and value. Only fixed instructions are cached on disk. Qwen unloads after 15 seconds idle or earlier when the UI is hidden. |
| [Agent harness](app/src/main/java/org/quicknotes/pocket/AgentHarness.kt) | Checks tool names, spoken text and targets. Proposed changes pass through a review step before execution. |
| [Data](app/src/main/java/org/quicknotes/pocket/Notebook.kt) | Kotlin coroutines and SQLite transactions store entries, attachments and folders. [Categories](app/src/main/java/org/quicknotes/pocket/Categories.kt) uses TF-IDF and logistic regression. [Alerts](app/src/main/java/org/quicknotes/pocket/Alerts.kt) restores schedules after reboot. |

On a Moto Edge 50 Neo, Qwen3-1.7B matched the tool and arguments on 17 of 24 test commands, compared with 13 for Qwen3-0.6B. See the [benchmark results and limitations](native/README.md).

## Privacy and backups

Sayit requests no internet permission. Voice processing runs locally and recordings stay in memory. Enabling lock-screen capture lets someone holding the phone add entries. Existing content stays behind the lock.

Screenshots require the accessibility service, an unlocked phone and first-use consent. Visible notifications may be included. Protected screens can block capture.

Use **Settings → Google Drive backup & restore** to save a `.qnotes` file through Android’s picker. Restore merges entries, categories, reminders and pictures. Model files are separate.

> [!IMPORTANT]
> Back up before uninstalling or clearing storage. Automatic Android backup is disabled. Keep archives private because they are unencrypted and may contain original photo metadata.

## Build from source

Use JDK 21, Android SDK Platform 36.1 and Build Tools 36.0.0. The first build downloads and verifies the speech assets. For the standard build, run the following from the repository root.

```sh
sh gradlew :app:packagePersonal :app:testDebugUnitTest :app:lintDebug
```

For the Alpha 5 configuration with the optional planner, use Windows PowerShell, Git, CMake, Ninja and NDK r28c. Set `ANDROID_NDK_HOME` to the NDK directory.

```powershell
./native/build.ps1
./gradlew.bat -Parm64Only -PlocalAgent :app:packagePersonal :app:testDebugUnitTest :app:lintDebug :app:lintVitalPersonal
adb install -r app/build/outputs/apk/personal/app-personal.apk
```

Keep the same signing key for updates. A locally built personal APK uses your local debug key.

[Apache License 2.0](LICENSE) · [Third-party notices](NOTICE) · [Native build and benchmarks](native/README.md)

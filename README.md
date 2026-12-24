# Sayit · Quick Notes

**Turn a spoken thought into a note, a to-do, or a captioned screenshot on Android.** Press both volume buttons, wait for the vibration, and speak. The app runs the speech and command models on your phone, even in airplane mode.

**Android 12+** · **English** · **Version 1.13** · **[Apache 2.0](LICENSE)**

[Get started](#get-started) · [Architecture](#architecture) · [Models](#models-and-technologies) · [Build](#build-from-source) · [Testing](#testing) · [Windows updates](#automatic-updates-from-this-windows-pc)

<p align="center">
  <img src="docs/images/entries.png" width="30%" alt="Notes list with a sample note about a walk">
  <img src="docs/images/tasks.png" width="30%" alt="To-dos with an unchecked coffee task">
  <img src="docs/images/home-dark.png" width="30%" alt="Empty notebook in dark mode">
</p>

The installed app is called **Quick Notes**. Swipe between Notes and To-dos or tap a tab. Each list keeps its scroll position. Search filters the current list. Tap an entry to edit it, or use the checkbox to mark a task complete.

## Get started

1. [Build and install the APK](#build-from-source). Open Quick Notes and tap the microphone at the bottom right. Allow microphone access while using the app.
2. Wait for the short vibration. Say **“Write a note”**, pause, and wait for the next vibration. Dictate the note.
3. Pause or tap the checkmark to finish. A longer vibration confirms the save. Say **“Cancel”** as a separate turn or tap × to discard. Turn off **Spoken prompts** in Settings for vibration alone.
4. To start from another app, [enable the volume buttons](#press-both-volume-buttons). The microphone button works without the accessibility service.

<p align="center"><img src="docs/images/voice-panel.gif" width="480" alt="The microphone rises, expands into the voice panel and folds away"></p>

The translucent panel uses Android background blur when available. A stronger translucent tint keeps controls readable when blur is off. The shadow follows the panel as it expands and folds away. The rest of the screen stays undimmed.

### What you can say

| Spoken request | Result |
| --- | --- |
| “Take a note, the meeting starts at eight” | Saves the text after the command as a note. |
| “Could you jot this down for me?” | Waits for the note in a second turn. |
| “Remind me to buy milk” | Creates a to-do called “Buy milk”. Dates and times remain text. No alarm is scheduled. |
| “Please make a shopping list” | Asks for the contents and saves one to-do. |
| “Take a screenshot with the text watch this later” | Attaches the current screen to a new note with that caption, subject to permission. |
| “Remind me to take a screenshot” | Creates a task without capturing the screen. |

### Screenshot notes

Enable the volume button service and unlock the phone. Pause the video or open the page you want to keep. Start capture, say **“Take a screenshot”**, and approve **Allow & capture** on first use. If you did not supply a caption, dictate it after the next vibration. Open the saved note and tap **View screenshot**.

The panel hides before Android captures the frame. The image reflects what is visible **after** recognition and consent, so it can include notifications. Protected content can appear blank or fail. Cancel before saving to discard the image. Deleting the note deletes its JPEG. Turn off **Voice screenshots** in Settings to require consent again.

## Press both volume buttons

In Quick Notes, press Volume Up and Volume Down together. To use the same gesture from the home screen and other apps, allow Android to send the button presses once.

1. In Quick Notes tap **Settings** → **Open accessibility**. You can also go to Android Settings → Accessibility.
2. Under downloaded or installed apps, choose **Quick Notes volume buttons**. Enable the main service switch and confirm. Leave the shortcut switch off. Keep your current digital assistant.
3. Return to Quick Notes, open Settings and check for **Volume buttons are on**. Go to your phone's home screen, press the two keys within 0.4 seconds of one another and release. Wait for the vibration, then say **“Add a task”** or **“Add a note.”**

This opt-in [Android key filter](https://developer.android.com/reference/android/accessibilityservice/AccessibilityServiceInfo#FLAG_REQUEST_FILTER_KEY_EVENTS) can receive hardware key events. Quick Notes ignores other keys immediately, stores no keystroke history and cannot inspect accessibility nodes or perform gestures. It declares the [Android screenshot capability](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#takeScreenshot(int,java.util.concurrent.Executor,android.accessibilityservice.AccessibilityService.TakeScreenshotCallback)) for opt-in voice screenshots. Only the visible capture activity starts recording. The first press can change the volume by one step. To turn this feature off, disable the service in the same Android settings screen.

Android controls which key events reach the service. Try with the display awake first, then while locked. If the display is asleep and the phone does not deliver the buttons, wake the display first. After a reboot, unlock once. A powered-off phone cannot run apps.

## Other ways to start capture

- **Motorola Edge 50 Neo** — In Quick Notes, tap **Settings** → **Set as assistant** and confirm. If needed, use Settings → Apps → Default apps → Digital assistant app → Quick Notes. In [Motorola’s power button settings](https://help.motorola.com/hc/7157/15/global/en-us/T2005233848.html), choose Gestures → Power key → Press & hold → Digital assistant. The labels may vary on Android 16. Hold Power, wait for the vibration and say your command. This replaces Gemini or your other assistant until you switch back. Quick Notes only captures notes and tasks.
- **Quick Settings** — Add the **Voice capture** tile from the app or edit your phone's Quick Settings panel.

The optional [assistant](https://developer.android.com/reference/android/service/voice/VoiceInteractionService) disables screen context and screenshot requests. A phone's microphone toggle or another app recording can prevent capture.

## Architecture

The app has one Android module. All capture entry points open the same voice panel. Typed entries and voice entries share the same local notebook.

```mermaid
flowchart TD
    Entry["Mic, volume keys, tile or assistant"] --> Capture["CaptureActivity"]
    Capture --> Audio["AudioRecord · 16 kHz mono"]
    Audio --> VAD["Silero VAD · detect speech and pauses"]
    VAD -->|No speech| Stop["Dismiss without saving"]
    VAD -->|Speech detected| ASR["Whisper Base English"]
    ASR --> Parser["Commands.parse · intent and text boundary"]
    Parser -->|Missing text or unclear request| Ask["Prompt for another turn"]
    Ask --> Audio
    Parser -->|Cancel| Stop
    Parser -->|Explicit screenshot request| Guard{"Unlocked, service active and consent granted?"}
    Guard -->|No| Stop
    Guard -->|Yes| Image["Hide panel and capture JPEG"]
    Image -->|Needs caption| Ask
    Parser -->|Note or task with text| Store["Notebook · SQLite"]
    Image -->|Has caption| Store
    Editor["Manual editor"] --> Store
    Store --> Flow["StateFlow of entries"]
    Flow --> Home["Compose dashboard"]
```

### From speech to a saved entry

1. [CaptureActivity](app/src/main/java/org/quicknotes/pocket/CaptureActivity.kt) coordinates microphone permission, prompts, listening, decoding, saving and dismissal. [Shortcuts](app/src/main/java/org/quicknotes/pocket/Shortcuts.kt) and [VolumeButtonService](app/src/main/java/org/quicknotes/pocket/VolumeButtonService.kt) handle the alternate launch paths.
2. [OfflineSpeech](app/src/main/java/org/quicknotes/pocket/OfflineSpeech.kt) reads 512-sample frames. It waits up to eight seconds for speech and buffers about 46 seconds per turn. The pause threshold is 0.85 seconds for a command and 1.55 seconds for dictation. Without detected speech it skips transcription.
3. [Commands](app/src/main/java/org/quicknotes/pocket/Commands.kt) scores words, adjacent word pairs and opening word positions. An unrelated prediction or confidence below 0.63 returns `Clarify`. A second classifier scores possible splits between the instruction and its content. Follow-up dictation is treated as text, so a note can contain the words “take a screenshot” without triggering one.
4. Screenshot requests also need at least 0.85 confidence, explicit capture wording and a check for negation or questions. [Screenshot](app/src/main/java/org/quicknotes/pocket/Screenshot.kt) requests a frame through the accessibility service, retries certain temporary errors once and encodes a JPEG under 950,000 bytes.
5. [Notebook](app/src/main/java/org/quicknotes/pocket/Notebook.kt) serializes database changes with a coroutine mutex. It stores the optional image in the entry row and publishes the list through `StateFlow`. [MainActivity](app/src/main/java/org/quicknotes/pocket/MainActivity.kt) collects the list for the two tabs. [Design](app/src/main/java/org/quicknotes/pocket/Design.kt) contains the theme and motion.

## Models and technologies

| Layer | Implementation | Purpose |
| --- | --- | --- |
| Interface | Kotlin, Jetpack Compose, Material 3 | Edge-to-edge screens, swipe navigation and the floating voice panel |
| Audio | Android AudioRecord, Silero VAD | Record 16-bit mono PCM and detect speech boundaries |
| Transcription | [Whisper Base English](https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base.en), INT8 encoder and decoder | Transcribe a completed English turn locally |
| Inference | [sherpa-onnx 1.12.39](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.12.39) | Run Whisper and Silero on the device |
| Command understanding | Two logistic regression classifiers trained with scikit-learn | Predict note, task, screenshot or unrelated speech, then locate the content |
| Feedback | Android vibration and bundled Piper WAV files | Signal readiness, prompt for content and confirm saves |
| Storage | SQLiteOpenHelper, coroutines, StateFlow | Persist entries and attachments and refresh the UI |
| Toolchain | JDK 21, Gradle 9.3.1, Android Gradle Plugin 9.1.0, Compose compiler plugin 2.2.10 | Build the Android 16 target with minimum API 31 |

The command models are specific to this notebook. They can misunderstand unfamiliar phrasing. No generative model, API key, subscription or backend is required.

<details>
<summary>Rebuild the command models or spoken prompts (optional)</summary>

The [training script](tools/train_intent.py) generates synthetic English examples with a fixed random seed. Run `python tools/train_intent.py` with NumPy and scikit-learn installed to regenerate [intent.tsv](app/src/main/resources/intent.tsv) and [boundary.tsv](app/src/main/resources/boundary.tsv). Kotlin reads these weights directly. Keep the feature definitions in the training script and parser aligned. Run the command tests after changing either.

Spoken prompts use [Piper and the LJ Speech voice](https://huggingface.co/rhasspy/piper-voices/tree/main/en/en_US/ljspeech/medium). Regeneration is optional. Install `piper-tts==1.3.0` in a virtual environment, place the ONNX file and its matching .onnx.json side by side, then run `python tools/prompts.py path/to/en_US-ljspeech-medium.onnx`.

</details>

## Privacy and storage

The app requests no internet permission. Voice recognition runs offline from first launch. Enabled lock-screen shortcuts let anyone holding the phone add an entry. The capture screen does not display the library or show live transcriptions while locked. Unlock to review entries. Audio stays in memory. A private local SQLite database stores the text. Cloud backup and device transfer are excluded. **Uninstalling or clearing storage erases your notes.**

## Build from source

Clone the project and enter the repository directory.

```sh
git clone https://github.com/Ashish-Karmakar-coding/Sayit.git
cd Sayit
```

Use OpenJDK 21, Android SDK Platform 36.1 and Build Tools 36.0.0. Set `JAVA_HOME` and `ANDROID_HOME` or configure Android Studio. Gradle 9.3.1 is pinned in the wrapper. From the project directory on Windows, run

```powershell
.\gradlew.bat :app:assemblePersonal :app:testDebugUnitTest :app:lintDebug
```

On macOS or Linux, run `sh gradlew :app:assemblePersonal :app:testDebugUnitTest :app:lintDebug`. To build the smaller Edge 50 Neo version, add `-Parm64Only`. The personal APK is at `app/build/outputs/apk/personal/app-personal.apk`. It uses the local Android debug signing key with debugging disabled. Keep the same signing key for updates. Use your own release signing configuration for public distribution.

To install on a connected, authorized device with Android SDK Platform Tools, run

```sh
adb install -r app/build/outputs/apk/personal/app-personal.apk
```

The first build downloads Gradle dependencies, [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.12.39), [Whisper Base English](https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base.en) and Silero VAD on the computer. SHA-256 checksums for the runtime and model files are pinned in [app/build.gradle](app/build.gradle). The assets are cached in `.work/v11` and bundled in the APK. The Android 16 Robolectric tests also fetch their test runtime on the build computer.

## Testing

Run `:app:testDebugUnitTest` and `:app:lintDebug` using the Gradle wrapper above. Run `python -m unittest discover -s tools -p test_phone_updates.py` to test the Windows updater with simulated devices.

[Unit tests](app/src/test/java/org/quicknotes/pocket) exercise parsing, SQLite persistence, shortcut registration and the absence of internet permission. Android 16 Robolectric tests drive the Compose interface and use scripted speech input for capture flows. Screenshots are written to `app/build/reports/screens`. These tests do not simulate actual hardware key routing or microphone quality.

On a phone, test in airplane mode. Try a one-sentence task, a two-step note, silence and cancellation. Repeat with the screen locked and then asleep. Confirm that only saved items appear after unlock and that the Android microphone indicator clears after capture.

## Automatic updates from this Windows PC

This is optional and works with the app already installed. It needs Python 3, Android SDK Platform Tools and a trusted PC. It changes the desktop build process only. There is no background updater on the phone.

1. On the phone, open Settings → About phone and tap **Build number** seven times if Developer options is hidden. Then open Settings → System → Developer options.
2. Choose a connection.
   - **USB** — Enable USB debugging, connect with a data cable, unlock and authorize this PC. Open [Phone updates.cmd](<Phone updates.cmd>) on Windows and choose **2**.
   - **Wi-Fi** — Put both devices on the same trusted network. Enable Wireless debugging and select **Pair device with pairing code**. Open [Phone updates.cmd](<Phone updates.cmd>) and choose **1**. Enter the pairing IP and port together, then the code directly in the local ADB prompt. If asked for a connection address, use the separate IP and port on the main Wireless debugging screen.
3. Check the displayed phone and type **y**. Only connect one physical phone. The enrollment is local to this Windows account and project folder.

Future `:app:assemblePersonal` builds package the APK, run unit tests and lint, and update Quick Notes via [ADB](https://developer.android.com/tools/adb) when the selected phone is connected. The installer uses `install -r` and never uninstalls the app or clears its data. Keep this PC's original signing key. Android may still require confirmation.

If the phone was offline, reconnect and choose **3** in the same menu to install the latest checked build. Choose **4** to reconnect using the current wireless debugging address. Choose **5** to stop automatic updates. To revoke the PC's debugging access separately, forget it under Wireless debugging or revoke USB debugging authorizations. Debugging lets this PC do more than install Quick Notes. Only authorize a PC you trust.

## License

Application code is released under the [Apache License 2.0](LICENSE). See [NOTICE](NOTICE) for third-party components.

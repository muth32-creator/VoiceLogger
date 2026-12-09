# VoiceLogger

An Android app that listens 24 hours a day but **only keeps the parts where someone is speaking**.
Silence and noise (fans, traffic, rain, music, taps, doors…) are thrown away automatically.
Every conversation becomes **one .m4a file** plus a **.txt transcript with the real clock time on every line**.

- Kotlin + Jetpack Compose (Material 3, light & dark theme)
- Voice detection: **Silero VAD v6** (neural network, on the phone; not a volume meter)
- Speech-to-text: **Whisper AI** (OpenAI Whisper via whisper.cpp) running **on the phone**: proper sentences with punctuation,
  English, Tamil and 90+ other languages, optional translation to English. **Vosk** stays available as a light fallback.
  Runs in the background (WorkManager), nothing is uploaded.
- Min Android 8.0 (API 26), targets Android 17 (API 37)

**Install on your phone:** open <https://github.com/muth32-creator/VoiceLogger/releases/download/latest/VoiceLogger.apk>
on the phone, tap the file, then **Install**. Later versions arrive inside the app (Settings › Updates & feedback).

---

## Contents

1. [Install Android Studio](#1-install-android-studio-once)
2. [Open the project](#2-open-the-project)
3. [Prepare your phone](#3-prepare-your-phone)
4. [Build and install](#4-build-and-install)
5. [First start on the phone](#5-first-start-on-the-phone)
6. [Speech-to-text: Whisper AI (and Vosk)](#6-speech-to-text-whisper-ai-and-vosk)
7. [Where your files are](#7-where-your-files-are)
8. [How the recording loop works](#8-how-the-recording-loop-works)
9. [How to test](#9-how-to-test)
10. [Settings explained](#10-settings-explained)
11. [Limitations (please read)](#11-limitations-please-read)
12. [Troubleshooting](#12-troubleshooting)
13. [Every file in the project](#13-every-file-in-the-project)
14. [Credits & licences](#14-credits--licences)

---

## 1. Install Android Studio (once)

1. Download the **latest Android Studio** from <https://developer.android.com/studio> (Windows, Mac or Linux).
2. Install it with all default options. The first start runs a setup wizard: choose **Standard** and let it download the Android SDK.
3. You need a version from **mid-2026 or newer**, because this project uses Android Gradle Plugin 9.2 and Android 17 (API 37).
   If you already have Android Studio, use **Help › Check for Updates** first.

## 2. Open the project

1. Unzip `VoiceLogger.zip` to a simple place, for example `C:\Projects\VoiceLogger` (avoid OneDrive/Google Drive folders).
2. In Android Studio: **File › Open…** and pick the `VoiceLogger` folder (the one that contains `settings.gradle.kts`). Click **Trust Project**.
3. Wait for **Gradle sync** to finish (bottom status bar). The first time it downloads Gradle 9.4.1 and the libraries (about 1 GB), so you need internet. This can take 5–15 minutes.
4. If you see *"Failed to find target with hash string 'android-37'"* or a blue **Install missing platform** link: click it.
   Or open **Tools › SDK Manager › SDK Platforms**, tick **Android 17 (API 37)**, and click **Apply**.

> You don't need to download the voice-detection model: `silero_vad.onnx` is already included in `app/src/main/assets/`.

## 3. Prepare your phone

1. **Turn on Developer options:** *Settings › About phone* → tap **Build number** 7 times.
   - Samsung: *About phone › Software information › Build number*
   - Xiaomi/Redmi/POCO: *About phone › OS version* (tap 7 times)
2. **Turn on USB debugging:** *Settings › System › Developer options › USB debugging*.
   - Xiaomi: also turn on **Install via USB** and **USB debugging (Security settings)**.
3. Connect the phone with a USB data cable. On the phone, tap **Allow** on "Allow USB debugging?".

*(No cable? On Android 11+ use **Developer options › Wireless debugging**, then in Android Studio: **Device Manager › Pair devices using Wi-Fi**.)*

## 4. Build and install

1. At the top of Android Studio, pick your phone in the device list.
2. Click the green **▶ Run** button (or Shift+F10).
3. The first build takes a few minutes. Then VoiceLogger opens on the phone automatically.

**Alternative (APK file):** *Build › Build App Bundle(s) / APK(s) › Build APK(s)*, click **locate**, and copy
`app/build/outputs/apk/debug/app-debug.apk` to the phone. Open it there and allow "Install unknown apps".

## 5. First start on the phone

1. Tap the big **START** button and allow **Microphone** and **Notifications** (and **Files/Storage** on Android 8–10).
2. A dialog explains *"Keep listening with the screen off"* → tap **Allow**, then **Allow** again on Android's own dialog.
   **Why:** to save battery, Android freezes background apps when the screen is off. Turning off battery optimisation for
   VoiceLogger is what lets it listen all day. It still only *saves* audio when someone speaks.
3. Go to **Settings › Speech-to-text**, pick a language and tap **Download** (see section 6).
4. **If you have a Xiaomi, Redmi, POCO, Oppo, Realme, Vivo, iQOO, OnePlus or Samsung phone**, these phone makers add extra
   "app killers". Open **Settings › 24-hour running › Xiaomi, Oppo, Vivo…?** in the app (it opens
   <https://dontkillmyapp.com>) and follow the steps for your phone. Typical ones:
   - Xiaomi: *App info › Autostart: ON* and *Battery saver: No restrictions*
   - Oppo / Realme / Vivo: *Allow background activity* and *Allow auto-launch*
   - Samsung: *Battery › Background usage limits › Never sleeping apps* → add VoiceLogger
   - All phones: open Recent apps, long-press VoiceLogger → **Lock**

While listening you'll see a permanent notification and (Android 12+) a green microphone dot. That is normal and required by Android.

## 6. Speech-to-text: Whisper AI (and Vosk)

Every saved recording is turned into text **on the phone** (no internet, no account, free). Choose the engine in
**Settings › Speech-to-text (AI, offline)**.

### Whisper AI (default, recommended)

OpenAI's Whisper speech-recognition AI, running on the phone through [whisper.cpp](https://github.com/ggml-org/whisper.cpp).
It writes real sentences with punctuation and capital letters, understands English (all accents), **Tamil**, Hindi and
90+ other languages, and can **translate** everything into English.

1. **Settings › Speech-to-text** → *Whisper AI* → pick a model → **Download** (once, Wi-Fi recommended):

| Model | Download | Good for |
|---|---|---|
| Base | 60 MB | Fastest. Good English; Tamil is weak |
| **Small** (recommended) | 190 MB | Much more accurate; Tamil usable |
| Large-v3 Turbo | 574 MB | Best quality and best for Tamil, but slow; needs a fast phone with 6 GB+ RAM. Can't translate |

2. **Spoken language:** *Auto-detect* (works when people switch languages), *English* or *Tamil* (pick one if detection
   guesses wrong).
3. **Translate to English:** Tamil (or any language) speech is written as English text. Use Base or Small for this.
4. **Only while charging:** transcribe only on the charger. Whisper works the processor hard, so this saves battery.

How it works: the voice detector (Silero) first cuts out only the parts with speech, packs them into pieces of up to
28 seconds, and Whisper writes them down. Every line still gets the real clock time it was spoken. Long recordings
continue where they stopped if Android pauses the job. Whisper runs in its own process, so even if the phone runs
short of memory during transcription, the recorder keeps listening.

**Phones:** Whisper needs a 64-bit phone from about 2018 or newer (processor with the ARMv8.2 "dot product" feature:
Snapdragon 845+, most Dimensity/Helio G-series, Exynos 9820+, Tensor, Kirin 980+…). On older phones the option is greyed
out and the app uses Vosk.

**Speed (rough):** with Small, a minute of speech takes about 20–60 s on a mid-range phone; Base is about 3× faster,
Turbo several times slower. Only the speech is processed, so a quiet day transcribes quickly.

**Redo old recordings:** open a recording › **⋮ › Transcribe again** uses the current settings (e.g. after switching to
Whisper, choosing Tamil or turning translation on).

### Vosk (small & fast fallback)

Very light (about 40 MB), English only, no punctuation. Choose *Vosk* in Settings, pick a language, then:

- **Download** inside the app:

| Language in the app | Model file | Size |
|---|---|---|
| English (India) — *recommended for Indian accents* | `vosk-model-small-en-in-0.4.zip` | 36 MB |
| English (US) | `vosk-model-small-en-us-0.15.zip` | 40 MB |

- or **Import .zip:** download the zip from <https://alphacephei.com/vosk/models> in the phone's browser (don't unzip it),
  then **Import .zip** and pick it in *Downloads*.
- or build it into the app: unzip `vosk-model-small-en-us-0.15.zip` on your PC, rename the folder to `en-us` (or `en-in`)
  and put it so that `app/src/main/assets/models/en-us/am/final.mdl` exists. The app unpacks it on first start.

When a model finishes downloading, every recording that was waiting is transcribed automatically.

## 7. Where your files are

```
Internal storage/
└── Documents/
    └── VoiceLogger/
        └── 2026-12-09/
            ├── 2026-12-09_07-39-15.m4a      ← one conversation (AAC, ~14 MB per hour)
            ├── 2026-12-09_07-39-15.txt      ← its transcript
            ├── 2026-12-09_11-02-48.m4a
            ├── 2026-12-09_11-02-48.txt
            └── 2026-12-09_log.txt           ← daily log of all sessions
```

Files are grouped in one folder per day, so 24-hour recording stays tidy. The file name is the real time the voice **started**.

**Transcript (.txt):**
```
Recording started: 09-Dec-2026 07:39:15
Recording ended:   09-Dec-2026 07:52:40
Duration: 13 min 25 s
----
[07:39:15] Good morning did you see the message
[07:39:22] Yes i'll call him after breakfast
[07:41:05] Okay then we leave at nine
```
Every line starts with the **real clock time** those words were spoken. The audio file starts 2 seconds before "Recording started"
(this is the pre-roll that protects the first word).

**Daily log (2026-12-09_log.txt):**
```
VoiceLogger daily log - 09-Dec-2026

Start      End        Duration          File
--------   --------   ---------------   ------------------------------
07:39:15   07:52:40   13 min 25 s       2026-12-09_07-39-15.m4a
11:02:48   11:05:10   2 min 22 s        2026-12-09_11-02-48.m4a
```

**Copy to a PC:** connect the USB cable, choose **File transfer** on the phone, and open *Internal storage › Documents › VoiceLogger*.

## 8. How the recording loop works

The loop lives in `recorder/VoiceSessionEngine.kt`, written as the state machine you asked for:

```
 LISTENING ──(speech ≥ 300 ms)──▶ VOICE_DETECTED ──▶ RECORDING_SESSION
     ▲   │                                                  │
     │   └─ chunk ended, no voice → delete it,              │ 30 s with no voice
     │      start the next 30 s chunk                       ▼
     └─────────────────────────────────────────────────── SAVING
```

1. **LISTENING.** The microphone (AudioRecord, 16 kHz mono 16-bit) is read in 32 ms frames. Each frame goes through Silero VAD.
   Audio is counted in 30-second chunks. If a chunk ends with no voice, it is deleted and the next chunk starts.
2. **VOICE_DETECTED.** Speech must last **≥ 300 ms in a row** (Settings) to count, so clicks and bumps are ignored.
   A new session opens and the **2 seconds before** the speech are copied in (pre-roll), so the first word is never lost.
3. **RECORDING_SESSION.** Every frame is appended. The kept audio is written as 30-second chunk files in the app's private cache
   folder. Each time speech is heard, the silence timer restarts at zero, so pauses shorter than 30 s stay inside the same file,
   however long the conversation is.
4. **SAVING.** After a **full 30 s with no voice**, the silent tail is cut to **2 s after the last word**. All chunks are joined
   into one .m4a, the .txt and daily-log line are written, and transcription is queued. This happens on a separate thread,
   so the loop goes straight back to LISTENING and the microphone never stops.

Extra safety:
- **Silent chunks only live in memory.** They are never written to storage, so the phone's flash memory isn't worn down by
  ~2.7 GB a day of pointless writes. Kept audio goes into the cache folder as you specified.
- **Crash recovery.** If Android kills the app mid-conversation, the chunk files are still in the cache. They are saved
  automatically the next time you press Start.
- **Phone calls.** During any call (including WhatsApp/Meet), the current conversation is saved, the microphone is released, and
  listening resumes by itself after the call. No phone permission is needed.

## 9. How to test

Keep the app open on the **Home** tab while testing. It shows the live speech meter, the loop diagram, the chunk timer and the
silence countdown.

**Test 1: 2 minutes of silence or fan noise → no file**
1. Press START and put the phone near a fan or TV *without speech* (or just a quiet room) for 2 minutes. Don't talk.
2. Expected: the speech meter stays low (below the line), "Silent chunks discarded" goes up by 1 every 30 s, and
   **no new item** appears in the Recordings tab.

**Test 2: talk, 10 s pause, talk, 30 s silence → ONE file**
1. Say a few sentences. Status: *Voice detected*.
2. Stay silent for 10 s (status: *Recording*, the silence bar fills up to ~10 s, then resets when you talk).
3. Talk again, then stay silent for 30 s+.
4. Expected: **one** recording. Its .txt shows lines with clock times ~10+ s apart, and the audio contains both parts plus the pause.

**Test 3: talk, 40 s pause, talk → TWO files**
1. Talk, then stay silent. After 30 s of silence the first file is saved (it appears in Recordings while you are still quiet).
2. At 40 s, talk again, then stop.
3. Expected: **two** separate recordings.

Tip: to test faster, temporarily set **Settings › Chunk / silence length** to 10 s (then use 5 s and 15 s pauses).

**Automatic tests on your PC:** in Android Studio, right-click `app/src/test/java` › **Run 'Tests in java'**.
- `VoiceSessionEngineTest` checks all three cases plus the 2 s pre-roll, ignored clicks and the Stop button.
- `SpeechBatcherTest` checks how speech is cut out and packed for Whisper, and that every line keeps its real time.
- `ResamplerTest` checks the conversion of any recording to 16 kHz for the AI.
- `WhisperSelfTest` runs the real Whisper AI on a real voice recording. It runs automatically on GitHub before every new
  APK is published (GitHub builds the engine for a PC and downloads a model); on your PC it is skipped.

**More things to try:** start a phone call (status: *Paused for a call*), press Stop during a conversation (it is saved),
restart the phone with "Resume after phone restart" ON. To see the low-storage warning, turn **auto-delete OFF first**, then set
the limit higher than your free space.

## 10. Settings explained

| Setting | Default | What it does |
|---|---|---|
| Chunk / silence length | 30 s | Chunk length while listening, and how much silence ends a conversation |
| Sensitivity | 50 (Balanced) | Maps to the Silero threshold: 0 → 0.80 (strict) … 50 → 0.50 … 100 → 0.20 (sensitive) |
| Minimum speech length | 300 ms | Speech shorter than this is ignored (clicks, taps, bangs) |
| Speech-to-text engine | Whisper AI | Whisper AI (accurate, punctuation, Tamil, translation) or Vosk (light, English only) |
| Whisper model | Small | Base (fast) / Small (recommended) / Large-v3 Turbo (best, slow) |
| Spoken language | Auto-detect | Auto-detect, English or Tamil |
| Translate to English | OFF | Writes any language as English text |
| Only while charging | OFF | Transcribe only on the charger (saves battery) |
| Vosk language | English (US) | Choose English (India) for Indian accents |
| Keep at least this much free | 500 MB | Below this, you get a warning |
| Auto-delete oldest recordings | ON | Deletes the oldest recordings until enough space is free (never the newest) |
| Resume after phone restart | OFF | After a reboot, shows a notification; one tap resumes listening |

## Phone calls

Android has blocked ordinary apps from recording call audio since Android 10, so VoiceLogger uses the recordings
your phone's own Phone app makes (Settings › Phone calls › **Add calls recorded by your Phone app**):

Turn on call recording in your phone's dialer (Samsung, Xiaomi/Redmi/POCO, OnePlus, Realme, Oppo, Vivo/iQOO and others
have it). Then switch the option on and allow "Music and audio". VoiceLogger copies each new call recording into
`Documents/VoiceLogger/<day>/` as `2026-12-09_07-39-15_call.m4a` (real start time), writes the transcript and the daily-log
line, and shows it with a 📞 label. It checks 15 s after every call and whenever you open the app. *(Google's own Phone app
keeps its recordings private, so they can't be added.)*

Note: an accessibility-based "record with the microphone" mode is deliberately **not** included. In India, Google Play
Protect blocks sideloaded apps that request Accessibility, so it would stop the app from installing and updating.

Recording a call without telling the other person can be illegal where you live.

## Updates & feedback

- **Updates:** every change to the code on GitHub builds a new APK automatically. The app checks every 6 hours
  (or tap **Settings › Updates & feedback › Check for updates**), shows "Update available" on Home, downloads it and opens
  Android's installer. The first time, allow "Install unknown apps" for VoiceLogger. Recordings and settings are kept.
- **Problems and ideas:** **Report problem** / **Suggest idea** open a GitHub form already filled in with your phone and app version.
  Submit it, then ask Claude "check my VoiceLogger issues"; the fix comes back as an update.

## 11. Limitations (please read)

- **TV, radio and videos contain real human speech**, so VoiceLogger will record them. No voice detector can tell a person in the
  room from a person on TV. Instrumental music, fans, traffic, rain, taps and doors are ignored. Singing can sometimes trigger it.
- **After a reboot on Android 11+**, you have to tap once. Android doesn't allow any app to switch the microphone on by itself
  after a restart (privacy rule), so the app shows a "Tap to resume listening" notification.
- **Battery:** keeping the microphone and the detector running all day uses noticeably more battery. For true 24-hour use,
  keep the phone on a charger.
- **Transcripts** are best for clear speech close to the phone. Whisper (Small) is much better than Vosk, but distant,
  overlapping or very noisy voices still cause mistakes, and Tamil is clearly weaker than English (Large-v3 Turbo helps).
  Transcription runs after saving, in the background, and uses a lot of processor power: on battery it warms the phone.
  Turn on **Only while charging** if that bothers you.
- **Privacy & law:** recording people without their knowledge can be illegal where you live. Tell the people around you.
  Nothing is uploaded: detection and transcription both run on the phone (internet is only used once to download the model).

## 12. Troubleshooting

| Problem | Fix |
|---|---|
| *Plugin 'com.android.application' version '9.2.1' was not found* | Check internet/proxy, then **File › Sync Project with Gradle Files** |
| *The project is using an incompatible version of the Android Gradle plugin* | Update Android Studio (**Help › Check for Updates**) |
| *Failed to find target 'android-37'* | **Tools › SDK Manager** › tick Android 17 (API 37) › Apply |
| Phone not shown in the device list | Use a data cable (not charge-only), accept the USB-debugging prompt, try another USB port |
| *INSTALL_FAILED_USER_RESTRICTED* (Xiaomi) | Developer options › turn on **Install via USB** |
| Listening stops after some time with the screen off | Battery optimisation OFF + phone-maker steps in section 5 |
| Model download fails | Check the internet and tap **Download** again: it continues where it stopped. For Vosk you can also **Import .zip** |
| Whisper AI is greyed out | The phone's processor is too old for Whisper (section 6). Use Vosk |
| Transcripts take very long | Choose the Base model, turn off Turbo, or leave the phone on the charger |
| Tamil comes out wrong or in English | Set **Spoken language: Tamil** (not Auto-detect), turn off Translate, try Large-v3 Turbo, then **Transcribe again** |
| Transcript says "No words were recognised" | Speak closer or raise Sensitivity; with Vosk try **English (India)** |
| "The microphone is not available" | Another app (call, recorder, camera) is using it. Close it and press Start again |

To see the app's internal messages: **View › Tool Windows › Logcat**, filter by `VoiceLogger` or `RecorderService`.

## 13. Every file in the project

```
VoiceLogger/
├── settings.gradle.kts            Project name + where to download libraries
├── build.gradle.kts               Plugin versions (Android Gradle Plugin 9.2.1, Compose compiler 2.2.10)
├── gradle.properties              Gradle memory and AndroidX switches
├── gradlew, gradlew.bat           Gradle launcher (command-line builds)
├── gradle/wrapper/                Gradle 9.4.1 download settings
└── app/
    ├── build.gradle.kts           SDK/NDK versions, C++ build, ALL dependencies (Compose, WorkManager, ONNX Runtime, Vosk)
    ├── proguard-rules.pro         Keep-rules if you enable code shrinking
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml        Permissions, foreground service (microphone), boot receiver, file sharing
        │   ├── assets/
        │   │   ├── silero_vad.onnx        The voice-detection neural network (2 MB, included)
        │   │   └── models/README.txt      How to bundle a speech model (optional)
        │   ├── res/                       App name, theme, app icon, notification icon, share paths
        │   └── java/com/voicelogger/app/
        │       ├── MainActivity.kt        Hosts the UI
        │       ├── VoiceLoggerApp.kt      App start-up (notification channels, index)
        │       ├── audio/
        │       │   ├── AudioConfig.kt     16 kHz / 32 ms frames / 2 s pre- & post-roll constants
        │       │   ├── SileroVad.kt       Runs Silero VAD on ONNX Runtime → speech probability per frame
        │       │   ├── SpeechGate.kt      "≥ 300 ms of speech in a row" rule (+ hysteresis)
        │       │   ├── PcmRingBuffer.kt   Remembers the last seconds of audio (pre-roll)
        │       │   ├── AacEncoder.kt      PCM → .m4a (Android MediaCodec + MediaMuxer)
        │       │   ├── AudioDecoder.kt    .m4a → PCM (for transcription)
        │       │   └── Resampler.kt       Any sample rate → 16 kHz for the AI
        │       ├── recorder/
        │       │   ├── VoiceSessionEngine.kt   ★ The state machine (LISTENING → … → SAVING)
        │       │   ├── SessionChunkWriter.kt   Writes kept audio as 30 s chunk files in the cache
        │       │   ├── PendingSession.kt       A finished/crashed session waiting to be joined
        │       │   ├── SessionSaver.kt         Joins chunks → .m4a, writes .txt + daily log, queues transcription
        │       │   ├── RecorderService.kt      Foreground service: microphone loop, wake lock, call pause
        │       │   ├── CallMonitor.kt          Detects phone/VoIP calls
        │       │   └── RecorderStatus.kt       Live status shared with the screens
        │       ├── storage/
        │       │   ├── StoragePaths.kt         Documents/VoiceLogger/<day>/ folders
        │       │   ├── SessionRecord.kt        One saved recording (times, status, transcript lines)
        │       │   ├── SessionIndex.kt         The list of recordings (JSON files, live StateFlow)
        │       │   ├── TextFiles.kt            The .txt transcript and the daily log
        │       │   └── StorageGuard.kt         Low-storage warning + auto-delete oldest
        │       ├── transcription/
        │       │   ├── Transcribers.kt         Which engine/model/language a recording uses
        │       │   ├── WhisperModels.kt        Whisper model list, resumable download, "can this phone run it?"
        │       │   ├── WhisperLib.kt           Kotlin side of the C++ bridge to whisper.cpp
        │       │   ├── WhisperPipeline.kt      Speech parts → Whisper → lines with real times (plain Kotlin)
        │       │   ├── SpeechBatcher.kt        Packs only the speech into ≤ 28 s pieces, remembers where it came from
        │       │   ├── WhisperTranscriber.kt   Decodes the .m4a, runs Silero + the pipeline
        │       │   ├── WhisperService.kt       Runs Whisper in its own process (":stt")
        │       │   ├── WhisperClient.kt        Lets the background job talk to that process
        │       │   ├── SpeechModels.kt         Vosk model list, download, import .zip, bundled assets
        │       │   ├── VoskTranscriber.kt      Vosk speech-to-text with word times
        │       │   ├── LineGrouper.kt          Words → timed lines
        │       │   └── TranscriptionWorker.kt  WorkManager job (resumes after interruptions)
        │       ├── boot/BootReceiver.kt        After reboot: restart (Android 8–10) or "tap to resume" (11+)
        │       ├── core/                       Settings storage, notifications, date/size formatting
        │       └── ui/
        │           ├── AppRoot.kt              Tabs, permissions, navigation
        │           ├── SystemActions.kt        Battery-optimisation dialog, share, app settings
        │           ├── home/HomeScreen.kt      Start/Stop orb, live meters, loop diagram, today's stats
        │           ├── recordings/             List (search, day groups), player + tap-to-seek transcript
        │           ├── settings/SettingsScreen.kt
        │           ├── components/Components.kt Shared cards, meters, pills
        │           └── theme/                  Colours and fonts
        ├── main/cpp/
        │   ├── CMakeLists.txt          Downloads whisper.cpp v1.9.6 and builds it (64-bit ARM, optimised)
        │   └── whisper_jni.cpp         C++ bridge between Kotlin and whisper.cpp
        └── test/java/com/voicelogger/app/   Tests: the loop, the speech batcher, the resampler, Whisper on real speech
```

**Libraries used** (from `app/build.gradle.kts`):

| Library | Version | Purpose |
|---|---|---|
| Compose BOM | 2026.04.01 | UI toolkit (Material 3) |
| material-icons-extended | 1.7.8 | Icons |
| core-ktx / activity-compose / lifecycle-runtime-compose | 1.16.0 / 1.10.1 / 2.8.7 | AndroidX basics |
| work-runtime-ktx | 2.10.1 | Background transcription |
| onnxruntime-android | 1.22.0 | Runs Silero VAD |
| vosk-android + jna | 0.3.75 + 5.18.1 | Offline speech-to-text (light fallback) |
| whisper.cpp (built from source, NDK r28c) | 1.9.6 | Whisper AI speech-to-text |

## 14. Credits & licences

- **Silero VAD** — <https://github.com/snakers4/silero-vad> — MIT licence (model file included as `assets/silero_vad.onnx`)
- **Vosk** — <https://alphacephei.com/vosk> — Apache 2.0 (models: Apache 2.0)
- **whisper.cpp** — <https://github.com/ggml-org/whisper.cpp> — MIT licence
- **OpenAI Whisper** models — <https://github.com/openai/whisper> — MIT licence (downloaded from the whisper.cpp page on Hugging Face)
- **ONNX Runtime** — MIT licence
- **JNA** — Apache 2.0 / LGPL 2.1

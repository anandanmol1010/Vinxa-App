# Vinxa

**The meeting fits in your pocket.**

Native Android meeting assistant built for Escape Velocity 2.0, Track 04 (Vinxa App). A sales lead leaving a customer meeting records the conversation with consent, watches a live transcript, and gets a summary, decisions and action items to share before reaching the car.

> **Status: in development (Phase 1 MVP).** The table below reflects what actually works today. Nothing is marked done until it has been tested.

## Feature status

| Feature | Status |
|---|---|
| Installable Android app (Kotlin, Compose, Material 3) | In progress |
| Participant consent and microphone permission | Not started |
| Recording with indicator, timer, level meter, pause/resume | Not started |
| Live transcript (Gnani AI Prisma v3.0 Realtime) | Not started |
| Speaker labels and timestamps (Gnani Batch, after Stop) | Not started |
| English, Hindi and Hinglish | Not started |
| AI summary, decisions and action items (Gemini) | Not started |
| Local storage, meeting history, playback | Not started |
| Keyword search | Not started |
| PDF export and text sharing | Not started |
| Permanent deletion of local meeting data | Not started |
| **Next milestone:** online Google Meet meetings via a Recall.ai "Vinxa AI Notetaker" bot (transcript after the meeting) | Planned, starts after the MVP review |

## How it works

1. The user confirms that everyone in the room has agreed to be recorded, then grants microphone access.
2. The phone records 16 kHz audio to a private file and streams it to **Gnani AI Prisma v3.0** Realtime. Each utterance appears in the live transcript shortly after the speaker pauses. Gnani's live API does not send partial words or speaker labels, so the screen shows when speech is being heard and transcribed instead.
3. After Stop, the saved recording is transcribed again by Gnani's Batch API with speaker diarization. That transcript, with Speaker 1/2 labels and timestamps, replaces the live one. If this step fails, the live transcript is kept and speakers are shown as unavailable.
4. **Gemini** turns the transcript into a summary, decisions and action items. Owners and deadlines appear only when they were actually said.
5. Meetings are stored on the phone (Room database and app-private files), searchable, playable, shareable as PDF or text through the Android share sheet, and permanently deletable.

**Online meetings (next milestone).** Paste a Google Meet link and Vinxa sends a visible Recall.ai bot named "Vinxa AI Notetaker". A participant admits it, it posts a recording notice in chat, and it leaves when you tap Stop. Afterwards the app downloads the recording, transcribes it with the same Gnani pipeline, labels speakers with their Google Meet names and writes notes. Recall.ai only delivers live transcripts to a public server, and this app has no backend, so online meetings get their transcript after the meeting, not live.

Architecture diagram: [docs/submission/](docs/submission/) (added when the build matches it).

## Tech stack

Kotlin · Jetpack Compose · Material 3 · MVVM · Hilt · Coroutines/StateFlow · Room · AudioRecord · OkHttp (WebSocket + HTTPS) · Media3 · PdfDocument · FileProvider. Gradle 8.13, AGP 8.13.1, Kotlin 2.2.20, compileSdk 36, minSdk 26. No backend server.

## Build and run

Requirements: Android SDK (platform 36), JDK 17 or newer, an Android 8.0+ phone or emulator with a microphone, internet access.

```bash
# Windows
gradlew.bat assembleDebug
# macOS / Linux
./gradlew assembleDebug

adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### API keys

The app needs a Gnani AI key with Speech-to-Text access (`GNANI_API_KEY`) and a Gemini API key (`GEMINI_API_KEY`). Online meetings will also need a Recall.ai key and region (`RECALL_API_KEY`, `RECALL_REGION`); Recall keys never expire and can access the whole workspace, so use a dedicated workspace and disable the key after testing. No key is included in this repository or in the APK. Enter your own keys in the app's Settings screen; they are stored only on your device and excluded from backups. For automated live-provider tests, set the same names as environment variables; without them those tests are skipped.

This prototype calls the providers directly from the phone with the owner's own key. A public release would need a server-side relay so keys never ship in the app.

## Tests

```bash
gradlew.bat testDebugUnitTest      # JVM tests (fakes; live provider tests run only when keys are set)
gradlew.bat lintDebug
gradlew.bat connectedDebugAndroidTest   # emulator or device attached
```

## Privacy

See the [privacy and consent note](docs/submission/PRIVACY_AND_CONSENT.md). In short: no recording without explicit consent; audio goes to Gnani AI and transcript text to Gemini only during online processing; everything is saved on the phone; nothing is shared unless the user chooses to; delete removes the app's copies.

## Submission documents

- [One-page PRD](docs/submission/PRD.md)
- [Privacy and consent note](docs/submission/PRIVACY_AND_CONSENT.md)
- Architecture diagram and demo video: pending

## Attribution

Built with Kiro (AI coding assistant) under the owner's supervision. Speech-to-text by Gnani AI (sponsored credits), notes by Google Gemini. Open-source libraries are listed in `gradle/libs.versions.toml` (Apache-2.0). This is an event prototype, not an official Vinxa release. Project licence: to be chosen by the owner.

# Vinxa App — one-page product requirements document

**Escape Velocity 2.0 | Track 04: Mobile app | Draft for mentor review | 4 Dec 2026**

**Problem & persona.** A sales lead leaving an in-person customer meeting needs accurate decisions and commitments immediately. Manual notes miss details, and opening a laptop to prepare a recap wastes time. The job: capture the conversation on a phone and send useful notes before leaving the room.

**Product promise.** The meeting fits in your pocket. An installable native Android app captures consented phone-microphone audio, displays a streaming speaker-labeled transcript, then generates and shares structured notes. No separate account or laptop.

**Must ship.** (1) Working Android installation on real phone. (2) Microphone capture with explicit consent and visible recording state, pause/resume. (3) Live Hindi/English/Hinglish transcript with timestamps; speaker labels on the saved transcript after Stop. (4) Automatic summary, decisions, action items with owners/deadlines when stated. (5) Local saved sessions and keyword search. (6) PDF and text sharing via Android share sheet. (7) Permanent deletion of app-managed recording, transcript and derived data. Recording survives temporary network failure locally; unavailable transcription is clearly marked, not fabricated.

**User flow.** Start meeting → consent → live recording/transcript → stop → AI notes → review/share → saved library/search or delete.

**Next milestone (after MVP review).** Online Google Meet support: the user pastes a Meet link, a visible Recall.ai bot "Vinxa AI Notetaker" joins after a participant admits it, and after the meeting the same pipeline produces a transcript with participant names, notes, search and sharing. Live transcription for online meetings needs a backend relay and awaits approval.

**Non-goals.** No web/desktop/hardware variant, system/call recording, meeting bots, account/backend/CRM platform, per-recipient notes or cross-meeting AI memory. Online first; fully local mode only after verified MVP and device compatibility. Other selected enhancements are conditional, not submission promises.

**Success measures.** Demonstrate live speech from two consenting speakers, timestamps/speaker labels and usable notes on a phone. Internal targets: utterance end → text on screen p50 ≤1.5s/p95 ≤3s on tested connection; stop-to-notes target set after measuring Gnani Batch turnaround (not an official mobile SLA). Measure actual latency and transcription errors across English, Hindi and Hinglish. Verify PDF opens, search finds saved notes, and delete removes app copies. No invented task owner/date, no hidden recording, no auto-send.

**Architecture & trade-off.** Kotlin/Compose + Room/private files. Speech-to-text by Gnani AI Prisma v3.0 (sponsored credits): Realtime WebSocket for the live transcript, then a Batch job with speaker diarization on the saved recording after Stop, because Gnani's live API returns final text per utterance without partial words or speaker labels. Notes by Gemini structured output. Online inference reduces phone compute but sends data externally. No custom backend for the private prototype with the owner's disposable keys; production distribution requires a server-side relay. Later local mode (multilingual Whisper on device) must pass an airplane-mode capture-to-notes test. Prioritize complete working product over optional features.

**Showcase.** Record live conversation on phone, show live transcript, stop and open newly shared notes. Real measurements and privacy explained. Working product, diagram, demo video, public runnable repo, privacy note submitted after verification.

**Mentor approval:** Pending. **Product lead/team:** Pending organizer confirmation. **Approved scope changes:** record in CONTEXT/PROGRESS. Keep this brief one page when formatted for submission.

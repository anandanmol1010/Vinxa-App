package com.anmol.vinxa.core.model

/** Lifecycle of a saved meeting. Stored as text in Room; never reorder by ordinal. */
enum class MeetingState {
    /** Microphone capture is (or was, if the app died) in progress. */
    RECORDING,
    /** Capture ended; transcript tail and notes are being produced. */
    PROCESSING,
    /** Capture ended normally. Notes may still be missing or failed; see [NotesStatus]. */
    COMPLETE,
    /** The app stopped while recording (process death). Saved audio and final segments remain. */
    INTERRUPTED,
    /** A delete started but file cleanup did not finish; the meeting is hidden from search and can be retried. */
    DELETE_FAILED,
}

enum class TranscriptStatus {
    /** Live transcription covered the whole recording as far as the app can tell. */
    COMPLETE,
    /** Some audio was not transcribed (connection failure, backlog, finalize timeout). */
    INCOMPLETE,
    /** No transcription happened at all. */
    UNAVAILABLE,
}

enum class NotesStatus { NOT_STARTED, GENERATING, READY, FAILED, NO_TRANSCRIPT }

/** In-person meetings use the phone microphone; ONLINE is reserved for Milestone R1 (Recall.ai). */
enum class MeetingSource { IN_PERSON, ONLINE }

/** Which pass produced the saved transcript (API_CONTRACT §2). */
enum class TranscriptSource { LIVE, BATCH }

enum class SpeakerLabelStatus { PENDING, AVAILABLE, FAILED, UNAVAILABLE }

enum class DecisionStatus { CONFIRMED, PROPOSED, UNRESOLVED }

data class TranscriptSegment(
    val id: String,
    val ordinal: Int,
    /** Zero-based speaker index from diarization; null when unavailable (live pass or failed labelling). */
    val speaker: Int?,
    /** Participant display name (online meetings, R1); preferred over [speaker] when present. */
    val speakerName: String?,
    /** Milliseconds from the start of recorded audio (paused time excluded), matching playback position. */
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class Decision(
    val id: String,
    val statement: String,
    val status: DecisionStatus,
    val sourceSegmentIds: List<String>,
)

data class ActionItem(
    val id: String,
    val task: String,
    val owner: String?,
    /** Deadline wording exactly as spoken ("Friday tak"), or null when none was stated. */
    val deadlineRaw: String?,
    /** ISO date only when the transcript makes it unambiguous. */
    val dueDate: String?,
    val dueTime: String?,
    val sourceSegmentIds: List<String>,
)

data class MeetingNotes(
    val summary: String,
    val decisions: List<Decision>,
    val actionItems: List<ActionItem>,
    val provider: String,
    val model: String,
    val generatedAtUtcMs: Long,
    val basedOnIncompleteTranscript: Boolean,
)

data class TranscriptGap(val startMs: Long, val endMs: Long?, val reason: String)

fun speakerLabel(speaker: Int?, name: String? = null): String = when {
    !name.isNullOrBlank() -> name
    speaker == null -> "Unknown speaker"
    else -> "Speaker ${speaker + 1}"
}

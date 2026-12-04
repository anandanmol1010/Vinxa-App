package com.anmol.vinxa.core.transcription

import com.anmol.vinxa.core.audio.bytesToMs

/** A finished live utterance placed on the session audio timeline. Offsets are approximate (API_CONTRACT §2.3). */
data class LiveSegment(
    val providerSegmentId: String,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val languageCode: String?,
)

enum class LiveActivity { IDLE, LISTENING, TRANSCRIBING }

/**
 * Converts events of one Gnani stream into session-timeline segments.
 * - [streamBaseMs] is the session audio time of the stream's first sent frame.
 * - `speech_start` records the sent-audio offset so the following transcript gets a start time.
 * - Duplicate `segment_id`s and non-increasing `segment_index` values are dropped.
 * - Blank transcripts are dropped (silence or noise produced no words).
 */
class LiveTranscriptAssembler(private val sampleRate: Int) {
    private val seenIds = HashSet<String>()
    private var lastIndex = 0
    private val startByUtterance = HashMap<String, Long>()
    private var lastSpeechStartMs: Long? = null

    var activity: LiveActivity = LiveActivity.IDLE
        private set
    var droppedDuplicates: Int = 0
        private set

    /** Call when a new stream begins (resume or rotation). Segment IDs stay unique across streams. */
    fun newStream() {
        lastIndex = 0
        startByUtterance.clear()
        lastSpeechStartMs = null
        activity = LiveActivity.IDLE
    }

    fun onEvent(event: LiveEvent, streamBaseMs: Long, sentBytes: Long): LiveSegment? {
        val nowMs = streamBaseMs + bytesToMs(sentBytes, sampleRate)
        when (event) {
            is LiveEvent.SpeechStarted -> {
                activity = LiveActivity.LISTENING
                lastSpeechStartMs = nowMs
                event.utteranceId?.let { startByUtterance[it] = nowMs }
            }
            LiveEvent.Processing -> activity = LiveActivity.TRANSCRIBING
            is LiveEvent.Final -> {
                activity = LiveActivity.IDLE
                if (!seenIds.add(event.segmentId)) { droppedDuplicates++; return null }
                val index = event.segmentIndex
                if (index != null) {
                    if (index <= lastIndex) { droppedDuplicates++; return null }
                    lastIndex = index
                }
                if (event.text.isBlank()) return null
                val start = event.utteranceId?.let { startByUtterance.remove(it) }
                    ?: lastSpeechStartMs
                    ?: (nowMs - event.audioDurationMs).coerceAtLeast(streamBaseMs)
                lastSpeechStartMs = null
                val end = start + event.audioDurationMs.coerceAtLeast(0)
                return LiveSegment(event.segmentId, start, end, event.text, event.languageCode)
            }
            is LiveEvent.Failed, LiveEvent.Closed -> activity = LiveActivity.IDLE
            else -> Unit
        }
        return null
    }
}

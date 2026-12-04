package com.anmol.vinxa.core.session

import android.util.Log
import com.anmol.vinxa.core.database.ActionItemEntity
import com.anmol.vinxa.core.database.DecisionEntity
import com.anmol.vinxa.core.database.MeetingDao
import com.anmol.vinxa.core.database.NotesEntity
import com.anmol.vinxa.core.database.TranscriptSegmentEntity
import com.anmol.vinxa.core.intelligence.DEFAULT_GEMINI_MODEL
import com.anmol.vinxa.core.intelligence.NOTES_SCHEMA_VERSION
import com.anmol.vinxa.core.intelligence.NotesInput
import com.anmol.vinxa.core.intelligence.NotesInputSegment
import com.anmol.vinxa.core.intelligence.NotesProvider
import com.anmol.vinxa.core.intelligence.NotesResult
import com.anmol.vinxa.core.model.MeetingState
import com.anmol.vinxa.core.model.NotesStatus
import com.anmol.vinxa.core.model.SpeakerLabelStatus
import com.anmol.vinxa.core.model.TranscriptSource
import com.anmol.vinxa.core.model.TranscriptStatus
import com.anmol.vinxa.core.model.speakerLabel
import com.anmol.vinxa.core.security.Credential
import com.anmol.vinxa.core.security.CredentialStore
import com.anmol.vinxa.core.storage.MeetingFiles
import com.anmol.vinxa.core.transcription.BatchFailure
import com.anmol.vinxa.core.transcription.BatchResult
import com.anmol.vinxa.core.transcription.RecordedTranscriptionProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Post-capture pipeline: Gnani Batch speaker labelling, then Gemini notes. Every step writes its real
 * status to Room so screens observe progress and failures. One job per meeting; deleting cancels it.
 */
@Singleton
class MeetingProcessor @Inject constructor(
    private val dao: MeetingDao,
    private val files: MeetingFiles,
    private val credentials: CredentialStore,
    private val batch: RecordedTranscriptionProvider,
    private val notes: NotesProvider,
    private val clock: Clock,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()

    fun process(meetingId: String) = launch(meetingId) {
        labelSpeakers(meetingId)
        generateNotes(meetingId)
    }

    fun retrySpeakerLabels(meetingId: String) = process(meetingId)

    fun retryNotes(meetingId: String) = launch(meetingId) { generateNotes(meetingId) }

    /** Cancels local work and the provider job, if any. Safe to call for meetings that are not processing. */
    suspend fun cancel(meetingId: String) {
        jobs.remove(meetingId)?.cancel()
        val meeting = dao.getMeeting(meetingId) ?: return
        val key = credentials.get(Credential.GNANI_API_KEY)
        if (meeting.batchJobId != null && key != null) batch.cancel(meeting.batchJobId, key)
    }

    private fun launch(meetingId: String, block: suspend () -> Unit) {
        if (jobs[meetingId]?.isActive == true) return
        val job = scope.launch {
            try {
                block()
                dao.getMeeting(meetingId)?.takeIf { it.state == MeetingState.PROCESSING }?.let {
                    dao.updateState(meetingId, MeetingState.COMPLETE)
                }
            } finally {
                jobs.remove(meetingId)
            }
        }
        jobs[meetingId] = job
    }

    private suspend fun labelSpeakers(meetingId: String) {
        val meeting = dao.getMeeting(meetingId) ?: return
        if (meeting.transcriptSource == TranscriptSource.BATCH) return
        val audio = meeting.audioRelativePath?.let { files.resolve(it) }
        val key = credentials.get(Credential.GNANI_API_KEY)
        if (audio == null || !audio.exists() || audio.length() <= 44) {
            dao.updateSpeakerLabelStatus(meetingId, SpeakerLabelStatus.UNAVAILABLE, "No recording was saved.")
            return
        }
        if (key == null) {
            dao.updateSpeakerLabelStatus(meetingId, SpeakerLabelStatus.FAILED, "Add a Gnani API key in Settings.")
            return
        }
        dao.updateSpeakerLabelStatus(meetingId, SpeakerLabelStatus.PENDING, null)
        when (val result = batch.transcribe(audio, key) { jobId -> dao.updateBatchJobId(meetingId, jobId) }) {
            is BatchResult.Success -> {
                if (result.segments.isEmpty()) {
                    dao.updateSpeakerLabelStatus(meetingId, SpeakerLabelStatus.FAILED, "No speech was detected in the recording.")
                } else {
                    val rows = result.segments.mapIndexed { i, s ->
                        TranscriptSegmentEntity(
                            id = UUID.randomUUID().toString(), meetingId = meetingId, ordinal = i, speaker = s.speaker,
                            startMs = s.startMs, endMs = s.endMs, text = s.text, source = TranscriptSource.BATCH,
                            languageCode = s.languageCode,
                        )
                    }
                    dao.replaceTranscript(meetingId, rows)
                }
            }
            is BatchResult.Failure -> {
                val status = if (result.kind == BatchFailure.NO_SPEECH) SpeakerLabelStatus.FAILED else SpeakerLabelStatus.FAILED
                dao.updateSpeakerLabelStatus(meetingId, status, result.message)
                Log.w(TAG, "Speaker labelling failed: ${result.kind}")
            }
        }
        dao.updateBatchJobId(meetingId, null)
    }

    private suspend fun generateNotes(meetingId: String) {
        val meeting = dao.getMeeting(meetingId) ?: return
        val segments = dao.getSegments(meetingId)
        if (segments.isEmpty()) {
            dao.updateNotesStatus(meetingId, NotesStatus.NO_TRANSCRIPT, "No speech was transcribed, so there is nothing to summarize.")
            return
        }
        val key = credentials.get(Credential.GEMINI_API_KEY)
        if (key == null) {
            dao.updateNotesStatus(meetingId, NotesStatus.FAILED, "Add a Gemini API key in Settings, then retry.")
            return
        }
        val model = credentials.get(Credential.GEMINI_MODEL) ?: DEFAULT_GEMINI_MODEL
        dao.updateNotesStatus(meetingId, NotesStatus.GENERATING, null)
        val labels = meeting.speakerLabelStatus == SpeakerLabelStatus.AVAILABLE
        val zone = runCatching { ZoneId.of(meeting.timezoneId) }.getOrDefault(ZoneId.systemDefault())
        val gaps = dao.getGaps(meetingId)
        val complete = meeting.transcriptSource == TranscriptSource.BATCH || (gaps.isEmpty() && meeting.transcriptStatus == TranscriptStatus.COMPLETE)
        val input = NotesInput(
            meetingDate = Instant.ofEpochMilli(meeting.createdAtUtcMs).atZone(zone).toLocalDate().toString(),
            timezone = zone.id,
            transcriptComplete = complete,
            speakerLabelsAvailable = labels,
            segments = segments.map {
                NotesInputSegment(it.id, if (labels) speakerLabel(it.speaker, it.speakerName) else it.speakerName, it.startMs, it.endMs, it.text)
            },
        )
        when (val result = notes.generate(input, key, model)) {
            is NotesResult.Success -> {
                val n = result.notes
                val ok = dao.replaceNotes(
                    NotesEntity(meetingId, n.summary, notes.name, n.model, NOTES_SCHEMA_VERSION, clock.millis(), !complete, labels),
                    n.decisions.mapIndexed { i, d -> DecisionEntity(UUID.randomUUID().toString(), meetingId, i, d.statement, d.status, d.sourceSegmentIds.joinToString(",")) },
                    n.actions.mapIndexed { i, a ->
                        ActionItemEntity(UUID.randomUUID().toString(), meetingId, i, a.task, a.owner, a.deadlineRaw, a.dueDate, a.dueTime, a.sourceSegmentIds.joinToString(","))
                    },
                )
                if (!ok) Log.i(TAG, "Notes discarded for a deleted meeting")
            }
            is NotesResult.Failure -> dao.updateNotesStatus(meetingId, NotesStatus.FAILED, result.message)
        }
    }

    private companion object { const val TAG = "VinxaProcessor" }
}

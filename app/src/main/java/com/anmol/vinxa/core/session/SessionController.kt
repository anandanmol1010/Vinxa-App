package com.anmol.vinxa.core.session

import android.util.Log
import com.anmol.vinxa.core.audio.AudioSource
import com.anmol.vinxa.core.audio.AudioSourceException
import com.anmol.vinxa.core.audio.AudioSourceFactory
import com.anmol.vinxa.core.audio.FRAME_BYTES
import com.anmol.vinxa.core.audio.WavWriter
import com.anmol.vinxa.core.audio.bytesToMs
import com.anmol.vinxa.core.audio.pcm16Level
import com.anmol.vinxa.core.database.MeetingDao
import com.anmol.vinxa.core.database.MeetingEntity
import com.anmol.vinxa.core.database.TranscriptGapEntity
import com.anmol.vinxa.core.database.TranscriptSegmentEntity
import com.anmol.vinxa.core.model.MeetingState
import com.anmol.vinxa.core.model.NotesStatus
import com.anmol.vinxa.core.model.SpeakerLabelStatus
import com.anmol.vinxa.core.model.TranscriptSource
import com.anmol.vinxa.core.model.TranscriptStatus
import com.anmol.vinxa.core.security.Credential
import com.anmol.vinxa.core.security.CredentialStore
import com.anmol.vinxa.core.storage.MeetingFiles
import com.anmol.vinxa.core.transcription.LiveActivity
import com.anmol.vinxa.core.transcription.LiveEvent
import com.anmol.vinxa.core.transcription.LiveStream
import com.anmol.vinxa.core.transcription.LiveTranscriptAssembler
import com.anmol.vinxa.core.transcription.LiveTranscriptionProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class SessionPhase { IDLE, STARTING, RECORDING, PAUSED, STOPPING, FINISHED, FAILED }

data class LiveLine(val id: String, val startMs: Long, val text: String)

data class SessionState(
    val phase: SessionPhase = SessionPhase.IDLE,
    val meetingId: String? = null,
    val title: String = "",
    /** Recorded audio time; excludes paused intervals and matches playback position. */
    val elapsedMs: Long = 0,
    /** Recent loudness values 0..1 from real microphone frames, newest last. */
    val levels: List<Float> = emptyList(),
    val lines: List<LiveLine> = emptyList(),
    val activity: LiveActivity = LiveActivity.IDLE,
    val liveConnected: Boolean = false,
    /** Non-null while the live transcript is unavailable but the microphone keeps recording. */
    val liveIssue: String? = null,
    val error: String? = null,
)

/**
 * Single owner of the active in-person session (ARCHITECTURE §5). Compose never starts capture or sockets;
 * screens call [start], [pause], [resume] and [stop]. Audio is always written to the WAV first; the live
 * stream only receives frames it can accept at real-time cadence, and anything it misses is a recorded gap.
 */
@Singleton
class SessionController internal constructor(
    private val dao: MeetingDao,
    private val files: MeetingFiles,
    private val credentials: CredentialStore,
    private val audioFactory: AudioSourceFactory,
    private val live: LiveTranscriptionProvider,
    private val processor: MeetingProcessor,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val rotateAfterMs: Long,
) {
    @Inject constructor(
        dao: MeetingDao, files: MeetingFiles, credentials: CredentialStore, audioFactory: AudioSourceFactory,
        live: LiveTranscriptionProvider, processor: MeetingProcessor, clock: Clock,
    ) : this(dao, files, credentials, audioFactory, live, processor, clock, Dispatchers.IO, ROTATE_AFTER_MS)

    private val scope = CoroutineScope(SupervisorJob() + io)
    private val lock = Mutex()
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private var source: AudioSource? = null
    private var writer: WavWriter? = null
    private var captureJob: Job? = null
    private var assembler: LiveTranscriptAssembler? = null
    private var apiKey: String? = null

    // Live stream bookkeeping (touched from the capture thread and event collectors).
    @Volatile private var stream: LiveStream? = null
    @Volatile private var pending: LiveStream? = null
    @Volatile private var streamBaseMs = 0L
    @Volatile private var pendingBaseMs = 0L
    @Volatile private var gapStartMs: Long? = null
    @Volatile private var gapReason = "connect_wait"
    private var ordinal = 0

    fun reset() {
        if (_state.value.phase in setOf(SessionPhase.FINISHED, SessionPhase.FAILED, SessionPhase.IDLE)) _state.value = SessionState()
    }

    /** Starts a new meeting. Caller must have recorded participant consent and hold RECORD_AUDIO. */
    fun start(title: String?, consentAtUtcMs: Long) = scope.launch {
        lock.withLock {
            if (_state.value.phase !in setOf(SessionPhase.IDLE, SessionPhase.FINISHED, SessionPhase.FAILED)) return@withLock
            val key = credentials.get(Credential.GNANI_API_KEY)
            if (key == null) {
                _state.value = SessionState(phase = SessionPhase.FAILED, error = "Add your Gnani AI key in Settings before recording.")
                return@withLock
            }
            apiKey = key
            val id = UUID.randomUUID().toString()
            val now = clock.millis()
            val zone = ZoneId.systemDefault()
            val name = title?.trim()?.take(80)?.takeIf { it.isNotEmpty() }
                ?: "Meeting · " + DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault()).format(clock.instant().atZone(zone))
            _state.value = SessionState(phase = SessionPhase.STARTING, meetingId = id, title = name)
            val audio = files.audioFile(id)
            try {
                audio.parentFile?.mkdirs()
                val src = audioFactory.create()
                src.start()
                source = src
                writer = WavWriter(audio, src.sampleRate)
                dao.insertMeeting(
                    MeetingEntity(
                        id = id, title = name, createdAtUtcMs = now, timezoneId = zone.id, durationMs = 0,
                        state = MeetingState.RECORDING, transcriptStatus = TranscriptStatus.COMPLETE,
                        notesStatus = NotesStatus.NOT_STARTED, notesError = null,
                        audioRelativePath = files.relativeAudioPath(id), audioSampleRate = src.sampleRate,
                        consentAtUtcMs = consentAtUtcMs, consentNoticeVersion = CONSENT_NOTICE_VERSION,
                    ),
                )
                ordinal = 0
                assembler = LiveTranscriptAssembler(src.sampleRate)
                _state.update { it.copy(phase = SessionPhase.RECORDING) }
                openStream(atMs = 0)
                captureJob = scope.launch { captureLoop(id) }
            } catch (e: AudioSourceException) {
                cleanupFailedStart(id)
                _state.value = SessionState(phase = SessionPhase.FAILED, error = e.message ?: "The microphone could not start.")
            } catch (e: Exception) {
                Log.e(TAG, "Start failed", e)
                cleanupFailedStart(id)
                _state.value = SessionState(phase = SessionPhase.FAILED, error = "Recording could not start.")
            }
        }
    }

    fun pause() = scope.launch {
        lock.withLock {
            if (_state.value.phase != SessionPhase.RECORDING) return@withLock
            captureJob?.cancelAndJoinQuietly()
            source?.stop()
            closeGap(_state.value.elapsedMs)
            finishStreams()
            _state.update { it.copy(phase = SessionPhase.PAUSED, activity = LiveActivity.IDLE, liveConnected = false) }
            _state.value.meetingId?.let { dao.updateDuration(it, _state.value.elapsedMs) }
        }
    }

    fun resume() = scope.launch {
        lock.withLock {
            if (_state.value.phase != SessionPhase.PAUSED) return@withLock
            val id = _state.value.meetingId ?: return@withLock
            try {
                source?.start()
            } catch (e: AudioSourceException) {
                _state.update { it.copy(error = e.message) }
                return@withLock
            }
            _state.update { it.copy(phase = SessionPhase.RECORDING, error = null) }
            openStream(atMs = _state.value.elapsedMs)
            captureJob = scope.launch { captureLoop(id) }
        }
    }

    /** Stops capture, flushes the live transcript and hands the meeting to [MeetingProcessor]. Idempotent. */
    fun stop() = scope.launch {
        lock.withLock {
            val phase = _state.value.phase
            if (phase != SessionPhase.RECORDING && phase != SessionPhase.PAUSED) return@withLock
            val id = _state.value.meetingId ?: return@withLock
            _state.update { it.copy(phase = SessionPhase.STOPPING) }
            withContext(NonCancellable) {
                captureJob?.cancelAndJoinQuietly()
                source?.release()
                source = null
                runCatching { writer?.close() }
                writer = null
                val elapsed = _state.value.elapsedMs
                closeGap(elapsed)
                finishStreams()
                val hasGaps = dao.getGaps(id).isNotEmpty()
                val hasText = dao.getSegments(id).isNotEmpty()
                dao.finishCapture(
                    id, MeetingState.PROCESSING, elapsed,
                    when { hasText && !hasGaps -> TranscriptStatus.COMPLETE; hasText -> TranscriptStatus.INCOMPLETE; else -> TranscriptStatus.UNAVAILABLE },
                )
                processor.process(id)
            }
            _state.update { it.copy(phase = SessionPhase.FINISHED, activity = LiveActivity.IDLE, liveConnected = false) }
        }
    }

    /** Called by delete when the active meeting is removed: stop without processing. */
    suspend fun abandon(meetingId: String) {
        lock.withLock {
            if (_state.value.meetingId != meetingId) return
            captureJob?.cancelAndJoinQuietly()
            source?.release(); source = null
            runCatching { writer?.close() }; writer = null
            stream?.cancel(); pending?.cancel(); stream = null; pending = null
            _state.value = SessionState()
        }
    }

    private suspend fun captureLoop(meetingId: String) {
        val buffer = ByteArray(FRAME_BYTES)
        val src = source ?: return
        val wav = writer ?: return
        var lastUi = 0L
        var lastDurationSave = 0L
        val levels = ArrayDeque<Float>(LEVEL_HISTORY)
        _state.value.levels.forEach { levels.addLast(it) }
        try {
            while (currentCoroutineContext().isActive) {
                val n = src.read(buffer)
                if (n <= 0) break
                val frameStartMs = bytesToMs(wav.dataBytes, src.sampleRate)
                wav.write(buffer, n)
                val elapsed = bytesToMs(wav.dataBytes, src.sampleRate)
                deliverToLive(buffer, n, frameStartMs)
                maybeRotate(elapsed)
                if (levels.size >= LEVEL_HISTORY) levels.removeFirst()
                levels.addLast(pcm16Level(buffer, n))
                if (elapsed - lastUi >= UI_INTERVAL_MS) {
                    lastUi = elapsed
                    val snapshot = levels.toList()
                    _state.update { it.copy(elapsedMs = elapsed, levels = snapshot) }
                }
                if (elapsed - lastDurationSave >= 5_000) {
                    lastDurationSave = elapsed
                    dao.updateDuration(meetingId, elapsed)
                }
            }
        } catch (e: AudioSourceException) {
            Log.w(TAG, "Microphone read failed")
            _state.update { it.copy(error = "The microphone stopped unexpectedly. Your recording so far is saved.") }
            scope.launch { stop() }
        }
    }

    private fun deliverToLive(frame: ByteArray, length: Int, frameStartMs: Long) {
        val s = stream
        val accepted = s != null && s.send(frame, length)
        if (accepted) {
            closeGap(frameStartMs)
        } else if (gapStartMs == null) {
            gapStartMs = frameStartMs
        }
    }

    private fun maybeRotate(elapsedMs: Long) {
        if (stream == null) return
        if (pending == null && elapsedMs - streamBaseMs >= rotateAfterMs) {
            gapReason = "rotation"
            openStream(atMs = elapsedMs, asPending = true)
        }
    }

    private fun openStream(atMs: Long, asPending: Boolean = false) {
        val key = apiKey ?: return
        val sampleRate = source?.sampleRate ?: return
        val newStream = runCatching { live.open(key, sampleRate) }.getOrNull() ?: run {
            _state.update { it.copy(liveIssue = LIVE_PAUSED_MESSAGE) }
            return
        }
        if (asPending) { pending = newStream; pendingBaseMs = atMs } else { stream = newStream; streamBaseMs = atMs; assembler?.newStream() }
        scope.launch { collect(newStream) }
    }

    private suspend fun collect(s: LiveStream) {
        s.events.collect { event ->
            // A pending (rotation) stream becomes current once connected; the old one is flushed in the background.
            if (event is LiveEvent.Connected && s === pending) {
                val old = stream
                stream = s
                streamBaseMs = _state.value.elapsedMs.coerceAtLeast(pendingBaseMs)
                pending = null
                assembler?.newStream()
                scope.launch { old?.finish(FINISH_TIMEOUT_MS) }
            }
            val base = if (s === stream) streamBaseMs else pendingBaseMs
            val segment = assembler?.onEvent(event, base, s.sentBytes)
            val meetingId = _state.value.meetingId ?: return@collect
            when (event) {
                is LiveEvent.Connected -> if (s === stream) _state.update { it.copy(liveConnected = true, liveIssue = null) }
                is LiveEvent.ProviderError -> Log.w(TAG, "Live provider error message received")
                is LiveEvent.Failed -> if (s === stream) {
                    if (gapStartMs == null) gapStartMs = _state.value.elapsedMs
                    gapReason = "network"
                    stream = null
                    val phase = _state.value.phase
                    if (phase == SessionPhase.RECORDING) {
                        _state.update { it.copy(liveConnected = false, liveIssue = LIVE_PAUSED_MESSAGE) }
                    }
                }
                else -> Unit
            }
            _state.update { it.copy(activity = assembler?.activity ?: LiveActivity.IDLE) }
            if (segment != null) {
                val row = TranscriptSegmentEntity(
                    id = UUID.randomUUID().toString(), meetingId = meetingId, ordinal = ordinal++, speaker = null,
                    startMs = segment.startMs, endMs = segment.endMs, text = segment.text, source = TranscriptSource.LIVE,
                    providerSegmentId = segment.providerSegmentId, languageCode = segment.languageCode,
                )
                if (dao.insertSegmentIgnoringDuplicates(row) != -1L) {
                    _state.update { st -> st.copy(lines = st.lines + LiveLine(row.id, row.startMs, row.text)) }
                }
            }
        }
    }

    private suspend fun finishStreams() {
        val s = stream; val p = pending
        stream = null; pending = null
        p?.cancel()
        s?.finish(FINISH_TIMEOUT_MS)
    }

    private fun closeGap(atMs: Long) {
        val start = gapStartMs ?: return
        gapStartMs = null
        val id = _state.value.meetingId ?: return
        val reason = gapReason
        gapReason = "connect_wait"
        // Waiting for the first `connected` message is normally a few hundred ms; ignore tiny gaps.
        if (atMs - start < MIN_GAP_MS && reason == "connect_wait") return
        scope.launch { dao.insertGap(TranscriptGapEntity(meetingId = id, startMs = start, endMs = atMs, reason = reason)) }
    }

    private suspend fun cleanupFailedStart(id: String) {
        runCatching { source?.release() }; source = null
        runCatching { writer?.close() }; writer = null
        stream?.cancel(); stream = null
        runCatching { dao.deleteMeeting(id) }
        files.deleteAll(id)
    }

    private suspend fun Job.cancelAndJoinQuietly() { cancel(); runCatching { join() } }

    companion object {
        const val CONSENT_NOTICE_VERSION = 1
        /** Gnani caps a Realtime session at 15 minutes; rotate with margin. */
        const val ROTATE_AFTER_MS = 14 * 60_000L
        const val FINISH_TIMEOUT_MS = 5_000L
        const val LEVEL_HISTORY = 48
        const val UI_INTERVAL_MS = 96L
        const val MIN_GAP_MS = 1_500L
        const val LIVE_PAUSED_MESSAGE = "Recording continues. The live transcript is paused; the full recording will be transcribed after you stop."
        private const val TAG = "VinxaSession"
    }
}

/** Marks meetings left in RECORDING by process death as INTERRUPTED and repairs their WAV headers. */
class InterruptedSessionRecovery @Inject constructor(
    private val dao: MeetingDao,
    private val files: MeetingFiles,
    private val processor: MeetingProcessor,
) {
    suspend fun run() {
        for (m in dao.meetingsInState(MeetingState.RECORDING)) {
            val path = m.audioRelativePath ?: continue
            val duration = WavWriter.repairHeader(files.resolve(path), m.audioSampleRate)
            dao.finishCapture(m.id, MeetingState.INTERRUPTED, duration, TranscriptStatus.INCOMPLETE)
            dao.updateSpeakerLabelStatus(m.id, SpeakerLabelStatus.PENDING, null)
            processor.process(m.id)
        }
        for (m in dao.meetingsInState(MeetingState.PROCESSING)) processor.process(m.id)
    }
}

sealed interface DeleteResult {
    data object Deleted : DeleteResult
    data class Failed(val message: String) : DeleteResult
}

/**
 * Permanent deletion of a meeting's app-managed data (ARCHITECTURE §6). The row is hidden first
 * (DELETE_FAILED), jobs are cancelled, files removed, then the row and its cascaded children are deleted.
 * If file removal fails the meeting stays hidden and [retryPending] tries again on the next launch.
 */
class DeleteCoordinator @Inject constructor(
    private val dao: MeetingDao,
    private val files: MeetingFiles,
    private val processor: MeetingProcessor,
    private val session: SessionController,
) {
    suspend fun delete(meetingId: String): DeleteResult = withContext(Dispatchers.IO) {
        session.abandon(meetingId)
        dao.getMeeting(meetingId) ?: return@withContext DeleteResult.Deleted
        dao.updateState(meetingId, MeetingState.DELETE_FAILED)
        processor.cancel(meetingId)
        if (!files.deleteAll(meetingId)) {
            return@withContext DeleteResult.Failed("Some files could not be removed. Vinxa will retry the next time it opens.")
        }
        dao.deleteMeeting(meetingId)
        DeleteResult.Deleted
    }

    suspend fun retryPending() = withContext(Dispatchers.IO) {
        for (m in dao.meetingsInState(MeetingState.DELETE_FAILED)) {
            if (files.deleteAll(m.id)) dao.deleteMeeting(m.id)
        }
    }
}

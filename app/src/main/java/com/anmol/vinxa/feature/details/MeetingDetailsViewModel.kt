package com.anmol.vinxa.feature.details

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.anmol.vinxa.core.database.ActionItemEntity
import com.anmol.vinxa.core.database.DecisionEntity
import com.anmol.vinxa.core.database.MeetingDao
import com.anmol.vinxa.core.database.MeetingEntity
import com.anmol.vinxa.core.database.NotesEntity
import com.anmol.vinxa.core.database.TranscriptGapEntity
import com.anmol.vinxa.core.database.TranscriptSegmentEntity
import com.anmol.vinxa.core.export.ExportContent
import com.anmol.vinxa.core.export.NotesPdf
import com.anmol.vinxa.core.export.NotesText
import com.anmol.vinxa.core.export.exportFileName
import com.anmol.vinxa.core.session.DeleteCoordinator
import com.anmol.vinxa.core.session.DeleteResult
import com.anmol.vinxa.core.session.MeetingProcessor
import com.anmol.vinxa.core.storage.MeetingFiles
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class MeetingDetails(
    val meeting: MeetingEntity,
    val segments: List<TranscriptSegmentEntity>,
    val notes: NotesEntity?,
    val decisions: List<DecisionEntity>,
    val actions: List<ActionItemEntity>,
    val gaps: List<TranscriptGapEntity>,
)

sealed interface DetailsState {
    data object Loading : DetailsState
    data object Missing : DetailsState
    data class Ready(val data: MeetingDetails) : DetailsState
}

data class PlayerState(val available: Boolean = false, val playing: Boolean = false, val positionMs: Long = 0, val durationMs: Long = 0)

sealed interface DetailsEvent {
    data class Share(val intent: Intent) : DetailsEvent
    data class Message(val text: String) : DetailsEvent
    data object Deleted : DetailsEvent
}

@HiltViewModel
class MeetingDetailsViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val dao: MeetingDao,
    private val files: MeetingFiles,
    private val processor: MeetingProcessor,
    private val deletes: DeleteCoordinator,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val meetingId: String = checkNotNull(savedState["meetingId"])

    val state: StateFlow<DetailsState> = combine(
        dao.observeMeeting(meetingId), dao.observeSegments(meetingId), dao.observeNotes(meetingId),
        dao.observeDecisions(meetingId), dao.observeActionItems(meetingId),
    ) { m, s, n, d, a -> if (m == null) null else MeetingDetails(m, s, n, d, a, emptyList()) }
        .combine(dao.observeGaps(meetingId)) { details, gaps ->
            if (details == null) DetailsState.Missing else DetailsState.Ready(details.copy(gaps = gaps))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailsState.Loading)

    private val _events = MutableStateFlow<DetailsEvent?>(null)
    val events: StateFlow<DetailsEvent?> = _events.asStateFlow()
    fun consumeEvent() { _events.value = null }

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private var player: ExoPlayer? = null
    private val _player = MutableStateFlow(PlayerState())
    val playerState: StateFlow<PlayerState> = _player.asStateFlow()

    private fun ensurePlayer(): ExoPlayer? {
        player?.let { return it }
        val m = (state.value as? DetailsState.Ready)?.data?.meeting ?: return null
        val file = m.audioRelativePath?.let { files.resolve(it) }?.takeIf { it.exists() && it.length() > 44 } ?: return null
        return ExoPlayer.Builder(context).build().also { p ->
            p.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)))
            p.prepare()
            p.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { _player.value = _player.value.copy(playing = isPlaying) }
            })
            player = p
            viewModelScope.launch {
                while (isActive) {
                    _player.value = _player.value.copy(available = true, positionMs = p.currentPosition, durationMs = p.duration.coerceAtLeast(0))
                    delay(250)
                }
            }
        }
    }

    fun audioAvailable(m: MeetingEntity): Boolean = m.audioRelativePath?.let { files.resolve(it) }?.let { it.exists() && it.length() > 44 } == true

    fun togglePlay() {
        val p = ensurePlayer() ?: return
        if (p.isPlaying) p.pause() else { if (p.playbackState == Player.STATE_ENDED) p.seekTo(0); p.play() }
    }

    fun seekTo(ms: Long, play: Boolean = true) {
        val p = ensurePlayer() ?: return
        p.seekTo(ms.coerceAtLeast(0))
        if (play) p.play()
    }

    fun retrySpeakers() = processor.retrySpeakerLabels(meetingId)
    fun retryNotes() = processor.retryNotes(meetingId)

    fun share(pdf: Boolean, includeTranscript: Boolean) = viewModelScope.launch {
        val data = (state.value as? DetailsState.Ready)?.data ?: return@launch
        _busy.value = true
        try {
            val content = ExportContent(data.meeting, data.notes, data.decisions, data.actions, data.segments, includeTranscript)
            val intent = withContext(Dispatchers.IO) {
                if (pdf) {
                    val dir = files.exportDir(meetingId).apply { deleteRecursively(); mkdirs() }
                    val out = java.io.File(dir, exportFileName(data.meeting.title, "pdf"))
                    NotesPdf.write(content, out)
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", out)
                    Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, data.meeting.title)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                } else {
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, data.meeting.title)
                        putExtra(Intent.EXTRA_TEXT, NotesText.render(content))
                    }
                }
            }
            _events.value = DetailsEvent.Share(Intent.createChooser(intent, "Share meeting notes"))
        } catch (e: Exception) {
            _events.value = DetailsEvent.Message("The notes could not be exported.")
        } finally {
            _busy.value = false
        }
    }

    fun rename(title: String) = viewModelScope.launch {
        val t = title.trim().take(80)
        if (t.isNotEmpty()) dao.updateTitle(meetingId, t)
    }

    fun delete() = viewModelScope.launch {
        _busy.value = true
        releasePlayer()
        when (val r = deletes.delete(meetingId)) {
            DeleteResult.Deleted -> _events.value = DetailsEvent.Deleted
            is DeleteResult.Failed -> _events.value = DetailsEvent.Message(r.message)
        }
        _busy.value = false
    }

    private fun releasePlayer() {
        player?.release()
        player = null
        _player.value = PlayerState()
    }

    override fun onCleared() {
        releasePlayer()
    }
}

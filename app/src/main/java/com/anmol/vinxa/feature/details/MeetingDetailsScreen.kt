package com.anmol.vinxa.feature.details

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.automirrored.outlined.ShortText
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anmol.vinxa.core.database.ActionItemEntity
import com.anmol.vinxa.core.database.DecisionEntity
import com.anmol.vinxa.core.database.MeetingEntity
import com.anmol.vinxa.core.model.DecisionStatus
import com.anmol.vinxa.core.model.MeetingState
import com.anmol.vinxa.core.model.NotesStatus
import com.anmol.vinxa.core.model.SpeakerLabelStatus
import com.anmol.vinxa.core.model.TranscriptSource
import com.anmol.vinxa.core.model.TranscriptStatus
import com.anmol.vinxa.core.model.speakerLabel
import com.anmol.vinxa.ui.components.EmptyState
import com.anmol.vinxa.ui.components.Hairline
import com.anmol.vinxa.ui.components.Notice
import com.anmol.vinxa.ui.components.SectionLabel
import com.anmol.vinxa.ui.components.VinxaTopBar
import com.anmol.vinxa.ui.components.formatClock
import com.anmol.vinxa.ui.components.formatDuration
import com.anmol.vinxa.ui.components.formatMeetingDate
import com.anmol.vinxa.ui.theme.Spacing
import com.anmol.vinxa.ui.theme.VinxaTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeetingDetailsScreen(
    meetingId: String,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    viewModel: MeetingDetailsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val event by viewModel.events.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val player by viewModel.playerState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var shareSheet by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }

    LaunchedEffect(event) {
        when (val e = event) {
            is DetailsEvent.Share -> context.startActivity(e.intent)
            is DetailsEvent.Message -> snackbar.showSnackbar(e.text)
            DetailsEvent.Deleted -> onDeleted()
            null -> Unit
        }
        if (event != null) viewModel.consumeEvent()
    }

    val ready = state as? DetailsState.Ready
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            VinxaTopBar("", onBack = onBack) {
                if (ready != null) {
                    IconButton(onClick = { shareSheet = true }, enabled = !busy) { Icon(Icons.Outlined.Share, contentDescription = "Share notes") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More options") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; renaming = true })
                            DropdownMenuItem(
                                text = { Text("Delete meeting", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { menu = false; confirmDelete = true },
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (ready != null && viewModel.audioAvailable(ready.data.meeting)) {
                PlayerBar(player, ready.data.meeting.durationMs, onToggle = viewModel::togglePlay, onSeek = { viewModel.seekTo(it, play = false) })
            }
        },
    ) { padding ->
        when (val s = state) {
            DetailsState.Loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            }
            DetailsState.Missing -> EmptyState(Icons.Outlined.Info, "Meeting not found", "It may have been deleted.", Modifier.padding(padding))
            is DetailsState.Ready -> {
                val d = s.data
                LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = Spacing.xxl)) {
                    item {
                        Column(Modifier.padding(horizontal = Spacing.screen)) {
                            Text(d.meeting.title, style = MaterialTheme.typography.headlineSmall)
                            Spacer(Modifier.height(Spacing.xs))
                            Text(
                                "${formatMeetingDate(d.meeting.createdAtUtcMs)} · ${formatDuration(d.meeting.durationMs)}",
                                style = MaterialTheme.typography.bodySmall, color = VinxaTheme.colors.muted,
                            )
                            Spacer(Modifier.height(Spacing.md))
                            ProcessingSteps(d.meeting, onRetrySpeakers = viewModel::retrySpeakers, onRetryNotes = viewModel::retryNotes)
                        }
                    }
                    item {
                        PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background, modifier = Modifier.padding(top = Spacing.sm)) {
                            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Notes") })
                            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Transcript") })
                        }
                    }
                    if (tab == 0) notesSection(d) else transcriptSection(d, player.positionMs, onSeek = { viewModel.seekTo(it) })
                }
            }
        }
    }

    if (confirmDelete && ready != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this meeting?") },
            text = {
                Text(
                    "\u201C${ready.data.meeting.title}\u201D will be permanently removed from this phone: the recording, transcript and notes. " +
                        "Copies you already shared, and data held by Gnani AI or Google under their own policies, are not affected.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
    if (renaming && ready != null) {
        var name by remember { mutableStateOf(ready.data.meeting.title) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename meeting") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it.take(80) }, singleLine = true, shape = MaterialTheme.shapes.medium) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { viewModel.rename(name); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (shareSheet && ready != null) {
        var withTranscript by rememberSaveable { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { shareSheet = false }, containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.navigationBarsPadding().padding(bottom = Spacing.lg)) {
                Text("Share notes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = Spacing.screen))
                Text(
                    "Everyone receives the same notes. Nothing is sent until you pick an app.",
                    style = MaterialTheme.typography.bodySmall, color = VinxaTheme.colors.muted,
                    modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs),
                )
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { withTranscript = !withTranscript }.padding(horizontal = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = withTranscript, onCheckedChange = { withTranscript = it })
                    Text("Include full transcript", style = MaterialTheme.typography.bodyMedium)
                }
                ShareOption(Icons.Outlined.PictureAsPdf, "PDF document", "Formatted notes, ready to forward") {
                    shareSheet = false; viewModel.share(pdf = true, includeTranscript = withTranscript)
                }
                ShareOption(Icons.AutoMirrored.Outlined.ShortText, "Text message", "Plain text for chat or email") {
                    shareSheet = false; viewModel.share(pdf = false, includeTranscript = withTranscript)
                }
            }
        }
    }
}

@Composable
private fun ShareOption(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
        leadingContent = { Icon(icon, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}

/** Real pipeline status from Room; each line reflects an actual step result. */
@Composable
private fun ProcessingSteps(m: MeetingEntity, onRetrySpeakers: () -> Unit, onRetryNotes: () -> Unit) {
    val processing = m.state == MeetingState.PROCESSING || m.state == MeetingState.INTERRUPTED
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (m.state == MeetingState.INTERRUPTED) {
            Notice(Icons.Outlined.Info, "Recording stopped unexpectedly. The audio saved up to that point is kept.", VinxaTheme.colors.warning, VinxaTheme.colors.warningSoft)
        }
        when (m.speakerLabelStatus) {
            SpeakerLabelStatus.PENDING -> if (processing || m.transcriptSource == TranscriptSource.LIVE) Step(null, "Labelling speakers…")
            SpeakerLabelStatus.FAILED -> Notice(
                Icons.Outlined.ErrorOutline, "Speaker labels unavailable. ${m.speakerLabelError.orEmpty()}",
                VinxaTheme.colors.warning, VinxaTheme.colors.warningSoft,
                trailing = { TextButton(onClick = onRetrySpeakers) { Text("Retry") } },
            )
            else -> Unit
        }
        when (m.notesStatus) {
            NotesStatus.NOT_STARTED -> if (processing) Step(null, "Waiting to write notes")
            NotesStatus.GENERATING -> Step(null, "Writing notes…")
            NotesStatus.FAILED -> Notice(
                Icons.Outlined.ErrorOutline, m.notesError ?: "Notes could not be generated.",
                MaterialTheme.colorScheme.error, VinxaTheme.colors.recordingSoft,
                trailing = { TextButton(onClick = onRetryNotes) { Text("Retry") } },
            )
            else -> Unit
        }
        if (m.transcriptStatus == TranscriptStatus.INCOMPLETE && m.transcriptSource == TranscriptSource.LIVE) {
            Notice(Icons.Outlined.Info, "Part of the meeting was not transcribed live.", VinxaTheme.colors.warning, VinxaTheme.colors.warningSoft)
        }
    }
}

@Composable
private fun Step(done: Boolean?, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (done == true) Icon(Icons.Outlined.CheckCircle, null, tint = VinxaTheme.colors.success, modifier = Modifier.size(18.dp))
        else CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(Spacing.sm))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = VinxaTheme.colors.muted)
    }
}

private fun LazyListScope.notesSection(d: MeetingDetails) {
    val notes = d.notes
    if (notes == null) {
        item {
            val body = when (d.meeting.notesStatus) {
                NotesStatus.NO_TRANSCRIPT -> "No speech was transcribed in this meeting, so there are no notes."
                NotesStatus.FAILED -> "Notes are not available yet. Use Retry above."
                else -> "Notes appear here when they are ready. The transcript is already saved."
            }
            EmptyState(Icons.Outlined.Description, "No notes yet", body)
        }
        return
    }
    item {
        Column(Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg)) {
            if (notes.basedOnIncompleteTranscript) {
                Notice(Icons.Outlined.Info, "Part of the meeting was not transcribed. These notes cover the available text only.", VinxaTheme.colors.warning, VinxaTheme.colors.warningSoft)
                Spacer(Modifier.height(Spacing.md))
            }
            SectionLabel("Summary")
            Spacer(Modifier.height(Spacing.sm))
            SelectionContainer { Text(notes.summary, style = MaterialTheme.typography.bodyLarge) }
        }
    }
    val confirmed = d.decisions.filter { it.status == DecisionStatus.CONFIRMED }
    val open = d.decisions.filter { it.status != DecisionStatus.CONFIRMED }
    item { Section("Decisions", if (confirmed.isEmpty()) "No decisions were confirmed." else null) }
    items(confirmed, key = { it.id }) { DecisionRow(it) }
    if (open.isNotEmpty()) {
        item { Section("Open points", null) }
        items(open, key = { it.id }) { DecisionRow(it) }
    }
    item { Section("Action items", if (d.actions.isEmpty()) "No action items were mentioned." else null) }
    items(d.actions, key = { it.id }) { ActionRow(it) }
    item {
        Text(
            "Written by ${notes.provider} from the transcript. Check names, amounts and dates before sharing.",
            style = MaterialTheme.typography.bodySmall, color = VinxaTheme.colors.muted,
            modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xl),
        )
    }
}

@Composable
private fun Section(title: String, empty: String?) {
    Column(Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.lg, bottom = Spacing.xs)) {
        Hairline()
        Spacer(Modifier.height(Spacing.lg))
        SectionLabel(title)
        if (empty != null) {
            Spacer(Modifier.height(Spacing.sm))
            Text(empty, style = MaterialTheme.typography.bodyMedium, color = VinxaTheme.colors.muted)
        }
    }
}

@Composable
private fun DecisionRow(d: DecisionEntity) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm)) {
        Box(Modifier.padding(top = 9.dp).size(6.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            SelectionContainer { Text(d.statement, style = MaterialTheme.typography.bodyLarge) }
            if (d.status != DecisionStatus.CONFIRMED) {
                Text(if (d.status == DecisionStatus.PROPOSED) "Proposed, not confirmed" else "Unresolved", style = MaterialTheme.typography.labelMedium, color = VinxaTheme.colors.warning)
            }
        }
    }
}

@Composable
private fun ActionRow(a: ActionItemEntity) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm)) {
        SelectionContainer { Text(a.task, style = MaterialTheme.typography.bodyLarge) }
        Spacer(Modifier.height(2.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            Meta("Owner", a.owner)
            Meta("Due", a.deadlineRaw ?: a.dueDate)
        }
    }
}

@Composable
private fun Meta(label: String, value: String?) {
    Text(
        "$label: ${value ?: "Not specified"}",
        style = MaterialTheme.typography.bodySmall,
        color = if (value == null) VinxaTheme.colors.muted else MaterialTheme.colorScheme.onSurface,
    )
}

private fun LazyListScope.transcriptSection(d: MeetingDetails, positionMs: Long, onSeek: (Long) -> Unit) {
    if (d.segments.isEmpty()) {
        item { EmptyState(Icons.AutoMirrored.Outlined.ShortText, "No transcript", "No speech was transcribed for this meeting.") }
        return
    }
    val labels = d.meeting.speakerLabelStatus == SpeakerLabelStatus.AVAILABLE
    item {
        Text(
            if (labels) "Tap a line to play from that moment." else "Speaker labels are not available. Times are approximate.",
            style = MaterialTheme.typography.bodySmall, color = VinxaTheme.colors.muted,
            modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md),
        )
    }
    items(d.segments, key = { it.id }) { s ->
        val current = positionMs in s.startMs until s.endMs.coerceAtLeast(s.startMs + 1)
        Column(
            Modifier.fillMaxWidth()
                .background(if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background)
                .clickable(role = Role.Button) { onSeek(s.startMs) }
                .padding(horizontal = Spacing.screen, vertical = Spacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (labels || s.speakerName != null) {
                    Text(speakerLabel(s.speaker, s.speakerName), style = MaterialTheme.typography.labelLarge, color = speakerColor(s.speaker))
                    Text("  ·  ", style = MaterialTheme.typography.labelMedium, color = VinxaTheme.colors.muted)
                }
                Text(formatClock(s.startMs), style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace), color = VinxaTheme.colors.muted)
            }
            Spacer(Modifier.height(2.dp))
            Text(s.text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun speakerColor(speaker: Int?) = when (speaker) {
    null -> VinxaTheme.colors.muted
    else -> listOf(
        MaterialTheme.colorScheme.primary, androidx.compose.ui.graphics.Color(0xFF8A4FBF), androidx.compose.ui.graphics.Color(0xFF1F7A70),
        androidx.compose.ui.graphics.Color(0xFFB0581E),
    )[speaker % 4]
}

@Composable
private fun PlayerBar(state: PlayerState, fallbackDurationMs: Long, onToggle: () -> Unit, onSeek: (Long) -> Unit) {
    val duration = if (state.durationMs > 0) state.durationMs else fallbackDurationMs
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    Column(Modifier.background(MaterialTheme.colorScheme.surface).navigationBarsPadding()) {
        Hairline()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledIconButton(onClick = onToggle, modifier = Modifier.size(44.dp)) {
                Icon(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (state.playing) "Pause" else "Play recording")
            }
            Spacer(Modifier.width(Spacing.md))
            val position = if (dragging) (dragValue * duration).toLong() else state.positionMs
            Text(formatClock(position), style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace), color = VinxaTheme.colors.muted)
            Slider(
                value = if (dragging) dragValue else if (duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = { onSeek((dragValue * duration).toLong()); dragging = false },
                modifier = Modifier.weight(1f).padding(horizontal = Spacing.sm),
                colors = SliderDefaults.colors(inactiveTrackColor = VinxaTheme.colors.hairline),
            )
            Text(formatClock(duration), style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace), color = VinxaTheme.colors.muted)
        }
    }
}

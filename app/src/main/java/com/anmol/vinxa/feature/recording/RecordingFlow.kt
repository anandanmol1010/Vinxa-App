package com.anmol.vinxa.feature.recording

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anmol.vinxa.core.session.SessionPhase
import com.anmol.vinxa.core.session.SessionState
import com.anmol.vinxa.core.transcription.LiveActivity
import com.anmol.vinxa.ui.components.Dot
import com.anmol.vinxa.ui.components.Notice
import com.anmol.vinxa.ui.components.SectionLabel
import com.anmol.vinxa.ui.components.VinxaTopBar
import com.anmol.vinxa.ui.components.formatClock
import com.anmol.vinxa.ui.theme.Spacing
import com.anmol.vinxa.ui.theme.VinxaTheme
import kotlinx.coroutines.launch

/** New in-person meeting: setup and consent, then the live recording screen (FRONTEND §3). */
@Composable
fun RecordingFlow(
    onClose: () -> Unit,
    onFinished: (String) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: RecordingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.reset() }
    LaunchedEffect(state.phase, state.meetingId) {
        if (state.phase == SessionPhase.FINISHED) state.meetingId?.let { onFinished(it); viewModel.reset() }
    }
    when (state.phase) {
        SessionPhase.IDLE, SessionPhase.FAILED -> SetupScreen(
            state = state, viewModel = viewModel, onClose = onClose, onOpenSettings = onOpenSettings,
        )
        else -> LiveScreen(state, viewModel)
    }
}

@Composable
private fun SetupScreen(state: SessionState, viewModel: RecordingViewModel, onClose: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val configured by viewModel.configured.collectAsStateWithLifecycle()
    var title by rememberSaveable { mutableStateOf("") }
    var consent by rememberSaveable { mutableStateOf(false) }
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    val hasSpeechKey = remember(configured) { viewModel.hasSpeechKey() }
    val hasNotesKey = remember(configured) { viewModel.hasNotesKey() }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.start(title) else permissionDenied = true
    }
    fun begin() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) viewModel.start(title) else permission.launch(Manifest.permission.RECORD_AUDIO)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { VinxaTopBar("New meeting", onBack = onClose) },
        bottomBar = {
            Column(Modifier.navigationBarsPadding().padding(horizontal = Spacing.screen, vertical = Spacing.md)) {
                Button(
                    onClick = ::begin,
                    enabled = consent && hasSpeechKey,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    shape = MaterialTheme.shapes.large,
                ) { Text("Start recording", style = MaterialTheme.typography.labelLarge) }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen),
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(80) },
                modifier = Modifier.fillMaxWidth().padding(top = Spacing.sm),
                label = { Text("Title (optional)") },
                placeholder = { Text("e.g. Acme renewal discussion") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
            Spacer(Modifier.height(Spacing.xl))
            SectionLabel("Before you record")
            Spacer(Modifier.height(Spacing.sm))
            Text(
                "Tell everyone in the room that this meeting will be recorded, and start only if they agree.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(Spacing.md))
            DataLine("While recording", "Audio is streamed to Gnani AI to show the live transcript.")
            DataLine("After you stop", "The full recording is sent to Gnani AI again to identify speakers, and the transcript text to Google Gemini to write notes.")
            DataLine("On this phone", "The recording, transcript and notes are saved here. You can delete them at any time.")
            Spacer(Modifier.height(Spacing.lg))
            Row(
                Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
                    .clickable(role = Role.Checkbox) { consent = !consent }
                    .padding(horizontal = Spacing.sm, vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = consent, onCheckedChange = { consent = it })
                Text("Everyone present has been told and agrees to be recorded.", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(Spacing.lg))
            if (!hasSpeechKey) {
                Notice(
                    Icons.Outlined.Key, "Add your Gnani AI key in Settings to record.",
                    tint = VinxaTheme.colors.warning, background = VinxaTheme.colors.warningSoft,
                    trailing = { TextButton(onClick = onOpenSettings) { Text("Settings") } },
                )
                Spacer(Modifier.height(Spacing.sm))
            } else if (!hasNotesKey) {
                Notice(
                    Icons.Outlined.Key, "No Gemini key yet. You can record now; notes are written once a key is added.",
                    tint = VinxaTheme.colors.warning, background = VinxaTheme.colors.warningSoft,
                    trailing = { TextButton(onClick = onOpenSettings) { Text("Settings") } },
                )
                Spacer(Modifier.height(Spacing.sm))
            }
            if (permissionDenied) {
                Notice(
                    Icons.Outlined.MicOff, "Microphone access is needed to record. Nothing was recorded.",
                    tint = MaterialTheme.colorScheme.error, background = VinxaTheme.colors.recordingSoft,
                    trailing = {
                        TextButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                        }) { Text("Allow") }
                    },
                )
                Spacer(Modifier.height(Spacing.sm))
            }
            state.error?.let {
                Notice(Icons.Outlined.ErrorOutline, it, tint = MaterialTheme.colorScheme.error, background = VinxaTheme.colors.recordingSoft)
            }
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}

@Composable
private fun DataLine(label: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs)) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = Spacing.md).width(112.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = VinxaTheme.colors.muted, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun LiveScreen(state: SessionState, viewModel: RecordingViewModel) {
    var confirmLeave by remember { mutableStateOf(false) }
    BackHandler(enabled = state.phase == SessionPhase.RECORDING || state.phase == SessionPhase.PAUSED) { confirmLeave = true }
    val recording = state.phase == SessionPhase.RECORDING
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val atBottom by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 2
        }
    }
    LaunchedEffect(state.lines.size) {
        if (atBottom && state.lines.isNotEmpty()) listState.animateScrollToItem(state.lines.size)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Spacing.screen, vertical = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                OutlinedButton(
                    onClick = { if (recording) viewModel.pause() else viewModel.resume() },
                    enabled = state.phase == SessionPhase.RECORDING || state.phase == SessionPhase.PAUSED,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Icon(if (recording) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.size(Spacing.sm))
                    Text(if (recording) "Pause" else "Resume")
                }
                Button(
                    onClick = viewModel::stop,
                    enabled = state.phase == SessionPhase.RECORDING || state.phase == SessionPhase.PAUSED,
                    modifier = Modifier.weight(1.4f).heightIn(min = 56.dp),
                    shape = MaterialTheme.shapes.large,
                    colors = ButtonDefaults.buttonColors(containerColor = VinxaTheme.colors.recording, contentColor = MaterialTheme.colorScheme.surface),
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null)
                    Spacer(Modifier.size(Spacing.sm))
                    Text(if (state.phase == SessionPhase.STOPPING) "Saving…" else "Stop and save")
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).statusBarsPadding()) {
            Column(Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.lg)) {
                Text(state.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Spacer(Modifier.height(Spacing.md))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RecIndicator(state.phase)
                    Spacer(Modifier.weight(1f))
                    Text(
                        formatClock(state.elapsedMs),
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 28.sp),
                        modifier = Modifier.semantics { contentDescription = "Recorded time ${formatClock(state.elapsedMs)}" },
                    )
                }
                Spacer(Modifier.height(Spacing.lg))
                LevelMeter(state.levels, active = recording)
                Spacer(Modifier.height(Spacing.md))
                state.liveIssue?.let {
                    Notice(Icons.Outlined.CloudOff, it, tint = VinxaTheme.colors.warning, background = VinxaTheme.colors.warningSoft)
                    Spacer(Modifier.height(Spacing.sm))
                }
                state.error?.let {
                    Notice(Icons.Outlined.ErrorOutline, it, tint = MaterialTheme.colorScheme.error, background = VinxaTheme.colors.recordingSoft)
                }
            }
            Row(Modifier.padding(horizontal = Spacing.screen), verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("Live transcript", Modifier.weight(1f))
                if (!atBottom && state.lines.isNotEmpty()) {
                    TextButton(onClick = { scope.launch { listState.animateScrollToItem(state.lines.size) } }) { Text("Jump to live") }
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.sm),
            ) {
                if (state.lines.isEmpty()) {
                    item {
                        Text(
                            if (state.liveConnected) "Start speaking. Each sentence appears here after a short pause." else "Connecting to the live transcript…",
                            style = MaterialTheme.typography.bodyMedium, color = VinxaTheme.colors.muted,
                            modifier = Modifier.padding(vertical = Spacing.sm),
                        )
                    }
                }
                items(state.lines, key = { it.id }) { line ->
                    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.sm)) {
                        Text(formatClock(line.startMs), style = MaterialTheme.typography.labelMedium, color = VinxaTheme.colors.muted)
                        Spacer(Modifier.height(2.dp))
                        Text(line.text, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                item { ActivityRow(state) }
                item {
                    Text(
                        "Speaker labels are added after you stop. Keep Vinxa open while recording.",
                        style = MaterialTheme.typography.bodySmall, color = VinxaTheme.colors.muted,
                        modifier = Modifier.padding(top = Spacing.md, bottom = Spacing.lg),
                    )
                }
            }
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Stop recording?") },
            text = { Text("The meeting is still being recorded. Stop and save it, or keep recording.") },
            confirmButton = { TextButton(onClick = { confirmLeave = false; viewModel.stop() }) { Text("Stop and save") } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep recording") } },
        )
    }
}

@Composable
private fun RecIndicator(phase: SessionPhase) {
    val recording = phase == SessionPhase.RECORDING
    val pulse = rememberInfiniteTransition(label = "rec")
    val alpha by pulse.animateFloat(1f, 0.35f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "recAlpha")
    val color = if (recording) VinxaTheme.colors.recording else VinxaTheme.colors.muted
    val label = when (phase) {
        SessionPhase.RECORDING -> "REC"
        SessionPhase.PAUSED -> "PAUSED"
        SessionPhase.STARTING -> "STARTING"
        SessionPhase.STOPPING -> "SAVING"
        else -> ""
    }
    Row(
        Modifier
            .background(if (recording) VinxaTheme.colors.recordingSoft else VinxaTheme.colors.sunken, CircleShape)
            .padding(horizontal = Spacing.md, vertical = 6.dp)
            .semantics { contentDescription = if (recording) "Recording in progress" else label.lowercase() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.alpha(if (recording) alpha else 1f)) { Dot(color, 10) }
        Spacer(Modifier.size(Spacing.sm))
        Text(label, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

/** Bars drawn from measured microphone loudness; flat when paused. */
@Composable
private fun LevelMeter(levels: List<Float>, active: Boolean) {
    val color = if (active) MaterialTheme.colorScheme.primary else VinxaTheme.colors.hairline
    val idle = VinxaTheme.colors.hairline
    Canvas(Modifier.fillMaxWidth().height(56.dp).semantics { contentDescription = "Microphone level" }) {
        val bars = 48
        val gap = 3.dp.toPx()
        val w = (size.width - gap * (bars - 1)) / bars
        val padded = List(bars - levels.size.coerceAtMost(bars)) { 0f } + levels.takeLast(bars)
        padded.forEachIndexed { i, v ->
            val h = (size.height * (0.06f + 0.94f * (if (active) v else 0f))).coerceAtLeast(2.dp.toPx())
            drawRoundRect(
                color = if (v > 0.02f && active) color else idle,
                topLeft = Offset(i * (w + gap), (size.height - h) / 2),
                size = Size(w, h),
                cornerRadius = CornerRadius(w / 2, w / 2),
            )
        }
    }
}

@Composable
private fun ActivityRow(state: SessionState) {
    if (state.phase != SessionPhase.RECORDING || !state.liveConnected) return
    val text = when (state.activity) {
        LiveActivity.LISTENING -> "Listening…"
        LiveActivity.TRANSCRIBING -> "Transcribing…"
        LiveActivity.IDLE -> return
    }
    Row(Modifier.padding(vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Dot(MaterialTheme.colorScheme.primary, 6)
        Spacer(Modifier.size(Spacing.sm))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = VinxaTheme.colors.muted)
    }
}

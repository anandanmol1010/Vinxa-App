package com.anmol.vinxa.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anmol.vinxa.core.database.MeetingEntity
import com.anmol.vinxa.core.model.MeetingState
import com.anmol.vinxa.core.model.NotesStatus
import com.anmol.vinxa.ui.components.EmptyState
import com.anmol.vinxa.ui.components.Hairline
import com.anmol.vinxa.ui.components.SectionLabel
import com.anmol.vinxa.ui.components.formatDuration
import com.anmol.vinxa.ui.components.formatMeetingDate
import com.anmol.vinxa.ui.theme.Spacing
import com.anmol.vinxa.ui.theme.VinxaTheme

@Composable
fun HomeScreen(
    onNewMeeting: () -> Unit,
    onOpenMeeting: (String) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column(Modifier.navigationBarsPadding().padding(horizontal = Spacing.screen, vertical = Spacing.md)) {
                Button(
                    onClick = onNewMeeting,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    shape = MaterialTheme.shapes.large,
                    contentPadding = PaddingValues(horizontal = Spacing.xl),
                ) {
                    Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(Spacing.sm))
                    Text("New meeting", style = MaterialTheme.typography.labelLarge)
                }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = Spacing.xl),
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = Spacing.screen, end = Spacing.sm, top = Spacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Meetings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings and privacy")
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = viewModel::onQueryChange,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.md),
                    placeholder = { Text("Search meetings", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onQueryChange("") }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = VinxaTheme.colors.hairline,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            }
            when (val s = state) {
                HomeListState.Loading -> item {
                    Row(Modifier.fillMaxWidth().padding(48.dp), horizontalArrangement = Arrangement.Center) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    }
                }
                is HomeListState.Error -> item {
                    EmptyState(Icons.Outlined.ErrorOutline, "Something went wrong", s.message)
                }
                is HomeListState.Meetings -> {
                    if (s.items.isEmpty()) {
                        item {
                            EmptyState(
                                Icons.Outlined.GraphicEq,
                                "No meetings yet",
                                "Record your first meeting. Vinxa writes the transcript, summary and action items, and keeps them on this phone.",
                            )
                        }
                    } else {
                        item { SectionLabel("Recent", Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm)) }
                        items(s.items, key = { it.id }) { m ->
                            MeetingRow(
                                title = m.title,
                                meta = "${formatMeetingDate(m.createdAtUtcMs)} · ${formatDuration(m.durationMs)}",
                                status = statusText(m),
                                onClick = { onOpenMeeting(m.id) },
                            )
                        }
                    }
                }
                is HomeListState.Results -> {
                    if (s.hits.isEmpty()) {
                        item {
                            EmptyState(Icons.Outlined.SearchOff, "No matches", "Nothing in your saved meetings mentions \u201C${s.query}\u201D.")
                        }
                    } else {
                        item {
                            SectionLabel(
                                if (s.hits.size == 1) "1 meeting" else "${s.hits.size} meetings",
                                Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm),
                            )
                        }
                        items(s.hits, key = { it.meetingId }) { h ->
                            MeetingRow(
                                title = h.title,
                                meta = formatMeetingDate(h.createdAtUtcMs),
                                status = null,
                                snippet = h.snippet,
                                onClick = { onOpenMeeting(h.meetingId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun statusText(m: MeetingEntity): String? = when {
    m.state == MeetingState.RECORDING -> "Recording"
    m.state == MeetingState.PROCESSING -> "Processing"
    m.state == MeetingState.INTERRUPTED -> "Interrupted"
    m.notesStatus == NotesStatus.FAILED -> "Notes failed"
    m.notesStatus == NotesStatus.NO_TRANSCRIPT -> "No speech"
    else -> null
}

@Composable
private fun MeetingRow(title: String, meta: String, status: String?, onClick: () -> Unit, snippet: String? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.screen),
    ) {
        Spacer(Modifier.height(Spacing.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (status != null) {
                Spacer(Modifier.size(Spacing.sm))
                Text(status, style = MaterialTheme.typography.labelMedium, color = VinxaTheme.colors.warning)
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(meta, style = MaterialTheme.typography.bodySmall, color = VinxaTheme.colors.muted)
        if (!snippet.isNullOrBlank()) {
            Spacer(Modifier.height(Spacing.xs))
            Text(snippet, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(Spacing.md))
        Hairline()
    }
}

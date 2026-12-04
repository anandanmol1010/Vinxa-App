package com.anmol.vinxa.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anmol.vinxa.BuildConfig
import com.anmol.vinxa.core.intelligence.DEFAULT_GEMINI_MODEL
import com.anmol.vinxa.core.security.Credential
import com.anmol.vinxa.core.security.CredentialStore
import com.anmol.vinxa.ui.components.Hairline
import com.anmol.vinxa.ui.components.SectionLabel
import com.anmol.vinxa.ui.components.VinxaTopBar
import com.anmol.vinxa.ui.theme.Spacing
import com.anmol.vinxa.ui.theme.VinxaTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(private val store: CredentialStore) : ViewModel() {
    val configured = store.configured
    fun save(credential: Credential, value: String) = store.set(credential, value)
    fun clear(credential: Credential) = store.set(credential, null)
    fun current(credential: Credential): String? = if (credential.secret) null else store.get(credential)
}

@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val configured by viewModel.configured.collectAsStateWithLifecycle()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { VinxaTopBar("Settings and privacy", onBack = onBack) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen),
        ) {
            SectionLabel("How your data is handled", Modifier.padding(top = Spacing.md, bottom = Spacing.sm))
            Text(
                "Recordings, transcripts and notes are saved only on this phone and are excluded from backups. " +
                    "While recording, audio is streamed to Gnani AI for the live transcript. After you stop, the full " +
                    "recording is sent to Gnani AI again to identify speakers, and the transcript text is sent to Google " +
                    "Gemini to write notes. Nothing is shared unless you choose to share it. Deleting a meeting removes the app's copies.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Spacing.xl))
            Hairline()
            SectionLabel("Provider keys", Modifier.padding(top = Spacing.xl, bottom = Spacing.xs))
            Text(
                "Use your own keys. They are encrypted on this device and never leave it except to call the provider. " +
                    "This prototype calls providers directly; a public release would need a server to hold keys.",
                style = MaterialTheme.typography.bodySmall,
                color = VinxaTheme.colors.muted,
            )
            Spacer(Modifier.height(Spacing.md))
            CredentialField(Credential.GNANI_API_KEY, Credential.GNANI_API_KEY in configured, viewModel)
            CredentialField(Credential.GEMINI_API_KEY, Credential.GEMINI_API_KEY in configured, viewModel)
            CredentialField(
                Credential.GEMINI_MODEL, Credential.GEMINI_MODEL in configured, viewModel,
                hint = "Default: $DEFAULT_GEMINI_MODEL",
            )
            Spacer(Modifier.height(Spacing.xl))
            Hairline()
            SectionLabel("About", Modifier.padding(top = Spacing.xl, bottom = Spacing.xs))
            Text("Vinxa ${BuildConfig.VERSION_NAME} · Online mode", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(Spacing.xxl))
        }
    }
}

@Composable
private fun CredentialField(credential: Credential, isSet: Boolean, viewModel: SettingsViewModel, hint: String? = null) {
    var editing by rememberSaveable(credential) { mutableStateOf(false) }
    var value by remember(credential) { mutableStateOf(viewModel.current(credential).orEmpty()) }
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(credential.label, style = MaterialTheme.typography.titleSmall)
                Text(
                    when {
                        isSet && credential.secret -> "Saved on this device"
                        isSet -> viewModel.current(credential).orEmpty()
                        else -> hint ?: "Not set"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSet) VinxaTheme.colors.success else VinxaTheme.colors.muted,
                )
            }
            if (isSet && !editing) {
                TextButton(onClick = { viewModel.clear(credential); value = "" }) { Text("Remove") }
            }
            if (!editing) {
                TextButton(onClick = { editing = true }) { Text(if (isSet) "Replace" else "Add") }
            }
        }
        if (editing) {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it.take(512) },
                modifier = Modifier.fillMaxWidth().padding(top = Spacing.sm),
                singleLine = true,
                label = { Text(credential.label) },
                visualTransformation = if (credential.secret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = if (credential.secret) KeyboardType.Password else KeyboardType.Ascii),
                shape = MaterialTheme.shapes.medium,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                TextButton(onClick = { editing = false; value = viewModel.current(credential).orEmpty() }) { Text("Cancel") }
                TextButton(
                    enabled = value.isNotBlank(),
                    onClick = { viewModel.save(credential, value); editing = false; if (credential.secret) value = "" },
                ) { Text("Save") }
            }
        }
    }
}

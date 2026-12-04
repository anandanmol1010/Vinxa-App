package com.anmol.vinxa.feature.recording

import androidx.lifecycle.ViewModel
import com.anmol.vinxa.core.security.Credential
import com.anmol.vinxa.core.security.CredentialStore
import com.anmol.vinxa.core.session.SessionController
import com.anmol.vinxa.core.session.SessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import java.time.Clock
import javax.inject.Inject

@HiltViewModel
class RecordingViewModel @Inject constructor(
    private val session: SessionController,
    private val credentials: CredentialStore,
    private val clock: Clock,
) : ViewModel() {
    val state: StateFlow<SessionState> = session.state
    val configured = credentials.configured

    fun hasSpeechKey() = credentials.get(Credential.GNANI_API_KEY) != null
    fun hasNotesKey() = credentials.get(Credential.GEMINI_API_KEY) != null

    /** Only called after the participant-consent confirmation and RECORD_AUDIO grant. */
    fun start(title: String) = session.start(title, consentAtUtcMs = clock.millis())
    fun pause() = session.pause()
    fun resume() = session.resume()
    fun stop() = session.stop()
    fun reset() = session.reset()
}

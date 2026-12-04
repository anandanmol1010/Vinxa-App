package com.anmol.vinxa

import android.app.Application
import com.anmol.vinxa.core.session.DeleteCoordinator
import com.anmol.vinxa.core.session.InterruptedSessionRecovery
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class VinxaApplication : Application() {
    @Inject lateinit var recovery: InterruptedSessionRecovery
    @Inject lateinit var deletes: DeleteCoordinator

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { deletes.retryPending() }
            runCatching { recovery.run() }
        }
    }
}

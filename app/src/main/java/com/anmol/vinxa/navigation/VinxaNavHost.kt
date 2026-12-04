package com.anmol.vinxa.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.anmol.vinxa.feature.details.MeetingDetailsScreen
import com.anmol.vinxa.feature.home.HomeScreen
import com.anmol.vinxa.feature.recording.RecordingFlow
import com.anmol.vinxa.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object SettingsRoute
@Serializable data object NewMeetingRoute
@Serializable data class MeetingRoute(val meetingId: String)

@Composable
fun VinxaNavHost() {
    val nav = rememberNavController()
    NavHost(
        navController = nav,
        startDestination = HomeRoute,
        enterTransition = { fadeIn(tween(180)) },
        exitTransition = { fadeOut(tween(120)) },
    ) {
        composable<HomeRoute> {
            HomeScreen(
                onNewMeeting = { nav.navigate(NewMeetingRoute) },
                onOpenMeeting = { id -> nav.navigate(MeetingRoute(id)) },
                onOpenSettings = { nav.navigate(SettingsRoute) },
            )
        }
        composable<SettingsRoute> {
            SettingsScreen(onBack = { nav.popBackStack() })
        }
        composable<NewMeetingRoute> {
            RecordingFlow(
                onClose = { nav.popBackStack() },
                onFinished = { id -> nav.navigate(MeetingRoute(id)) { popUpTo(HomeRoute) } },
                onOpenSettings = { nav.navigate(SettingsRoute) },
            )
        }
        composable<MeetingRoute> { entry ->
            val route = entry.toRoute<MeetingRoute>()
            MeetingDetailsScreen(
                meetingId = route.meetingId,
                onBack = { nav.popBackStack() },
                onDeleted = { nav.popBackStack(HomeRoute, inclusive = false) },
            )
        }
    }
}

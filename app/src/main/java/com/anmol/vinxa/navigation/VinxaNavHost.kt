package com.anmol.vinxa.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.anmol.vinxa.feature.home.HomeScreen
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
        // NewMeetingRoute and MeetingRoute destinations are added with P1.02 and P1.07.
    }
}

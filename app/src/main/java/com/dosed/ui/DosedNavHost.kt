package com.dosed.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dosed.ui.screens.DoseScreen
import com.dosed.ui.screens.DosesScreen
import com.dosed.ui.screens.ExportScreen
import com.dosed.ui.screens.HistoryScreen
import com.dosed.ui.screens.HomePlaceScreen
import com.dosed.ui.screens.ImportScreen
import com.dosed.ui.screens.MedicineScreen
import com.dosed.ui.screens.OrganizerScreen
import com.dosed.ui.screens.ReferencePhotosScreen
import com.dosed.ui.screens.SettingsScreen
import com.dosed.ui.screens.SetupScreen
import com.dosed.ui.screens.TodayScreen

@Composable
fun DosedNavHost() {
    val navController = rememberNavController()
    val back: () -> Unit = { navController.popBackStack() }

    NavHost(navController = navController, startDestination = Destinations.TODAY) {

        composable(Destinations.TODAY) {
            TodayScreen(onOpen = { route -> navController.navigate(route) })
        }

        composable(Destinations.SETUP) { SetupScreen(onBack = back) }
        // The import lands on the dose editor rather than back on Today: what it proposed is a
        // proposal, and the times and the groups are set there before anything is reminded about.
        composable(Destinations.IMPORT) {
            ImportScreen(
                onBack = back,
                onDone = {
                    navController.navigate(Destinations.DOSE_TIMES) {
                        popUpTo(Destinations.IMPORT) { inclusive = true }
                    }
                },
            )
        }
        composable(Destinations.DOSE_TIMES) { DosesScreen(onBack = back) }
        composable(Destinations.REFERENCE_PHOTOS) { ReferencePhotosScreen(onBack = back) }
        composable(Destinations.ORGANIZER) { OrganizerScreen(onBack = back) }
        composable(Destinations.HISTORY) { HistoryScreen(onBack = back) }
        composable(Destinations.EXPORT) { ExportScreen(onBack = back) }
        composable(Destinations.HOME) { HomePlaceScreen(onBack = back) }
        composable(Destinations.SETTINGS) { SettingsScreen(onBack = back) }

        composable(
            route = Destinations.MEDICINE,
            arguments = listOf(
                navArgument(Destinations.ARG_MEDICATION_ID) { type = NavType.LongType },
            ),
        ) { entry ->
            MedicineScreen(
                medicationId = entry.arguments?.getLong(Destinations.ARG_MEDICATION_ID) ?: 0L,
                onBack = back,
            )
        }

        composable(
            route = Destinations.DOSE,
            arguments = listOf(
                navArgument(Destinations.ARG_EVENT_ID) { type = NavType.LongType },
            ),
        ) { entry ->
            DoseScreen(
                eventId = entry.arguments?.getLong(Destinations.ARG_EVENT_ID) ?: 0L,
                onBack = back,
            )
        }
    }
}

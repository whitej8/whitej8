package com.dosed.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dosed.ui.dose.DoseScreen
import com.dosed.ui.screens.DosesScreen
import com.dosed.ui.screens.ExportScreen
import com.dosed.ui.screens.MedicationsScreen
import com.dosed.ui.screens.MenuScreen
import com.dosed.ui.screens.HistoryScreen
import com.dosed.ui.screens.HomePlaceScreen
import com.dosed.ui.screens.ImportScreen
import com.dosed.ui.screens.MedicineScreen
import com.dosed.ui.screens.OrganizerScreen
import com.dosed.ui.screens.ReferenceWizardScreen
import com.dosed.ui.screens.SettingsScreen
import com.dosed.ui.screens.SetupScreen
import com.dosed.ui.screens.TodayScreen

@Composable
fun DosedNavHost(openDoseEventId: Long? = null, onDoseOpened: () -> Unit = {}) {
    val navController = rememberNavController()
    val back: () -> Unit = { navController.popBackStack() }

    // Take now, from the alarm: straight to the camera for that dose, without a stop on Today.
    LaunchedEffect(openDoseEventId) {
        val eventId = openDoseEventId ?: return@LaunchedEffect
        navController.navigate(Destinations.dose(eventId)) { launchSingleTop = true }
        onDoseOpened()
    }

    NavHost(navController = navController, startDestination = Destinations.TODAY) {

        composable(Destinations.TODAY) {
            TodayScreen(onOpen = { route -> navController.navigate(route) })
        }

        composable(Destinations.MENU) {
            MenuScreen(onBack = back, onOpen = { route -> navController.navigate(route) })
        }
        composable(Destinations.MEDICATIONS) {
            MedicationsScreen(onBack = back, onOpen = { route -> navController.navigate(route) })
        }
        composable(Destinations.SETUP) {
            SetupScreen(onBack = back, onOpen = { route -> navController.navigate(route) })
        }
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
        composable(Destinations.REFERENCE_PHOTOS) { ReferenceWizardScreen(onBack = back) }
        composable(Destinations.ORGANIZER) { OrganizerScreen(onBack = back) }
        composable(Destinations.HISTORY) { HistoryScreen(onBack = back) }
        composable(Destinations.EXPORT) {
            ExportScreen(onBack = back, onOpen = { route -> navController.navigate(route) })
        }
        composable(Destinations.HOME) { HomePlaceScreen(onBack = back) }
        composable(Destinations.SETTINGS) { SettingsScreen(onBack = back) }

        composable(
            route = Destinations.MEDICINE,
            arguments = listOf(
                navArgument(Destinations.ARG_MEDICATION_ID) { type = NavType.LongType },
            ),
        ) { entry ->
            MedicineScreen(
                medicineId = entry.arguments?.getLong(Destinations.ARG_MEDICATION_ID) ?: 0L,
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

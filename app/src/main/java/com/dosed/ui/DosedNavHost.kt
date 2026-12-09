package com.dosed.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.dosed.DosedApp
import com.dosed.data.settings.Settings
import com.dosed.data.settings.SettingsStore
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
import com.dosed.ui.screens.PillBoxScreen
import com.dosed.ui.screens.PrescriptionsScreen
import com.dosed.ui.screens.ReferenceWizardScreen
import com.dosed.ui.screens.SettingsScreen
import com.dosed.ui.screens.SetupScreen
import com.dosed.ui.screens.TodayScreen
import kotlinx.coroutines.launch

/**
 * Where the app opens.
 *
 * **Until setup is complete, it opens on the wizard, every launch** (user, 2026-12-09). A first
 * launch that lands on Today shows a screen with nothing on it, and nothing on that screen says
 * a wizard exists: the previous build hid setup behind a menu row and it was never found
 * (SPEC.md section 14).
 *
 * Complete means a dose time that can actually be checked: medicines in it, every one of them
 * photographed. It used to mean a flag called `setupSeen`, which is set when the wizard is
 * *left*, at whatever point that was, so backing out of it once was enough to be shown an empty
 * Today for ever after. On the phone this was being tested on, setup had never been completed a
 * single time and the app had long since stopped offering it.
 */
@Composable
fun DosedNavHost(openDoseEventId: Long? = null, onDoseOpened: () -> Unit = {}) {
    val app = LocalContext.current.applicationContext as DosedApp
    // Null while it is being read: the host waits rather than opening Today and jumping.
    val opening by produceState<Settings?>(initialValue = null) { value = app.settings.current() }
    val finished by produceState(initialValue = -1) {
        value = app.database.medicines().finishedDoseTimes()
    }
    if (opening == null || finished < 0) return
    val start = if (finished > 0) Destinations.TODAY else Destinations.SETUP

    val navController = rememberNavController()
    val back: () -> Unit = { navController.popBackStack() }

    // Take now, from the alarm: straight to the camera for that dose, without a stop on Today.
    LaunchedEffect(openDoseEventId) {
        val eventId = openDoseEventId ?: return@LaunchedEffect
        navController.navigate(Destinations.dose(eventId)) { launchSingleTop = true }
        onDoseOpened()
    }

    NavHost(navController = navController, startDestination = start) {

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
            val scope = rememberCoroutineScope()
            SetupScreen(
                // Finished or left, it counts as seen either way: a wizard that reappears every
                // launch until it is completed is a wizard that gets fought with.
                onBack = {
                    scope.launch {
                        app.settings.setBoolean(SettingsStore.BooleanSetting.SETUP_SEEN, true)
                    }
                    if (!navController.popBackStack()) {
                        navController.navigate(Destinations.TODAY) {
                            popUpTo(Destinations.SETUP) { inclusive = true }
                        }
                    }
                },
                onOpen = { route -> navController.navigate(route) },
            )
        }
        // The import lands on the dose editor rather than back on Today: what it proposed is a
        // proposal, and the times and the groups are set there before anything is reminded about.
        composable(Destinations.IMPORT) {
            ImportScreen(
                onBack = back,
                // Nothing to import from: the one-medicine screen is where it is typed in.
                onTypeOneIn = { navController.navigate(Destinations.MEDICINE_NEW) },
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
        composable(Destinations.PILL_BOX) { PillBoxScreen(onBack = back) }
        composable(Destinations.PRESCRIPTIONS) {
            PrescriptionsScreen(onBack = back, onOpen = { route -> navController.navigate(route) })
        }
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

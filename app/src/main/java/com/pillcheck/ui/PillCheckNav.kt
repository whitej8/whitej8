package com.pillcheck.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pillcheck.ui.screens.DoseCameraScreen
import com.pillcheck.ui.screens.EnrollScreen
import com.pillcheck.ui.screens.FillCameraScreen
import com.pillcheck.ui.screens.HistoryScreen
import com.pillcheck.ui.screens.MedsScreen
import com.pillcheck.ui.screens.BottleScanScreen
import com.pillcheck.ui.screens.ImportScreen
import com.pillcheck.ui.screens.OrganizerScreen
import com.pillcheck.ui.screens.PlacesScreen
import com.pillcheck.ui.screens.PrescriptionScreen
import com.pillcheck.ui.screens.SettingsScreen
import com.pillcheck.ui.screens.SetupScreen
import com.pillcheck.ui.screens.TodayScreen

@Composable
fun PillCheckNavHost(
    onboarded: Boolean,
    initialCaptureEventId: String?,
    onCaptureHandled: () -> Unit,
    openFill: Boolean,
    onFillHandled: () -> Unit,
) {
    val navController = rememberNavController()
    val start = if (onboarded) Routes.TODAY else Routes.SETUP

    // Tapping the alarm is the hot path: it must not stop at Today first.
    LaunchedEffect(initialCaptureEventId) {
        val eventId = initialCaptureEventId ?: return@LaunchedEffect
        navController.navigate(Routes.camera(eventId))
        onCaptureHandled()
    }

    LaunchedEffect(openFill) {
        if (!openFill) return@LaunchedEffect
        navController.navigate(Routes.FILL)
        onFillHandled()
    }

    NavHost(navController = navController, startDestination = start) {
        composable(Routes.SETUP) {
            // Setup is self-contained: every step happens inside it, so none of its steps
            // are routes. That is deliberate -- as separate destinations, rotating the phone
            // restarted the wizard and each step ended somewhere that did not know it was
            // part of setup.
            SetupScreen(
                onDone = { navController.navigate(Routes.TODAY) { popUpTo(0) } },
            )
        }

        composable(Routes.TODAY) {
            TodayScreen(
                onTakeDose = { eventId -> navController.navigate(Routes.camera(eventId)) },
                onFill = { navController.navigate(Routes.FILL) },
                onOpenPrescription = { navController.navigate(Routes.PRESCRIPTION) },
                onOpenMeds = { medId -> navController.navigate(Routes.meds(medId)) },
                onOpenOrganizer = { navController.navigate(Routes.ORGANIZER) },
                onOpenPlaces = { navController.navigate(Routes.PLACES) },
                onOpenHistory = { navController.navigate(Routes.HISTORY) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
            )
        }

        composable(
            route = "${Routes.CAMERA}?eventId={eventId}",
            arguments = listOf(
                navArgument("eventId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = ""
                },
            ),
        ) { entry ->
            DoseCameraScreen(
                eventId = entry.arguments?.getString("eventId")?.takeIf { it.isNotBlank() },
                onFinished = {
                    if (!navController.popBackStack()) {
                        navController.navigate(Routes.TODAY) { popUpTo(0) }
                    }
                },
                onReEnroll = { medId -> navController.navigate(Routes.enroll(medId)) },
            )
        }

        composable(Routes.FILL) {
            FillCameraScreen(onFinished = { navController.popBackStack() })
        }

        composable(
            route = "${Routes.MEDS}?medId={medId}",
            arguments = listOf(
                navArgument("medId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = ""
                },
            ),
        ) { entry ->
            MedsScreen(
                onEnroll = { medId -> navController.navigate(Routes.enroll(medId)) },
                onImport = { navController.navigate(Routes.IMPORT) },
                onScanBottle = { navController.navigate(Routes.BOTTLE) },
                onBack = { navController.popBackStack() },
                initialMedId = entry.arguments?.getString("medId"),
            )
        }

        composable(Routes.BOTTLE) {
            BottleScanScreen(
                onDone = {
                    navController.navigate(Routes.meds()) {
                        popUpTo(Routes.BOTTLE) { inclusive = true }
                    }
                },
                onBack = { navController.popBackStack() },
            )
        }

        composable(Routes.IMPORT) {
            ImportScreen(
                onDone = {
                    // Import is reachable from setup, where Meds is not yet on the back
                    // stack, so this navigates rather than popping back to it.
                    navController.navigate(Routes.meds()) {
                        popUpTo(Routes.IMPORT) { inclusive = true }
                    }
                },
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = "${Routes.ENROLL}/{medId}",
            arguments = listOf(navArgument("medId") { type = NavType.StringType }),
        ) { entry ->
            EnrollScreen(
                medId = entry.arguments?.getString("medId").orEmpty(),
                onDone = { navController.popBackStack() },
            )
        }

        composable(Routes.PRESCRIPTION) {
            PrescriptionScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.ORGANIZER) {
            OrganizerScreen(
                onFillNow = { navController.navigate(Routes.FILL) },
                onBack = { navController.popBackStack() },
            )
        }

        composable(Routes.PLACES) {
            PlacesScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.HISTORY) {
            HistoryScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}

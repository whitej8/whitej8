package com.pillcheck.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pillcheck.domain.Role
import com.pillcheck.ui.onboarding.PatientPairScreen
import com.pillcheck.ui.onboarding.PermissionsScreen
import com.pillcheck.ui.onboarding.RoleScreen
import com.pillcheck.ui.onboarding.WatcherScanScreen
import com.pillcheck.ui.patient.CaptureScreen
import com.pillcheck.ui.patient.EnrollScreen
import com.pillcheck.ui.patient.HistoryScreen
import com.pillcheck.ui.patient.HomeSetupScreen
import com.pillcheck.ui.patient.MedsScreen
import com.pillcheck.ui.patient.ScheduleScreen
import com.pillcheck.ui.patient.SettingsScreen
import com.pillcheck.ui.patient.TodayScreen
import com.pillcheck.ui.watcher.WatcherSettingsScreen
import com.pillcheck.ui.watcher.WatcherTodayScreen

@Composable
fun PillCheckNavHost(
    role: Role,
    onboarded: Boolean,
    initialCaptureEventId: String?,
    onCaptureHandled: () -> Unit,
) {
    val navController = rememberNavController()

    val start = when {
        role == Role.UNSET -> Routes.ROLE
        !onboarded && role == Role.PATIENT -> Routes.PERMISSIONS
        !onboarded && role == Role.WATCHER -> Routes.PAIR_WATCHER
        role == Role.WATCHER -> Routes.WATCHER_TODAY
        else -> Routes.TODAY
    }

    // The reminder's "Take now" is the hot path: it should not stop at Today first.
    LaunchedEffect(initialCaptureEventId) {
        val eventId = initialCaptureEventId ?: return@LaunchedEffect
        if (role == Role.PATIENT) navController.navigate(Routes.capture(eventId))
        onCaptureHandled()
    }

    NavHost(navController = navController, startDestination = start) {
        composable(Routes.ROLE) {
            RoleScreen(
                onPatient = { navController.navigate(Routes.PAIR_PATIENT) },
                onWatcher = { navController.navigate(Routes.PAIR_WATCHER) },
            )
        }

        composable(Routes.PAIR_PATIENT) {
            PatientPairScreen(onDone = { navController.navigate(Routes.PERMISSIONS) })
        }

        composable(Routes.PAIR_WATCHER) {
            WatcherScanScreen(onPaired = { navController.navigate(Routes.PERMISSIONS) })
        }

        composable(Routes.PERMISSIONS) {
            PermissionsScreen(
                role = role,
                onDone = {
                    val next = if (role == Role.WATCHER) Routes.WATCHER_TODAY else Routes.TODAY
                    navController.navigate(next) {
                        popUpTo(0)
                    }
                },
            )
        }

        composable(Routes.TODAY) {
            TodayScreen(
                onTakeDose = { eventId -> navController.navigate(Routes.capture(eventId)) },
                onOpenSchedule = { navController.navigate(Routes.SCHEDULE) },
                onOpenMeds = { navController.navigate(Routes.MEDS) },
                onOpenHistory = { navController.navigate(Routes.HISTORY) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
            )
        }

        composable(
            route = "${Routes.CAPTURE}?eventId={eventId}",
            arguments = listOf(
                navArgument("eventId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = ""
                },
            ),
        ) { entry ->
            CaptureScreen(
                eventId = entry.arguments?.getString("eventId")?.takeIf { it.isNotBlank() },
                onFinished = {
                    if (!navController.popBackStack()) {
                        navController.navigate(Routes.TODAY) { popUpTo(0) }
                    }
                },
            )
        }

        composable(Routes.MEDS) {
            MedsScreen(
                onEnroll = { medId -> navController.navigate(Routes.enroll(medId)) },
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = "${Routes.ENROLL}/{medId}",
            arguments = listOf(navArgument("medId") { type = NavType.StringType }),
        ) { entry ->
            EnrollScreen(
                medId = entry.arguments?.getString("medId").orEmpty(),
                onDone = { navController.popBackStack(Routes.MEDS, inclusive = false) },
            )
        }

        composable(Routes.SCHEDULE) {
            ScheduleScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.HISTORY) {
            HistoryScreen(readOnly = false, onBack = { navController.popBackStack() })
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                onOpenHome = { navController.navigate(Routes.HOME_SETUP) },
                onBack = { navController.popBackStack() },
                onUnpaired = { navController.popBackStack() },
            )
        }

        composable(Routes.HOME_SETUP) {
            HomeSetupScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.WATCHER_TODAY) {
            WatcherTodayScreen(
                onOpenHistory = { navController.navigate(Routes.WATCHER_HISTORY) },
                onOpenSettings = { navController.navigate(Routes.WATCHER_SETTINGS) },
            )
        }

        composable(Routes.WATCHER_HISTORY) {
            HistoryScreen(readOnly = true, onBack = { navController.popBackStack() })
        }

        composable(Routes.WATCHER_SETTINGS) {
            WatcherSettingsScreen(
                onBack = { navController.popBackStack() },
                onRepair = { navController.navigate(Routes.PAIR_WATCHER) },
            )
        }
    }
}

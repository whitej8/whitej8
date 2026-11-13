package com.pillcheck.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.Place
import com.pillcheck.domain.TravelEnd
import com.pillcheck.home.TravelMode
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DATE = DateTimeFormatter.ofPattern("EEE d MMM")

/**
 * Home, travel mode, and the travel home. Wi-Fi first, geofence as backup, manual always
 * available, and no added hardware.
 *
 * Home is matched by router ID so a neighbour's identically named network does not count; a
 * travel home is matched by network *name*, because hotels serve one name from many access
 * points. Both stay on this phone.
 */
@Composable
fun PlacesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }

    var message by remember { mutableStateOf<String?>(null) }
    var prompt by remember { mutableStateOf<TravelMode.Prompt>(TravelMode.Prompt.None) }
    var locationGranted by remember { mutableStateOf(graph.presence.hasLocationPermission) }

    val places by produceState(initialValue = emptyList<Place>()) {
        graph.places.observe().collect { value = it }
    }
    val travelMode by produceState(initialValue = false) {
        graph.settings.travelMode.collect { value = it }
    }

    val foreground = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { locationGranted = graph.presence.hasLocationPermission }
    val background = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    // The GPS check the spec describes: run it when this screen opens.
    LaunchedEffect(locationGranted, travelMode) {
        if (locationGranted) prompt = graph.travel.evaluate()
    }

    val wifi = remember(locationGranted) { graph.presence.currentWifi() }
    val home = places.firstOrNull { !it.isTravel }
    val travelHome = places.firstOrNull { it.isTravel }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Places", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(16.dp))

        if (!locationGranted) {
            SectionCard("Location") {
                Caption(
                    "Android needs location permission to read which Wi-Fi network this phone " +
                        "is on. It is used only on this phone, for home and travel checks, and " +
                        "it never goes into a text or the log.",
                )
                Spacer(Modifier.height(12.dp))
                PrimaryAction("Allow location") {
                    foreground.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        SectionCard("Home") {
            Caption(
                home?.let { place ->
                    buildString {
                        append(place.wifiSsid?.let { "Wi-Fi \"$it\"" } ?: "No Wi-Fi saved")
                        if (place.latitude != null) append(" · pin set")
                    }
                } ?: "Not set. Take at home stays hidden until it is.",
            )
            Spacer(Modifier.height(8.dp))
            Caption(
                wifi?.ssid?.let { "This phone is on \"$it\" right now." }
                    ?: "Not on Wi-Fi, or location permission is missing.",
            )
            Spacer(Modifier.height(12.dp))
            PrimaryAction(
                text = "Use where I am as home",
                enabled = locationGranted,
                onClick = {
                    scope.launch {
                        val location = graph.travel.lastLocation()
                        graph.places.saveHome(
                            wifiSsid = wifi?.ssid,
                            wifiBssid = wifi?.bssid,
                            latitude = location?.latitude,
                            longitude = location?.longitude,
                        )
                        graph.travel.syncFences()
                        message = "Saved. Home is matched by router ID, not just the name."
                    }
                },
            )
            if (home != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        background.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Allow location all the time") }
                Caption(
                    "Needed for arrival detection while the app is closed. Asked separately by " +
                        "Android.",
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        when (val current = prompt) {
            is TravelMode.Prompt.AskTraveling -> SectionCard("Are you traveling?") {
                Caption("This phone is about ${current.milesFromHome} miles from home.")
                Spacer(Modifier.height(12.dp))
                PrimaryAction("Yes, I'm traveling") {
                    scope.launch {
                        graph.travel.acceptTraveling()
                        prompt = graph.travel.evaluate()
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            graph.travel.declineTraveling()
                            prompt = TravelMode.Prompt.None
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("No") }
            }

            is TravelMode.Prompt.AskSetHome -> SectionCard("Set this as home for now?") {
                Caption(
                    current.wifiSsid?.let { "Saves \"$it\" and a pin as your travel home." }
                        ?: "Saves a pin here as your travel home.",
                )
                Spacer(Modifier.height(12.dp))
                PrimaryAction("Use this as home for now") {
                    scope.launch {
                        graph.travel.setCurrentAsTravelHome()
                        prompt = graph.travel.evaluate()
                    }
                }
            }

            TravelMode.Prompt.AskEnd -> SectionCard(
                "When do you return home, or move to your next location?",
            ) {
                TravelEndPicker(
                    today = today,
                    onPick = { kind, date ->
                        scope.launch {
                            graph.travel.setEnd(kind, date)
                            prompt = graph.travel.evaluate()
                        }
                    },
                )
            }

            TravelMode.Prompt.AskNextLocation -> SectionCard("At your next location?") {
                Caption("Set the new home network for where you're staying now.")
                Spacer(Modifier.height(12.dp))
                PrimaryAction("Set new home network") {
                    scope.launch {
                        graph.travel.setCurrentAsTravelHome()
                        prompt = graph.travel.evaluate()
                    }
                }
            }

            TravelMode.Prompt.None -> SectionCard("Travel mode") {
                Caption(
                    if (travelMode) {
                        "On. Your real home stays saved the whole time."
                    } else {
                        "Off. You'll be asked when this phone is far from home."
                    },
                )
                if (travelHome != null) {
                    Spacer(Modifier.height(8.dp))
                    Caption(
                        buildString {
                            append("Staying at ${travelHome.label}")
                            travelHome.endDate?.let { append(" until ${DATE.format(it)}") }
                            travelHome.endKind?.let {
                                append(
                                    if (it == TravelEnd.RETURN_HOME) " (then home)"
                                    else " (then next location)",
                                )
                            }
                        },
                    )
                }
                if (travelMode) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                graph.travel.endTravelMode()
                                prompt = graph.travel.evaluate()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("End travel mode") }
                } else if (locationGranted) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                graph.travel.acceptTraveling()
                                prompt = graph.travel.evaluate()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Start travel mode") }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Saved places") {
            if (places.isEmpty()) Caption("Nothing saved yet.")
            places.forEach { place ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(place.label, style = MaterialTheme.typography.bodyLarge)
                        Caption(
                            buildString {
                                append(if (place.isTravel) "Travel" else "Home")
                                place.wifiSsid?.let { append(" · $it") }
                                if (place.latitude != null) append(" · pin")
                                place.endDate?.let { append(" · until ${DATE.format(it)}") }
                            },
                        )
                    }
                    OutlinedButton(onClick = {
                        scope.launch {
                            graph.places.delete(place.id)
                            graph.travel.syncFences()
                        }
                    }) { Text("Remove") }
                }
                HorizontalDivider()
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("If detection misses") {
            Caption("\"I'm home\" starts a held alarm immediately.")
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = { scope.launch { graph.coordinator.onHomeArrival() } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("I'm home") }
        }

        message?.let {
            Spacer(Modifier.height(12.dp))
            SectionCard { Caption(it) }
        }

        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun TravelEndPicker(today: LocalDate, onPick: (TravelEnd, LocalDate) -> Unit) {
    var days by remember { mutableStateOf(3) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Caption("In $days day(s): ${DATE.format(today.plusDays(days.toLong()))}")
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { days = (days - 1).coerceAtLeast(1) }) { Text("−") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { days = (days + 1).coerceAtMost(120) }) { Text("+") }
        }
        Spacer(Modifier.height(12.dp))
        PrimaryAction("I return home then") {
            onPick(TravelEnd.RETURN_HOME, today.plusDays(days.toLong()))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { onPick(TravelEnd.NEXT_LOCATION, today.plusDays(days.toLong())) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("I move to my next location then") }
    }
}

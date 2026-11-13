package com.pillcheck.ui.patient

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
import com.pillcheck.domain.HomePlace
import com.pillcheck.home.TripHomeManager
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.SettingToggle
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DATE = DateTimeFormatter.ofPattern("EEE d MMM")

/**
 * Home detection setup. Wi-Fi is the primary signal, a geofence is the backup, and the manual
 * "I'm home" button is always available -- no added hardware, only her phone and the Wi-Fi she
 * already uses.
 */
@Composable
fun HomeSetupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    var message by remember { mutableStateOf<String?>(null) }

    val homes by produceState(initialValue = emptyList<HomePlace>()) {
        graph.homes.observeHomes().collect { value = it }
    }
    val calendarEnabled by produceState(initialValue = false) {
        graph.settings.calendarTripHomes.collect { value = it }
    }
    val wifi = remember { graph.presence.currentWifi() }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Home", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(16.dp))

        SectionCard("This phone's Wi-Fi") {
            Caption(
                wifi?.ssid?.let { "Connected to $it" }
                    ?: "Not on Wi-Fi, or location permission is missing.",
            )
            Spacer(Modifier.height(12.dp))
            PrimaryAction(
                text = "Use this as home",
                enabled = wifi?.ssid != null,
                onClick = {
                    scope.launch {
                        val place = graph.homes.realHome()
                        graph.homes.saveRealHome(
                            wifiSsid = wifi?.ssid,
                            wifiBssid = wifi?.bssid,
                            latitude = place?.latitude,
                            longitude = place?.longitude,
                        )
                        graph.tripHomes.syncFences()
                        message = "Saved. Real home is matched by router ID, not just the name."
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            Caption(
                "Android needs location \"Allow all the time\" to read which Wi-Fi you're on. " +
                    "The network name and the pin stay on this phone.",
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("On a trip") {
            Caption(
                "\"Home\" becomes wherever you're staying. Your real home stays active the " +
                    "whole time, and a trip home expires on its own.",
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val until = TripHomeManager.defaultTripEnd(zone)
                        val place = graph.tripHomes.setCurrentLocationAsTripHome(
                            label = wifi?.ssid ?: "Trip",
                            until = until,
                        )
                        message = if (place == null) {
                            "Need either Wi-Fi or a location fix to set a trip home."
                        } else {
                            "Trip home set until ${DATE.format(until.atZone(zone))}."
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Set current location as home") }

            SettingToggle(
                title = "Use calendar reservations",
                subtitle = "Hotel and Airbnb bookings on your calendar become trip homes automatically.",
                checked = calendarEnabled,
                onCheckedChange = { enabled ->
                    scope.launch {
                        graph.settings.setCalendarTripHomes(enabled)
                        if (enabled) {
                            val created = graph.tripHomes.importFromCalendar()
                            message = if (created.isEmpty()) {
                                "No reservations found in the next 60 days."
                            } else {
                                "Added ${created.size} trip home(s) from your calendar."
                            }
                        }
                    }
                },
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Saved places") {
            if (homes.isEmpty()) {
                Caption("Nothing saved yet. \"Take at home\" stays hidden until there is.")
            }
            homes.forEach { place ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(place.label, style = MaterialTheme.typography.bodyLarge)
                        Caption(
                            buildString {
                                append(if (place.isTrip) "Trip" else "Real home")
                                place.wifiSsid?.let { append(" · $it") }
                                if (place.latitude != null) append(" · pin set")
                                place.expiresAt?.let {
                                    append(" · until ${DATE.format(it.atZone(zone))}")
                                }
                            },
                        )
                    }
                    OutlinedButton(onClick = {
                        scope.launch {
                            graph.homes.delete(place.id)
                            graph.tripHomes.syncFences()
                        }
                    }) { Text("Remove") }
                }
                HorizontalDivider()
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("If detection misses") {
            Caption("The \"I'm home\" button starts the alarm immediately.")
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

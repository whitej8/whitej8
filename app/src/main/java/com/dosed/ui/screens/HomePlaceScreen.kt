package com.dosed.ui.screens

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.data.db.entities.PlaceEntity
import com.dosed.home.HomeState
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.appViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class HomeViewModel(private val app: DosedApp) : ViewModel() {

    data class State(
        val wifi: HomeState.Wifi = HomeState.Wifi.NotConnected,
        val home: PlaceEntity? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = State(wifi = app.home.wifi(), home = app.home.home())
        }
    }

    /** One home at a time, so setting this one replaces the old. */
    fun setHome() {
        val connected = _state.value.wifi as? HomeState.Wifi.Connected ?: return
        viewModelScope.launch {
            app.database.places().clear()
            app.database.places().put(
                PlaceEntity(
                    label = "Home",
                    wifiName = connected.name,
                    routerId = connected.routerId,
                ),
            )
            refresh()
        }
    }

    fun forgetHome() {
        viewModelScope.launch {
            app.database.places().clear()
            refresh()
        }
    }

    /** The manual way in, for when arrival was never detected. */
    fun imHome() {
        viewModelScope.launch { app.home.arrivedHome() }
    }
}

/**
 * Home, by the Wi-Fi network the phone is on and nothing else.
 *
 * The four states each get their own words, because each has a different fix and the previous
 * build served all of them with one message that fitted none (SPEC.md section 10).
 */
@Composable
fun HomePlaceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as DosedApp
    val model: HomeViewModel = viewModel(factory = appViewModelFactory(app) { HomeViewModel(it) })
    val state by model.state.collectAsState()

    val askLocation = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { model.refresh() }

    DosedScreen(title = "Home", onBack = onBack) {
        when (val wifi = state.wifi) {
            HomeState.Wifi.Off -> Fix(
                title = "Wi-Fi is off.",
                body = "Dosed cannot tell when you get home while it is off.",
                action = "Turn on Wi-Fi",
            ) {
                // The app cannot switch the radio on: setWifiEnabled has done nothing for
                // third-party apps since Android 10. The system's own panel is one tap away.
                runCatching {
                    context.startActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
                }
            }

            HomeState.Wifi.NeedsLocationPermission -> Fix(
                title = "Android will not say which network this phone is on.",
                body = "That needs location permission. No location is read or kept: only the " +
                    "name of the network.",
                action = "Allow it",
            ) {
                askLocation.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ),
                )
            }

            HomeState.Wifi.NotConnected -> Fix(
                title = "Wi-Fi is on but not connected to anything.",
                body = "Join the network you want to call home.",
                action = "Open Wi-Fi settings",
            ) {
                runCatching {
                    context.startActivity(Intent(Settings.Panel.ACTION_WIFI))
                }
            }

            is HomeState.Wifi.Connected -> Travelling(
                networkName = wifi.name ?: "this network",
                replaces = state.home?.wifiName,
                onSetHome = model::setHome,
            )
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "HOME NOW",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider()
        val home = state.home
        if (home == null) {
            Text(
                text = "No home set, so a dose is never held for one.",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(home.wifiName ?: "Unnamed network", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = home.routerId ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = model::forgetHome) { Text("Forget") }
            }
        }

        Text(
            text = "Dosed reads which Wi-Fi network the phone is on, and uses that alone to tell " +
                "when you are home. No location data is read or kept.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = model::imHome,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("I'm home") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Fix(title: String, body: String, action: String, onAction: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )
            Button(onClick = onAction, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text(action)
            }
        }
    }
}

/**
 * Re-homing by hand. Not travel mode coming back: no distance trigger, no calendar, no trip
 * state, and no expiry. One network, replaced when the person says so.
 */
@Composable
private fun Travelling(networkName: String, replaces: String?, onSetHome: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Are you travelling?", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "A dose held for home waits for the network you call home. Make this one " +
                    "home while you are away, and change it back when you get in.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
            )
            Text(
                text = networkName,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            Text(
                text = replaces?.let { "Setting this replaces $it." }
                    ?: "The network you are on now.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            Button(onClick = onSetHome, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text("Set this as home")
            }
        }
    }
}

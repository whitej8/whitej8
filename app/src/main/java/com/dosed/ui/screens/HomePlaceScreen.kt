package com.dosed.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.dosed.ui.common.Banner
import com.dosed.ui.common.BannerKind
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.PrimaryButton
import com.dosed.ui.common.QuietButton
import com.dosed.ui.common.SectionLabel
import com.dosed.ui.common.appViewModelFactory
import com.dosed.ui.common.dosed
import com.dosed.ui.common.openWifiPanel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class HomeViewModel(private val app: DosedApp) : ViewModel() {

    data class State(
        val wifi: HomeState.Wifi = HomeState.Wifi.NotConnected,
        val home: PlaceEntity? = null,
        val onItNow: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = State(
                wifi = app.home.wifi(),
                home = app.home.home(),
                onItNow = app.home.isAtHome(),
            )
        }
    }

    /** One home at a time, so this replaces whatever was there. */
    fun setHome() {
        viewModelScope.launch {
            app.home.setHome()
            refresh()
        }
    }

}

/**
 * Home: the network you are on when you are in.
 *
 * **It asks nothing about where you are, and it cannot.** There is no location permission behind
 * this screen, so there is no list of network names either: Android treats a network's name as
 * location data. What the app can read, and does, is how the connection describes itself, and
 * that is enough to know this is the same network as last time (SPEC.md section 10).
 *
 * So the question is not "which network is home" but "are you at home now", asked once, while
 * standing in the house.
 */
@Composable
fun HomePlaceScreen(onBack: () -> Unit, onContinue: (() -> Unit)? = null) {
    val context = LocalContext.current
    val app = context.applicationContext as DosedApp
    val model: HomeViewModel = viewModel(factory = appViewModelFactory(app) { HomeViewModel(it) })
    val state by model.state.collectAsState()
    val connected = state.wifi as? HomeState.Wifi.Connected

    DosedScreen(title = "Home", onBack = onBack) {
        Text(
            text = "I can hold a dose until you get home. To know when that is, I need to " +
                "recognize your own Wi-Fi.",
            style = MaterialTheme.typography.bodyLarge,
        )

        when (state.wifi) {
            HomeState.Wifi.Off -> Banner(
                kind = BannerKind.Warn,
                text = "Wi-Fi is off.",
                detail = "I can't tell when you get home while it is off.",
                actionLabel = "Turn on",
                // The app cannot switch the radio on: setWifiEnabled has done nothing for
                // third-party apps since Android 10. The system's own panel is one tap away.
                onAction = { context.openWifiPanel() },
            )

            HomeState.Wifi.NotConnected -> Banner(
                kind = BannerKind.Info,
                text = "Not on a Wi-Fi network.",
                detail = "Join the one you use at home, then set it here.",
                actionLabel = "Wi-Fi",
                onAction = { context.openWifiPanel() },
            )

            is HomeState.Wifi.Connected -> Unit
        }

        state.home?.let { home ->
            SectionLabel("Home now")
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(home.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (state.onItNow) {
                            "You are on it now"
                        } else {
                            "You are somewhere else now"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = dosed().muted,
                    )
                }
                // No Forget here. "Make this network home instead" already replaces the one
                // that is stored, and setHome clears the old row before writing, so a button
                // whose only distinct effect is to leave no home at all earns nothing
                // (user, 2026-12-04).
            }
        }

        if (connected != null && !state.onItNow) {
            Spacer(Modifier.height(4.dp))
            // Travelling is the same gesture: the network you are on becomes home until you say
            // otherwise. No distance trigger, no trip state, no expiry.
            PrimaryButton(
                if (state.home == null) {
                    "I am at home, use this network"
                } else {
                    "Make this network home instead"
                },
            ) { model.setHome() }
            Text(
                text = "Tap this while you are at home. DOSED remembers how the connection " +
                    "describes itself, not what it is called.",
                style = MaterialTheme.typography.bodySmall,
                color = dosed().muted,
            )
        }

        Text(
            text = "DOSED reads the gateway and DNS of the network you are on, and uses that " +
                "alone to tell when you are home. No location is read or kept, and neither is " +
                "the network's name.",
            style = MaterialTheme.typography.bodySmall,
            color = dosed().muted,
            modifier = Modifier.padding(top = 6.dp),
        )

        onContinue?.let {
            QuietButton(if (state.home == null) "Skip this" else "Carry on") { it() }
        }
    }
}

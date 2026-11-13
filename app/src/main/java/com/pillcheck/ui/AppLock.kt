package com.pillcheck.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction

/** Optional biometric lock on app open. Protects the photos and the med list on her phone. */
@Composable
fun AppLockGate(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity

    LaunchedEffect(Unit) {
        if (activity == null) {
            onUnlocked()
            return@LaunchedEffect
        }
        prompt(activity, onUnlocked)
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Pill Check is locked", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Caption("Unlock to see the med list, the log and the photos.")
        Spacer(Modifier.height(24.dp))
        PrimaryAction("Unlock") {
            activity?.let { prompt(it, onUnlocked) } ?: onUnlocked()
        }
    }
}

private fun prompt(activity: FragmentActivity, onUnlocked: () -> Unit) {
    val allowed = BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL
    val manager = BiometricManager.from(activity)
    if (manager.canAuthenticate(allowed) != BiometricManager.BIOMETRIC_SUCCESS) {
        // Nothing enrolled on the phone: a lock we cannot enforce must not lock her out.
        onUnlocked()
        return
    }
    val executor = ContextCompat.getMainExecutor(activity)
    val biometricPrompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onUnlocked()
            }
        },
    )
    biometricPrompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Pill Check")
            .setAllowedAuthenticators(allowed)
            .build(),
    )
}

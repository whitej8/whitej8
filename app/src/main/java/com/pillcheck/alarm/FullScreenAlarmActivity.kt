package com.pillcheck.alarm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pillcheck.MainActivity
import com.pillcheck.PillCheckApp
import com.pillcheck.ui.theme.PillCheckTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Optional full-screen alarm, shown over the lock screen when they have turned it on and granted
 * USE_FULL_SCREEN_INTENT in system settings. Same three choices as the notification.
 */
class FullScreenAlarmActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val eventId = intent.getStringExtra(EXTRA_EVENT_ID) ?: run { finish(); return }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Take pills"
        val body = intent.getStringExtra(EXTRA_BODY).orEmpty()
        val graph = PillCheckApp.graph(this)
        val scope = CoroutineScope(Dispatchers.Default)

        setContent {
            PillCheckTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(title, style = androidx.compose.material3.MaterialTheme.typography.headlineMedium)
                        Text(body, modifier = Modifier.padding(top = 8.dp, bottom = 32.dp))
                        Button(
                            onClick = {
                                startActivity(MainActivity.captureIntent(this@FullScreenAlarmActivity, eventId))
                                finish()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Take now") }
                        OutlinedButton(
                            onClick = {
                                scope.launch { graph.coordinator.onDelay(eventId) }
                                finish()
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        ) { Text("Delay") }
                        OutlinedButton(
                            onClick = {
                                scope.launch { graph.coordinator.onTakeAtHome(eventId) }
                                finish()
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        ) { Text("Take at home") }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_EVENT_ID = "eventId"
        const val EXTRA_TITLE = "title"
        const val EXTRA_BODY = "body"
    }
}

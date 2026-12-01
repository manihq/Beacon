package com.maniramesh.beacon.sample

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.maniramesh.beacon.Beacon

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Beacon.track("screen_viewed", mapOf("screen" to "home"))

        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    DemoScreen()
                }
            }
        }
    }
}

@Composable
private fun DemoScreen() {
    var tracked by rememberSaveable { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Beacon sample", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Events are batched in fives and printed to Logcat (tag BeaconSample). " +
                "Turn on airplane mode to see them wait on disk until you're back online.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text("Tracked this session: $tracked")

        Button(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                Beacon.track("button_tapped", mapOf("count" to tracked + 1))
                tracked++
            },
        ) { Text("Track an event") }

        Button(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                Beacon.track(
                    "purchase_completed",
                    mapOf("sku" to "pro_yearly", "price" to 1499.0, "currency" to "INR", "tags" to listOf("promo")),
                )
                tracked++
            },
        ) { Text("Track a purchase") }

        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { Beacon.identify("user-42") }) {
            Text("Identify as user-42")
        }
        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { Beacon.flush() }) {
            Text("Flush now")
        }
        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { Beacon.reset() }) {
            Text("Reset (log out)")
        }

        var optedOut by rememberSaveable { mutableStateOf(Beacon.isOptedOut()) }
        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (optedOut) Beacon.optIn() else Beacon.optOut()
                optedOut = Beacon.isOptedOut()
            },
        ) { Text(if (optedOut) "Opt back in" else "Opt out (deletes queued events)") }
    }
}

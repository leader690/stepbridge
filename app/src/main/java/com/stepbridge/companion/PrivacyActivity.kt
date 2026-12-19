package com.stepbridge.companion

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("StepBridge privacy", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "StepBridge reads only your daily step totals and walking distance from " +
                            "Health Connect, read-only. It does not read GPS routes, heart rate, " +
                            "sleep or any other category."
                    )
                    Text(
                        "Data leaves your phone only if you enter a server URL and tap Sync. " +
                            "It is sent to that server alone. You can revoke access at any time " +
                            "in Health Connect settings."
                    )
                }
            }
        }
    }
}

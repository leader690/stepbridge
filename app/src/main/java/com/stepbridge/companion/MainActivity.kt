package com.stepbridge.companion

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val permissions = ActivityReader.permissions

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StepBridgeScreen() }
    }

    private fun openHealthConnectInstall() {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.apps.healthdata"))
            )
        } catch (e: ActivityNotFoundException) {
            // No Play Store: nothing more we can do; the status text already explains the problem.
        }
    }

    @Composable
    private fun StepBridgeScreen() {
        val prefs = remember { getSharedPreferences("stepbridge", MODE_PRIVATE) }
        var status by remember { mutableStateOf("Connect to Health Connect to begin.") }
        var rows by remember { mutableStateOf<List<DailyActivity>>(emptyList()) }
        var busy by remember { mutableStateOf(false) }
        var serverUrl by remember { mutableStateOf(prefs.getString("server_url", "") ?: "") }
        var token by remember { mutableStateOf(prefs.getString("token", "") ?: "") }

        val permissionLauncher = rememberLauncherForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) { granted ->
            status = if (granted.containsAll(permissions)) {
                "Read access granted. Tap Refresh."
            } else {
                "Permission not granted. Steps and Distance read access are both required."
            }
        }

        fun connect() {
            val sdk = HealthConnectClient.getSdkStatus(this)
            if (sdk == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED) {
                status = "Health Connect needs an update. Opening Play Store."
                openHealthConnectInstall()
                return
            }
            if (sdk != HealthConnectClient.SDK_AVAILABLE) {
                status = "Health Connect is not available on this device."
                return
            }
            val client = HealthConnectClient.getOrCreate(this)
            lifecycleScope.launch {
                try {
                    val granted = client.permissionController.getGrantedPermissions()
                    if (granted.containsAll(permissions)) {
                        status = "Connected. Tap Refresh to read your activity."
                    } else {
                        permissionLauncher.launch(permissions)
                    }
                } catch (e: Exception) {
                    status = "Could not check permissions: ${e.message ?: "unknown error"}"
                }
            }
        }

        fun refresh() {
            if (busy) return
            busy = true
            lifecycleScope.launch {
                try {
                    if (HealthConnectClient.getSdkStatus(this@MainActivity) != HealthConnectClient.SDK_AVAILABLE) {
                        status = "Health Connect is not available or needs an update."
                        return@launch
                    }
                    val client = HealthConnectClient.getOrCreate(this@MainActivity)
                    val granted = client.permissionController.getGrantedPermissions()
                    if (!granted.containsAll(permissions)) {
                        status = "Please connect and grant Steps + Distance read permissions first."
                        return@launch
                    }
                    val result = ActivityReader.readLastDays(client, 30)
                    rows = result
                    status = "Updated ${rows.size} days from Health Connect."
                } catch (e: Exception) {
                    status = "Could not read Health Connect: ${e.message ?: "unknown error"}"
                } finally {
                    busy = false
                }
            }
        }

        fun sync() {
            if (busy) return
            val url = serverUrl.trim()
            val tok = token.trim()
            if (!url.startsWith("https://")) {
                status = "Server URL must start with https://"
                return
            }
            if (tok.isEmpty()) {
                status = "Enter the API token first."
                return
            }
            if (rows.isEmpty()) {
                status = "Tap Refresh first so there is data to sync."
                return
            }
            prefs.edit().putString("server_url", url).putString("token", tok).apply()
            busy = true
            lifecycleScope.launch {
                status = try {
                    Uploader.upload(url, tok, rows)
                } catch (e: Exception) {
                    "Sync failed: ${e.message ?: e.javaClass.simpleName}"
                } finally {
                    busy = false
                }
            }
        }

        MaterialTheme {
            Scaffold { padding ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 20.dp)
                ) {
                    item {
                        Text("StepBridge", style = MaterialTheme.typography.headlineLarge)
                        Text("Daily steps & walking distance", style = MaterialTheme.typography.titleMedium)
                        Text("Read-only access. No GPS routes or unrelated health data.")
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { connect() }) { Text("Connect") }
                            OutlinedButton(onClick = { refresh() }, enabled = !busy) {
                                Text(if (busy) "Working…" else "Refresh")
                            }
                        }
                    }
                    item { Text(status, style = MaterialTheme.typography.bodySmall) }
                    item {
                        val today = rows.lastOrNull()
                        if (today != null) {
                            Card {
                                Column(Modifier.padding(16.dp)) {
                                    Text("Today · ${today.date}", style = MaterialTheme.typography.titleMedium)
                                    Text("${today.steps} steps", style = MaterialTheme.typography.headlineMedium)
                                    Text("%.2f km walking distance".format(today.distanceMeters / 1000.0))
                                }
                            }
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Server (for Claude / ChatGPT access)", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = serverUrl,
                                onValueChange = { serverUrl = it },
                                label = { Text("https://your-server.example.com") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = token,
                                onValueChange = { token = it },
                                label = { Text("API token") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { sync() }, enabled = !busy && rows.isNotEmpty()) {
                                    Text("Sync to server")
                                }
                                OutlinedButton(
                                    onClick = { shareActivity(rows) },
                                    enabled = rows.isNotEmpty()
                                ) { Text("Export JSON") }
                            }
                        }
                    }
                    item { Text("Last 30 days", style = MaterialTheme.typography.titleLarge) }
                    items(rows.reversed()) { item ->
                        ListItem(
                            headlineContent = { Text(item.date) },
                            supportingContent = {
                                Text("${item.steps} steps · %.2f km".format(item.distanceMeters / 1000.0))
                            }
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    private fun shareActivity(rows: List<DailyActivity>) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "StepBridge activity history")
            putExtra(Intent.EXTRA_TEXT, Uploader.toJson(rows))
        }
        startActivity(Intent.createChooser(intent, "Share activity summary"))
    }
}

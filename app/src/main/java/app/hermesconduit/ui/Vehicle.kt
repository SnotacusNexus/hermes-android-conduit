package app.hermesconduit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hermesconduit.ConduitUiState
import app.hermesconduit.ConduitViewModel
import app.hermesconduit.car.CarAutoBridge
import app.hermesconduit.car.VEHICLE_STATUS_NOT_RECEIVED
import app.hermesconduit.car.VehicleTelemetry
import app.hermesconduit.car.carStatusLabel
import app.hermesconduit.car.fuelBatteryDisplay
import app.hermesconduit.car.lowEnergyWarning
import app.hermesconduit.car.modelDisplay
import app.hermesconduit.car.modelStatus
import app.hermesconduit.car.odometerDisplay
import app.hermesconduit.car.rangeDisplay
import app.hermesconduit.car.speedDisplay
import androidx.car.app.hardware.common.CarValue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phone "Vehicle" screen (docs/CONTRACT_VEHICLE_OBD.md §4.2, Tier 0 slice): shows the Android
 * Auto CarInfo telemetry held by [CarAutoBridge] when an AA session is live, otherwise an empty
 * state. Read-only, no network calls, nothing persisted. Tier 1/2/3 sources are listed disabled.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VehicleScreen(state: ConduitUiState, vm: ConduitViewModel) {
    val telemetry by CarAutoBridge.vehicleTelemetry.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Vehicle") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeVehicle() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { CarAutoBridge.refreshVehicleTelemetry() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text("Vehicle data", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))

            if (telemetry.active) {
                val updated = formatVehicleUpdated(telemetry)
                Text(
                    "from Android Auto · read-only" + if (updated.isNotBlank()) " · updated $updated" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                telemetry.error?.takeIf { it.isNotBlank() }?.let { err ->
                    Spacer(Modifier.height(4.dp))
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(10.dp))
                VehicleTelemetryRow("Model", telemetry.modelDisplay(), telemetry.modelStatus())
                VehicleTelemetryRow("Speed", telemetry.speedDisplay(), telemetry.speedStatus)
                VehicleTelemetryRow("Fuel / Battery", telemetry.fuelBatteryDisplay(), telemetry.energyStatus)
                VehicleTelemetryRow("Range", telemetry.rangeDisplay(), telemetry.energyStatus)
                VehicleTelemetryRow("Odometer", telemetry.odometerDisplay(), telemetry.odometerStatus)
                if (telemetry.lowEnergyWarning()) {
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "Low energy warning",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { CarAutoBridge.refreshVehicleTelemetry() }) { Text("Refresh") }
            } else {
                Text(
                    "Connect Android Auto, or an adapter, to see vehicle data",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                telemetry.error?.takeIf { it.isNotBlank() }?.let { err ->
                    Spacer(Modifier.height(4.dp))
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { CarAutoBridge.refreshVehicleTelemetry() }) { Text("Refresh") }
            }

            Spacer(Modifier.height(20.dp))
            Text("Sources", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            VehicleSourceRow(
                "Android Auto (CarInfo) — read-only",
                if (telemetry.active) "Connected" else "Not connected",
            )
            VehicleSourceRow("OBD-II adapter (ELM327) — not set up yet", "Tier 1")
            VehicleSourceRow("Head-unit vehicle module — not set up yet", "Tier 2")
            Spacer(Modifier.height(8.dp))
            Text(
                "Android Auto only exposes a narrow, read-only telemetry window (model, speed, fuel/battery, range, odometer) and often reports some values as unavailable. Real OBD-II diagnostics need an adapter in the car's OBD-II port; CarInfo never reaches CAN.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VehicleTelemetryRow(label: String, value: String?, status: Int) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (value == null && status != CarValue.STATUS_SUCCESS && status != VEHICLE_STATUS_NOT_RECEIVED) {
                Text(
                    carStatusLabel(status),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            value ?: "—",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (value != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun VehicleSourceRow(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        Divider(Modifier.padding(top = 6.dp))
    }
}

private fun formatVehicleUpdated(t: VehicleTelemetry): String {
    if (t.updatedAt <= 0L) return ""
    return runCatching {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(t.updatedAt))
    }.getOrDefault("")
}

package app.hermesconduit.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Template

/**
 * Android Auto "Vehicle" screen: Tier 0 CarInfo telemetry, read-only
 * (docs/CONTRACT_VEHICLE_OBD.md §4.1/§4.3). Each row shows the value when its `CarValue`
 * status is `STATUS_SUCCESS`, otherwise `—` (not received yet) or "Not available on this car".
 * No writes/actuators and nothing that could clear codes — CarInfo exposes none.
 */
class CarVehicleScreen(carContext: CarContext) : Screen(carContext) {
    init {
        // Defensive: make sure the singleton bridge owns the CarInfo listeners for this session.
        CarAutoBridge.startVehicleTelemetry(carContext)
        CarAutoBridge.observeVehicle(this)
    }

    override fun onGetTemplate(): Template {
        val t = CarAutoBridge.vehicleTelemetry.value
        val list = ItemList.Builder()

        if (!t.active) {
            list.addItem(
                carRow(
                    "Android Auto CarInfo",
                    t.error?.takeIf { it.isNotBlank() } ?: "Not available from this host",
                ),
            )
        }

        list.addItem(
            telemetryRow("Model", t.modelDisplay(), t.modelStatus()),
        )
        list.addItem(
            telemetryRow("Speed", t.speedDisplay(), t.speedStatus),
        )
        list.addItem(
            telemetryRow("Fuel / Battery", t.fuelBatteryDisplay(), t.energyStatus),
        )
        list.addItem(
            telemetryRow("Range", t.rangeDisplay(), t.energyStatus),
        )
        list.addItem(
            telemetryRow("Odometer", t.odometerDisplay(), t.odometerStatus),
        )
        if (t.lowEnergyWarning()) {
            list.addItem(carRow("Low energy warning", "Energy is low"))
        }
        if (t.moving()) {
            list.addItem(carRow("Parked tools", "Parked tools are available while stopped"))
        }
        list.addItem(
            carRow(
                "Source",
                "Android Auto (CarInfo) — read-only" + if (t.updatedAt > 0) " · updated" else "",
            ),
        )

        return ListTemplate.Builder()
            .setTitle("Vehicle")
            .setHeaderAction(Action.BACK)
            .setSingleList(list.build())
            .build()
    }
}

private fun telemetryRow(title: String, value: String?, status: Int) = carRow(
    title,
    value ?: if (status == VEHICLE_STATUS_NOT_RECEIVED) "—" else "Not available on this car",
)

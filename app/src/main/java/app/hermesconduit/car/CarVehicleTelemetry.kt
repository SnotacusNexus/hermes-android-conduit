package app.hermesconduit.car

import androidx.car.app.CarContext
import androidx.car.app.OnRequestPermissionsListener
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.CarUnit
import androidx.car.app.hardware.common.CarValue
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.CarInfo
import androidx.car.app.hardware.info.EnergyLevel
import androidx.car.app.hardware.info.Mileage
import androidx.car.app.hardware.info.Model
import androidx.car.app.hardware.info.Speed
import androidx.core.content.ContextCompat
import java.util.Locale

/** Sentinel for "this CarValue hasn't reported yet" (CarValue statuses are 0..3). */
const val VEHICLE_STATUS_NOT_RECEIVED = -1

/**
 * Snapshot of Android Auto's Tier 0 vehicle telemetry (Car App Library `CarInfo`, Car API 3).
 * Every value carries the `CarValue` status it arrived with — `STATUS_SUCCESS` only means the
 * value is populated; anything else is surfaced as "not available on this car" instead of blank.
 * Read-only: CarInfo has no writes (docs/CONTRACT_VEHICLE_OBD.md §1.1/§4.1).
 */
data class VehicleTelemetry(
    val source: String = "",
    val active: Boolean = false,
    // fetchModel (no permission)
    val modelMake: String? = null,
    val modelMakeStatus: Int = VEHICLE_STATUS_NOT_RECEIVED,
    val modelName: String? = null,
    val modelNameStatus: Int = VEHICLE_STATUS_NOT_RECEIVED,
    val modelYear: Int? = null,
    val modelYearStatus: Int = VEHICLE_STATUS_NOT_RECEIVED,
    // addSpeedListener (CAR_SPEED)
    val speedRawMps: Float? = null,
    val speedDisplayMps: Float? = null,
    val speedUnit: Int = CarUnit.KILOMETERS_PER_HOUR,
    val speedStatus: Int = VEHICLE_STATUS_NOT_RECEIVED,
    // addEnergyLevelListener (CAR_FUEL)
    val fuelPercent: Float? = null,
    val batteryPercent: Float? = null,
    val energyIsLow: Boolean? = null,
    val energyIsLowStatus: Int = VEHICLE_STATUS_NOT_RECEIVED,
    val rangeMeters: Float? = null,
    val energyUnit: Int = CarUnit.KILOMETER,
    val energyStatus: Int = VEHICLE_STATUS_NOT_RECEIVED,
    // addMileageListener (CAR_MILEAGE)
    val odometerMeters: Float? = null,
    val odometerKm: Float? = null,
    val odometerUnit: Int = CarUnit.KILOMETER,
    val odometerStatus: Int = VEHICLE_STATUS_NOT_RECEIVED,
    val updatedAt: Long = 0L,
    val error: String? = null,
)

fun carStatusLabel(status: Int): String = when (status) {
    CarValue.STATUS_SUCCESS -> "success"
    CarValue.STATUS_UNIMPLEMENTED -> "not implemented"
    CarValue.STATUS_UNAVAILABLE -> "unavailable"
    CarValue.STATUS_UNKNOWN -> "unknown"
    VEHICLE_STATUS_NOT_RECEIVED -> "not received"
    else -> "unknown"
}

private fun pickStatus(vararg statuses: Int): Int {
    val known = statuses.filter { it != VEHICLE_STATUS_NOT_RECEIVED }
    if (known.isEmpty()) return VEHICLE_STATUS_NOT_RECEIVED
    return known.maxOrNull() ?: VEHICLE_STATUS_NOT_RECEIVED
}

fun VehicleTelemetry.modelStatus(): Int = when {
    modelMakeStatus == CarValue.STATUS_SUCCESS ||
        modelNameStatus == CarValue.STATUS_SUCCESS ||
        modelYearStatus == CarValue.STATUS_SUCCESS -> CarValue.STATUS_SUCCESS
    else -> pickStatus(modelMakeStatus, modelNameStatus, modelYearStatus)
}

fun VehicleTelemetry.modelDisplay(): String? {
    if (modelStatus() != CarValue.STATUS_SUCCESS) return null
    val make = modelMake?.takeIf { modelMakeStatus == CarValue.STATUS_SUCCESS && it.isNotBlank() }
    val name = modelName?.takeIf { modelNameStatus == CarValue.STATUS_SUCCESS && it.isNotBlank() }
    val year = modelYear?.takeIf { modelYearStatus == CarValue.STATUS_SUCCESS && it > 0 }
    val parts = listOfNotNull(year?.toString(), make, name?.takeIf { it != make })
    return parts.joinToString(" ").takeIf { it.isNotBlank() }
}

private fun speedUnitLabel(unit: Int): String = when (unit) {
    CarUnit.MILES_PER_HOUR -> "mph"
    CarUnit.METERS_PER_SEC -> "m/s"
    else -> "km/h"
}

private fun convertSpeed(mps: Float, unit: Int): Float = when (unit) {
    CarUnit.MILES_PER_HOUR -> mps * 2.2369363f
    CarUnit.METERS_PER_SEC -> mps
    else -> mps * 3.6f
}

/** Display speed + raw speed (when they differ) in the host-reported unit. Null unless SUCCESS. */
fun VehicleTelemetry.speedDisplay(): String? {
    if (speedStatus != CarValue.STATUS_SUCCESS) return null
    val unit = speedUnit
    val label = speedUnitLabel(unit)
    val display = speedDisplayMps?.takeIf { it.isFinite() }
    val raw = speedRawMps?.takeIf { it.isFinite() }
    val d = display?.let { convertSpeed(it, unit) }
    val r = raw?.let { convertSpeed(it, unit) }
    return when {
        d != null && r != null -> {
            val main = String.format(Locale.US, "%.0f %s", d, label)
            if (kotlin.math.abs(d - r) >= 1f) {
                main + String.format(Locale.US, " · raw %.0f %s", r, label)
            } else main
        }
        d != null -> String.format(Locale.US, "%.0f %s", d, label)
        r != null -> String.format(Locale.US, "%.0f %s (raw)", r, label)
        else -> null
    }
}

/** Fuel % and/or battery %, whichever the car reported. Null unless the energy listener succeeded. */
fun VehicleTelemetry.fuelBatteryDisplay(): String? {
    if (energyStatus != CarValue.STATUS_SUCCESS) return null
    val parts = ArrayList<String>(2)
    fuelPercent?.takeIf { it.isFinite() }?.let { parts.add(String.format(Locale.US, "Fuel %.0f%%", it)) }
    batteryPercent?.takeIf { it.isFinite() }?.let { parts.add(String.format(Locale.US, "Battery %.0f%%", it)) }
    return parts.joinToString(" · ").takeIf { it.isNotBlank() }
}

private fun formatDistance(meters: Float, unit: Int): String =
    if (unit == CarUnit.MILE) {
        String.format(Locale.US, "%.0f mi", meters / 1609.344f)
    } else {
        String.format(Locale.US, "%.0f km", meters / 1000f)
    }

fun VehicleTelemetry.rangeDisplay(): String? {
    if (energyStatus != CarValue.STATUS_SUCCESS) return null
    val meters = rangeMeters?.takeIf { it.isFinite() && it >= 0f } ?: return null
    return formatDistance(meters, energyUnit)
}

fun VehicleTelemetry.odometerDisplay(): String? {
    if (odometerStatus != CarValue.STATUS_SUCCESS) return null
    val meters = (odometerMeters?.takeIf { it.isFinite() && it >= 0f })
        ?: (odometerKm?.takeIf { it.isFinite() && it >= 0f }?.times(1000f))
        ?: return null
    return formatDistance(meters, odometerUnit)
}

fun VehicleTelemetry.lowEnergyWarning(): Boolean =
    energyIsLowStatus == CarValue.STATUS_SUCCESS && energyIsLow == true

/** True when a known speed reading is above zero (i.e. not stopped). */
fun VehicleTelemetry.moving(): Boolean {
    if (speedStatus != CarValue.STATUS_SUCCESS) return false
    val mps = speedRawMps ?: speedDisplayMps ?: return false
    return mps.isFinite() && mps > 0f
}

/** Cheap change signature for template invalidation (excludes timestamp-only churn). */
fun VehicleTelemetry.signature(): String = buildString {
    append(active).append('|').append(source).append('|')
    append(modelMake).append(':').append(modelMakeStatus).append('|')
    append(modelName).append(':').append(modelNameStatus).append('|')
    append(modelYear).append(':').append(modelYearStatus).append('|')
    append(speedRawMps).append('/').append(speedDisplayMps).append(':').append(speedUnit).append(':').append(speedStatus).append('|')
    append(fuelPercent).append('/').append(batteryPercent).append('/').append(rangeMeters).append(':').append(energyUnit).append(':').append(energyStatus).append('|')
    append(energyIsLow).append(':').append(energyIsLowStatus).append('|')
    append(odometerMeters).append('/').append(odometerKm).append(':').append(odometerUnit).append(':').append(odometerStatus).append('|')
    append(error)
}

private fun <T> CarValue<T>?.okValue(): T? = if (this != null && status == CarValue.STATUS_SUCCESS) value else null
private fun CarValue<*>?.statusOr(): Int = this?.status ?: VEHICLE_STATUS_NOT_RECEIVED

/**
 * Registers the three CarInfo listeners + model fetch on the main executor and feeds every
 * update into [CarAutoBridge.vehicleTelemetry]. Owned by the car session; [stop] removes the
 * listeners on service destroy.
 */
class CarVehicleTelemetry(private val carContext: CarContext) {
    private val executor = ContextCompat.getMainExecutor(carContext)
    private var carInfo: CarInfo? = null
    private var started = false

    private val modelListener = OnCarDataAvailableListener<Model> { model ->
        CarAutoBridge.updateVehicle {
            it.copy(
                modelMake = model?.manufacturer?.okValue(),
                modelMakeStatus = model?.manufacturer?.statusOr() ?: VEHICLE_STATUS_NOT_RECEIVED,
                modelName = model?.name?.okValue(),
                modelNameStatus = model?.name?.statusOr() ?: VEHICLE_STATUS_NOT_RECEIVED,
                modelYear = model?.year?.okValue(),
                modelYearStatus = model?.year?.statusOr() ?: VEHICLE_STATUS_NOT_RECEIVED,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    private val speedListener = OnCarDataAvailableListener<Speed> { speed ->
        val raw = speed?.rawSpeedMetersPerSecond
        val display = speed?.displaySpeedMetersPerSecond
        val rawVal = raw?.okValue()?.takeIf { it.isFinite() }
        val displayVal = display?.okValue()?.takeIf { it.isFinite() }
        val status = when {
            rawVal != null || displayVal != null -> CarValue.STATUS_SUCCESS
            else -> pickStatus(raw?.statusOr() ?: VEHICLE_STATUS_NOT_RECEIVED, display?.statusOr() ?: VEHICLE_STATUS_NOT_RECEIVED)
        }
        val unit = speed?.speedDisplayUnit?.okValue() ?: CarUnit.KILOMETERS_PER_HOUR
        CarAutoBridge.updateVehicle {
            it.copy(
                speedRawMps = rawVal,
                speedDisplayMps = displayVal,
                speedUnit = unit,
                speedStatus = status,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    private val energyListener = OnCarDataAvailableListener<EnergyLevel> { energy ->
        val fuelV = energy?.fuelPercent
        val battV = energy?.batteryPercent
        val lowV = energy?.energyIsLow
        val rangeV = energy?.rangeRemainingMeters
        val fuel = fuelV?.okValue()?.takeIf { it.isFinite() }
        val batt = battV?.okValue()?.takeIf { it.isFinite() }
        val low = lowV?.okValue()
        val range = rangeV?.okValue()?.takeIf { it.isFinite() }
        val lowStatus = lowV?.statusOr() ?: VEHICLE_STATUS_NOT_RECEIVED
        val status = if (fuel != null || batt != null || range != null || low != null) {
            CarValue.STATUS_SUCCESS
        } else {
            pickStatus(
                fuelV?.statusOr() ?: VEHICLE_STATUS_NOT_RECEIVED,
                battV?.statusOr() ?: VEHICLE_STATUS_NOT_RECEIVED,
                rangeV?.statusOr() ?: VEHICLE_STATUS_NOT_RECEIVED,
                lowStatus,
            )
        }
        val unit = energy?.distanceDisplayUnit?.okValue() ?: CarUnit.KILOMETER
        CarAutoBridge.updateVehicle {
            it.copy(
                fuelPercent = fuel,
                batteryPercent = batt,
                energyIsLow = if (lowStatus == CarValue.STATUS_SUCCESS) low else null,
                energyIsLowStatus = lowStatus,
                rangeMeters = range,
                energyUnit = unit,
                energyStatus = status,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    private val mileageListener = OnCarDataAvailableListener<Mileage> { mileage ->
        val metersV = mileage?.odometerMeters
        val kmV = mileage?.odometerInKilometers
        val meters = metersV?.okValue()?.takeIf { it.isFinite() && it >= 0f }
        val km = kmV?.okValue()?.takeIf { it.isFinite() && it >= 0f }
        val status = if (meters != null || km != null) {
            CarValue.STATUS_SUCCESS
        } else {
            pickStatus(
                metersV?.statusOr() ?: VEHICLE_STATUS_NOT_RECEIVED,
                kmV?.statusOr() ?: VEHICLE_STATUS_NOT_RECEIVED,
            )
        }
        val unit = mileage?.distanceDisplayUnit?.okValue() ?: CarUnit.KILOMETER
        CarAutoBridge.updateVehicle {
            it.copy(
                odometerMeters = meters,
                odometerKm = km,
                odometerUnit = unit,
                odometerStatus = status,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    fun start() {
        if (started) return
        val info = runCatching {
            carContext.getCarService(CarHardwareManager::class.java)?.carInfo
        }.getOrNull()
        if (info == null) {
            CarAutoBridge.updateVehicle {
                it.copy(
                    active = false,
                    error = "Car hardware unavailable — no CarInfo from this host",
                )
            }
            return
        }
        carInfo = info
        started = true
        CarAutoBridge.updateVehicle {
            it.copy(source = "android_auto", active = true, error = null)
        }
        requestCarPermissions()
        runCatching { info.fetchModel(executor, modelListener) }
            .onFailure { e -> noteError("Model", e) }
        runCatching { info.addSpeedListener(executor, speedListener) }
            .onFailure { e -> noteError("Speed", e) }
        runCatching { info.addEnergyLevelListener(executor, energyListener) }
            .onFailure { e -> noteError("Energy", e) }
        runCatching { info.addMileageListener(executor, mileageListener) }
            .onFailure { e -> noteError("Mileage", e) }
    }

    /** Listeners are push-based; the only pull is re-fetching the model profile. */
    fun refresh() {
        val info = carInfo ?: return
        runCatching { info.fetchModel(executor, modelListener) }
            .onFailure { e -> noteError("Model", e) }
    }

    fun stop() {
        val info = carInfo
        carInfo = null
        started = false
        if (info != null) {
            runCatching { info.removeSpeedListener(speedListener) }
            runCatching { info.removeEnergyLevelListener(energyListener) }
            runCatching { info.removeMileageListener(mileageListener) }
        }
    }

    private fun requestCarPermissions() {
        runCatching {
            carContext.requestPermissions(REQUIRED_CAR_PERMISSIONS, executor, OnRequestPermissionsListener { _, _ ->
                // Results are informational — each CarValue reports UNAVAILABLE/UNIMPLEMENTED when
                // a permission is missing, and the screens show that status directly.
            })
        }
    }

    private fun noteError(label: String, e: Throwable) {
        val msg = "$label: " + (e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
        CarAutoBridge.updateVehicle { cur ->
            cur.copy(error = if (cur.error.isNullOrBlank()) msg else cur.error + "; " + msg)
        }
    }

    companion object {
        val REQUIRED_CAR_PERMISSIONS: List<String> = listOf(
            "com.google.android.gms.permission.CAR_SPEED",
            "com.google.android.gms.permission.CAR_FUEL",
            "com.google.android.gms.permission.CAR_MILEAGE",
        )
    }
}

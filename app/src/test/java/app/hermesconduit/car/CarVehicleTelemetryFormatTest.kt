package app.hermesconduit.car

import androidx.car.app.hardware.common.CarUnit
import androidx.car.app.hardware.common.CarValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarVehicleTelemetryFormatTest {
    @Test
    fun modelJoinsYearMakeNameOnlyWhenSuccess() {
        val ok = VehicleTelemetry(
            modelMake = "Chevrolet",
            modelMakeStatus = CarValue.STATUS_SUCCESS,
            modelName = "Malibu",
            modelNameStatus = CarValue.STATUS_SUCCESS,
            modelYear = 2014,
            modelYearStatus = CarValue.STATUS_SUCCESS,
        )
        assertEquals("2014 Chevrolet Malibu", ok.modelDisplay())
        assertEquals(CarValue.STATUS_SUCCESS, ok.modelStatus())

        val unavailable = VehicleTelemetry(
            modelMake = "Chevrolet",
            modelMakeStatus = CarValue.STATUS_UNAVAILABLE,
            modelNameStatus = CarValue.STATUS_UNIMPLEMENTED,
            modelYearStatus = CarValue.STATUS_UNKNOWN,
        )
        assertNull(unavailable.modelDisplay())
        assertEquals(CarValue.STATUS_UNAVAILABLE, unavailable.modelStatus())
        assertEquals("not received", carStatusLabel(VEHICLE_STATUS_NOT_RECEIVED))
    }

    @Test
    fun speedUsesDisplayUnitAndShowsRawWhenDifferent() {
        val kmh = VehicleTelemetry(
            speedRawMps = 9.5f,
            speedDisplayMps = 10f,
            speedUnit = CarUnit.KILOMETERS_PER_HOUR,
            speedStatus = CarValue.STATUS_SUCCESS,
        )
        assertEquals("36 km/h · raw 34 km/h", kmh.speedDisplay())

        val same = VehicleTelemetry(
            speedRawMps = 10f,
            speedDisplayMps = 10f,
            speedUnit = CarUnit.KILOMETERS_PER_HOUR,
            speedStatus = CarValue.STATUS_SUCCESS,
        )
        assertEquals("36 km/h", same.speedDisplay())

        val mph = VehicleTelemetry(
            speedRawMps = 10f,
            speedDisplayMps = 10f,
            speedUnit = CarUnit.MILES_PER_HOUR,
            speedStatus = CarValue.STATUS_SUCCESS,
        )
        assertEquals("22 mph", mph.speedDisplay())

        val unavailable = VehicleTelemetry(speedDisplayMps = 10f, speedStatus = CarValue.STATUS_UNAVAILABLE)
        assertNull(unavailable.speedDisplay())
    }

    @Test
    fun energyRangeAndOdometerRespectStatusAndUnits() {
        val energy = VehicleTelemetry(
            fuelPercent = 62f,
            batteryPercent = 80f,
            rangeMeters = 410_000f,
            energyUnit = CarUnit.KILOMETER,
            energyStatus = CarValue.STATUS_SUCCESS,
            odometerMeters = 87_412_000f,
            odometerUnit = CarUnit.KILOMETER,
            odometerStatus = CarValue.STATUS_SUCCESS,
        )
        assertEquals("Fuel 62% · Battery 80%", energy.fuelBatteryDisplay())
        assertEquals("410 km", energy.rangeDisplay())
        assertEquals("87412 km", energy.odometerDisplay())

        val miles = energy.copy(
            batteryPercent = null,
            rangeMeters = 1_609_344f,
            energyUnit = CarUnit.MILE,
            odometerMeters = 16_093.44f,
            odometerUnit = CarUnit.MILE,
        )
        assertEquals("Fuel 62%", miles.fuelBatteryDisplay())
        assertEquals("1000 mi", miles.rangeDisplay())
        assertEquals("10 mi", miles.odometerDisplay())

        val unavailable = energy.copy(energyStatus = CarValue.STATUS_UNIMPLEMENTED, odometerStatus = CarValue.STATUS_UNAVAILABLE)
        assertNull(unavailable.fuelBatteryDisplay())
        assertNull(unavailable.rangeDisplay())
        assertNull(unavailable.odometerDisplay())
    }

    @Test
    fun lowEnergyAndMovingNeedSuccessStatus() {
        val low = VehicleTelemetry(energyIsLow = true, energyIsLowStatus = CarValue.STATUS_SUCCESS)
        assertTrue(low.lowEnergyWarning())
        val lowUnavailable = low.copy(energyIsLowStatus = CarValue.STATUS_UNAVAILABLE)
        assertFalse(lowUnavailable.lowEnergyWarning())

        val moving = VehicleTelemetry(speedRawMps = 1f, speedStatus = CarValue.STATUS_SUCCESS)
        assertTrue(moving.moving())
        val stopped = VehicleTelemetry(speedRawMps = 0f, speedStatus = CarValue.STATUS_SUCCESS)
        assertFalse(stopped.moving())
        val unknown = VehicleTelemetry(speedRawMps = 5f, speedStatus = CarValue.STATUS_UNAVAILABLE)
        assertFalse(unknown.moving())
    }
}

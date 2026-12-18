package app.hermesconduit.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator
import app.hermesconduit.BuildConfig

/**
 * Android Auto entry point for the Car App Library template app (category MESSAGING,
 * `androidx.car.app.minCarApiLevel` 7). Android Auto binds this service in-process, so
 * [CarAutoBridge] shares the live ConduitViewModel.
 */
class ConduitCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        if (BuildConfig.DEBUG) {
            // Debug/dev builds (sideloaded on the phone): accept any host, same as the docs' debuggable pattern.
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }

    override fun onCreateSession(): Session = ConduitCarSession()

    override fun onDestroy() {
        // Unregister the CarInfo speed/energy/mileage listeners when the car service goes away.
        CarAutoBridge.stopVehicleTelemetry()
        super.onDestroy()
    }
}

/** One Android Auto session; the root screen is the five-row Hermes home. */
class ConduitCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        // Tier 0: CarInfo model/speed/fuel/range/odometer listeners (read-only).
        CarAutoBridge.startVehicleTelemetry(carContext)
        // Settings → Android Auto → Listen on Android Auto: when AA connects, start a Local Live
        // call through the same VM path (without pulling the phone's call screen to the front).
        runCatching {
            if (CarAutoBridge.store(carContext).aaListenOnAuto) {
                CarAutoBridge.listenOnAutoConnect(CarAutoBridge.vm(carContext))
            }
        }
        return CarHomeScreen(carContext)
    }
}

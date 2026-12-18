package app.hermesconduit.car

import app.hermesconduit.LocalLiveUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarVoiceStateTest {
    @Test fun noCallIsReady() {
        val ll = LocalLiveUi(statusLoaded = true, available = true)
        assertEquals(CarVoiceState.READY, carVoiceStateOf(ll))
        assertEquals(
            listOf(CarVoiceButton.LISTEN, CarVoiceButton.BROWSE),
            carVoiceButtons(CarVoiceState.READY, muted = false, active = false),
        )
    }

    @Test fun startingAndNotReadyAreThinking() {
        assertEquals(CarVoiceState.THINKING, carVoiceStateOf(LocalLiveUi(starting = true)))
        assertEquals(CarVoiceState.THINKING, carVoiceStateOf(LocalLiveUi(connected = true, ready = false)))
        assertEquals(
            listOf(CarVoiceButton.MUTE, CarVoiceButton.END),
            carVoiceButtons(CarVoiceState.THINKING, muted = false, active = true),
        )
    }

    @Test fun readyReadyMutedSpeakingAndErrorMap() {
        val ready = LocalLiveUi(connected = true, ready = true)
        assertEquals(CarVoiceState.LISTENING, carVoiceStateOf(ready))
        assertEquals(CarVoiceState.SPEAKING, carVoiceStateOf(ready.copy(speaking = true)))
        // muted while active → Ready (muted), active buttons Unmute + End
        assertEquals(CarVoiceState.READY, carVoiceStateOf(ready.copy(muted = true)))
        assertEquals(
            listOf(CarVoiceButton.UNMUTE, CarVoiceButton.END),
            carVoiceButtons(CarVoiceState.READY, muted = true, active = true),
        )
        // Speaking → Stop + End
        assertEquals(
            listOf(CarVoiceButton.STOP, CarVoiceButton.END),
            carVoiceButtons(CarVoiceState.SPEAKING, muted = false, active = true),
        )
        // Error wins over everything, offers Listen + Browse
        assertEquals(CarVoiceState.ERROR, carVoiceStateOf(ready.copy(error = "boom")))
        assertEquals(
            listOf(CarVoiceButton.LISTEN, CarVoiceButton.BROWSE),
            carVoiceButtons(CarVoiceState.ERROR, muted = false, active = false),
        )
    }

    @Test fun earconTransitionsMatchIos() {
        assertEquals(CarEarcon.SENT, carEarconFor(CarVoiceState.LISTENING, CarVoiceState.THINKING))
        assertEquals(CarEarcon.FAILED, carEarconFor(CarVoiceState.LISTENING, CarVoiceState.ERROR))
        assertEquals(CarEarcon.FAILED, carEarconFor(CarVoiceState.READY, CarVoiceState.ERROR))
        assertNull(carEarconFor(CarVoiceState.ERROR, CarVoiceState.ERROR))
        assertNull(carEarconFor(null, CarVoiceState.ERROR))
        assertNull(carEarconFor(CarVoiceState.THINKING, CarVoiceState.LISTENING))
        assertNull(carEarconFor(CarVoiceState.LISTENING, CarVoiceState.READY))
        assertEquals(listOf(660.0 to 0.07, 880.0 to 0.09), carEarconNotes(CarEarcon.SENT))
        assertEquals(listOf(330.0 to 0.16), carEarconNotes(CarEarcon.FAILED))
    }

    @Test fun earconPcmIsSynthesised() {
        val sent = synthesizeEarconPcm16(CarEarcon.SENT, sampleRate = 8000, volume = 0.35f)
        // 0.07s + 0.09s at 8 kHz = 1280 samples
        assertEquals(1280, sent.size)
        assertEquals(0, sent.first().toInt()) // fade starts at zero
        val failed = synthesizeEarconPcm16(CarEarcon.FAILED, sampleRate = 8000)
        assertEquals(1280, failed.size)
        assertEquals(0, failed.last().toInt()) // fade ends at zero
    }
}

package app.hermesconduit.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallSessionTest {
    private class FakeVoice {
        var voiceRunning = false
        var voiceMuted = false
        val muteEvents = mutableListOf<Boolean>()
        val session = CallSession(
            onVoiceStart = { voiceRunning = true },
            onVoiceStop = { voiceRunning = false },
            onMuteChanged = { m ->
                voiceMuted = m
                muteEvents += m
            },
        )
    }

    @Test fun lifecycleDisconnectedConnectingActiveDisconnected() {
        val f = FakeVoice()
        val s = f.session
        assertEquals(CallState.DISCONNECTED, s.state)
        assertFalse(s.active)

        assertTrue(s.start())
        assertEquals(CallState.CONNECTING, s.state)
        assertTrue(f.voiceRunning)
        // second start while in a call is ignored
        assertFalse(s.start())

        assertTrue(s.activate())
        assertEquals(CallState.ACTIVE, s.state)
        assertFalse(s.activate())

        assertTrue(s.end())
        assertEquals(CallState.DISCONNECTED, s.state)
        assertFalse(f.voiceRunning)
        assertFalse(s.active)
        // end is idempotent; no second stop callback
        assertFalse(s.end())
        assertFalse(s.activate())
        assertFalse(s.start().not())
    }

    @Test fun activateRequiresConnecting() {
        val s = CallSession()
        assertFalse(s.activate())
        assertEquals(CallState.DISCONNECTED, s.state)
        s.start()
        s.end()
        assertFalse(s.activate())
    }

    @Test fun muteToggleMapsToVoiceAndIsIdempotent() {
        val f = FakeVoice()
        val s = f.session
        // mute before a call is ignored
        s.setMuted(true)
        assertFalse(s.muted)
        assertTrue(f.muteEvents.isEmpty())

        s.start()
        s.activate()
        s.setMuted(true)
        assertTrue(s.muted)
        assertTrue(s.effectiveMuted)
        assertEquals(listOf(true), f.muteEvents)
        // repeating the same value does not re-emit
        s.setMuted(true)
        assertEquals(listOf(true), f.muteEvents)

        s.toggleMute()
        assertFalse(s.muted)
        assertFalse(f.voiceMuted)
        assertEquals(listOf(true, false), f.muteEvents)
        s.toggleMute()
        assertTrue(s.muted)
        assertEquals(listOf(true, false, true), f.muteEvents)
    }

    @Test fun holdMutesMicAndRestoresUserMute() {
        val f = FakeVoice()
        val s = f.session
        s.start()
        // hold only applies to an active call
        s.setHeld(true)
        assertFalse(s.held)
        assertTrue(f.muteEvents.isEmpty())

        s.activate()
        s.setHeld(true)
        assertTrue(s.held)
        assertTrue(s.effectiveMuted)
        assertTrue(f.voiceMuted)
        assertEquals(listOf(true), f.muteEvents)

        // user unmute while held stays muted (held wins)
        s.setMuted(false)
        assertTrue(s.effectiveMuted)
        // unhold restores the (unmuted) user state
        s.setHeld(false)
        assertFalse(s.effectiveMuted)
        assertFalse(f.voiceMuted)
        assertEquals(listOf(true, false), f.muteEvents)

        // user-muted + hold + unhold keeps user mute
        s.setMuted(true)
        s.setHeld(true)
        s.setHeld(false)
        assertTrue(s.muted)
        assertTrue(f.voiceMuted)
    }

    @Test fun endClearsMuteAndRestartWorks() {
        val f = FakeVoice()
        val s = f.session
        s.start()
        s.activate()
        s.setMuted(true)
        s.end()
        assertFalse(s.muted)
        assertFalse(s.effectiveMuted)
        assertFalse(s.held)

        // placing a new call starts unmuted voice again
        f.muteEvents.clear()
        assertTrue(s.start())
        assertEquals(CallState.CONNECTING, s.state)
        assertTrue(f.voiceRunning)
        assertTrue(s.activate())
        assertFalse(s.muted)
        assertTrue(f.muteEvents.isEmpty())
    }
}

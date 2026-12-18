package app.hermesconduit.car

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Short status tones for the Android Auto voice screen, mirroring iOS `CarPlayEarcons.swift:15-36`:
 * a soft two-note rise when the driver's turn is sent (Listening → Thinking) and a low note when
 * Voice fails (→ Error). Tones are synthesised as PCM with [AudioTrack] — no sound assets.
 * Only played when Settings → Android Auto → Status sounds is on.
 */
enum class CarEarcon { SENT, FAILED }

/** Transition rule for a state change; null when the change has no sound. */
fun carEarconFor(old: CarVoiceState?, new: CarVoiceState): CarEarcon? = when {
    old == CarVoiceState.LISTENING && new == CarVoiceState.THINKING -> CarEarcon.SENT
    new == CarVoiceState.ERROR && old != null && old != CarVoiceState.ERROR -> CarEarcon.FAILED
    else -> null
}

/** (frequency in Hz, duration in seconds) per note, same as the iOS earcons. */
fun carEarconNotes(earcon: CarEarcon): List<Pair<Double, Double>> = when (earcon) {
    CarEarcon.SENT -> listOf(660.0 to 0.07, 880.0 to 0.09)
    CarEarcon.FAILED -> listOf(330.0 to 0.16)
}

/** Mono 16-bit PCM sine notes with a short linear fade to avoid clicks. */
internal fun synthesizeEarconPcm16(
    earcon: CarEarcon,
    sampleRate: Int = 44100,
    volume: Float = 0.35f,
): ShortArray {
    val notes = carEarconNotes(earcon)
    val total = notes.sumOf { (_, dur) -> (dur * sampleRate).toInt() }
    val out = ShortArray(total)
    val fade = (0.008 * sampleRate).toInt().coerceAtLeast(1)
    val amp = Short.MAX_VALUE * volume.toDouble()
    var idx = 0
    for ((freq, dur) in notes) {
        val n = (dur * sampleRate).toInt()
        for (i in 0 until n) {
            val env = min(min(i, n - 1 - i).toDouble() / fade, 1.0)
            val sample = sin(2.0 * PI * freq * i / sampleRate) * amp * env
            out[idx++] = sample.toInt().coerceIn(-32768, 32767).toShort()
        }
    }
    return out
}

/** Plays the synthesised earcons off the main thread; best-effort, never throws. */
class CarEarconPlayer {
    @Volatile
    private var lastPlayAt = 0L
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "car-earcon").apply { isDaemon = true }
    }

    fun play(earcon: CarEarcon) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPlayAt < 120L) return
        lastPlayAt = now
        runCatching { executor.execute { playNow(earcon) } }
    }

    private fun playNow(earcon: CarEarcon) {
        val sampleRate = 44100
        val pcm = synthesizeEarconPcm16(earcon, sampleRate)
        var track: AudioTrack? = null
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(pcm.size * 2, 4096))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            if (track.state != AudioTrack.STATE_INITIALIZED) return
            track.write(pcm, 0, pcm.size)
            track.play()
            val ms = pcm.size * 1000L / sampleRate + 250L
            Thread.sleep(ms)
            runCatching { track.stop() }
        } catch (_: Throwable) {
            // Sound is optional; a missing audio route must never break the call screen.
        } finally {
            runCatching { track?.release() }
        }
    }
}

package app.hermesconduit.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Microphone capture for Local Live: mono PCM16 at 24 kHz (the OpenAI Realtime input rate).
 *
 * If the device refuses 24 kHz, capture falls back to 16 kHz and each chunk is upsampled 3:2 to
 * 24 kHz (the iOS `GrokInputUpsampler` pattern, contract §7). Emitted chunks are ~40 ms of PCM16
 * little-endian mono at 24 kHz; [onPcm] runs on the capture thread.
 */
class LocalLiveMic(private val onPcm: (ByteArray) -> Unit) {
    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private var thread: Thread? = null
    @Volatile private var record: AudioRecord? = null
    @Volatile var sampleRate: Int = 24000
        private set
    @Volatile var error: String? = null
        private set

    fun setMuted(m: Boolean) {
        muted.set(m)
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running.get()) return true
        error = null
        var chosen: AudioRecord? = null
        var rate = 24000
        for (candidate in intArrayOf(24000, 16000)) {
            val min = try {
                AudioRecord.getMinBufferSize(
                    candidate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                )
            } catch (_: Exception) {
                -1
            }
            if (min <= 0) continue
            try {
                val rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    candidate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(min, candidate / 5 * 2) * 2,
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    chosen = rec
                    rate = candidate
                    break
                }
                rec.release()
            } catch (_: Exception) {
                // try the next rate
            }
        }
        val rec = chosen ?: run {
            error = "Could not open the microphone"
            return false
        }
        record = rec
        sampleRate = rate
        try {
            rec.startRecording()
        } catch (e: Exception) {
            error = e.message ?: "Could not start the microphone"
            try {
                rec.release()
            } catch (_: Exception) {
            }
            record = null
            return false
        }
        running.set(true)
        thread = Thread({
            // 40 ms chunks: 960 samples at 24 kHz, 640 at 16 kHz.
            val chunk = if (rate == 24000) 960 else 640
            val samples = ShortArray(chunk)
            try {
                while (running.get()) {
                    val n = rec.read(samples, 0, chunk)
                    if (n <= 0) continue
                    if (muted.get()) continue
                    if (rate == 24000) {
                        onPcm(pcm16Bytes(samples, n))
                    } else {
                        onPcm(upsample16to24(samples, n))
                    }
                }
            } catch (_: Exception) {
                // stopped or device lost; loop ends below
            } finally {
                try {
                    rec.stop()
                } catch (_: Exception) {
                }
                try {
                    rec.release()
                } catch (_: Exception) {
                }
                if (record === rec) record = null
            }
        }, "local-live-mic").apply {
            isDaemon = true
            start()
        }
        return true
    }

    fun stop() {
        running.set(false)
        val rec = record
        try {
            rec?.stop()
        } catch (_: Exception) {
        }
        try {
            thread?.join(500)
        } catch (_: Exception) {
        }
        thread = null
    }

    private fun pcm16Bytes(samples: ShortArray, count: Int): ByteArray {
        val out = ByteArray(count * 2)
        for (i in 0 until count) {
            val v = samples[i].toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    /** Linear-interpolated 3:2 upsample of 16 kHz PCM16 to 24 kHz PCM16 little-endian bytes. */
    private fun upsample16to24(input: ShortArray, count: Int): ByteArray {
        if (count <= 0) return ByteArray(0)
        val outCount = count * 3 / 2
        val out = ByteArray(outCount * 2)
        for (i in 0 until outCount) {
            // position in input samples: i * 2 / 3
            val num = i * 2
            val idx = num / 3
            val frac = num % 3
            val a = input[idx.coerceAtMost(count - 1)].toInt()
            val b = input[(idx + 1).coerceAtMost(count - 1)].toInt()
            val v = when (frac) {
                0 -> a
                1 -> (a * 2 + b) / 3
                else -> (a + b * 2) / 3
            }.coerceIn(-32768, 32767)
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }
}

/**
 * Streaming playback for Local Live: 24 kHz mono PCM16 deltas from the speech server
 * (`response.output_audio.delta`, base64-decoded by the socket) are queued and written to an
 * `AudioTrack` on a writer thread. [clear] is barge-in: drops what's queued and flushes the track.
 */
class LocalLivePlayer {
    private val lock = Object()
    private val queue = ArrayDeque<ByteArray>()
    private var queuedBytes = 0
    private var track: AudioTrack? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var speaking = false
    /** Called (off the audio thread) when playback starts and when it drains; true = speaking. */
    @Volatile var onSpeaking: ((Boolean) -> Unit)? = null

    fun start(): Boolean {
        if (running) return true
        val min = try {
            AudioTrack.getMinBufferSize(
                24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
            )
        } catch (_: Exception) {
            -1
        }
        if (min <= 0) return false
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(24000)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(min * 2, 24000 * 2 / 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) {
            null
        } ?: return false
        try {
            t.play()
        } catch (_: Exception) {
            try {
                t.release()
            } catch (_: Exception) {
            }
            return false
        }
        track = t
        running = true
        thread = Thread({
            try {
                while (running) {
                    var chunk: ByteArray? = null
                    synchronized(lock) {
                        while (running && queue.isEmpty()) {
                            lock.wait(1000)
                        }
                        if (running) {
                            chunk = queue.removeFirstOrNull()
                            if (chunk != null) queuedBytes -= chunk!!.size
                        }
                    }
                    if (!running) break
                    val c = chunk ?: continue
                    try {
                        t.write(c, 0, c.size)
                    } catch (_: Exception) {
                        if (!running) break
                    }
                    val empty = synchronized(lock) { queue.isEmpty() }
                    if (empty) setSpeaking(false)
                }
            } catch (_: Exception) {
            } finally {
                try {
                    t.stop()
                } catch (_: Exception) {
                }
                try {
                    t.release()
                } catch (_: Exception) {
                }
                if (track === t) track = null
                setSpeaking(false)
            }
        }, "local-live-player").apply {
            isDaemon = true
            start()
        }
        return true
    }

    fun enqueue(pcm: ByteArray) {
        if (!running || pcm.isEmpty()) return
        synchronized(lock) {
            // Don't let a slow drain build minutes of latency: cap at ~6 s queued.
            while (queuedBytes > 24000 * 2 * 6 && queue.isNotEmpty()) {
                queuedBytes -= queue.removeFirst().size
            }
            queue.addLast(pcm)
            queuedBytes += pcm.size
            lock.notifyAll()
        }
        setSpeaking(true)
    }

    /** Barge-in: drop queued audio and flush what the track has buffered. */
    fun clear() {
        synchronized(lock) {
            queue.clear()
            queuedBytes = 0
        }
        val t = track
        if (t != null) {
            try {
                t.pause()
                t.flush()
                t.play()
            } catch (_: Exception) {
            }
        }
        setSpeaking(false)
    }

    fun stop() {
        running = false
        synchronized(lock) {
            queue.clear()
            queuedBytes = 0
            lock.notifyAll()
        }
        val t = track
        try {
            t?.pause()
            t?.flush()
        } catch (_: Exception) {
        }
        try {
            thread?.join(500)
        } catch (_: Exception) {
        }
        thread = null
        setSpeaking(false)
    }

    private fun setSpeaking(value: Boolean) {
        if (speaking == value) return
        speaking = value
        try {
            onSpeaking?.invoke(value)
        } catch (_: Exception) {
        }
    }
}

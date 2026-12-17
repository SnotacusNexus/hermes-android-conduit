package app.hermesconduit.ui

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import android.widget.Toast
import java.util.Locale

/** One shared Android TextToSpeech engine for "Read aloud" on chat messages. */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null

    fun speak(ctx: Context, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val engine = tts
        if (engine == null) {
            pending = clean
            val appCtx = ctx.applicationContext
            tts = TextToSpeech(appCtx) { status ->
                Log.i("ConduitTts", "init status=" + status)
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    tts?.language = Locale.getDefault()
                    pending?.let { tts?.speak(it, TextToSpeech.QUEUE_FLUSH, null, "conduit") }
                    pending = null
                } else {
                    Toast.makeText(appCtx, "Text-to-speech unavailable", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }
        if (ready) {
            engine.stop()
            val rc = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "conduit")
            Log.i("ConduitTts", "speak len=" + clean.length + " rc=" + rc)
            if (rc == TextToSpeech.ERROR) Toast.makeText(ctx.applicationContext, "Text-to-speech failed", Toast.LENGTH_SHORT).show()
        } else {
            pending = clean
        }
    }

    fun stop() {
        pending = null
        tts?.stop()
    }
}

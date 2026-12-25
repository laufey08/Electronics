package bench.app.board

import android.media.*
import bench.board.Mixer
import kotlin.concurrent.thread

/** Plays what buzzers and speakers of the running circuit sound like: the right pitch and loudness, not the character of one maker's part. */
class Speaker { private val mixer = Mixer(RATE); @Volatile private var playing = false
    fun set(voices: Map<Any, Pair<Double, Double>>) { mixer.set(voices); if (voices.isNotEmpty()) start() }
    @Synchronized private fun start() { if (playing) return; playing = true
        thread(name = "speaker", isDaemon = true) { val track = try { AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), 2 * BLOCK * 3)).build() } catch (e: RuntimeException) { null /* No sound output on this device: the circuit runs on in silence. */ }
            try { track?.play(); val b = ShortArray(BLOCK); var quiet = 0; while (track != null && quiet < 100) { quiet = if (mixer.fill(b)) 0 else quiet + 1; if (track.write(b, 0, b.size) < b.size) break } } catch (e: IllegalStateException) { } finally { track?.release(); playing = false } } }
    private companion object { const val RATE = 48000; const val BLOCK = 480 } }

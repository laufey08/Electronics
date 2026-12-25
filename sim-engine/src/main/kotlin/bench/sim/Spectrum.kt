package bench.sim

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** Amplitude of each frequency in a waveform. [amp] is a peak value, so a 1 V sine shows as 1. */
class Spectrum(val freq: DoubleArray, val amp: DoubleArray)

class Harmonics(val fundamental: Double, val dc: Double, val amps: List<Double>, val thd: Double)

object Fourier {
    enum class Window(val label: String, private val a: DoubleArray) {
        RECTANGULAR("None", doubleArrayOf(1.0)), HANN("Hann", doubleArrayOf(0.5, 0.5)), HAMMING("Hamming", doubleArrayOf(0.54, 0.46)),
        BLACKMAN_HARRIS("Blackman-Harris", doubleArrayOf(0.35875, 0.48829, 0.14128, 0.01168)), FLAT_TOP("Flat top", doubleArrayOf(0.21557895, 0.41663158, 0.277263158, 0.083578947, 0.006947368));
        fun at(i: Int, n: Int): Double { var s = 0.0; for (k in a.indices) s += (if (k % 2 == 0) 1 else -1) * a[k] * cos(2 * PI * k * i / n); return s }
        /** What the window does to the height of a peak; dividing by it restores the true amplitude. */
        val gain get() = a[0]
        /** How many steps of frequency one pure tone is spread over, in energy. */
        val spread get() = 1 + a.drop(1).sumOf { it * it } / 2 / (a[0] * a[0])
    }

    /** In-place radix-2 transform. The length must be a power of two. */
    fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size; require(n > 0 && n and (n - 1) == 0)
        var j = 0
        for (i in 1 until n) { var b = n shr 1; while (j and b != 0) { j = j xor b; b = b shr 1 }; j = j or b; if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val c = im[i]; im[i] = im[j]; im[j] = c } }
        var len = 2
        while (len <= n) {
            val h = len / 2
            for (k in 0 until h) {
                val wr = cos(2 * PI * k / len); val wi = -sin(2 * PI * k / len)
                var i = k
                while (i < n) { val q = i + h; val tr = re[q] * wr - im[q] * wi; val ti = re[q] * wi + im[q] * wr; re[q] = re[i] - tr; im[q] = im[i] - ti; re[i] += tr; im[i] += ti; i += len }
            }
            len *= 2
        }
    }

    /** The simulator's samples are unevenly spaced, so the wave is first read at even steps. */
    fun spectrum(t: DoubleArray, y: DoubleArray, window: Window = Window.HANN, points: Int = 65536, from: Double = t.first(), to: Double = t.last()): Spectrum {
        val n = Integer.highestOneBit(points.coerceIn(16, 1 shl 20)); val span = to - from
        val re = resample(t, y, from, span / n, n); for (i in 0 until n) re[i] *= window.at(i, n)
        val im = DoubleArray(n); fft(re, im)
        return Spectrum(DoubleArray(n / 2) { it / span }, DoubleArray(n / 2) { hypot(re[it], im[it]) / n / window.gain * if (it == 0) 1 else 2 })
    }

    fun resample(t: DoubleArray, y: DoubleArray, from: Double, dt: Double, n: Int): DoubleArray {
        var k = 1
        return DoubleArray(n) { i -> val x = from + i * dt; while (k < t.size - 1 && t[k] < x) k++
            val d = t[k] - t[k - 1]; if (d <= 0) y[k] else y[k - 1] + (y[k] - y[k - 1]) * ((x - t[k - 1]) / d).coerceIn(0.0, 1.0) }
    }

    /** `.four`: harmonics over the last whole period. Total harmonic distortion is the RMS of harmonics 2 and up over the fundamental. */
    fun harmonics(t: DoubleArray, y: DoubleArray, f0: Double, count: Int = 9): Harmonics? {
        val period = 1 / f0; if (f0 <= 0 || t.last() - t.first() < period * (1 - 1e-6)) return null
        val n = 8192; val s = resample(t, y, t.last() - period, period / n, n)
        val amps = (1..count).map { h -> var a = 0.0; var b = 0.0; for (i in 0 until n) { val p = 2 * PI * h * i / n; a += s[i] * cos(p); b += s[i] * sin(p) }; hypot(a, b) * 2 / n }
        return Harmonics(f0, s.average(), amps, if (amps[0] == 0.0) Double.NaN else sqrt(amps.drop(1).sumOf { it * it }) / amps[0])
    }
}

object Wav {
    class Audio(val rate: Int, val samples: DoubleArray)

    /** Reads uncompressed WAV (8, 16, 24, 32-bit or 32-bit float), first channel only. Throws with a plain message if the file is not usable. */
    fun read(bytes: ByteArray, maxSamples: Int = 200_000): Audio {
        fun bad(m: String): Nothing = throw IllegalArgumentException(m)
        if (bytes.size < 44 || String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") bad("This is not a WAV file")
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); var p = 12
        var rate = 0; var channels = 0; var bits = 0; var float = false
        while (p + 8 <= bytes.size) {
            val id = String(bytes, p, 4); val size = b.getInt(p + 4); val at = p + 8
            if (size < 0 || (id == "fmt " && (size < 16 || at + 16 > bytes.size))) bad("The WAV file is damaged")
            if (id == "fmt ") {
                var f = b.getShort(at).toInt() and 0xffff; if (f == 0xfffe && size >= 26 && at + 26 <= bytes.size) f = b.getShort(at + 24).toInt()
                if (f != 1 && f != 3) bad("Only uncompressed WAV files can be used"); float = f == 3
                channels = b.getShort(at + 2).toInt(); rate = b.getInt(at + 4); bits = b.getShort(at + 14).toInt()
            } else if (id == "data") {
                val w = bits / 8; if (rate !in 1..768000 || channels !in 1..64 || w !in 1..4 || (float && w != 4)) bad("The WAV file is damaged or uses an unusual format")
                val n = (min(size, bytes.size - at) / (w * channels)); if (n < 2) bad("The WAV file is empty")
                if (n > maxSamples) bad("The recording has $n samples. The limit is $maxSamples (${maxSamples / rate} s at this rate). Shorten it first")
                return Audio(rate, DoubleArray(n) { i -> val q = at + i * w * channels
                    when { float -> b.getFloat(q).toDouble(); w == 1 -> ((bytes[q].toInt() and 255) - 128) / 128.0; w == 2 -> b.getShort(q) / 32768.0
                        w == 3 -> ((bytes[q].toInt() and 255) or (bytes[q + 1].toInt() and 255 shl 8) or (bytes[q + 2].toInt() shl 16)) / 8388608.0; else -> b.getInt(q) / 2147483648.0 } })
            }
            p = at + size + (size and 1)
        }
        bad("The WAV file has no sound data")
    }

    /** The text for a piecewise-linear source: time and value pairs. */
    fun toPwl(a: Audio, amplitude: Double = 1.0) = buildString { a.samples.forEachIndexed { i, s -> append((i.toDouble() / a.rate).toFloat()).append(' ').append((s * amplitude).toFloat()).append(' ') } }.trim()

    /** 16-bit mono. [fullScale] is the voltage that becomes the loudest sample; anything beyond is clipped. */
    fun write(t: DoubleArray, y: DoubleArray, rate: Int = 44100, fullScale: Double = 1.0): ByteArray {
        val n = ((t.last() - t.first()) * rate).toInt().coerceIn(1, 50_000_000); val s = Fourier.resample(t, y, t.first(), 1.0 / rate, n)
        val b = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
        s.forEach { b.putShort((it / fullScale * 32767).coerceIn(-32768.0, 32767.0).roundToInt().toShort()) }
        return b.array()
    }
}

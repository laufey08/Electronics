package bench.firmware

/** The file format of programs for microcontrollers: lines of :LLAAAATT…CC in hexadecimal. */
object IntelHex {
    fun write(b: ByteArray): String { val s = StringBuilder(); fun line(at: Int, kind: Int, d: ByteArray) { var c = d.size + (at shr 8 and 255) + (at and 255) + kind; s.append(":%02X%04X%02X".format(d.size, at and 0xFFFF, kind)); for (x in d) { s.append("%02X".format(x)); c += x.toInt() and 255 }; s.append("%02X\n".format(-c and 255)) }
        var at = 0; while (at < b.size) { if (at > 0 && at and 0xFFFF == 0) line(0, 4, byteArrayOf((at shr 24).toByte(), (at shr 16).toByte())); val n = minOf(16, b.size - at); line(at, 0, b.copyOfRange(at, at + n)); at += n }; s.append(":00000001FF\n"); return s.toString() }

    /** Reads a file that may come from anywhere: a wrong line is an error, not a guess. */
    fun read(text: String, limit: Int): ByteArray {
        val out = ByteArray(limit) { -1 }; var high = 0; var end = 0; var closed = false
        for ((i, l0) in text.lineSequence().withIndex()) { val l = l0.trim(); if (l.isEmpty()) continue; fun bad(why: String): Nothing = throw IllegalArgumentException("Line ${i + 1} of the HEX file $why")
            if (closed) break
            if (l[0] != ':' || l.length < 11 || l.length % 2 == 0 || l.length > 600) bad("is not in the HEX format"); val b = IntArray((l.length - 1) / 2) { k -> l.substring(1 + 2 * k, 3 + 2 * k).toIntOrNull(16) ?: bad("is not in the HEX format") }; if (b[0] != b.size - 5) bad("has the wrong length"); if (b.sum() and 255 != 0) bad("is damaged (its check number is wrong)"); val at = b[1] * 256 + b[2]
            when (b[3]) { 0 -> { val p = high + at; if (p < 0 || p + b[0] > limit) bad("lies outside the flash of this chip (${limit / 1024} kB)"); for (k in 0 until b[0]) out[p + k] = b[4 + k].toByte(); end = maxOf(end, p + b[0]) }; 1 -> closed = true; 2 -> { if (b[0] != 2) bad("has the wrong length"); high = (b[4] * 256 + b[5]) * 16 }; 4 -> { if (b[0] != 2) bad("has the wrong length"); if (b[4] != 0) bad("lies outside the flash of this chip"); high = (b[4] * 256 + b[5]) shl 16 }; 3, 5 -> {}; else -> bad("is of an unknown kind") } }
        if (end == 0) throw IllegalArgumentException("This HEX file holds no program"); return out.copyOf(end)
    }
}

package bench.app.wave

import android.graphics.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import bench.app.design.*
import bench.model.Units
import bench.sim.*
import kotlin.math.*

/** Where a plot is drawn: the screen and PNG use a Canvas, SVG writes text. */
interface Ink2 { fun poly(p: FloatArray, n: Int, c: Color, w: Float, dash: FloatArray?); fun line(x0: Float, y0: Float, x1: Float, y1: Float, c: Color, w: Float); fun text(x: Float, y: Float, s: String, c: Color, size: Float, anchor: Int); fun clip(l: Float, t: Float, r: Float, b: Float, f: () -> Unit) }

class CanvasInk(private val cv: Canvas, face: Typeface?) : Ink2 {
    private val s = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }; private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; fontFeatureSettings = "tnum" }; private val path = Path()
    override fun poly(p: FloatArray, n: Int, c: Color, w: Float, dash: FloatArray?) { if (n < 4) return; s.color = c.toArgb(); s.strokeWidth = w; s.pathEffect = dash?.let { DashPathEffect(it, 0f) }; path.rewind(); path.moveTo(p[0], p[1]); for (i in 2 until n step 2) path.lineTo(p[i], p[i + 1]); cv.drawPath(path, s); s.pathEffect = null }
    override fun line(x0: Float, y0: Float, x1: Float, y1: Float, c: Color, w: Float) { s.color = c.toArgb(); s.strokeWidth = w; cv.drawLine(x0, y0, x1, y1, s) }
    override fun text(x: Float, y: Float, s: String, c: Color, size: Float, anchor: Int) { t.color = c.toArgb(); t.textSize = size; t.textAlign = when (anchor) { -1 -> Paint.Align.LEFT; 0 -> Paint.Align.CENTER; else -> Paint.Align.RIGHT }; cv.drawText(s, x, y + size * 0.35f, t) }
    override fun clip(l: Float, t: Float, r: Float, b: Float, f: () -> Unit) { cv.save(); cv.clipRect(l, t, r, b); f(); cv.restore() }
}
class SvgInk(private val w: Int, private val h: Int, private val back: Color) : Ink2 {
    private val o = StringBuilder(); private var clips = 0
    private fun hex(c: Color) = "#%06X".format(c.toArgb() and 0xFFFFFF) + "\"" + if (c.alpha < 1f) " stroke-opacity=\"${c.alpha}\"" else ""
    override fun poly(p: FloatArray, n: Int, c: Color, w: Float, dash: FloatArray?) { o.append("<polyline fill=\"none\" stroke=\"${hex(c)} stroke-width=\"$w\"${dash?.let { " stroke-dasharray=\"${it.joinToString(" ")}\"" } ?: ""} points=\""); for (i in 0 until n step 2) o.append("%.1f,%.1f ".format(java.util.Locale.ROOT, p[i], p[i + 1])); o.append("\"/>\n") }
    override fun line(x0: Float, y0: Float, x1: Float, y1: Float, c: Color, w: Float) { o.append("<line x1=\"$x0\" y1=\"$y0\" x2=\"$x1\" y2=\"$y1\" stroke=\"${hex(c)} stroke-width=\"$w\"/>\n") }
    override fun text(x: Float, y: Float, s: String, c: Color, size: Float, anchor: Int) { o.append("<text x=\"$x\" y=\"${y + size * 0.35f}\" font-size=\"$size\" fill=\"#%06X\" text-anchor=\"${listOf("start", "middle", "end")[anchor + 1]}\">${s.replace("&", "&amp;").replace("<", "&lt;")}</text>\n".format(c.toArgb() and 0xFFFFFF)) }
    override fun clip(l: Float, t: Float, r: Float, b: Float, f: () -> Unit) { clips++; o.append("<clipPath id=\"c$clips\"><rect x=\"$l\" y=\"$t\" width=\"${r - l}\" height=\"${b - t}\"/></clipPath><g clip-path=\"url(#c$clips)\">\n"); f(); o.append("</g>\n") }
    fun document() = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $w $h\" width=\"$w\" height=\"$h\" font-family=\"Inter, sans-serif\"><rect width=\"100%\" height=\"100%\" fill=\"#%06X\"/>\n".format(back.toArgb() and 0xFFFFFF) + o + "</svg>\n"
}

/** One pane laid out in pixels. Logarithmic axes are handled by drawing the logarithm. */
class PaneFrame(val left: Float, val top: Float, val right: Float, val bottom: Float, val x0: Double, val x1: Double, val y0: Double, val y1: Double, val logX: Boolean, val logY: Boolean) {
    fun ax(x: Double) = if (logX) log10(x) else x; fun ay(y: Double) = if (logY) log10(y) else y
    private val a0 = ax(x0); private val a1 = ax(x1); private val b0 = ay(y0); private val b1 = ay(y1)
    fun px(x: Double) = (left + (ax(x) - a0) / (a1 - a0) * (right - left)).toFloat(); fun py(y: Double) = (bottom - (ay(y) - b0) / (b1 - b0) * (bottom - top)).toFloat()
    fun xAt(px: Float): Double { val a = a0 + (px - left) / (right - left) * (a1 - a0); return if (logX) 10.0.pow(a) else a }
}

object PlotDraw {
    /** The range a pane shows when nobody has zoomed it: all visible traces with a little room above and below. */
    fun range(c: List<Curve>, x0: Double, x1: Double, logY: Boolean): Pair<Double, Double> {
        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        for (k in c) for (i in k.y.indices) if (k.x[i] in x0..x1) { val v = k.y[i]; if (v.isFinite() && (!logY || v > 0)) { if (v < lo) lo = v; if (v > hi) hi = v } }
        if (lo > hi) return if (logY) 0.1 to 10.0 else -1.0 to 1.0
        if (logY) return 10.0.pow(floor(log10(lo) - 1e-9)) to 10.0.pow(ceil(log10(hi) + 1e-9))
        // A steady signal with numerical dust on it must look steady, not like noise filling the pane.
        val tiny = max(abs(lo), abs(hi)).let { if (it == 0.0) 1e-3 else it * 1e-4 }; if (hi - lo < tiny) { val m = (hi + lo) / 2; return m - tiny * 5 to m + tiny * 5 }
        val pad = (hi - lo) * 0.06; return lo - pad to hi + pad }

    private val dashes = listOf(null, floatArrayOf(9f, 5f), floatArrayOf(2f, 5f), floatArrayOf(12f, 4f, 2f, 4f))

    fun pane(ink: Ink2, f: PaneFrame, curves: List<Curve>, p: Palette, d: Float, xUnit: String, yUnit: String, xLabels: Boolean, a: Double?, b: Double?, bars: Boolean = false) {
        val size = 11.5f * d; val w = f.right - f.left; val h = f.bottom - f.top
        val (xs, xm) = if (f.logX) Ticks.log(f.x0, f.x1) else Ticks.linear(f.x0, f.x1, (w / (90 * d)).toInt().coerceAtLeast(2)) to emptyList(); val (ys, ym) = if (f.logY) Ticks.log(f.y0, f.y1) else (if (yUnit == "°") degrees(f.y0, f.y1, h / (34 * d)) else Ticks.linear(f.y0, f.y1, (h / (30 * d)).toInt().coerceAtLeast(4))) to emptyList()
        if (xs.size < 6) xm.forEach { ink.line(f.px(it), f.top, f.px(it), f.bottom, p.line.copy(alpha = 0.45f), 0.6f * d) }; if (ys.size < 6) ym.forEach { ink.line(f.left, f.py(it), f.right, f.py(it), p.line.copy(alpha = 0.45f), 0.6f * d) }
        for (x in xs) { ink.line(f.px(x), f.top, f.px(x), f.bottom, p.line, 0.8f * d); if (xLabels) { val s = Units.format(x, xUnit); ink.text(f.px(x).coerceIn(f.left, f.right + 12 * d - s.length * size * 0.29f), f.bottom + 11 * d, s, p.ink2, size, 0) } }
        var last = Float.MAX_VALUE; for (y in ys) { val py = f.py(y); ink.line(f.left, py, f.right, py, if (y == 0.0) p.ink2.copy(alpha = 0.6f) else p.line, 0.8f * d); if (last - py > size * 1.3f) { ink.text(f.left - 6 * d, py, if (yUnit == "°" || yUnit == "dB") "${Units.format(y)}${if (yUnit == "°") "°" else " dB"}" else Units.format(y, yUnit), p.ink2, size, 1); last = py } }
        ink.clip(f.left, f.top, f.right, f.bottom) {
            for (c in curves.sortedByDescending { it.old }) { if (c.y.isEmpty()) continue
                val x = if (f.logX) DoubleArray(c.x.size) { log10(max(c.x[it], 1e-300)) } else c.x; val dec = Decimate.columns(x, c.y, f.ax(f.x0), f.ax(f.x1), w.toInt().coerceAtLeast(1)); val pts = FloatArray(dec.size); var n = 0
                val col = p.traces[c.color % p.traces.size].copy(alpha = if (c.old) 0.38f else 1f); val dash = if (c.old) floatArrayOf(5f * d, 4f * d) else dashes[(c.color / p.traces.size) % 4]?.map { it * d }?.toFloatArray()
                fun flush() { ink.poly(pts, n, col, (if (c.old) 1.3f else if (c.run > 0) 1.5f else 2f) * d, dash); n = 0 }
                val a0 = f.ax(f.x0); val a1 = f.ax(f.x1)
                for (i in dec.indices step 2) { val yv = dec[i + 1]; if (!yv.isFinite() || f.logY && yv <= 0) { flush(); continue }; pts[n++] = (f.left + (dec[i] - a0) / (a1 - a0) * w).toFloat().coerceIn(-1e6f, 1e6f); pts[n++] = f.py(yv).coerceIn(-1e6f, 1e6f) }; flush() }
            for ((k, x) in listOf("A" to a, "B" to b)) if (x != null && x in f.x0..f.x1) { ink.line(f.px(x), f.top, f.px(x), f.bottom, p.ink, 1.4f * d); ink.text(f.px(x) + 5 * d, f.top + 7 * d, k, p.ink, 12.5f * d, -1) } }
    }
    private fun degrees(a: Double, b: Double, about: Float): List<Double> { val step = listOf(1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 45.0, 90.0, 180.0, 360.0).firstOrNull { (b - a) / it <= about } ?: return Ticks.linear(a, b, about.toInt().coerceAtLeast(2)); return (ceil(a / step).toInt()..floor(b / step).toInt()).map { it * step } }
}

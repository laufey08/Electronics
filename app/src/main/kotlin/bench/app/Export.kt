package bench.app

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import bench.app.design.*
import bench.model.*
import bench.schematic.*
import java.io.*

/** Draws on an Android canvas; the screen, PNG and PDF all use it. One grid step is [U] units, so small text keeps its proper spacing. */
class CanvasPen(private val canvas: Canvas, private val colours: Palette, face: Typeface?, private val minWidth: Float = 0f, /** Draws everything selected in this colour instead. */ private val tint: androidx.compose.ui.graphics.Color? = null) : Pen {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; isSubpixelText = true; isLinearText = true }; private val path = Path(); private val arc = RectF()
    private fun paint(i: Ink, w: Double, f: Boolean) = (if (f) fill else stroke).apply { color = (if (i == Ink.SELECTED && tint != null) tint else colours.ink(i)).toArgb(); if (!f) strokeWidth = maxOf((w * U).toFloat(), minWidth) }
    private fun f(v: Double) = (v * U).toFloat()
    override fun line(pts: DoubleArray, ink: Ink, width: Double, fill: Boolean) { val p = paint(ink, width, fill); if (pts.size == 4 && !fill) { canvas.drawLine(f(pts[0]), f(pts[1]), f(pts[2]), f(pts[3]), p); return }
        path.rewind(); path.moveTo(f(pts[0]), f(pts[1])); for (i in 2 until pts.size step 2) path.lineTo(f(pts[i]), f(pts[i + 1])); if (fill) path.close(); canvas.drawPath(path, p) }
    override fun circle(x: Double, y: Double, r: Double, ink: Ink, width: Double, fill: Boolean) = canvas.drawCircle(f(x), f(y), f(r), paint(ink, width, fill))
    override fun arc(x: Double, y: Double, r: Double, start: Double, sweep: Double, ink: Ink, width: Double) { arc.set(f(x - r), f(y - r), f(x + r), f(y + r)); canvas.drawArc(arc, start.toFloat(), sweep.toFloat(), false, paint(ink, width, false)) }
    override fun text(x: Double, y: Double, s: String, ink: Ink, size: Double, anchor: Int, over: Boolean) {
        words.color = colours.ink(ink).toArgb(); words.textSize = f(size); words.textAlign = when (anchor) { -1 -> Paint.Align.LEFT; 0 -> Paint.Align.CENTER; else -> Paint.Align.RIGHT }
        canvas.drawText(s, f(x), f(y + size * 0.35), words)
        if (over) { val w = words.measureText(s); val l = f(x) - when (anchor) { -1 -> 0f; 0 -> w / 2; else -> w }; canvas.drawLine(l, f(y - size * 0.55), l + w, f(y - size * 0.55), paint(ink, 0.09, false)) } }
    companion object { const val U = 16.0 }
}

object Export {
    private var face: Typeface? = null
    /** A plain-weight Inter for canvas text. */
    fun face(c: Context) = face ?: ResourcesCompat.getFont(c, R.font.inter).also { face = it }

    /** Draws a sheet centred in a space of [w] by [h]. */
    private fun draw(d: SchematicDrawing, p: Project, sheet: SheetId, canvas: Canvas, w: Float, h: Float, margin: Double, colours: Palette, detail: Int = 2) {
        val b = d.extents(p, sheet)?.grow(margin) ?: return; val s = minOf(w / (b.w * CanvasPen.U), h / (b.h * CanvasPen.U), 40 / CanvasPen.U).toFloat()
        canvas.save(); canvas.translate(w / 2 - (b.cx * CanvasPen.U * s).toFloat(), h / 2 - (b.cy * CanvasPen.U * s).toFloat()); canvas.scale(s, s); d.draw(p, sheet, CanvasPen(canvas, colours, face, 1.2f / s), detail = detail); canvas.restore() }

    fun png(d: SchematicDrawing, p: Project, w: Int, h: Int, sheet: SheetId = Sheet.ROOT, back: Palette? = null): ByteArray { val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); if (back != null) c.drawColor(back.surface.toArgb())
        // Thumbnails are drawn on a clear background in one mid set of colours that reads on both the light and the dark mat.
        draw(d, p, sheet, c, w.toFloat(), h.toFloat(), if (back == null) 3.0 else 6.0, back ?: LightPalette, if (back == null) 0 else 2); return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it); bmp.recycle() }.toByteArray() }
    /** Wide enough that text stays readable: 20 pixels per grid step, within what memory allows. */
    fun pngFull(d: SchematicDrawing, p: Project, sheet: SheetId): ByteArray { val b = d.extents(p, sheet)!!.grow(6.0); val s = minOf(20.0, 8000 / maxOf(b.w, b.h)); return png(d, p, (b.w * s).toInt(), (b.h * s).toInt(), sheet, LightPalette) }
    fun pdf(d: SchematicDrawing, p: Project): ByteArray { val doc = PdfDocument(); p.circuit.sheets.keys.filter { d.extents(p, it) != null }.forEachIndexed { i, s -> val page = doc.startPage(PdfDocument.PageInfo.Builder(842, 595, i + 1).create()) // A4 landscape
            draw(d, p, s, page.canvas, 842f, 595f, 6.0, LightPalette); doc.finishPage(page) }; return ByteArrayOutputStream().also { doc.writeTo(it); doc.close() }.toByteArray() }
    fun svg(d: SchematicDrawing, p: Project, sheet: SheetId): String { val pen = SvgPen(Ink.entries.associateWith { "#%06X".format(LightPalette.ink(it).toArgb() and 0xFFFFFF) }); d.draw(p, sheet, pen); return pen.document(d.extents(p, sheet)!!.grow(6.0), "#FFFFFF") }

    fun share(c: Context, name: String, mime: String, bytes: ByteArray) {
        val f = File(File(c.cacheDir, "share").apply { mkdirs(); listFiles()?.forEach { it.delete() } }, name.replace(Regex("[^\\w.\\- ]"), "_").ifBlank { "file" }).apply { writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(c, c.packageName + ".files", f)
        c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(name, uri) }, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    /** Reads a file the user picked, refusing absurd sizes. */
    fun read(c: Context, uri: android.net.Uri, max: Int = 60_000_000): Pair<String, ByteArray> {
        val name = c.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"
        val out = ByteArrayOutputStream(); (c.contentResolver.openInputStream(uri) ?: throw IOException("The file could not be opened")).use { s -> val b = ByteArray(65536); while (true) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > max) throw IOException("The file is larger than ${max / 1_000_000} MB") } }
        return name to out.toByteArray()
    }
}

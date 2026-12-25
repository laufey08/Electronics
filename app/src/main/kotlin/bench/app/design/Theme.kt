package bench.app.design

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import bench.app.R
import bench.schematic.Ink

/**
 * The drawing surface is the green-teal mat every electronics bench has; everything else stays quiet around it.
 * Teal means "you can press this", amber means "selected", red means "stop or danger". Nothing relies on colour alone.
 */
@Immutable class Palette(
    val dark: Boolean, val mat: Color, val grid: Color, val surface: Color, val group: Color, val field: Color, val ink: Color, val ink2: Color, val line: Color,
    val accent: Color, val onAccent: Color, val select: Color, val danger: Color, val warn: Color,
    val wire: Color, val symbol: Color, val pin: Color, val net: Color, val traces: List<Color>,
) {
    fun ink(i: Ink) = when (i) { Ink.WIRE, Ink.JUNCTION -> wire; Ink.BUS -> pin; Ink.SYMBOL, Ink.FILL, Ink.REF -> symbol; Ink.PIN -> pin; Ink.VALUE -> ink2; Ink.NET -> net; Ink.NOTE -> pin; Ink.OPEN -> danger; Ink.SELECTED -> select; Ink.LIT -> accent; Ink.READING -> accent; Ink.CURRENT -> select; Ink.GRID -> grid }
}

// Traces were searched for the largest difference as seen by normal and by three kinds of colour-blind eyes, with enough contrast on each background. Line style changes too after the first eight.
val LightPalette = Palette(false, Color(0xFFE9EFED), Color(0xFFC3D0CC), Color(0xFFFFFFFF), Color(0xFFF2F6F5), Color(0xFFE6ECEA), Color(0xFF14211F), Color(0xFF52635F), Color(0xFFD3DDDA),
    Color(0xFF0A6E66), Color(0xFFFFFFFF), Color(0xFFB84E00), Color(0xFFB3261E), Color(0xFF8A5A00), Color(0xFF0B6B57), Color(0xFF1B2B28), Color(0xFF3C5C86), Color(0xFF7A3B8F),
    listOf(0xFF0068A8, 0xFFB84E00, 0xFF054F26, 0xFF4411DE, 0xFFAD0E3B, 0xFF6254D2, 0xFF961376, 0xFF7E5E6E).map { Color(it) })
val DarkPalette = Palette(true, Color(0xFF17302D), Color(0xFF33524D), Color(0xFF1F2A29), Color(0xFF283534), Color(0xFF33423F), Color(0xFFEDF4F2), Color(0xFFA4B8B3), Color(0xFF3A4A47),
    Color(0xFF66D1C2), Color(0xFF06302B), Color(0xFFFFB45C), Color(0xFFFF9384), Color(0xFFF2C65A), Color(0xFF7ADDB9), Color(0xFFE6EFED), Color(0xFF9CC3F0), Color(0xFFDDA6EE),
    listOf(0xFF6CB8EE, 0xFFFFB45C, 0xFF57FEB3, 0xFF9EFB11, 0xFFE890BC, 0xFFADFBF5, 0xFFC0A58A, 0xFFEEFB93).map { Color(it) })

@OptIn(ExperimentalTextApi::class)
val Inter = FontFamily(listOf(400, 500, 600, 700).map { Font(R.font.inter, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })

@Immutable class Type {
    private fun s(size: Int, line: Int, weight: Int, track: Double = 0.0) = TextStyle(fontFamily = Inter, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight), letterSpacing = track.em)
    val large = s(32, 38, 700, -0.022); val title = s(20, 26, 600, -0.014); val head = s(16, 22, 600, -0.008); val body = s(16, 22, 400, -0.008); val small = s(13, 18, 400); val smallStrong = s(13, 18, 600)
    /** Digits of equal width, so a changing reading does not jitter. */
    val number = s(16, 22, 500).copy(fontFeatureSettings = "tnum"); val numberSmall = s(13, 18, 500).copy(fontFeatureSettings = "tnum"); val display = s(28, 34, 600, -0.02).copy(fontFeatureSettings = "tnum")
}

object Space { val xs = 4.dp; val s = 8.dp; val m = 12.dp; val l = 16.dp; val xl = 24.dp; val touch = 48.dp }
object Round { val chip = 10.dp; val group = 14.dp; val bar = 18.dp; val sheet = 26.dp }

/** Springs can be interrupted and carry on from their current speed, so a second tap never waits for the first to finish. */
@Immutable class Motion(val reduced: Boolean) {
    fun <T> quick(): AnimationSpec<T> = if (reduced) snap() else spring(0.86f, 700f)
    fun <T> settle(): AnimationSpec<T> = if (reduced) snap() else spring(0.84f, 320f)
}

class Haptics(private val view: View?, private val on: Boolean) {
    private fun go(c: Int) { if (on) view?.performHapticFeedback(c) }
    fun tick() = go(HapticFeedbackConstants.CLOCK_TICK); fun hold() = go(HapticFeedbackConstants.LONG_PRESS)
    fun done() = go(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK); fun no() = go(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)
}

enum class ThemeChoice(val label: String) { SYSTEM("Automatic"), LIGHT("Light"), DARK("Dark") }
data class Look(val theme: ThemeChoice = ThemeChoice.SYSTEM, val textScale: Float = 1f, val reduceMotion: Boolean = false, val haptics: Boolean = true, val colours: Colours? = null)

val LocalPalette = staticCompositionLocalOf { LightPalette }
val LocalType = staticCompositionLocalOf { Type() }
val LocalMotion = staticCompositionLocalOf { Motion(false) }
val LocalHaptics = staticCompositionLocalOf { Haptics(null, false) }

object Bench {
    val c @Composable @ReadOnlyComposable get() = LocalPalette.current
    val t @Composable @ReadOnlyComposable get() = LocalType.current
    val motion @Composable @ReadOnlyComposable get() = LocalMotion.current
    val haptics @Composable @ReadOnlyComposable get() = LocalHaptics.current
}

@Composable fun BenchTheme(look: Look = Look(), content: @Composable () -> Unit) {
    val dark = when (look.theme) { ThemeChoice.SYSTEM -> isSystemInDarkTheme(); ThemeChoice.LIGHT -> false; ThemeChoice.DARK -> true }
    val d = LocalDensity.current; val view = LocalView.current
    // The system's "remove animations" setting counts too.
    val systemStill = remember(view) { android.provider.Settings.Global.getFloat(view.context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val palette = remember(dark, look.colours) { look.colours?.palette(dark) ?: if (dark) DarkPalette else LightPalette }
    // Clock and battery icons must suit the app's own theme, which can differ from the system's.
    SideEffect { (view.context as? android.app.Activity)?.window?.let { w -> androidx.core.view.WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } } }
    CompositionLocalProvider(LocalPalette provides palette, LocalType provides remember { Type() }, LocalMotion provides Motion(look.reduceMotion || systemStill),
        LocalHaptics provides remember(view, look.haptics) { Haptics(view, look.haptics) }, LocalDensity provides Density(d.density, d.fontScale * look.textScale), content = content)
}

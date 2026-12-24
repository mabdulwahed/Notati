package io.github.mabdulwahed.notati.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import io.github.mabdulwahed.notati.R

/** How text looks: in the phone's font or in Inter with IBM Plex Sans Arabic, and the size of each language in percent. */
data class TextLook(val paired: Boolean = false, val arabic: Int = 100, val english: Int = 100) {
    fun size(rtl: Boolean) = if (rtl) arabic else english
    /** The size of an English line in a note beside that of an Arabic one. */
    val latin get() = english.toFloat() / arabic

    companion object { val SIZES = 80..160 }
}

private val WEIGHTS = mapOf(400 to R.font.plex_arabic_regular, 500 to R.font.plex_arabic_medium, 600 to R.font.plex_arabic_semibold, 700 to R.font.plex_arabic_bold)

/** Inter, then IBM Plex Sans Arabic for the letters Inter does not have, then the phone's own. */
private fun pair(context: Context, weight: Int): Typeface {
    fun family(font: (Int, Int) -> Font): FontFamily {
        val fonts = WEIGHTS.map { (weight, arabic) -> font(weight, arabic) }
        return fonts.drop(1).fold(FontFamily.Builder(fonts.first())) { all, one -> all.addFont(one) }.build()
    }
    val inter = family { w, _ -> Font.Builder(context.resources, R.font.inter).setWeight(w).setFontVariationSettings("'wght' $w").build() }
    val plex = family { w, id -> Font.Builder(context.resources, id).setWeight(w).build() }
    return Typeface.CustomFallbackBuilder(inter).addCustomFallback(plex).setSystemFallback("sans-serif").setStyle(FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT)).build()
}

private val made = HashMap<Int, Typeface>()
@Synchronized fun pairedTypeface(context: Context, weight: Int = 400): Typeface = made.getOrPut(weight) { pair(context.applicationContext, weight) }

private object Loader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont) = pairedTypeface(context, font.weight.weight)
    override suspend fun awaitLoad(context: Context, font: AndroidFont) = loadBlocking(context, font)
}

private class PairedFont(override val weight: FontWeight) : AndroidFont(FontLoadingStrategy.Blocking, Loader, FontVariation.Settings()) {
    override val style = androidx.compose.ui.text.font.FontStyle.Normal
}

val PairedFonts = androidx.compose.ui.text.font.FontFamily(WEIGHTS.keys.map { PairedFont(FontWeight(it)) })

/** Material's text styles, all in this font. */
fun Typography.within(family: androidx.compose.ui.text.font.FontFamily): Typography {
    fun TextStyle.now() = copy(fontFamily = family)
    return copy(
        displayLarge.now(), displayMedium.now(), displaySmall.now(), headlineLarge.now(), headlineMedium.now(), headlineSmall.now(), titleLarge.now(), titleMedium.now(),
        titleSmall.now(), bodyLarge.now(), bodyMedium.now(), bodySmall.now(), labelLarge.now(), labelMedium.now(), labelSmall.now(),
    )
}

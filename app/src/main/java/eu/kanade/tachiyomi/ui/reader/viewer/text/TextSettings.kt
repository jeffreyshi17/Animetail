package eu.kanade.tachiyomi.ui.reader.viewer.text

import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences.TextAlignment
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences.TextFont
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences.TextTheme

/**
 * Settings the text viewer renders novel chapters with.
 */
data class TextSettings(
    /** In percent of the default size. */
    val size: Int,
    val font: TextFont,
    /** In tenths of the text size. */
    val lineHeight: Int,
    /** Side margins, in CSS pixels. */
    val margin: Int,
    val theme: TextTheme,
    val alignment: TextAlignment,
)

/**
 * Background and text colours of a [TextTheme], as 0xRRGGBB.
 */
data class TextColors(val background: Int, val text: Int) {
    companion object {
        val Light = TextColors(background = 0xFFFFFF, text = 0x212121)
        val Dark = TextColors(background = 0x121212, text = 0xE0E0E0)
        val Sepia = TextColors(background = 0xF4ECD8, text = 0x5B4636)

        /**
         * The colours of [theme], where [TextTheme.AUTOMATIC] follows the app's [isNightMode].
         */
        fun of(theme: TextTheme, isNightMode: Boolean): TextColors = when (theme) {
            TextTheme.AUTOMATIC -> if (isNightMode) Dark else Light
            TextTheme.LIGHT -> Light
            TextTheme.DARK -> Dark
            TextTheme.SEPIA -> Sepia
        }
    }
}

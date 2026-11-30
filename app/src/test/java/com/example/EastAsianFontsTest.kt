package com.example

import com.example.core.i18n.AppLanguage
import com.example.core.i18n.AppLocaleSwitcher
import com.example.core.i18n.KitchenRegion
import com.example.ui.theme.AppFonts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * Phase D Slice 7 — fonts + East Asian languages (TRUE GLOBAL).
 *
 * Pure-JVM guards (no device needed):
 * - the bundled font files exist under res/font/ and are real font
 *   binaries (TrueType / OpenType magic bytes), not HTML error pages;
 * - the CJK file is the subset (~0.5 MB), not the 16.5 MB full font;
 * - the font-family XMLs reference files that exist;
 * - the locale -> font mapping is exact: Arabic -> Noto Sans Arabic
 *   (regular + bold), zh/ja/ko -> the CJK subset, every Latin language
 *   -> system default (empty mapping);
 * - zh/ja/ko resolve through the Slice 3 locale switcher, and the East
 *   Asia region now defaults to Japanese (audit F11).
 */
class EastAsianFontsTest {

    private fun resFile(relative: String): File {
        val candidates = listOf(File(relative), File("app/$relative"))
        val found = candidates.firstOrNull { it.exists() }
        assertTrue("resource file not found under test working dir: $relative", found != null)
        return found!!
    }

    @Test
    fun arabicFontFilesExistAndAreRealTrueType() {
        for (name in listOf("noto_sans_arabic_regular.ttf", "noto_sans_arabic_bold.ttf")) {
            val bytes = resFile("src/main/res/font/$name").readBytes()
            assertTrue("$name too small to be a real font: ${bytes.size}", bytes.size > 100_000)
            // TrueType magic: 0x00010000.
            assertEquals(0x00, bytes[0].toInt() and 0xFF)
            assertEquals(0x01, bytes[1].toInt() and 0xFF)
            assertEquals(0x00, bytes[2].toInt() and 0xFF)
            assertEquals(0x00, bytes[3].toInt() and 0xFF)
        }
    }

    @Test
    fun cjkSubsetExistsAndIsRealOpenTypeSubset() {
        val bytes = resFile("src/main/res/font/noto_sans_cjk_subset.otf").readBytes()
        assertTrue("CJK subset too small to be a real font: ${bytes.size}", bytes.size > 100_000)
        // OpenType/CFF magic: "OTTO".
        assertEquals('O'.code, bytes[0].toInt() and 0xFF)
        assertEquals('T'.code, bytes[1].toInt() and 0xFF)
        assertEquals('T'.code, bytes[2].toInt() and 0xFF)
        assertEquals('O'.code, bytes[3].toInt() and 0xFF)
        // Subset, not the 16.5 MB full Noto Sans CJK JP: must stay under 2 MB.
        assertTrue("CJK file is the full font, not the subset: ${bytes.size}", bytes.size < 2_000_000)
    }

    @Test
    fun fontFamilyXmlReferencesExistingFiles() {
        val families = mapOf(
            "noto_sans_arabic.xml" to listOf("noto_sans_arabic_regular", "noto_sans_arabic_bold"),
            "noto_sans_cjk.xml" to listOf("noto_sans_cjk_subset")
        )
        for ((xml, fonts) in families) {
            val text = resFile("src/main/res/font/$xml").readText()
            for (font in fonts) {
                assertTrue("$xml does not reference @$font", text.contains("@font/$font"))
                val ttf = File("src/main/res/font/$font.ttf").exists() ||
                    File("app/src/main/res/font/$font.ttf").exists()
                val otf = File("src/main/res/font/$font.otf").exists() ||
                    File("app/src/main/res/font/$font.otf").exists()
                assertTrue("$font file missing", ttf || otf)
            }
        }
    }

    @Test
    fun localeToFontMapping() {
        val arabic = AppFonts.fontResFor(AppLanguage.ARABIC)
        assertEquals(2, arabic.size)
        assertEquals(R.font.noto_sans_arabic_regular, arabic[0].resId)
        assertEquals(R.font.noto_sans_arabic_bold, arabic[1].resId)
        for (lang in listOf(AppLanguage.CHINESE, AppLanguage.JAPANESE, AppLanguage.KOREAN)) {
            val res = AppFonts.fontResFor(lang)
            assertEquals("expected exactly one CJK font for $lang", 1, res.size)
            assertEquals(R.font.noto_sans_cjk_subset, res[0].resId)
        }
        for (lang in listOf(
            AppLanguage.ENGLISH, AppLanguage.FRENCH, AppLanguage.SPANISH,
            AppLanguage.PORTUGUESE, AppLanguage.TURKISH, AppLanguage.GERMAN,
            AppLanguage.ITALIAN
        )) {
            assertTrue("expected the system default font for $lang", AppFonts.fontResFor(lang).isEmpty())
        }
    }

    @Test
    fun eastAsianLocalesResolveThroughSwitcher() {
        assertEquals(Locale.forLanguageTag("zh"), AppLocaleSwitcher.localeFor(AppLanguage.CHINESE))
        assertEquals(Locale.forLanguageTag("ja"), AppLocaleSwitcher.localeFor(AppLanguage.JAPANESE))
        assertEquals(Locale.forLanguageTag("ko"), AppLocaleSwitcher.localeFor(AppLanguage.KOREAN))
        assertEquals(AppLanguage.CHINESE, AppLanguage.fromLocaleTag("zh-CN"))
        assertEquals(AppLanguage.JAPANESE, AppLanguage.fromLocaleTag("ja-JP"))
        assertEquals(AppLanguage.KOREAN, AppLanguage.fromLocaleTag("ko-KR"))
    }

    @Test
    fun eastAsiaRegionDefaultsToJapanese() {
        assertEquals(AppLanguage.JAPANESE, KitchenRegion.EAST_ASIA.defaultLanguage)
    }
}

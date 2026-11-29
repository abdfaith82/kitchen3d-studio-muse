package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Slice 7 — strings migration pass 1.
 *
 * Pure-JVM guard: every string key in the default (Arabic) strings.xml must
 * exist in values-en/strings.xml and vice versa (except app_name, which the
 * English locale inherits), and every formatted string must use the same
 * positional placeholders (%1$s, %2$d, …) in both locales — otherwise a
 * stringResource(R.string.x, …) call crashes at runtime with
 * MissingFormatArgumentException / FormatFlagsConversionMismatchException.
 */
class StringsParityTest {

    private fun resFile(relative: String): File {
        val candidates = listOf(File(relative), File("app/$relative"))
        val found = candidates.firstOrNull { it.exists() }
        assertTrue("strings file not found under test working dir: $relative", found != null)
        return found!!
    }

    private fun loadStrings(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val out = mutableMapOf<String, String>()
        val nodes = doc.getElementsByTagName("string")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i)
            val name = el.attributes.getNamedItem("name").nodeValue
            val value = el.textContent ?: ""
            require(!out.containsKey(name)) { "duplicate string key '$name' in ${file.path}" }
            out[name] = value
        }
        return out
    }

    private val formatArg = Regex("%(\\d+)\\$[0-9.]*[sdif]")

    @Test
    fun defaultAndEnglishKeysMatch() {
        val ar = loadStrings(resFile("src/main/res/values/strings.xml"))
        val en = loadStrings(resFile("src/main/res/values-en/strings.xml"))
        assertTrue("expected the migrated string set to be substantial", ar.size >= 200)
        // app_name lives only in the default file; English inherits it.
        assertEquals(ar.keys - "app_name", en.keys)
    }

    @Test
    fun formatPlaceholdersMatchAcrossLocales() {
        val ar = loadStrings(resFile("src/main/res/values/strings.xml"))
        val en = loadStrings(resFile("src/main/res/values-en/strings.xml"))
        for ((key, arValue) in ar) {
            val enValue = en[key] ?: continue
            val arArgs = formatArg.findAll(arValue).map { it.groupValues[1] }.toSortedSet()
            val enArgs = formatArg.findAll(enValue).map { it.groupValues[1] }.toSortedSet()
            assertEquals("placeholder mismatch for key '$key': ar=$arValue en=$enValue", arArgs, enArgs)
        }
    }

    @Test
    fun noEmptyStrings() {
        val ar = loadStrings(resFile("src/main/res/values/strings.xml"))
        val en = loadStrings(resFile("src/main/res/values-en/strings.xml"))
        (ar + en).forEach { (key, value) ->
            assertTrue("empty string for key '$key'", value.isNotBlank())
        }
    }
}

package io.github.mrafik92.quran

import okio.FileSystem
import okio.Path.Companion.toPath
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Properties
import javax.xml.parsers.SAXParserFactory
import kotlin.test.Test
import kotlin.test.assertEquals

/** The common readers against the Java classes that wrote and read these files before. */
class JavaFormatsTest {
    private val assets = AppAssets { path ->
        val file = "../app/src/main/assets".toPath() / path
        if (FileSystem.SYSTEM.exists(file)) FileSystem.SYSTEM.source(file) else null
    }

    @Test
    fun editionRecordsMatchJavaProperties() {
        val values = linkedMapOf(
            "provider" to "QuranEnc", "version" to " 1.0:21=#!\\ تفسير", "lastUpdate" to "1794213356",
            "downloadedAt" to "1700000000000", "key with space" to "a\tb\nc\r\u000c"
        )
        val java = Properties().apply { load(encodeProperties(values).inputStream()) }
        assertEquals(values, java.stringPropertyNames().associateWith(java::getProperty))
        val written = ByteArrayOutputStream().also { output ->
            Properties().apply { values.forEach { (key, value) -> setProperty(key, value) } }.store(output, null)
        }
        assertEquals(values.toMap(), decodeProperties(written.toByteArray()))
    }

    @Test
    fun quranDataReadsAsAnXmlParserReadsIt() {
        val tags = mutableListOf<Pair<String, Map<String, String>>>()
        SAXParserFactory.newInstance().newSAXParser().parse(
            File("../app/src/main/assets/quran-data.xml"),
            object : DefaultHandler() {
                override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
                    tags += qName to (0 until attributes.length).associate { attributes.getQName(it) to attributes.getValue(it) }
                }
            }
        )
        assertEquals(tags, xmlStartTags(assets.readText("quran-data.xml")).map { it.name to it.attributes }.toList())
    }

    @Test
    fun theBundledQuranLoads() {
        val surahs = loadSurahs(assets)
        val quran = Quran.load(assets, hasTajweed = false)
        assertEquals(surahs, quran.surahs)
        assertEquals("Al-Faatiha", surahs.first().tanzilName)
        assertEquals("Medinan", surahs[1].revelation)
        assertEquals(6236, quran.verses.values.sumOf { it.size })
        assertEquals(604, quran.pages.size)
        assertEquals(30, quran.juzStarts.size)
        assertEquals(240, quran.quarters.size)
    }

    @Test
    fun normalizationComposesAsJavaDoes() {
        val decomposed = "e\u0301 \u0627\u0653 \u0648\u0654"
        assertEquals(java.text.Normalizer.normalize(decomposed, java.text.Normalizer.Form.NFC), decomposed.toNfc())
        assertEquals("é آ ؤ", decomposed.toNfc())
    }
}

class DecimalFormatTest {
    @Test
    fun oneDecimalRoundsAsJavaDoes() {
        val values = listOf(0.0, 0.05, 0.15, 0.25, 0.94999, 0.95, 1.0, 1.25, 2.449, 9.96, 12.35, 0.15f.toDouble(), 1.0E-5) +
            (0 until 2000).map { it / 997.0 } + (0 until 500).map { (it / 37f).toDouble() }
        values.forEach { value ->
            assertEquals(String.format(java.util.Locale.ROOT, "%.1f", value), oneDecimal(value), "for $value")
        }
        assertEquals("١٫٥", arabicDecimal(1.5))
    }
}

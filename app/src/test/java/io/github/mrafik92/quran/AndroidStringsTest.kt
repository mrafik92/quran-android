package io.github.mrafik92.quran

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The Android strings that notifications, media metadata and the car show repeat shared Compose strings, so a
 * reciter or an edition reads the same in a notification as on screen.
 */
class AndroidStringsTest {
    private fun strings(path: String): Map<String, String> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path))
        val nodes = document.getElementsByTagName("string")
        return (0 until nodes.length).associate { nodes.item(it).attributes.getNamedItem("name").nodeValue to nodes.item(it).textContent }
    }

    private val android = strings("src/main/res/values/strings.xml")
    private val shared = strings("../shared/src/commonMain/composeResources/values/strings.xml")

    @Test
    fun androidCopiesMatchTheSharedStrings() {
        for ((name, text) in android) shared[name]?.let { assertEquals(name, it, text) }
    }

    @Test
    fun everyLabelShownOutsideComposeHasAnAndroidCopy() {
        val labels = listOf("app_name", "surah_ayah", "ayah_number", "ayah_count", "downloads") +
            Reciter.entries.map { "reciter_" + it.name.lowercase() } +
            Edition.entries.map { "edition_" + it.name.lowercase() }
        for (name in labels) assertTrue(name, name in android && name in shared)
    }
}

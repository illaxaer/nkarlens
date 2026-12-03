package dev.nkarlens.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

class StringResourceParityTest {

    private val resRoot: File = sequenceOf(
        File(System.getProperty("user.dir"), "src/main/res"),
        File(System.getProperty("user.dir"), "app/src/main/res"),
    ).first { it.isDirectory }

    private fun parse(dir: String): Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(resRoot, "$dir/strings.xml"))

    private fun names(doc: Document, tag: String): Set<String> =
        (0 until doc.getElementsByTagName(tag).length)
            .map { (doc.getElementsByTagName(tag).item(it) as Element).getAttribute("name") }
            .toSet()

    @Test fun englishDefaultMirrorsEveryRussianResourceName() {
        val en = parse("values")
        val ru = parse("values-ru")
        for (tag in listOf("string", "string-array", "plurals")) {
            assertEquals("$tag names", names(ru, tag), names(en, tag))
        }
    }

    @Test fun arrayAndPluralItemCountsMatch() {
        val en = parse("values")
        val ru = parse("values-ru")
        for (tag in listOf("string-array", "plurals")) {
            val ruCounts = itemCounts(ru, tag)
            val enCounts = itemCounts(en, tag)
            assertEquals("$tag item counts", ruCounts, enCounts)
        }
        assertEquals("plural quantities", pluralQuantities(ru), pluralQuantities(en))
    }

    @Test fun formatPlaceholdersMatch() {
        val en = parse("values")
        val ru = parse("values-ru")
        for (tag in listOf("string", "string-array", "plurals")) {
            val ruItems = items(ru, tag)
            val enItems = items(en, tag)
            for ((name, ruText) in ruItems) {
                assertEquals(
                    "placeholders in $name",
                    placeholders(ruText),
                    placeholders(enItems.getValue(name)),
                )
            }
        }
    }

    private fun itemCounts(doc: Document, tag: String): Map<String, Int> = buildMap {
        val nodes = doc.getElementsByTagName(tag)
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as Element
            put(
                element.getAttribute("name"),
                element.getElementsByTagName("item").length,
            )
        }
    }

    private fun pluralQuantities(doc: Document): Map<String, List<String>> = buildMap {
        val nodes = doc.getElementsByTagName("plurals")
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as Element
            val quantities = (0 until element.getElementsByTagName("item").length).map {
                (element.getElementsByTagName("item").item(it) as Element)
                    .getAttribute("quantity")
            }
            put(element.getAttribute("name"), quantities)
        }
    }

    private fun items(doc: Document, tag: String): Map<String, String> = buildMap {
        val nodes = doc.getElementsByTagName(tag)
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as Element
            val text = if (tag == "string") {
                element.textContent
            } else {
                (0 until element.getElementsByTagName("item").length)
                    .joinToString("\u0000") {
                        element.getElementsByTagName("item").item(it).textContent
                    }
            }
            put(element.getAttribute("name"), text)
        }
    }

    private fun placeholders(text: String): List<String> =
        Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z%]""")
            .findAll(text)
            .map { it.value }
            .toList()
}

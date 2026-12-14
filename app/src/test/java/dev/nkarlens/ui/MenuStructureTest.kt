package dev.nkarlens.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.Node

class MenuStructureTest {

    private val menuFile: File = sequenceOf(
        File(System.getProperty("user.dir"), "src/main/res/menu/menu_main.xml"),
        File(System.getProperty("user.dir"), "app/src/main/res/menu/menu_main.xml"),
    ).first { it.isFile }

    @Test
    fun debugSubmenuOwnsLogAndLiveTest() {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(menuFile)
        val topLevel = itemChildren(document.documentElement)

        assertEquals(
            listOf("action_settings", "action_about", "action_debug"),
            topLevel.map(::itemId),
        )

        val debug = topLevel.single { itemId(it) == "action_debug" }
        val nestedMenu = elementChildren(debug).single { it.tagName == "menu" }

        assertEquals(
            listOf("action_send_log", "action_lens_live_test"),
            itemChildren(nestedMenu).map(::itemId),
        )
    }

    private fun itemChildren(parent: Element): List<Element> =
        elementChildren(parent).filter { it.tagName == "item" }

    private fun elementChildren(parent: Element): List<Element> =
        (0 until parent.childNodes.length)
            .map { parent.childNodes.item(it) }
            .filter { it.nodeType == Node.ELEMENT_NODE }
            .map { it as Element }

    private fun itemId(item: Element): String =
        item.getAttribute("android:id").substringAfter('/')
}

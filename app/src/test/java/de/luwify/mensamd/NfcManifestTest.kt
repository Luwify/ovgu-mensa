package de.luwify.mensamd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * From Android 17, an app targeting API 37+ only gets NFC intents dispatched to an activity protected by
 * DISPATCH_NFC_MESSAGE; without it NfcDispatcher drops the tag ("does not have DISPATCH_NFC_MESSAGE permission")
 * and the card popup never opens with the app closed.
 */
class NfcManifestTest {
    private val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.isFile }
    private val android = "http://schemas.android.com/apk/res/android"

    private fun activities(): List<Element> {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(manifest)
        val nodes = doc.getElementsByTagName("activity")
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.nfcActions(): List<String> {
        val actions = getElementsByTagName("action")
        return (0 until actions.length).map { (actions.item(it) as Element).getAttributeNS(android, "name") }
            .filter { it.startsWith("android.nfc.action.") }
    }

    @Test
    fun everyNfcActivityIsProtectedByDispatchNfcMessage() {
        val nfc = activities().filter { it.nfcActions().isNotEmpty() }
        assertEquals(listOf(".CardPopupActivity"), nfc.map { it.getAttributeNS(android, "name") })
        nfc.forEach {
            assertEquals("android.permission.DISPATCH_NFC_MESSAGE", it.getAttributeNS(android, "permission"))
        }
    }

    @Test
    fun popupKeepsItsTechFilter() {
        val popup = activities().single { it.getAttributeNS(android, "name") == ".CardPopupActivity" }
        assertTrue(popup.nfcActions().contains("android.nfc.action.TECH_DISCOVERED"))
        val meta = popup.getElementsByTagName("meta-data")
        val names = (0 until meta.length).map { (meta.item(it) as Element).getAttributeNS(android, "name") }
        assertTrue(names.contains("android.nfc.action.TECH_DISCOVERED"))
    }
}

package de.luwify.mensamd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Unused permissions and components that libraries (WorkManager, Room, androidx.core, profileinstaller) merge into the
 * manifest are removed with tools:node="remove". A foreground or expedited worker would need WAKE_LOCK,
 * FOREGROUND_SERVICE and SystemForegroundService back: change this test together with the manifest then.
 */
class LibraryManifestTest {
    private val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.isFile }
    private val android = "http://schemas.android.com/apk/res/android"
    private val tools = "http://schemas.android.com/tools"
    private val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(manifest)

    private fun elements(tag: String): List<Element> {
        val nodes = doc.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun removed(tag: String) =
        elements(tag).filter { it.getAttributeNS(tools, "node") == "remove" }.map { it.getAttributeNS(android, "name") }.toSet()

    @Test
    fun unusedLibraryPartsStayRemoved() {
        assertEquals(
            setOf(
                "android.permission.WAKE_LOCK",
                "android.permission.FOREGROUND_SERVICE",
                "\${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            ),
            removed("uses-permission"),
        )
        assertEquals(setOf("\${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"), removed("permission"))
        assertEquals(
            setOf("androidx.work.impl.foreground.SystemForegroundService", "androidx.room.MultiInstanceInvalidationService"),
            removed("service"),
        )
        assertEquals(
            setOf("androidx.work.impl.diagnostics.DiagnosticsReceiver", "androidx.profileinstaller.ProfileInstallReceiver"),
            removed("receiver"),
        )
    }

    @Test
    fun ownPermissionsAreKept() {
        val declared = elements("uses-permission").filter { !it.hasAttributeNS(tools, "node") }
            .map { it.getAttributeNS(android, "name") }.toSet()
        assertTrue(
            declared.containsAll(
                setOf(
                    "android.permission.INTERNET",
                    "android.permission.NFC",
                    "android.permission.POST_NOTIFICATIONS",
                    "android.permission.REQUEST_INSTALL_PACKAGES",
                ),
            ),
        )
    }
}

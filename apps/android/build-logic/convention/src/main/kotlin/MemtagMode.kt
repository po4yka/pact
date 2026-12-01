// SPDX-License-Identifier: MPL-2.0

import java.io.File
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Reads the MTE mode (`android:memtagMode`) of a merged manifest (docs/ARCHITECTURE.md §14.10). */
object MemtagMode {
    private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
    private const val ATTRIBUTE = "memtagMode"

    /**
     * Returns one line for each defect of [manifest]. The `<application>` element MUST set
     * `android:memtagMode` to [requiredMode], and no other element can set a different mode. A
     * manifest that the check cannot parse is a defect.
     */
    fun manifestDefects(manifest: File, requiredMode: String): List<String> {
        val root =
            try {
                parse(manifest)
            } catch (exception: Exception) {
                return listOf("${manifest.name}: cannot parse the manifest: ${exception.message}")
            }
        val defects = mutableListOf<String>()
        val applications = root.getElementsByTagName("application")
        if (applications.length != 1) {
            defects += "${manifest.name}: ${applications.length} <application> elements, not 1"
        } else {
            val application = applications.item(0) as Element
            val mode = application.getAttributeNS(ANDROID_NAMESPACE, ATTRIBUTE)
            if (mode != requiredMode) {
                defects +=
                    "${manifest.name}: <application> has android:memtagMode=\"$mode\", " +
                        "not \"$requiredMode\""
            }
        }
        val elements = root.getElementsByTagName("*")
        for (index in 0 until elements.length) {
            val element = elements.item(index) as Element
            if (element.tagName == "application") continue
            if (!element.hasAttributeNS(ANDROID_NAMESPACE, ATTRIBUTE)) continue
            val mode = element.getAttributeNS(ANDROID_NAMESPACE, ATTRIBUTE)
            if (mode != requiredMode) {
                defects +=
                    "${manifest.name}: <${element.tagName}> has android:memtagMode=\"$mode\", " +
                        "not \"$requiredMode\""
            }
        }
        return defects
    }

    private fun parse(manifest: File): Element {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        // A manifest has no document type. These settings stop external entities.
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        factory.isExpandEntityReferences = false
        return factory.newDocumentBuilder().parse(manifest).documentElement
    }
}

// SPDX-License-Identifier: MPL-2.0

import java.io.File
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Parses a merged manifest with namespaces and returns its root element. */
internal fun parseManifest(manifest: File): Element {
    val factory = DocumentBuilderFactory.newInstance()
    factory.isNamespaceAware = true
    // A manifest has no document type. These settings stop external entities.
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
    factory.isExpandEntityReferences = false
    return factory.newDocumentBuilder().parse(manifest).documentElement
}

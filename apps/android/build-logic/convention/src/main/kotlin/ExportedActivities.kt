// SPDX-License-Identifier: MPL-2.0

import java.io.File
import org.w3c.dom.Element

/**
 * Reads the exported activities of a merged manifest. The application has one activity with the
 * screen protection of its window (docs/ARCHITECTURE.md §14.9), so a library MUST NOT add a second
 * entry point.
 */
object ExportedActivities {
    private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"

    /**
     * Returns one line for each defect of [manifest]. Exactly one `<activity>` or
     * `<activity-alias>` MUST have `android:exported="true"`. A manifest that the check cannot
     * parse is a defect.
     */
    fun manifestDefects(manifest: File): List<String> {
        val root =
            try {
                parseManifest(manifest)
            } catch (exception: Exception) {
                return listOf("${manifest.name}: cannot parse the manifest: ${exception.message}")
            }
        val exported =
            listOf("activity", "activity-alias").flatMap { tag ->
                val elements = root.getElementsByTagName(tag)
                (0 until elements.length)
                    .map { elements.item(it) as Element }
                    .filter { it.getAttributeNS(ANDROID_NAMESPACE, "exported") == "true" }
                    .map { it.getAttributeNS(ANDROID_NAMESPACE, "name") }
            }
        if (exported.size == 1) return emptyList()
        return listOf(
            "${manifest.name}: ${exported.size} exported activities, not 1: " +
                exported.joinToString(),
        )
    }
}

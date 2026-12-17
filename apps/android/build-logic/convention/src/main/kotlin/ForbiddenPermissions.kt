// SPDX-License-Identifier: MPL-2.0

import java.io.File
import org.w3c.dom.Element

/**
 * Reads the permissions of a merged manifest. Pact has no server and sends no data
 * (docs/PLATFORM-STACK.md §1), so no build of the application, debug included, can ask for network
 * access. A library that adds `INTERNET`, for example ML Kit, fails the build (ADR-038).
 */
object ForbiddenPermissions {
    private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"

    /** The permissions that no merged manifest of the application can have. */
    val FORBIDDEN: Set<String> = setOf("android.permission.INTERNET")

    /**
     * Returns one line for each defect of [manifest]. A `<uses-permission>` or
     * `<uses-permission-sdk-23>` with a name in [FORBIDDEN] is a defect. A manifest that the check
     * cannot parse is a defect.
     */
    fun manifestDefects(manifest: File): List<String> {
        val root =
            try {
                parseManifest(manifest)
            } catch (exception: Exception) {
                return listOf("${manifest.name}: cannot parse the manifest: ${exception.message}")
            }
        return listOf("uses-permission", "uses-permission-sdk-23")
            .flatMap { tag ->
                val elements = root.getElementsByTagName(tag)
                (0 until elements.length).map {
                    (elements.item(it) as Element).getAttributeNS(ANDROID_NAMESPACE, "name")
                }
            }
            .filter { it in FORBIDDEN }
            .distinct()
            .map { "${manifest.name}: forbidden permission $it" }
    }
}

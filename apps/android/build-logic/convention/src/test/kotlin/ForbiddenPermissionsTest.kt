// SPDX-License-Identifier: MPL-2.0

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ForbiddenPermissionsTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun theCameraAndOtherPermissionsHaveNoDefect() {
        val manifest =
            manifest(
                """
                <uses-permission android:name="android.permission.CAMERA" />
                <uses-permission android:name="android.permission.HIDE_OVERLAY_WINDOWS" />
                """,
            )

        assertEquals(emptyList<String>(), ForbiddenPermissions.manifestDefects(manifest))
    }

    @Test
    fun theInternetPermissionIsADefect() {
        val manifest =
            manifest(
                """
                <uses-permission android:name="android.permission.CAMERA" />
                <uses-permission android:name="android.permission.INTERNET" />
                """,
            )

        assertEquals(
            listOf("AndroidManifest.xml: forbidden permission android.permission.INTERNET"),
            ForbiddenPermissions.manifestDefects(manifest),
        )
    }

    @Test
    fun theInternetPermissionForApi23AndLaterIsADefect() {
        val manifest =
            manifest("""<uses-permission-sdk-23 android:name="android.permission.INTERNET" />""")

        assertEquals(1, ForbiddenPermissions.manifestDefects(manifest).size)
    }

    @Test
    fun aManifestThatDoesNotParseIsADefect() {
        val file = temporaryFolder.newFile("AndroidManifest.xml")
        file.writeText("<manifest")

        val defects = ForbiddenPermissions.manifestDefects(file)

        assertEquals(1, defects.size)
        assertTrue(defects.single().contains("cannot parse"))
    }

    private fun manifest(permissions: String): File {
        val file = temporaryFolder.newFile("AndroidManifest.xml")
        file.writeText(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
            $permissions
            <application />
            </manifest>
            """
                .trimIndent(),
        )
        return file
    }
}

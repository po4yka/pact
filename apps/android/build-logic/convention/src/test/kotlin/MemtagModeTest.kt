// SPDX-License-Identifier: MPL-2.0

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MemtagModeTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun anApplicationWithTheRequiredModeHasNoDefect() {
        val manifest = manifest("""<application android:memtagMode="sync" />""")

        assertEquals(emptyList<String>(), MemtagMode.manifestDefects(manifest, "sync"))
    }

    @Test
    fun aMissingModeIsADefect() {
        val defects = MemtagMode.manifestDefects(manifest("<application />"), "sync")

        assertEquals(
            listOf("AndroidManifest.xml: <application> has android:memtagMode=\"\", not \"sync\""),
            defects,
        )
    }

    @Test
    fun aDifferentModeIsADefect() {
        val manifest = manifest("""<application android:memtagMode="async" />""")

        assertEquals(1, MemtagMode.manifestDefects(manifest, "sync").size)
    }

    @Test
    fun aProcessThatChangesTheModeIsADefect() {
        val manifest =
            manifest(
                """
                <application android:memtagMode="sync">
                    <processes>
                        <process android:process=":parser" android:memtagMode="off" />
                    </processes>
                </application>
                """,
            )

        val defects = MemtagMode.manifestDefects(manifest, "sync")

        assertEquals(
            listOf("AndroidManifest.xml: <process> has android:memtagMode=\"off\", not \"sync\""),
            defects,
        )
    }

    @Test
    fun aProcessWithTheRequiredModeHasNoDefect() {
        val manifest =
            manifest(
                """
                <application android:memtagMode="sync">
                    <processes><process android:process=":parser" android:memtagMode="sync" /></processes>
                </application>
                """,
            )

        assertEquals(emptyList<String>(), MemtagMode.manifestDefects(manifest, "sync"))
    }

    @Test
    fun anAttributeWithoutTheAndroidNamespaceDoesNotCount() {
        val manifest = manifest("""<application memtagMode="sync" />""")

        assertEquals(1, MemtagMode.manifestDefects(manifest, "sync").size)
    }

    @Test
    fun aManifestThatTheCheckCannotParseIsADefect() {
        val file = temporaryFolder.newFile("AndroidManifest.xml")
        file.writeText("<manifest>")

        val defects = MemtagMode.manifestDefects(file, "sync")

        assertEquals(1, defects.size)
        assertTrue(defects.single().contains("cannot parse"))
    }

    @Test
    fun aDocumentTypeIsRefused() {
        val file = temporaryFolder.newFile("AndroidManifest.xml")
        file.writeText(
            """
            <?xml version="1.0"?>
            <!DOCTYPE manifest [<!ENTITY mode "sync">]>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application android:memtagMode="&mode;" />
            </manifest>
            """
                .trimIndent(),
        )

        assertTrue(MemtagMode.manifestDefects(file, "sync").single().contains("cannot parse"))
    }

    private fun manifest(application: String): File {
        val file = temporaryFolder.newFile("AndroidManifest.xml")
        file.writeText(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
            $application
            </manifest>
            """
                .trimIndent(),
        )
        return file
    }
}

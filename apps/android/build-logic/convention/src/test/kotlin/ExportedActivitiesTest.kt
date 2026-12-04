// SPDX-License-Identifier: MPL-2.0

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExportedActivitiesTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun oneExportedActivityHasNoDefect() {
        val manifest =
            manifest(
                """
                <activity android:name="app.Main" android:exported="true" />
                <activity android:name="lib.Internal" android:exported="false" />
                <activity android:name="lib.Default" />
                """,
            )

        assertEquals(emptyList<String>(), ExportedActivities.manifestDefects(manifest))
    }

    @Test
    fun aSecondExportedActivityIsADefect() {
        val manifest =
            manifest(
                """
                <activity android:name="app.Main" android:exported="true" />
                <activity android:name="androidx.activity.ComponentActivity" android:exported="true" />
                """,
            )

        assertEquals(
            listOf(
                "AndroidManifest.xml: 2 exported activities, not 1: " +
                    "app.Main, androidx.activity.ComponentActivity",
            ),
            ExportedActivities.manifestDefects(manifest),
        )
    }

    @Test
    fun anExportedActivityAliasCounts() {
        val manifest =
            manifest(
                """
                <activity android:name="app.Main" android:exported="true" />
                <activity-alias android:name="app.Alias" android:targetActivity="app.Main"
                    android:exported="true" />
                """,
            )

        assertEquals(1, ExportedActivities.manifestDefects(manifest).size)
    }

    @Test
    fun noExportedActivityIsADefect() {
        val manifest = manifest("""<activity android:name="app.Main" android:exported="false" />""")

        assertEquals(1, ExportedActivities.manifestDefects(manifest).size)
    }

    @Test
    fun aDocumentTypeIsRefused() {
        val file = temporaryFolder.newFile("AndroidManifest.xml")
        file.writeText(
            """
            <?xml version="1.0"?>
            <!DOCTYPE manifest [<!ENTITY on "true">]>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application><activity android:name="a.B" android:exported="&on;" /></application>
            </manifest>
            """
                .trimIndent(),
        )

        assertTrue(ExportedActivities.manifestDefects(file).single().contains("cannot parse"))
    }

    private fun manifest(activities: String): File {
        val file = temporaryFolder.newFile("AndroidManifest.xml")
        file.writeText(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
            <application>
            $activities
            </application>
            </manifest>
            """
                .trimIndent(),
        )
        return file
    }
}

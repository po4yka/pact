// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.graphics.Bitmap
import android.graphics.Canvas
import com.github.takahirom.roborazzi.captureRoboImage
import org.robolectric.shadows.ShadowDialog

/**
 * Captures only the window of the latest dialog. A capture of the screen also shows the window
 * behind the dialog, and Robolectric does not always draw that window, so the image is not stable.
 */
internal fun captureDialog(path: String) {
    val view = checkNotNull(ShadowDialog.getLatestDialog().window).decorView
    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    view.draw(Canvas(bitmap))
    bitmap.captureRoboImage(path)
}

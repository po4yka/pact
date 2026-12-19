// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.time.Duration.Companion.minutes

private const val CHANNEL = "requests"
private const val REQUEST_NOTICE = 1

private enum class Permission {
    NotRequested,
    Blocked,
    Enabled,
}

private fun Context.permission(): Permission {
    val manager = getSystemService(NotificationManager::class.java)
    val channel = manager.getNotificationChannel(CHANNEL) ?: return Permission.NotRequested
    return if (
        checkSelfPermission(POST_NOTIFICATIONS) == PERMISSION_GRANTED &&
            manager.areNotificationsEnabled() &&
            channel.importance != NotificationManager.IMPORTANCE_NONE
    )
        Permission.Enabled
    else Permission.Blocked
}

internal fun Context.createRequestChannel() {
    val channel =
        NotificationChannel(
            CHANNEL,
            getString(R.string.notice_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
    channel.setShowBadge(false)
    getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
}

@Composable
internal fun NotificationPreference() {
    val context = LocalContext.current
    var state by remember { mutableStateOf(context.permission()) }
    LifecycleResumeEffect(context) {
        state = context.permission()
        onPauseOrDispose {}
    }
    val launcher =
        rememberLauncherForActivityResult(RequestPermission()) {
            state = context.permission()
        }
    if (state == Permission.NotRequested) {
        Text(stringResource(R.string.notice_explain))
        TransferButton(R.string.notice_enable) {
            context.createRequestChannel()
            launcher.launch(POST_NOTIFICATIONS)
        }
    } else {
        if (state == Permission.Blocked) Text(stringResource(R.string.notice_blocked))
        TransferButton(R.string.notice_manage) {
            val settings =
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            try {
                context.startActivity(settings)
            } catch (_: ActivityNotFoundException) {
                state = context.permission()
            }
        }
    }
}

fun notifyNewRequest(context: Context, activity: Class<out Activity>) {
    try {
        if (
            context.permission() != Permission.Enabled ||
                context.checkSelfPermission(POST_NOTIFICATIONS) != PERMISSION_GRANTED
        )
            return
        val open = Intent.makeMainActivity(ComponentName(context, activity))
        val target = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE)
        val notice =
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.request_notification)
                .setContentTitle(context.getString(R.string.notice_text))
                .setLocalOnly(true)
                .setAutoCancel(true)
                .setTimeoutAfter(5.minutes.inWholeMilliseconds)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(target)
                .build()
        context.getSystemService(NotificationManager::class.java).notify(REQUEST_NOTICE, notice)
    } catch (_: SecurityException) {
        return
    }
}

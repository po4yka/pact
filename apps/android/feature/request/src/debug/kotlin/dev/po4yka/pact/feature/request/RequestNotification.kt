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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.time.Duration.Companion.minutes

private const val CHANNEL = "requests"
private const val REQUEST_NOTICE = 1
private const val COUNT_CHANNEL = "pending-requests"
private const val COUNT_NOTICE = 2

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
internal fun NotificationPreference(model: InboxModel, activity: Class<out Activity>) {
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
    fun manage() {
        val settings =
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        try {
            context.startActivity(settings)
        } catch (_: ActivityNotFoundException) {
            state = context.permission()
        }
    }
    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
        if (state == Permission.NotRequested) {
            NotificationRow(R.string.notice_enable, R.string.notice_explain) {
                context.createRequestChannel()
                launcher.launch(POST_NOTIFICATIONS)
            }
        } else {
            if (state == Permission.Enabled) CountPreference(model, activity)
            val blocked = R.string.notice_blocked.takeIf { state == Permission.Blocked }
            NotificationRow(R.string.notice_manage, blocked, ::manage)
        }
    }
}

@Composable
private fun NotificationRow(label: Int, note: Int?, action: () -> Unit) {
    DirectoryRow(
        label,
        R.drawable.request_notification,
        supporting = note?.let { stringResource(it) },
        disclosure = false,
        onClick = action,
    )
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

@Composable
private fun CountPreference(model: InboxModel, activity: Class<out Activity>) {
    val context = LocalContext.current.applicationContext
    var enabled by remember(model) { mutableStateOf(model.pendingBadge != null) }
    NotificationRow(if (enabled) R.string.badge_off else R.string.badge_on, R.string.badge_help) {
        enabled = !enabled
        if (enabled)
            model.badgeForSession { count, fresh -> context.updateBadge(activity, count, fresh) }
        else model.badgeForSession(null)
    }
}

/** Only a newly committed request can create a notice. Later updates never resurrect it. */
internal fun Context.updateBadge(activity: Class<out Activity>, count: Int, fresh: Boolean) {
    val manager = getSystemService(NotificationManager::class.java)
    try {
        if (
            count == 0 ||
                permission() != Permission.Enabled ||
                checkSelfPermission(POST_NOTIFICATIONS) != PERMISSION_GRANTED
        ) {
            manager.cancel(COUNT_NOTICE)
            return
        }
        if (fresh || manager.activeNotifications.any { it.id == COUNT_NOTICE }) {
            val notice = badgeNotice(manager, activity, count)
            manager.cancel(REQUEST_NOTICE)
            manager.notify(COUNT_NOTICE, notice)
        }
    } catch (_: SecurityException) {
        return
    }
}

private fun Context.badgeNotice(
    manager: NotificationManager,
    activity: Class<out Activity>,
    count: Int,
): Notification {
    val channel =
        NotificationChannel(
            COUNT_CHANNEL,
            getString(R.string.badge_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
    channel.setShowBadge(true)
    manager.createNotificationChannel(channel)
    val open = Intent.makeMainActivity(ComponentName(this, activity))
    val target = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE)
    return Notification.Builder(this, COUNT_CHANNEL)
        .setSmallIcon(R.drawable.request_notification)
        .setContentTitle(getString(R.string.badge_channel))
        .setLocalOnly(true)
        .setAutoCancel(true)
        .setOnlyAlertOnce(true)
        .setNumber(count)
        .setTimeoutAfter(5.minutes.inWholeMilliseconds)
        .setVisibility(Notification.VISIBILITY_SECRET)
        .setContentIntent(target)
        .build()
}

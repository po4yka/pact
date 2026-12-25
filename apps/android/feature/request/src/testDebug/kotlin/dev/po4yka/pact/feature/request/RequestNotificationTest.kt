// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionFailure
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class RequestNotificationTest {
    @Test
    fun onlyANewVerifiedReviewTriggersTheCallback() = runTest {
        val session = FakeSession()
        val engine = Directory(session)
        var notices = 0
        val model =
            InboxModel(
                engine,
                backgroundScope,
                onNewRequest = { notices++ },
                authorizeDirectory = { true },
            )
        model.unlock()
        runCurrent()
        model.select(engine.second)
        runCurrent()
        model.openIncoming()
        model.back()
        model.select(engine.first)
        runCurrent()
        model.receivePacket(byteArrayOf(1))
        runCurrent()
        model.back()
        model.cancel()
        runCurrent()
        session.rejectNext = true
        model.receivePacket(byteArrayOf(2))
        runCurrent()
        assertEquals(0, notices)
        model.receivePacket(session.request())
        runCurrent()
        assertTrue(model.route.value is RequestRoute.Review)
        model.back()
        model.openIncoming()
        runCurrent()
        assertEquals(1, notices)
    }

    @Test
    fun pendingBadgeNeedsANewAlertAndStopsOnLock() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val manager = context.getSystemService(NotificationManager::class.java)
        context.createRequestChannel()
        shadowOf(context).grantPermissions(POST_NOTIFICATIONS)
        val model = InboxModel(Directory(), backgroundScope)
        assertNull(model.pendingBadge)
        model.badgeForSession { n, fresh -> context.updateBadge(Activity::class.java, n, fresh) }
        model.pendingBadge?.invoke(PENDING_REQUESTS, false)
        assertTrue(manager.activeNotifications.isEmpty())
        model.pendingBadge?.invoke(PENDING_REQUESTS, true)
        val notice = manager.activeNotifications.single().notification
        assertEquals(PENDING_REQUESTS, notice.number)
        assertEquals(Notification.VISIBILITY_SECRET, notice.visibility)
        model.pendingBadge?.invoke(1, false)
        assertEquals(1, manager.activeNotifications.single().notification.number)
        model.lock()
        assertTrue(manager.activeNotifications.isEmpty())
        assertNull(model.pendingBadge)
    }

    @Test
    fun anUncertainDecisionClearsTheCountAndItsOptIn() = runTest {
        val session = FakeSession().apply { decisionFailure = DecisionFailure.OutcomeUnknown }
        val engine = Directory(session)
        val model = InboxModel(engine, backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        model.select(engine.second)
        runCurrent()
        val counts = mutableListOf<Int>()
        model.badgeForSession { count, _ -> counts.add(count) }
        model.openIncoming()
        (model.route.value as RequestRoute.Review).flow.select(Decision.Decline)
        runCurrent()
        assertEquals(listOf(0), counts)
        assertNull(model.pendingBadge)
        assertNull(model.book.value)
    }

    @Test
    fun aPairingThatStopsClearsTheCountBeforeTheNextUnlock() = runTest {
        val model = InboxModel(Directory(), backgroundScope, authorizeDirectory = { true })
        model.unlock()
        runCurrent()
        val counts = mutableListOf<Int>()
        model.badgeForSession { count, _ -> counts.add(count) }
        model.startPairing()
        runCurrent()
        val pairing = (model.route.value as RequestRoute.Pairing).model
        pairing.person.select(PairingPerson.Kind.Unknown)
        pairing.start()
        runCurrent()
        assertEquals(PairingStep.Stopped, pairing.state.value.step)
        assertEquals(listOf(0), counts)
        assertNull(model.pendingBadge)
        model.unlock()
        runCurrent()
        assertNull(model.pendingBadge)
    }

    @Test
    fun notificationNeedsExplicitOptInAndPermissionAndHasNoRequestData() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val manager = context.getSystemService(NotificationManager::class.java)
        shadowOf(context).grantPermissions(POST_NOTIFICATIONS)
        notifyNewRequest(context, Activity::class.java)
        assertTrue(manager.activeNotifications.isEmpty())
        context.createRequestChannel()
        shadowOf(context).denyPermissions(POST_NOTIFICATIONS)
        notifyNewRequest(context, Activity::class.java)
        assertTrue(manager.activeNotifications.isEmpty())
        shadowOf(context).grantPermissions(POST_NOTIFICATIONS)
        notifyNewRequest(context, Activity::class.java)
        notifyNewRequest(context, Activity::class.java)
        val notice = manager.activeNotifications.single().notification
        assertEquals("New Pact request", notice.extras.getString(Notification.EXTRA_TITLE))
        assertNull(notice.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(notice.actions.isNullOrEmpty())
        assertTrue(notice.flags and Notification.FLAG_LOCAL_ONLY != 0)
        assertTrue(notice.contentIntent.isImmutable)
        val open = shadowOf(notice.contentIntent).savedIntent
        assertNull(open.extras)
        assertNull(open.data)
        assertEquals(Intent.ACTION_MAIN, open.action)
    }
}

private const val PENDING_REQUESTS = 3

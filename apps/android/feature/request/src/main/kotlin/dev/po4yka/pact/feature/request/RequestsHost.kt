// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.retain.RetainedEffect
import androidx.compose.runtime.retain.RetainedValuesStoreRegistry
import androidx.compose.runtime.retain.retainRetainedValuesStoreRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.PaneBackHandler
import dev.po4yka.pact.core.designsystem.SinglePane
import dev.po4yka.pact.core.designsystem.backPreview
import dev.po4yka.pact.core.designsystem.rememberBackProgress
import dev.po4yka.pact.core.ffi.RequestDraft

/**
 * The Requests destination on the trial path: the inbox, the review of a request, the result, and
 * the send screen. The route is local state of [model], not a navigation key, so no capsule bytes
 * go to the saved back stack. The back gesture ends the review or the send and returns to the inbox
 * (docs/DESIGN.md §5.2); it does nothing while the system prompts run.
 *
 * [onTask] reports true while a screen of one task shows (the review or the result). The
 * application hides its navigation bar then, so it does not cover the terms. [onEndSession] is the
 * "End session" action of the inbox. It is null when the build has no such action.
 *
 * The pairing flow needs the camera and a QR image. [qrMatrix] makes the grid of a QR part, and
 * [scanner] is the camera slot. Without one of them the inbox has no pairing action, as in a
 * release build. [onOpenCameraSettings] opens the system settings of the app when the camera is not
 * allowed. It is null when the app cannot open them. [haptics] is the vault preference for system
 * feedback: when it is false, the result plays no feedback pattern (docs/DESIGN.md §2.5).
 */
@Composable
fun RequestsHost(
    model: InboxModel,
    modifier: Modifier = Modifier,
    onTask: (Boolean) -> Unit = {},
    onEndSession: (() -> Unit)? = null,
    qrMatrix: ((String) -> QrMatrix)? = null,
    scanner: PairingScanner? = null,
    onOpenCameraSettings: (() -> Unit)? = null,
    haptics: Boolean = true,
    directory: Boolean = false,
    transfers: TransferSlots? = null,
    openRequests: (() -> Unit)? = null,
    openContacts: (() -> Unit)? = null,
) {
    val route by model.route.collectAsState()
    val list = rememberLazyListState()
    val pairing = if (qrMatrix != null && scanner != null) PairingSlots(qrMatrix, scanner) else null
    val book by model.book.collectAsState()
    val managed = if (book == null) null else retainRetainedValuesStoreRegistry()
    RequestPane(model, route, onTask, transfers, modifier) { preview ->
        when (val current = route) {
            RequestRoute.Inbox ->
                InboxRoute(
                    model,
                    onEndSession,
                    pairing != null,
                    modifier,
                    directory,
                    transfers,
                    openRequests,
                    openContacts,
                    list,
                )
            is RequestRoute.Proposal -> ConsentScreen(current, model, preview)
            is RequestRoute.Payment -> PaymentRoute(model, current, preview)
            is DetailsRoute -> DetailsRouteScreen(model, current, preview)
            is RequestRoute.History ->
                HistoryScreen(current.records, model, preview, current.contact, current.lookup)
            is RequestRoute.Export -> transfers?.revoke?.invoke(current.text, preview)
            RequestRoute.Blocked -> BlockedDevicesScreen(model, preview)
            RequestRoute.Manage -> ManageRoute(model, directory, transfers, managed, preview)
            RequestRoute.Check -> RevocationCheckScreen(model, directory, transfers, preview)
            is RequestRoute.Revoked ->
                RevocationResultScreen(current.device, directory, model::back, preview)
            is RequestRoute.Review -> ReviewRoute(model, current, preview)
            is RequestRoute.Result -> ResultRoute(model, current, haptics, preview)
            is RequestRoute.Send -> SendRoute(model, current, transfers, preview)
            is RequestRoute.Pairing ->
                if (pairing != null) {
                    PairingRoute(current.model, pairing, onOpenCameraSettings, preview)
                } else {
                    InboxRoute(model, onEndSession, false, modifier)
                }
        }
    }
}

@Composable
private fun RequestPane(
    model: InboxModel,
    route: RequestRoute,
    onTask: (Boolean) -> Unit,
    transfers: TransferSlots?,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val backProgress = rememberBackProgress()
    val recoveryKey by model.recoveryKey.collectAsState()
    val key = recoveryKey.takeIf { route.canShowRecoveryKey }
    val task = route.isTask || key != null
    val report by rememberUpdatedState(onTask)
    RetainedEffect(model) {
        model.refresh()
        onRetire {}
    }
    LaunchedEffect(task) { report(task) }
    DisposableEffect(Unit) { onDispose { report(false) } }
    if (key != null) {
        SinglePane { transfers?.recoveryKey?.invoke(key, modifier) }
        return
    }
    val preview = modifier.backPreview(backProgress)
    SinglePane(fold = if (route.spansPanes) null else PactTheme.contentFold) {
        content(preview)
    }
    PaneBackHandler(enabled = route != RequestRoute.Inbox, backProgress, model::back)
}

private val RequestRoute.canShowRecoveryKey: Boolean
    get() = this == RequestRoute.Inbox || this == RequestRoute.Manage

private val RequestRoute.spansPanes: Boolean
    get() = this == RequestRoute.Inbox || this is RequestRoute.Pairing

private val RequestRoute.isTask: Boolean
    get() =
        when (this) {
            RequestRoute.Inbox,
            is RequestRoute.Send -> false
            is RequestRoute.Review,
            is RequestRoute.Result,
            is RequestRoute.Pairing,
            is RequestRoute.Proposal,
            is RequestRoute.Payment,
            is DetailsRoute,
            is RequestRoute.History,
            is RequestRoute.Export,
            RequestRoute.Blocked,
            RequestRoute.Manage,
            RequestRoute.Check,
            is RequestRoute.Revoked -> true
        }

/**
 * The tools keep their state until the directory locks, also while another screen is open. The
 * Requests destination shows the inbox instead, because only the inbox shows a received file.
 */
@Composable
private fun ManageRoute(
    model: InboxModel,
    directory: Boolean,
    transfers: TransferSlots?,
    managed: RetainedValuesStoreRegistry?,
    modifier: Modifier = Modifier,
) {
    if (!directory) {
        LaunchedEffect(model) { model.back() }
        return
    }
    val current by model.book.collectAsState()
    val book = current ?: return
    managed?.LocalRetainedValuesStoreProvider(RequestRoute.Manage) {
        transfers?.manage?.invoke(book, modifier)
    }
}

/** The two debug-only slots of the pairing flow. */
private class PairingSlots(val qrMatrix: (String) -> QrMatrix, val scanner: PairingScanner)

@Composable
private fun PairingRoute(
    model: PairingModel,
    slots: PairingSlots,
    onOpenCameraSettings: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    PairingScreen(
        state,
        PairingActions.of(model, onOpenCameraSettings),
        slots.qrMatrix,
        slots.scanner,
        modifier,
        deviceName = model.deviceName,
        person = model.person,
    )
}

@Composable
private fun ResultRoute(
    model: InboxModel,
    current: RequestRoute.Result,
    haptics: Boolean,
    modifier: Modifier = Modifier,
) {
    ResultScreen(
        current.result,
        model::back,
        modifier,
        haptics = haptics,
        remote = current.contact?.remote,
        contact = current.contact,
        kind = current.request?.kind,
        terms = current.request?.terms,
    )
}

@Composable
private fun ReviewRoute(
    model: InboxModel,
    route: RequestRoute.Review,
    modifier: Modifier = Modifier,
) {
    val decision by route.flow.state.collectAsState()
    val inbox by model.state.collectAsState()
    val review =
        remember(route.request) {
            ReviewModel(
                route.request,
                ReviewContact(
                    route.request.requesterDevice,
                    route.request.requesterTrust,
                    model.book.value?.selected?.localAlias,
                ),
            )
        }
    RequestScreen(
        review,
        decision,
        DecisionActions.of(
            route.flow,
            reviewAgain = model::reviewAgain,
            close = model::back,
            send = { model.send(SendKind.Answer) },
            reviewable = inbox.incoming != null,
            hasHistory = model.hasDirectory,
        ),
        modifier,
    )
}

@Composable
private fun PaymentRoute(
    model: InboxModel,
    screen: RequestRoute.Payment,
    modifier: Modifier = Modifier,
) {
    val session = checkNotNull(model.persistent)
    val sending by model.sending.collectAsState()
    PaymentScreen(
        screen.editor,
        preview = { draft ->
            if (screen.editor.opinion)
                session.preview(RequestDraft.Opinion(draft, screen.editor.claimedRequester))
            else session.preview(draft)
        },
        diagnose = session::diagnosePayment,
        close = model::back,
        modifier = modifier,
        contact = screen.contact.label,
        sending = sending,
        send = { draft, deferred -> model.drafts.sendPayment(screen, draft, deferred) },
    )
}

@Composable
private fun DetailsRouteScreen(
    model: InboxModel,
    screen: DetailsRoute,
    modifier: Modifier = Modifier,
) {
    val session = checkNotNull(model.persistent)
    val sending by model.sending.collectAsState()
    DetailsScreen(
        screen.editor,
        contact = screen.contact.label,
        sending = sending,
        preview = session::preview,
        send = { draft, deferred ->
            model.drafts.sendTerms(screen, screen.contact, draft, deferred)
        },
        close = model::back,
        modifier = modifier,
    )
}

@Composable
private fun SendRoute(
    model: InboxModel,
    screen: RequestRoute.Send,
    tools: TransferSlots?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by model.state.collectAsState()
    SendScreen(
        kind = screen.kind,
        contact = screen.contact,
        deadline =
            when (screen.kind) {
                SendKind.Request -> state.outgoingDeadline
                SendKind.Answer -> state.answerDeadline
            },
        content = { tools?.send?.invoke(screen) },
        firstSend = { model.carrierExplanationPending },
        send = {
            model.deliver(screen) {
                model.markCarrierExplained()
                shareCapsule(context, it)
            }
        },
        close = model::back,
        modifier = modifier,
    )
}

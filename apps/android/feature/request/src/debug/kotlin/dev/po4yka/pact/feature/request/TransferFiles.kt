// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val MAX_CAPSULE_BYTES = 68 * 1024
private const val MAX_DEVICE_BYTES = 64 * 1024
private const val MAX_INVITE_BYTES = 32 * 1024
private const val MAX_ARCHIVE_BYTES = 16 * 1024 * 1024

internal enum class Document(val mime: String, val extension: String, val limit: Int) {
    Packet("application/vnd.pact.capsule", "pact", MAX_CAPSULE_BYTES),
    Invite("application/vnd.pact.invite", "pactinvite", MAX_INVITE_BYTES),
    Device("application/vnd.pact.device", "pactdevice", MAX_DEVICE_BYTES),
    Archive("application/vnd.pact.archive", "pactarchive", MAX_ARCHIVE_BYTES),
    Paper("application/pdf", "pdf", MAX_ARCHIVE_BYTES),
}

class TransferProvider : FileProvider() {
    override fun getType(uri: Uri): String =
        Document.entries.find { uri.lastPathSegment?.endsWith(".${it.extension}") == true }?.mime
            ?: "application/octet-stream"
}

private const val KEEP_MILLIS = 15 * 60 * 1000L

/** Do not open an unsolicited stream or use a path supplied by another process. */
@Suppress("SwallowedException")
fun readSharedTransfer(intent: Intent?): IncomingTransfer? =
    try {
        when {
            intent?.action == Intent.ACTION_SEND && intent.type == "text/plain" -> {
                val text = CapsuleText.bounded(intent.getStringExtra(Intent.EXTRA_TEXT))
                text
                    ?.takeIf {
                        CapsuleText.candidates(it).isNotEmpty() || it.startsWith("pact-revoke1:")
                    }
                    ?.let { IncomingTransfer(null, it) }
            }
            intent == null ||
                (intent.type != Document.Packet.mime && intent.type != Document.Invite.mime) -> null
            intent.action == Intent.ACTION_VIEW ->
                sharedFile(intent.data, intent.type == Document.Invite.mime)
            intent.action == Intent.ACTION_SEND ->
                sharedFile(
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java),
                    intent.type == Document.Invite.mime,
                )
            else -> null
        }
    } catch (_: RuntimeException) {
        null
    }

private fun sharedFile(uri: Uri?, invite: Boolean): IncomingTransfer? =
    uri?.takeIf(::contentUri)?.let { IncomingTransfer(it, null, invite) }

internal fun contentUri(uri: Uri): Boolean =
    uri.scheme == ContentResolver.SCHEME_CONTENT && !uri.authority.isNullOrEmpty()

internal fun InputStream.readDocument(type: Document): ByteArray =
    readNBytes(type.limit + 1).also { require(it.size in 1..type.limit) }

internal suspend fun Context.readDocument(
    uri: Uri,
    type: Document,
    io: CoroutineDispatcher = Dispatchers.IO,
): ByteArray =
    withContext(io) {
        require(contentUri(uri))
        checkNotNull(contentResolver.openInputStream(uri)).use { it.readDocument(type) }
    }

/** Calls [source] after the provider opens the stream so it can reject an expired request. */
internal suspend fun Context.writeDocument(
    uri: Uri,
    type: Document,
    io: CoroutineDispatcher = Dispatchers.IO,
    source: suspend () -> ByteArray,
) =
    withContext(io) {
        require(contentUri(uri))
        checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { stream ->
            ensureActive()
            val bytes = source()
            ensureActive()
            require(bytes.size in 1..type.limit)
            stream.write(bytes)
        }
    }

internal suspend fun Context.shareDocument(
    type: Document,
    bytes: ByteArray,
    io: CoroutineDispatcher = Dispatchers.IO,
    inviteName: InviteName? = null,
    beforeShare: suspend () -> Unit = {},
) {
    require(type != Document.Archive && type != Document.Paper && bytes.size in 1..type.limit)
    val uri =
        withContext(io) {
            val directory = File(cacheDir, "trial-transfer")
            check(directory.isDirectory || directory.mkdirs())
            val cutoff = System.currentTimeMillis() - KEEP_MILLIS
            directory.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
            val prefix = inviteName?.let { "Pact-${it.label}-" }.orEmpty()
            val file = File(directory, "$prefix${UUID.randomUUID()}.${type.extension}")
            file.writeBytes(bytes)
            FileProvider.getUriForFile(this@shareDocument, "$packageName.transfer", file)
        }
    val send =
        Intent(Intent.ACTION_SEND)
            .setType(type.mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    beforeShare()
    startActivity(Intent.createChooser(send, null))
}

/** Never put provider diagnostics, URIs or file contents in a message or log. */
@Suppress("TooGenericExceptionCaught", "SwallowedException")
internal suspend fun attemptTransfer(failed: () -> Unit, block: suspend () -> Unit) {
    try {
        block()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        failed()
    }
}

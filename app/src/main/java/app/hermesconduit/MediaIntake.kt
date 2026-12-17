package app.hermesconduit

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

class AttachmentTooLargeException(maxBytes: Int) : Exception(
    "File is too large (max " + (maxBytes / (1024 * 1024)) + " MB)"
)

/** Shared content:// intake for share-sheet streams and clipboard images. */
object MediaIntake {
    const val MAX_ATTACHMENT_BYTES = 16 * 1024 * 1024

    suspend fun readBytes(
        ctx: Context,
        uri: Uri,
        maxBytes: Int = MAX_ATTACHMENT_BYTES,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val input = ctx.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open file")
            input.use { ins ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw AttachmentTooLargeException(maxBytes)
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        }
    }

    fun mimeOf(ctx: Context, uri: Uri, fallback: String? = null): String {
        val fromResolver = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
        return fromResolver?.takeIf { it.isNotBlank() }
            ?: fallback?.takeIf { it.isNotBlank() }
            ?: "application/octet-stream"
    }

    fun displayName(ctx: Context, uri: Uri, mime: String): String {
        var queried: String? = null
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) queried = c.getString(0)
            }
        }
        val fallback = uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.substringAfterLast(':')
            ?.takeIf { it.isNotBlank() }
            ?: "shared"
        val base = queried?.takeIf { it.isNotBlank() } ?: fallback
        if (base.contains('.') || !mime.startsWith("image/")) return base
        return base + when (mime) {
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            "image/gif" -> ".gif"
            "image/heic", "image/heif" -> ".heic"
            else -> ".jpg"
        }
    }
}

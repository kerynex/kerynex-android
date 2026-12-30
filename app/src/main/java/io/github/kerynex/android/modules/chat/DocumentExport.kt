package io.github.kerynex.android.modules.chat

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import io.github.kerynex.android.R
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal class AttachmentSaveFailure(val messageId: Int, cause: Throwable) :
  IOException("Attachment export failed", cause)

internal fun Throwable.isOutOfSpace(): Boolean =
  generateSequence<Throwable>(this) { it.cause }
    .take(12)
    .any { error ->
      when (error) {
        is ErrnoException -> OsConstants.ENOSPC == error.errno || OsConstants.EDQUOT == error.errno
        is IOException    -> error.message.orEmpty()
          .let {
            it.contains("ENOSPC") || it.contains("EDQUOT") ||
              it.contains("no space left on device", ignoreCase = true) ||
              it.contains("disk quota exceeded", ignoreCase = true)
          }
        else              -> false
      }
    }

// This target must be a new document from CreateDocument, never an existing user file.
internal suspend fun exportAttachment(
  resolver: ContentResolver,
  target: Uri,
  download: suspend (() -> OutputStream) -> Unit
) = exportNewDocument(
  remove = { DocumentsContract.deleteDocument(resolver, target) },
  transfer = {
    download {
      val descriptor = resolver.openFileDescriptor(target, "wt") ?: throw IOException("Cannot open output")
      object : ParcelFileDescriptor.AutoCloseOutputStream(descriptor) {
        override fun flush() {
          super.flush()
          // A cached write can succeed even when the removable volume is full.
          // Providers may also return a pipe, which cannot be synced.
          if (OsConstants.S_ISREG(Os.fstat(fd).st_mode)) {
            Os.fsync(fd)
          }
        }
      }
    }
  }
)

internal suspend fun exportNewDocument(remove: () -> Boolean, transfer: suspend () -> Unit) {
  try {
    transfer()
  } catch (x: Throwable) {
    val removed = withContext(NonCancellable + Dispatchers.IO) {
      runCatching(remove)
        .getOrDefault(false)
    }
    if (x is CancellationException) {
      throw x
    }
    val full = x.isOutOfSpace()
    val message = when {
      !removed && full -> R.string.attachment_space_partial
      !removed         -> R.string.attachment_save_partial
      full             -> R.string.attachment_space_full
      else             -> R.string.attachment_save_failed
    }
    throw AttachmentSaveFailure(message, x)
  }
}

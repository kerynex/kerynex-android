package io.github.kerynex.android.core

fun MessageData.previewText(): String = content.previewText()

fun MessageContent.previewText(): String {
    return when (this) {
        is MessageContent.Text -> text
        is MessageContent.Image -> PreviewKey.IMAGE
        is MessageContent.Audio -> PreviewKey.AUDIO
        is MessageContent.Video -> PreviewKey.VIDEO
        is MessageContent.File -> PreviewKey.FILE + name
        is MessageContent.Markdown -> text
        is MessageContent.Card -> fallbackText.ifBlank { PreviewKey.CARD }
        is MessageContent.Stream -> accumulatedText.ifBlank {
            if (phase == MessageStreamPhase.ERROR) PreviewKey.ERROR else PreviewKey.PENDING
        }
        is MessageContent.GroupEvent -> PreviewKey.GROUP
        MessageContent.Recalled -> PreviewKey.RECALLED
        MessageContent.Unknown -> PreviewKey.MESSAGE
    }
}

// Stable keys in the existing conversation database. Rendering resolves them in the current language.
object PreviewKey {
  const val IMAGE = "[Image]"
  const val AUDIO = "[Audio]"
  const val VIDEO = "[Video]"
  const val CARD = "[Card]"
  const val MESSAGE = "[Message]"
  const val FILE = "[File] "
  const val GROUP = "[Group update]"
  const val ERROR = "[Response interrupted]"
  const val PENDING = "[Generating response]"
  const val RECALLED = "[Message recalled]"
  const val STREAM = "[Stream]"
}

package io.github.kerynex.android.core

internal fun mergeStreamContent(
  existing: MessageContent.Stream?,
  incoming: MessageContent.Stream
): MessageContent.Stream {
  if (null != existing && existing.phase.isTerminal && !incoming.phase.isTerminal) {
    return existing
  }
  if (null != existing && MessageStreamPhase.DELTA == incoming.phase && 0 < incoming.sequence) {
    // A full HTTP snapshot can fill a missing earlier chunk even with the same last sequence.
    val snapshot = incoming.delta.isEmpty() && incoming.accumulatedText.isNotEmpty()
    if (existing.sequence > incoming.sequence || (existing.sequence == incoming.sequence && !snapshot)) {
      return existing
    }
  }

  val previousText = existing?.accumulatedText.orEmpty()
  val accumulatedText = when (incoming.phase) {
    MessageStreamPhase.START,
    MessageStreamPhase.UNSPECIFIED -> incoming.accumulatedText.ifBlank { previousText }
    MessageStreamPhase.DELTA       -> if (incoming.delta.isNotEmpty()) {
      incoming.accumulatedText.ifBlank { previousText } + incoming.delta
    } else {
      incoming.accumulatedText.ifBlank { previousText }
    }
    MessageStreamPhase.END,
    MessageStreamPhase.ERROR       -> incoming.accumulatedText.ifBlank { previousText + incoming.delta }
  }

  return incoming.copy(
    sequence = maxOf(existing?.sequence ?: 0, incoming.sequence),
    delta = "",
    contentType = incoming.contentType.ifBlank { existing?.contentType.orEmpty() },
    accumulatedText = accumulatedText,
    errorMessage = incoming.errorMessage?.takeIf { it.isNotBlank() }
      ?: existing?.errorMessage?.takeIf { incoming.phase == MessageStreamPhase.ERROR }
  )
}

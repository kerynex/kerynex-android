package io.github.kerynex.android.core

data class PendingFriendRequest(val request: PendingRequestData, val sender: ContactData?)

internal data class PendingRequestBatch(
  val items: List<PendingRequestData>,
  val users: List<ContactData>,
  val hasMore: Boolean
) {
  fun nextBeforeTime(beforeTime: Long?): Long? {
    if (!hasMore) {
      return null
    }
    val oldest = items.minOf { it.createdAt }
    check(null == beforeTime || oldest < beforeTime)
    return oldest
  }
}

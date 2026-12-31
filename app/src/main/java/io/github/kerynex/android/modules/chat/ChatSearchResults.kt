package io.github.kerynex.android.modules.chat

import android.content.Context
import io.github.kerynex.android.R
import io.github.kerynex.android.widgets.*

internal class ChatSearchResults(
  private val context: Context,
  private val controller: ChatSearchController,
  private val select: (Long) -> Unit
) {
  val root = context.items()

  fun render(state: ChatSearchState) = with(context) {
    if (state.results.isEmpty() && !state.isLoading) {
      when {
        state.failed      -> root.emptyState(R.drawable.ic_ms_search_off, R.string.chat_search_retry, action = controller::retry)
        state.hasSearched -> root.emptyState(R.drawable.ic_ms_search_off, R.string.chat_search_empty)
        else              -> root.emptyState(R.drawable.ic_ms_search_off, R.string.chat_search_prompt, R.string.chat_search_local_hint)
      }
    }
    root.showLoading(state.results.isEmpty() && state.isLoading)
    root.showRows(buildList {
      state.results.forEach { message ->
        add(ListRow(message.messageId.toString(), message to state.query) {
          entry(searchResultSnippet(message.textSnippet, state.query), renderEmoji = true) {
            select(message.messageId)
          }
        })
      }
      if (isNotEmpty() && (state.hasMore || state.failed || state.isLoading)) {
        add(ListRow("status", state.isLoading to state.failed) {
          when {
            state.isLoading -> loadingIndicator()
            state.failed    -> action(caption(R.string.chat_search_retry), click = controller::retry)
            else            -> action(caption(R.string.chat_search_more), click = controller::loadMore)
          }
        })
      }
    })
  }
}

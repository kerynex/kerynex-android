package io.github.kerynex.android.modules.chat

import android.view.View
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.local.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*
import java.time.ZoneId
import java.util.Locale

internal fun nearestMessage(rows: List<Long?>, id: Long): Int {
  val exact = rows.indexOf(id)
  if (0 <= exact) {
    return exact
  }
  return rows.indices.filter { null != rows[it] }
    .minByOrNull { kotlin.math.abs(rows[it]!! - id) } ?: -1
}

internal class ChatHistory(
  private val list: RecyclerView,
  private val presenter: ChatPresenter,
  private val latest: View,
  private val loading: View,
  private val bubbles: MessageBubbles
) : RecyclerView.OnScrollListener() {
  private val layout = object : LinearLayoutManager(list.context, LinearLayoutManager.VERTICAL, true) {
    private var lastHeight = 0
    private var lastWidth = 0
    private var lastTop = 0

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
      // The status row can move the history container while the keyboard changes its height.
      val top = (list.parent as? View)?.top ?: 0
      val resized = 0 < lastHeight && 0 < height && height != lastHeight && width == lastWidth
      if (resized && !state.isPreLayout && !state.didStructureChange() && !closed && ready &&
        !layingOut && !locating && !submitted && latest.isVisible && null == focusedChild &&
        RecyclerView.SCROLL_STATE_IDLE == list.scrollState
      ) {
        // Reverse layout normally moves every row with the lower edge. While reading, keep the
        // uppermost visible row at its old Y using the actual viewport after IME and tray insets.
        val newest = findViewByPosition(0)
        if (null == newest || getDecoratedBottom(newest) > lastHeight - paddingBottom) {
          val position = findLastVisibleItemPosition()
          val row = if (0 <= position) findViewByPosition(position) else null
          if (null != row) {
            scrollToPositionWithOffset(position, height - paddingBottom - getDecoratedBottom(row) + top - lastTop)
          }
        }
      }
      super.onLayoutChildren(recycler, state)
      if (!state.isPreLayout) {
        lastHeight = height
        lastWidth = width
        lastTop = top
      }
    }
  }
  private val adapter = RowsAdapter()
  private var ids = emptyList<Long?>()
  private var previous: ChatUiState? = null
  private var pending: ReadingPosition? = null
  private var ready = false
  private var restoring = false
  var shown = false
    private set
  private val reveal = MotionClock.Track(160L, { progress ->
    val opacity = MotionClock.ease.getInterpolation(progress)
    list.alpha = opacity
    latest.alpha = opacity
  })
  private var submitted = false
  private var layingOut = false
  private var locating = false
  private var followSend = false
  private var closed = false
  private var generation = 0
  private var keep: ReadingPosition? = null
  private var outgoing: Long? = null
  private var pendingSave = false

  init {
    list.layoutManager = layout
    list.adapter = adapter
    list.addOnScrollListener(this)
    latest.setOnClickListener { bottom() }
    list.alpha = 0f
    latest.alpha = 0f
  }

  fun showLoading() {
    loading.isVisible = !shown && !closed
  }

  suspend fun start(explicit: Long) {
    val restored = presenter.restore()
    restoring = 0L == explicit && null != restored
    pending = if (0 < explicit) ReadingPosition(explicit, 0) else restored
    ready = true
    pending?.let {
      locating = true
      presenter.revealMessage(it.message, restoring = restoring)
    }
    render(presenter.uiState.value)
  }

  private fun anchor(): ReadingPosition? {
    if (!list.canScrollVertically(1)) {
      return null
    }
    val first = layout.findFirstVisibleItemPosition()
    if (0 > first) {
      return keep
    }
    for (index in first..layout.findLastVisibleItemPosition()) {
      val id = ids.getOrNull(index) ?: continue
      val item = layout.findViewByPosition(index) ?: continue
      return ReadingPosition(id, list.height - list.paddingBottom - layout.getDecoratedBottom(item))
    }
    return keep
  }

  fun save() {
    if (closed) {
      return
    }
    if (submitted && !locating && !layingOut && null == pending && ids.isNotEmpty()) {
      keep = anchor()
      pendingSave = true
    }
    if (ready && !locating && !layingOut && !submitted && null == pending && ids.isNotEmpty()) {
      keep = anchor()
      pendingSave = false
      presenter.remember(keep)
    }
  }

  fun sent() {
    followSend = true
  }

  private fun bottom() {
    pending = null
    keep = null
    presenter.remember(null)
    layout.scrollToPositionWithOffset(0, 0)
    latest.isVisible = false
  }

  fun render(state: ChatUiState) {
    if (!ready || closed) {
      return
    }
    if (state.isLocatingMessage) {
      locating = true
      return
    }
    // The transient empty adapter has no information about whether this chat is empty.
    if (null == previous && state.messages.isEmpty() && state.isLoading) {
      return
    }
    val target = state.scrollToMessageId
    val previousState = previous
    if (null != target && 0 > ChatMessageIndex.remoteIndexOf(state.messages, target)) {
      return
    }
    if (locating) {
      if (null == target) {
        pending = null
      }
      locating = false
    }
    val local = findNewestOutgoingLocalMessageId(state.messages, state.currentUserId)
    val send = null != previousState && null != local && local > (outgoing ?: Long.MIN_VALUE)
    outgoing = local
    if (null == target && null == pending && null != previousState && state.messages === previousState.messages &&
      state.mediaURLs == previousState.mediaURLs && state.senderNames == previousState.senderNames &&
      state.senderAvatarURLs == previousState.senderAvatarURLs && state.currentUserId == previousState.currentUserId &&
      state.isGroupConversation == previousState.isGroupConversation && state.pendingMessageActionId == previousState.pendingMessageActionId) {
      return
    }
    previous = state
    if (!submitted && !layingOut && ids.isNotEmpty()) {
      keep = anchor()
    }
    val timeline = buildChatTimeline(state.messages, ZoneId.systemDefault())
    val keys = timeline.map { ((it as? ChatTimelineItem.Message)?.message as? ChatMessageItem.Remote)?.data?.messageId }
    val rows = timeline.map { row ->
      when (row) {
        is ChatTimelineItem.DaySeparator -> ListRow(row.stableId, row) {
          with(list.context) {
            label(formatChatDay(row.timestamp, System.currentTimeMillis(), ZoneId.systemDefault(), Locale.getDefault(),
              getString(R.string.chat_today), getString(R.string.chat_yesterday), getString(R.string.chat_month_day_format)), 12, colors.onSurfaceVariant)
              .center()
              .apply { pad(8, 12) }
          }
        }
        is ChatTimelineItem.Message      -> ListRow(row.stableId, bubbles.key(row, state)) { bubbles.create(row, state) }
      }
    }
    val highlight = target?.takeUnless { restoring }
    val ticket = ++generation
    submitted = true
    adapter.submitList(rows) {
      if (closed || generation != ticket) {
        return@submitList
      }
      submitted = false
      ids = keys
      val pin = when {
        null != target     -> ReadingPosition(target, pending?.offset ?: list.height / 3)
        send || followSend -> null
        else               -> pending ?: keep
      }
      if (send || state.messages != previousState?.messages) {
        followSend = false
      }
      if (null != pin && rows.isNotEmpty()) {
        val index = nearestMessage(ids, pin.message)
        if (0 <= index && (null != target || RecyclerView.SCROLL_STATE_IDLE == list.scrollState)) {
          layout.scrollToPositionWithOffset(index, pin.offset)
          keep = pin
        }
      } else if (rows.isNotEmpty() && RecyclerView.SCROLL_STATE_IDLE == list.scrollState) {
        layout.scrollToPositionWithOffset(0, 0)
        keep = null
      }
      pending = null
      restoring = false
      layingOut = rows.isNotEmpty()
      list.doOnNextLayout {
        if (!closed && generation == ticket) {
          layingOut = false
          latest.isVisible = list.canScrollVertically(1)
          if (!shown) {
            shown = true
            loading.isVisible = false
            reveal.play()
          }
          if (null != highlight) {
            layout.findViewByPosition(ids.indexOf(highlight))
              ?.run {
                alpha = 0.55f
                animate()
                  .alpha(1f)
                  .setDuration(350)
                  .start()
              }
          }
          save()
        }
      }
      list.requestLayout()
      if (null != target) {
        presenter.consumeScrollTarget(target)
      }
    }
  }

  override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
    latest.isVisible = view.canScrollVertically(1)
    if (layingOut || submitted || locating) {
      return
    }
    if (0 != dy && RecyclerView.SCROLL_STATE_IDLE == list.scrollState) {
      save()
    }
    if (0 > dy && layout.findLastVisibleItemPosition() >= ids.size - 8) {
      presenter.loadMore()
    }
    if (0 < dy) {
      ids.getOrNull(layout.findFirstVisibleItemPosition())
        ?.let(presenter::bridgeHistory)
    }
  }

  override fun onScrollStateChanged(view: RecyclerView, newState: Int) {
    if (RecyclerView.SCROLL_STATE_IDLE == newState) {
      save()
    }
  }

  fun destroy() {
    if (pendingSave && !presenter.groupExited.value) {
      presenter.remember(keep)
    }
    closed = true
    reveal.cancel()
    list.removeOnScrollListener(this)
    list.adapter = null
  }
}

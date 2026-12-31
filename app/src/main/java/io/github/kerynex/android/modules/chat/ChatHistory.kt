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
import kotlinx.coroutines.CoroutineScope

internal fun nearestMessage(rows: List<Long?>, id: Long): Int {
  val exact = rows.indexOf(id)
  if (0 <= exact) {
    return exact
  }
  return rows.indices.filter { null != rows[it] }
    .minByOrNull { kotlin.math.abs(rows[it]!! - id) } ?: -1
}

internal class ChatHistory(
  private val list: RecyclerListView,
  private val presenter: ChatPresenter,
  private val latest: View,
  private val loading: View,
  private val bubbles: MessageBubbles,
  scope: CoroutineScope
) : RecyclerView.OnScrollListener() {
  private val layout = object : LinearLayoutManager(list.context, LinearLayoutManager.VERTICAL, true) {
    // Anchor to the final bottom edge. A status row moves the top and changes the height
    // by opposite amounts, while IME motion moves the bottom along with the composer.
    override fun isAutoMeasureEnabled() = false
  }
  private val arrivals = ChatItemAnimator()
  private val adapter = ChatRowsAdapter(scope)
  private var ids = emptyList<Long?>()
  private var previous: ChatUiState? = null
  private var pending: ReadingPosition? = null
  private var ready = false
  private var restoring = false
  private var shown = false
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
    list.run {
      layoutManager = this@ChatHistory.layout
      setHasFixedSize(true)
      itemAnimator = arrivals
      adapter = this@ChatHistory.adapter
      addOnScrollListener(this@ChatHistory)
    }
    latest.setOnClickListener { bottom() }
    list.alpha = 0f
    latest.alpha = 0f
  }

  fun senderReady() = !submitted && !layingOut && !list.hasPendingAdapterUpdates() && !list.isComputingLayout

  fun senderAvatar(anchor: SenderAnchor): View? {
    if (!senderReady()) {
      return null
    }
    val position = adapter.currentList.indexOfFirst { it.id == anchor.message }
    if (0 > position) {
      return null
    }
    val holder = list.findViewHolderForAdapterPosition(position) ?: return null
    return holder.itemView.findViewWithTag<View>(anchor)
  }

  fun showLoading() {
    if (!shown && !closed) {
      loading.isVisible = true
    }
  }

  suspend fun start(explicit: Long) {
    val restored = presenter.restore()
    if (ready) {
      // The user already sent a message while the saved position was being read.
      presenter.remember(null)
      return
    }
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
    ready = true
    restoring = false
    locating = false
    pending = null
    keep = null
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
    if (shown) {
      loading.isVisible = state.isLocatingMessage
      list.showLoading(state.isLoading && state.messages.isEmpty() && !state.isLocatingMessage)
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
    if (null == target && null == pending && null != previousState && state.sameRows(previousState)) {
      return
    }
    val local = findNewestOutgoingLocalMessageId(state.messages, state.currentUserId)
    val send = null != previousState && null != local && local > (outgoing ?: Long.MIN_VALUE)
    outgoing = local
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
              .apply { this.pad(8, 12) }
          }
        }
        is ChatTimelineItem.Message      -> {
          val key = bubbles.key(row, state)
          ListRow(row.stableId, key) { bubbles.create(row, state, key) }
        }
      }
    }
    val highlight = !restoring
    val first = adapter.currentList.firstOrNull()?.id
    val added = if (null == first) {
      if (send || followSend) 1 else 0
    } else {
      rows.indexOfFirst { it.id == first }
    }
    val ticket = ++generation
    submitted = true
    val outgoingMessage = send || followSend
    if (outgoingMessage) {
      list.stopScroll()
    }
    adapter.submitList(rows, outgoingMessage) {
      if (closed || generation != ticket) {
        return@submitList
      }
      submitted = false
      ids = keys
      val pin = when {
        null != target  -> ReadingPosition(target, pending?.offset ?: list.height / 3)
        outgoingMessage -> null
        else            -> pending ?: keep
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
        if (list.canScrollVertically(1)) {
          arrivals.endAnimations()
        } else if (0 < added && (shown || outgoingMessage)) {
          arrivals.prepare(list, added)
        }
        layout.scrollToPositionWithOffset(0, 0)
        keep = null
      }
      layingOut = rows.isNotEmpty()
      fun finishLayout() {
        if (closed || generation != ticket) {
          return
        }
        val row = target?.let { layout.findViewByPosition(ids.indexOf(it)) }
        if (null != target && (null == row || 0 >= list.height || 0 >= row.height)) {
          // A committed diff can precede the first usable viewport. Keep the target until it is laid out.
          list.doOnNextLayout { finishLayout() }
          return
        }
        pending = null
        restoring = false
        layingOut = false
        latest.isVisible = list.canScrollVertically(1)
        if (!shown) {
          shown = true
          loading.isVisible = false
          reveal.play()
        }
        if (null != target && null != row) {
          if (highlight) {
            row.alpha = 0.55f
            row.animate()
              .alpha(1f)
              .setDuration(350)
              .start()
          }
          presenter.consumeScrollTarget(target)
        }
        save()
      }
      list.doOnNextLayout { finishLayout() }
      list.requestLayout()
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
    list.itemAnimator = null
    list.adapter = null
  }
}

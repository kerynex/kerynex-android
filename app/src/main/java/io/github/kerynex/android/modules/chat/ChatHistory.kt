package io.github.kerynex.android.modules.chat

import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.kerynex.android.R
import io.github.kerynex.android.base.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.local.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.util.ViewUtils.cancelHighlightBlink
import io.github.kerynex.android.util.ViewUtils.highlightBlink
import io.github.kerynex.android.widgets.*
import java.lang.ref.WeakReference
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
  scope: CoroutineScope,
  private val afterTransition: (() -> Unit) -> Unit
) : RecyclerView.OnScrollListener() {
  private val layout = object : LinearLayoutManager(list.context, LinearLayoutManager.VERTICAL, true) {
    // Anchor to the final bottom edge. A status row moves the top and changes the height
    // by opposite amounts, while IME motion moves the bottom along with the composer.
    override fun isAutoMeasureEnabled() = false
  }
  private val bursts = BubbleBursts(list)
  private val arrivals = ChatItemAnimator()
  private val adapter = ChatRowsAdapter(scope, presenter::toggleSelection)
  private var ids = emptyList<Long?>()
  private var previous: ChatUiState? = null
  private var pending: ReadingPosition? = null
  private var selectedDuringRestore: Long? = null
  private var highlightedRow: WeakReference<View>? = null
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
    if (closed || presenter.groupExited.value) {
      return
    }
    if (ready) {
      // The user already sent a message while the saved position was being read.
      presenter.remember(null)
      return
    }
    ready = true
    selectedDuringRestore?.let { id ->
      selectedDuringRestore = null
      revealSelected(id)
      return
    }
    restoring = 0L == explicit && null != restored
    pending = if (0 < explicit) ReadingPosition(explicit, 0) else restored
    pending?.let {
      locating = true
      presenter.revealMessage(it.message, restoring = restoring)
    }
    render(presenter.uiState.value)
  }

  fun revealSelected(id: Long) {
    if (closed || presenter.groupExited.value || 0L >= id) {
      return
    }
    if (!ready) {
      // A restored search page may return before the underlying chat has read its anchor.
      selectedDuringRestore = id
      return
    }
    if (submitted || layingOut) {
      // A stale layout must neither save its anchor nor consume this selection.
      ++generation
      submitted = false
      layingOut = false
      previous = null
    }
    stopHighlight()
    pendingSave = false
    restoring = false
    pending = null
    followSend = false
    locating = true
    list.stopScroll()
    presenter.revealMessage(id)
    val state = presenter.uiState.value
    if (locating && !state.isLocatingMessage) {
      // A synchronous cache hit can resolve to the same ID as the interrupted restore.
      render(state)
    }
  }

  private fun stopHighlight() {
    highlightedRow?.get()
      ?.cancelHighlightBlink()
    highlightedRow = null
  }

  private fun highlightMessage(target: Long) {
    stopHighlight()
    // Locate immediately, then recheck the binding once the departing search page no longer covers it.
    afterTransition {
      val index = ids.indexOf(target)
      if (closed || 0 > index || presenter.groupExited.value) {
        return@afterTransition
      }
      val row = layout.findViewByPosition(index) ?: return@afterTransition
      if (!row.isShown || index != list.getChildAdapterPosition(row)) {
        return@afterTransition
      }
      val accent = row.context.colors.chatHighlight
      highlightedRow = WeakReference(row)
      row.highlightBlink(
        colorBeg = ColorUtils.setAlphaComponent(accent, 0),
        colorEnd = accent,
        duration = 960L,
        times = 2
      )
    }
  }

  fun readingAnchor(): Long = anchor()?.message ?: 0L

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
    if (closed || presenter.groupExited.value) {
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

  fun showSelection(state: ChatSelection) {
    adapter.showSelection(state)
  }

  fun sent() {
    selectedDuringRestore = null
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
      // Targets are published with their row. A later snapshot without it means it was removed.
      pending = null
      presenter.consumeScrollTarget(target)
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
      fun finishLayout(retry: Boolean = true) {
        if (closed || generation != ticket) {
          return
        }
        val row = target?.let { layout.findViewByPosition(ids.indexOf(it)) }
        if (null != target && 0 >= list.height) {
          // A covered page has no usable viewport until it is shown again.
          list.doOnNextLayout { finishLayout() }
          return
        }
        if (null != target && retry && (null == row || 0 >= row.height)) {
          // A removal or interrupted scroll may leave no holder and no further layout pass.
          list.postOnAnimation { finishLayout(false) }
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
        if (null != target) {
          if (highlight && null != row && 0 < row.height && !presenter.groupExited.value && target == presenter.uiState.value.scrollToMessageId) {
            highlightMessage(target)
          }
          presenter.consumeScrollTarget(target)
        }
        save()
      }
      list.doOnNextLayout { finishLayout() }
      list.requestLayout()
    }
  }

  fun remove(confirmed: List<Long>) {
    if (closed || !shown || !list.isShown) return
    val removed = confirmed.toHashSet()
    for (index in 0 until list.childCount) {
      // A committed diff can change adapter positions before the next layout.
      val bubble = list.getChildAt(index).messageBubble() ?: continue
      val id = bubble.remoteId ?: continue
      if (id !in removed) continue
      if (list.scrollState != RecyclerView.SCROLL_STATE_IDLE) {
        bubble.visibility = View.INVISIBLE
        continue
      }
      val colors = list.context.colors
      val background = bubble.background as? android.graphics.drawable.GradientDrawable
      bursts.remove(bubble, background?.color?.defaultColor ?: colors.surface, colors.primary)
    }
  }

  private fun View.messageBubble(): MessageBubble? {
    if (this is MessageBubble) return this
    if (this is android.view.ViewGroup) {
      for (i in 0 until childCount) getChildAt(i).messageBubble()?.let { return it }
    }
    return null
  }

  fun stopBursts() = bursts.cancel()

  override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
    if (dx != 0 || dy != 0 && !layingOut) bursts.cancel()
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
    if (newState != RecyclerView.SCROLL_STATE_IDLE) bursts.cancel()
    if (RecyclerView.SCROLL_STATE_IDLE == newState) {
      save()
    }
  }

  fun destroy() {
    bursts.cancel()
    if (pendingSave && !presenter.groupExited.value) {
      presenter.remember(keep)
    }
    closed = true
    stopHighlight()
    reveal.cancel()
    list.removeOnScrollListener(this)
    list.itemAnimator = null
    list.adapter = null
  }
}

package io.github.kerynex.android.modules.chat

import androidx.recyclerview.widget.RecyclerView
import android.widget.CheckBox
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.text.Spanned
import android.text.style.ClickableSpan
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import io.github.kerynex.android.core.MessageEntityType.*
import io.github.kerynex.android.*
import io.github.kerynex.android.R
import io.github.kerynex.android.core.*
import io.github.kerynex.android.ktv.dpi
import io.github.kerynex.android.widgets.*
import kotlin.math.roundToInt
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MessageBubbleTest {
  private fun atMost(pixels: Int) = View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.AT_MOST)
  private fun exactly(pixels: Int) = View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY)

  private fun MessageThumbnail.size(
    widthSpec: Int = View.MeasureSpec.UNSPECIFIED,
    heightSpec: Int = View.MeasureSpec.UNSPECIFIED
  ): Pair<Int, Int> {
    measure(widthSpec, heightSpec)
    return measuredWidth to measuredHeight
  }

  @Test
  fun selectionChangesKeepMediaAttachedAndConsumeTheWholeRow() = onMain { context ->
    val job = kotlinx.coroutines.SupervisorJob()
    val scope = kotlinx.coroutines.CoroutineScope(job + kotlinx.coroutines.Dispatchers.Main.immediate)
    val item = ChatMessageItem.Remote(MessageData("1", 42L, 7, MessageContent.Image("photo", 40, 40), null, null, 1L, false, false))
    var selected = ChatSelection()
    val adapter = ChatRowsAdapter(scope) { id ->
      selected = selected.toggle(id)
      id in selected.ids
    }
    try {
      val key = MessageRowKey(item, emptyList(), false, null, null)
      val row = ListRow(item.stableId, key) {
        View(context)
          .apply { this.minimumHeight = 72.dpi }
      }
      adapter.submitList(listOf(row), false) {}
      val holder = adapter.onCreateViewHolder(context.items(), 0)
      adapter.onBindViewHolder(holder, 0)
      val content = holder.slot.getChildAt(0)
      adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
        override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) {
          adapter.onBindViewHolder(holder, positionStart, mutableListOf(checkNotNull(payload)))
        }
      })
      selected = selected.toggle(42L)
      adapter.showSelection(selected)
      holder.slot.measure(exactly(320.dpi), atMost(480.dpi))
      val check = holder.slot.getChildAt(1) as CheckBox
      assertSame(content, holder.slot.getChildAt(0))
      assertEquals(holder.slot.measuredHeight, check.measuredHeight)
      assertTrue(check.isChecked)
      assertTrue(check.performClick())
      assertFalse(selected.active)
      adapter.showSelection(selected)
      assertEquals(1, holder.slot.childCount)
      assertSame(content, holder.slot.getChildAt(0))
    } finally {
      job.cancel()
    }
  }

  @Test
  fun decodedPhotoDoesNotMoveNeighboringRows() = onMain { context ->
    for (width in listOf(156, 320)) {
      val thumbnail = MessageThumbnail(context)
      thumbnail.photo(1080, 1920)
      val slot = atMost(width.dpi)
      val placeholder = thumbnail.size(slot)
      if (156 == width) {
        assertEquals(width.dpi to (width.dpi * 16.0 / 9).roundToInt(), placeholder)
      } else {
        assertEquals((290.dpi * 9.0 / 16).roundToInt() to 290.dpi, placeholder)
      }
      assertEquals(ImageView.ScaleType.FIT_CENTER, thumbnail.scaleType)
      thumbnail.setImageDrawable(object : ColorDrawable() {
        override fun getIntrinsicWidth() = 1024
        override fun getIntrinsicHeight() = 256
      })
      assertEquals(placeholder, thumbnail.size(slot))
    }
  }

  @Test
  fun photoFitsBothConstraintsAndAllowsShortPanoramas() = onMain { context ->
    val thumbnail = MessageThumbnail(context)
    thumbnail.photo(1200, 2400)
    assertEquals((290.dpi / 2.0).roundToInt() to 290.dpi, thumbnail.size())
    assertEquals(64.dpi to 2 * 64.dpi, thumbnail.size(exactly(64.dpi), atMost(240.dpi)))
    assertEquals(48 to 96, thumbnail.size(atMost(120), atMost(96)))
    assertEquals(48 to 96, thumbnail.size(heightSpec = exactly(96)))
    thumbnail.photo(3000, 600)
    assertEquals(202.dpi to (202.dpi / 5.0).roundToInt(), thumbnail.size())
    assertEquals(40 to 8, thumbnail.size(atMost(40)))
    assertEquals(120 to 96, thumbnail.size(exactly(120), exactly(96)))
  }

  @Test
  fun missingMetadataUsesASquareAndExtremeRatiosKeepOnePixel() = onMain { context ->
    val thumbnail = MessageThumbnail(context)
    thumbnail.photo(0, 960)
    assertEquals(202.dpi to 202.dpi, thumbnail.size())
    thumbnail.photo(320, -1)
    assertEquals(48 to 48, thumbnail.size(atMost(64), atMost(48)))
    thumbnail.photo(Int.MAX_VALUE, 1)
    assertEquals(202.dpi to 1, thumbnail.size())
    thumbnail.photo(1, Int.MAX_VALUE)
    assertEquals(1 to 290.dpi, thumbnail.size())
  }

  @Test
  fun cardsValidateInputsMergePayloadAndApplyLocalActions() = onMain { context ->
    val json = """{"type":"AdaptiveCard","version":"1.5","body":[
      {"type":"Input.Text","id":"name","isRequired":true,"errorMessage":"required"},
      {"type":"TextBlock","id":"extra","text":"Details","isVisible":false}
    ],"actions":[
      {"type":"Action.Submit","id":"send","title":"OK","data":{"count":7}},
      {"type":"Action.ToggleVisibility","targetElements":["extra"],"title":"Toggle"},
      {"type":"Action.ShowCard","title":"More","card":{"body":[{"type":"TextBlock","text":"Nested"}]}}
    ]}"""
    var result: Pair<String, String>? = null
    val root = CardModel(json)
      .view(context, "", { null }, { _, _ -> }, { _, _ -> }) { verb, values -> result = verb to values }
    root.text("OK")!!
      .performClick()
    assertNull(result)
    assertNotNull(root.text("required"))
    root.tree()
      .filterIsInstance<EditText>()
      .first()
      .setText("Alice")
    root.text("Toggle")!!
      .performClick()
    assertNotNull(root.text("Details"))
    root.text("More")!!
      .performClick()
    assertNotNull(root.text("Nested"))
    root.text("OK")!!
      .performClick()
    val payload = requireNotNull(result)
    assertEquals("send", payload.first)
    val data = JSONObject(payload.second)
    assertEquals("Alice", data.getString("name"))
    assertEquals(7, data.getInt("count"))
  }

  @Test
  fun mentionsAndLinksOnlyOpenValidDestinations() = onMain { context ->
    var user = 0
    var link = ""
    fun click(text: String, entity: TextEntityData): Int {
      val view = context.richText(MessageContent.Text(text, listOf(entity)), { user = it }, { link = it })
      val spans = (view.text as Spanned).getSpans(0, text.length, ClickableSpan::class.java)
      spans.forEach { it.onClick(view) }
      return spans.size
    }
    assertEquals(1, click("@Alice", TextEntityData(MESSAGE_ENTITY_TYPE_MENTION, 0, 6, 73)))
    assertEquals(73, user)
    assertEquals(1, click("Open", TextEntityData(MESSAGE_ENTITY_TYPE_URL, 0, 4, value = "https://example.com")))
    assertEquals("https://example.com", link)
    assertEquals(0, click("Open", TextEntityData(MESSAGE_ENTITY_TYPE_URL, 0, 4, value = "javascript:ignored")))
  }

  @Test
  fun sendsCommitInTheSameCallAndTheClockHasTheSameFootprintAsTheCheck() = onMain { context ->
    val job = kotlinx.coroutines.SupervisorJob()
    val adapter = ChatRowsAdapter(kotlinx.coroutines.CoroutineScope(job + kotlinx.coroutines.Dispatchers.Main.immediate))
    try {
      fun row(id: String) = ListRow(id, id) { View(context) }
      val old = row("history")
      val first = row("pending1")
      val second = row("pending2")
      var commits = 0
      adapter.submitList(listOf(old), false) { ++commits }
      adapter.submitList(listOf(first, old), true) { ++commits }
      adapter.submitList(listOf(second, first, old), true) { ++commits }
      assertEquals(3, commits)
      assertEquals(listOf(second, first, old), adapter.currentList)

      val clock = context.sendingClock(android.os.SystemClock.uptimeMillis())
      val check = checkNotNull(context.getDrawable(R.drawable.ic_chat_sent))
      assertTrue(clock.drawable is SendingClockDrawable)
      assertFalse(check is SendingClockDrawable)
      assertEquals(18.dpi, clock.drawable.intrinsicWidth)
      assertEquals(14.dpi, clock.drawable.intrinsicHeight)
      assertEquals(clock.drawable.intrinsicWidth, check.intrinsicWidth)
      assertEquals(clock.drawable.intrinsicHeight, check.intrinsicHeight)
      assertEquals(context.getString(R.string.chat_send_state_sending), clock.contentDescription)
    } finally {
      job.cancel()
    }
  }

  @Test
  fun privateDeliveryNeedsDeviceEvidenceAndReadHasPrecedence() = onHost {
    onActivity { host ->
      val presenter = host.providers.chat.create("920001000009")
      val reactions = host.providers.reactions.get()
      val job = kotlinx.coroutines.SupervisorJob()
      val scope = kotlinx.coroutines.CoroutineScope(job + kotlinx.coroutines.Dispatchers.Main.immediate)
      try {
        val renderer = MessageBubbles(
          host, scope, presenter, reactions, MediaViewer {}, VoicePlayback(scope, presenter::localMedia) { true },
          {}, {}, { _, _ -> }, { _, _ -> }
        )
        val indicator = TextView(host)
        renderer.paintReceipt(indicator, 12, null)
        assertNull(indicator.compoundDrawables[0])
        renderer.paintReceipt(indicator, 12, io.github.kerynex.android.client.Receipt(true, 0))
        assertNotNull(indicator.compoundDrawables[0])
        assertEquals(host.getString(R.string.chat_delivered), indicator.contentDescription)
        for (delivered in listOf(false, true)) {
          renderer.paintReceipt(indicator, 12, io.github.kerynex.android.client.Receipt(delivered, 1))
          assertNotNull(indicator.compoundDrawables[0])
          assertEquals(host.getString(R.string.chat_read_by), indicator.contentDescription)
        }
      } finally {
        job.cancel()
        reactions.close()
        presenter.close()
      }
    }
  }

  @Test
  fun changingTheGroupFooterKeepsTheBubbleAndOpensTheExactSender() = onHost {
    onActivity { host ->
      val presenter = host.providers.chat.create("73")
      val reactions = host.providers.reactions.get()
      val job = kotlinx.coroutines.SupervisorJob()
      val scope = kotlinx.coroutines.CoroutineScope(job + kotlinx.coroutines.Dispatchers.Main.immediate)
      try {
        var selected: SenderAnchor? = null
        val renderer = MessageBubbles(
          host, scope, presenter, reactions, MediaViewer {}, VoicePlayback(scope, presenter::localMedia) { true },
          {}, {}, { _, _ -> }, { sender, _ -> selected = sender.anchor }
        )
        val data = MessageData("73", 12, 7, MessageContent.Text("Test"), null, null, 1700000000000L, false, false)
        val row = ChatTimelineItem.Message(ChatMessageItem.Remote(data), showSenderIdentity = true)
        val group = ChatUiState(currentUserId = 1, isGroupConversation = true, senderNames = mapOf(7 to "Member"))
        val root = renderer.create(row, group)
        val key = SenderAnchor(row.stableId, 7)
        val avatar = checkNotNull(root.findViewWithTag<View>(key))
        assertTrue((avatar.parent as View).performClick())
        assertEquals(key, selected)
        val bubble = root.tree()
          .filterIsInstance<MessageBubble>()
          .single()
        val body = bubble.tree()
          .filterIsInstance<TextView>()
          .single()
        assertEquals("Test", body.text.toString())
        val footer = root.tag as MessageFooter
        assertTrue(footer.update(renderer.key(row.copy(showTime = false), group)))
        assertNotNull(root.text("Member"))
        assertTrue(footer.update(renderer.key(row.copy(showTime = false, showSenderIdentity = false), group)))
        assertNull(root.findViewWithTag<View>(key))
        assertNull(root.text("Member"))
        assertSame(bubble, root.tree()
          .filterIsInstance<MessageBubble>()
          .single())
        val mine = renderer.create(row.copy(showTime = false), group.copy(currentUserId = 7))
        assertNull(mine.findViewWithTag<View>(key))
        val indicator = mine.tree().filterIsInstance<TextView>()
          .single { it.contentDescription == host.getString(R.string.chat_send_state_sent) }
        assertNull(indicator.compoundDrawables[0])
        var tapped = 0L
        renderer.showReaders = { tapped = it }
        renderer.paintReceipt(indicator, 12, io.github.kerynex.android.client.Receipt(false, 2))
        assertEquals(host.getString(R.string.chat_read_count, 2), indicator.text)
        assertTrue(indicator.performClick())
        assertEquals(12L, tapped)
        renderer.paintReceipt(indicator, 12, null)
        assertFalse(indicator.isClickable)
      } finally {
        job.cancel()
        reactions.close()
        presenter.close()
      }
    }
  }

  @Test
  fun fileSaveAndMessageActionsUseTheBoundMessage() = onHost {
    onActivity { host ->
      val presenter = host.providers.chat.create("920001000009")
      val reactions = host.providers.reactions.get()
      val media = MediaViewer {}
      val job = kotlinx.coroutines.SupervisorJob()
      val scope = kotlinx.coroutines.CoroutineScope(job + kotlinx.coroutines.Dispatchers.Main.immediate)
      try {
        val file = MessageContent.File("file-key", "sample.pdf", 501)
        val message = MessageData("920001000009", 75, 7, file, null, null, 1700000000000, false, false)
        var selected: Long? = null
        var saved: MessageContent.File? = null
        val voice = VoicePlayback(scope, presenter::localMedia) { true }
        val renderer = MessageBubbles(host, scope, presenter, reactions, media, voice, { selected = it.data.messageId }, { saved = it }, { _, _ -> })
        val row = ChatTimelineItem.Message(ChatMessageItem.Remote(message), true)
        val bubble = renderer.create(row, ChatUiState(currentUserId = 1))
        val action = bubble.tree()
          .filterIsInstance<TextView>()
          .first { it.text.contains("sample.pdf") }
        action.performClick()
        assertEquals(file, saved)
        assertFalse(presenter.uiState.value.mediaURLs.containsKey("file-key"))
        action.performLongClick()
        assertEquals(75L, selected)
        selected = null
        val blocked = renderer.create(row, ChatUiState(currentUserId = 1, pendingMessageActionId = 75))
        blocked.tree()
          .filterIsInstance<TextView>()
          .first { it.text.contains("sample.pdf") }
          .performLongClick()
        assertNull(selected)
        val audio = message.copy(content = MessageContent.Audio("voice-key", 2400))
        val voiceRow = ChatTimelineItem.Message(ChatMessageItem.Remote(audio), true)
        val voiceView = renderer.create(voiceRow, ChatUiState(currentUserId = 1))
          .tree()
          .filterIsInstance<VoiceMessageView>()
          .single()
        assertTrue(voiceView.performLongClick())
        assertEquals(75L, selected)
        assertFalse(presenter.uiState.value.mediaURLs.containsKey("voice-key"))
        val partial = MessageContent.Stream(MessageStreamPhase.ERROR, accumulatedText = "partial", errorMessage = "interrupted")
        val stream = ChatTimelineItem.Message(ChatMessageItem.Remote(message.copy(content = partial)), true)
        val rendered = renderer.create(stream, ChatUiState())
        assertNotNull(rendered.text("partial"))
        assertNotNull(rendered.text("interrupted"))
      } finally {
        job.cancel()
        reactions.close()
        presenter.close()
      }
    }
  }
}

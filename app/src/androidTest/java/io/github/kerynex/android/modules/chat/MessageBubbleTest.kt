package io.github.kerynex.android.modules.chat

import android.text.Spanned
import android.text.style.ClickableSpan
import android.widget.EditText
import android.widget.TextView
import io.github.kerynex.android.core.MessageEntityType.*
import io.github.kerynex.android.*
import io.github.kerynex.android.core.*
import io.github.kerynex.android.widgets.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MessageBubbleTest {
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
      .view(context, "", { null }, {}, { _, _ -> }) { verb, values -> result = verb to values }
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
  fun fileSaveAndMessageActionsUseTheBoundMessage() = onHost {
    onActivity { host ->
      val presenter = host.providers.chat.create("920001000009")
      val reactions = host.providers.reactions.get()
      val media = MediaViewer(host)
      val job = kotlinx.coroutines.SupervisorJob()
      val scope = kotlinx.coroutines.CoroutineScope(job + kotlinx.coroutines.Dispatchers.Main.immediate)
      try {
        val file = MessageContent.File("file-key", "sample.pdf", 501)
        val message = MessageData("920001000009", 75, 7, file, null, null, 1700000000000, false, false)
        var selected: Long? = null
        var saved: MessageContent.File? = null
        val renderer = MessageBubbles(host, scope, presenter, reactions, media, { selected = it.data.messageId }, { saved = it }, { _, _ -> })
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
        val partial = MessageContent.Stream(MessageStreamPhase.ERROR, accumulatedText = "partial", errorMessage = "interrupted")
        val stream = ChatTimelineItem.Message(ChatMessageItem.Remote(message.copy(content = partial)), true)
        val rendered = renderer.create(stream, ChatUiState())
        assertNotNull(rendered.text("partial"))
        assertNotNull(rendered.text("interrupted"))
      } finally {
        job.cancel()
        media.close()
        reactions.close()
        presenter.close()
      }
    }
  }
}

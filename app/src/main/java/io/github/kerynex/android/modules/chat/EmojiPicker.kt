package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.ktv.dpi
import android.content.Context
import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.LinearLayoutManager
import io.github.kerynex.android.R
import kotlinx.coroutines.*
import android.view.View
import android.widget.*
import androidx.recyclerview.widget.GridLayoutManager
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*

internal suspend fun Context.emojiPicker(insert: (String) -> Unit): View {
  val categories = try {
    EmojiImages.load(this)
      .await()
      .categories
  } catch (x: Throwable) {
    currentCoroutineContext()
      .ensureActive()
    if (x !is java.io.IOException && x !is RuntimeException) {
      throw x
    }
    return items()
      .apply {
        this.emptyState(R.drawable.ic_ms_sentiment_satisfied, R.string.request_error)
        this.showRows(emptyList())
      }
  }
  val (prefs, initial) = withContext(Dispatchers.IO) {
    val preferences = getSharedPreferences(RECENT_PREFS, Context.MODE_PRIVATE)
    preferences to preferences.getString(RECENT_KEY, "")
      .orEmpty()
      .split(",")
      .filter { it.isNotEmpty() }
  }
  var recent = initial
  val tabs = items()
    .apply {
      this.layoutManager = LinearLayoutManager(this@emojiPicker, LinearLayoutManager.HORIZONTAL, false)
    }
  val grid = items()
    .apply {
      this.layoutManager = GridLayoutManager(this@emojiPicker, 8)
      this.emptyState(R.drawable.ic_ms_sentiment_satisfied, R.string.emojis_empty)
    }
  val adapter = RowsAdapter()
  grid.adapter = adapter
  fun select(index: Int) {
    CardClock.stop(grid)
    val values = if (0 == index) recent else categories[index - 1].emojis
    tabs.showRows((listOf("🕐") + categories.map { it.icon }).mapIndexed { i, icon ->
      ListRow(i.toString(), i == index) {
        label(size = 20)
          .center()
          .apply {
            this.emoji(icon, 24.dpi)
            this.minWidth = 48.dpi
            this.minHeight = 48.dpi
            this.press(if (i == index) colors.primaryContainer else colors.transparent) { select(i) }
          }
      }
    })
    adapter.submitList(values.mapIndexed { position, emoji ->
      ListRow("$position-$emoji", emoji) {
        label(size = 24)
          .center()
          .apply {
            this.emoji(emoji, 32.dpi)
            this.minHeight = 48.dpi
            this.press {
              insert(emoji)
              recent = (listOf(emoji) + recent.filter { it != emoji })
                .take(MAX_RECENT)
              prefs.edit()
                .putString(RECENT_KEY, recent.joinToString(","))
                .apply()
            }
          }
      }
    }) {
      grid.scrollToPosition(0)
      grid.doOnPreDraw { CardClock.play(grid) }
    }
  }
  select(if (recent.isEmpty()) 1 else 0)
  return column()
    .apply {
      this.tag = grid
      this.setBackgroundColor(colors.surfaceVariant)
      this.put(tabs, height = 48.dpi)
      this.grow(grid)
    }
}

private const val RECENT_PREFS = "kerynex_emoji_recent"
private const val RECENT_KEY = "recent_emojis"
private const val MAX_RECENT = 32

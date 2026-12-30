package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.ktv.dpi
import android.content.Context
import android.graphics.Color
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
  val (prefs, initial) = withContext(Dispatchers.IO) {
    val preferences = getSharedPreferences(RECENT_PREFS, Context.MODE_PRIVATE)
    categories.size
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
        label(icon, 20)
          .center()
          .apply {
            this.minWidth = 48.dpi
            this.minHeight = 44.dpi
            this.press(if (i == index) colors.primaryContainer else Color.TRANSPARENT) { select(i) }
          }
      }
    })
    adapter.submitList(values.mapIndexed { position, emoji ->
      ListRow("$position-$emoji", emoji) {
        label(emoji, 24)
          .center()
          .apply {
            this.minHeight = 46.dpi
            this.press {
              insert(emoji)
              recent = (listOf(emoji) + recent.filter { it != emoji }).take(MAX_RECENT)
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
      this.put(tabs, height = 46.dpi)
      this.grow(grid)
    }
}

private data class EmojiCategory(
  val icon: String,
  val emojis: List<String>
)

private val categories by lazy { listOf(
  EmojiCategory("😀", listOf(
    "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂", "🙃",
    "😉", "😊", "😇", "🥰", "😍", "🤩", "😘", "😗", "😚", "😙",
    "🥲", "😋", "😛", "😜", "🤪", "😝", "🤑", "🤗", "🤭", "🫢",
    "🤫", "🤔", "🫡", "🤐", "🤨", "😐", "😑", "😶", "🫥", "😏",
    "😒", "🙄", "😬", "🤥", "😌", "😔", "😪", "🤤", "😴", "😷",
    "🤒", "🤕", "🤢", "🤮", "🥵", "🥶", "🥴", "😵", "🤯", "🤠",
    "🥳", "🥸", "😎", "🤓", "🧐", "😕", "🫤", "😟", "🙁", "😮",
    "😯", "😲", "😳", "🥺", "🥹", "😦", "😧", "😨", "😰", "😥",
    "😢", "😭", "😱", "😖", "😣", "😞", "😓", "😩", "😫", "🥱",
    "😤", "😡", "😠", "🤬", "😈", "👿", "💀", "☠️", "💩", "🤡",
    "👹", "👺", "👻", "👽", "👾", "🤖"
  )),
  EmojiCategory("👋", listOf(
    "👋", "🤚", "🖐️", "✋", "🖖", "🫱", "🫲", "🫳", "🫴", "👌",
    "🤌", "🤏", "✌️", "🤞", "🫰", "🤟", "🤘", "🤙", "👈", "👉",
    "👆", "🖕", "👇", "☝️", "🫵", "👍", "👎", "✊", "👊", "🤛",
    "🤜", "👏", "🙌", "🫶", "👐", "🤲", "🤝", "🙏", "✍️", "💅",
    "🤳", "💪", "🦾", "🦿", "🦵", "🦶", "👂", "🦻", "👃", "🧠",
    "👀", "👁️", "👅", "👄", "🫦"
  )),
  EmojiCategory("❤️", listOf(
    "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎", "💔",
    "❤️‍🔥", "❤️‍🩹", "❣️", "💕", "💞", "💓", "💗", "💖", "💘", "💝",
    "💟", "💋", "💌", "💐", "🌹", "🥀", "🌺", "🌸", "🌼", "🌻",
    "🌷", "💍", "💎", "🎁", "🎀", "🎊", "🎉", "🎈", "🎂", "🍰"
  )),
  EmojiCategory("🐶", listOf(
    "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼", "🐻‍❄️", "🐨",
    "🐯", "🦁", "🐮", "🐷", "🐽", "🐸", "🐵", "🙈", "🙉", "🙊",
    "🐒", "🐔", "🐧", "🐦", "🐤", "🐣", "🐥", "🦆", "🦅", "🦉",
    "🦇", "🐺", "🐗", "🐴", "🦄", "🐝", "🐛", "🦋", "🐌", "🐞",
    "🐜", "🐢", "🐍", "🦎", "🦖", "🦕", "🐙", "🦑", "🦐", "🦞",
    "🦀", "🐡", "🐠", "🐟", "🐬", "🐳", "🐋", "🦈", "🐊", "🐅",
    "🐆", "🦓", "🦍", "🐘", "🦛", "🦏", "🐪", "🐫", "🦒", "🦘"
  )),
  EmojiCategory("🍔", listOf(
    "🍏", "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇", "🍓", "🫐",
    "🍈", "🍒", "🍑", "🥭", "🍍", "🥥", "🥝", "🍅", "🍆", "🥑",
    "🥦", "🥬", "🥒", "🌶️", "🌽", "🥕", "🥔", "🍠", "🥐", "🍞",
    "🥖", "🥨", "🧀", "🥚", "🍳", "🥞", "🧇", "🥓", "🥩", "🍗",
    "🍖", "🌭", "🍔", "🍟", "🍕", "🥪", "🥙", "🌮", "🌯", "🥗",
    "🍝", "🍜", "🍲", "🍛", "🍣", "🍱", "🥟", "🍤", "🍙", "🍚",
    "🍘", "🍥", "🍢", "🍡", "🍧", "🍨", "🍦", "🥧", "🧁", "🍰",
    "🎂", "🍮", "🍭", "🍬", "🍫", "🍿", "🍩", "🍪", "☕", "🍵"
  )),
  EmojiCategory("⚽", listOf(
    "⚽", "🏀", "🏈", "⚾", "🥎", "🎾", "🏐", "🏉", "🥏", "🎱",
    "🏓", "🏸", "🏒", "🏑", "🥍", "🏏", "🥅", "⛳", "🏹", "🎣",
    "🥊", "🥋", "🎽", "🛹", "🛼", "🛷", "⛸️", "🥌", "🎿", "🏂",
    "🏋️", "🤸", "⛹️", "🤺", "🤾", "🏌️", "🏇", "🧘", "🏄", "🏊",
    "🚣", "🧗", "🚵", "🚴", "🏆", "🥇", "🥈", "🥉", "🏅", "🎖️",
    "🎫", "🎪", "🤹", "🎭", "🎨", "🎬", "🎤", "🎧", "🎼", "🎹",
    "🥁", "🎷", "🎺", "🎸", "🪕", "🎻", "🎲", "♟️", "🎯", "🎳"
  )),
  EmojiCategory("🚗", listOf(
    "🚗", "🚕", "🚙", "🚌", "🚎", "🏎️", "🚓", "🚑", "🚒", "🚐",
    "🛻", "🚚", "🚛", "🚜", "🏍️", "🛵", "🚲", "🛴", "🚔", "🚍",
    "🚘", "🚖", "🚡", "🚠", "🚟", "🚃", "🚋", "🚞", "🚝", "🚄",
    "🚅", "🚈", "🚂", "🚆", "🚇", "🚊", "🚉", "✈️", "🛫", "🛬",
    "🚀", "🛸", "🚁", "🛶", "⛵", "🚤", "🛳️", "🚢", "🏠", "🏡",
    "🏢", "🏣", "🏤", "🏥", "🏦", "🏨", "🏩", "🏪", "🏫", "🏬",
    "🏭", "🏯", "🏰", "💒", "🗼", "🗽", "⛪", "🕌", "🛕", "🕍"
  )),
  EmojiCategory("💡", listOf(
    "⌚", "📱", "💻", "⌨️", "🖥️", "🖨️", "🖱️", "💽", "💾", "💿",
    "📀", "📷", "📸", "📹", "🎥", "📞", "☎️", "📺", "📻", "🎙️",
    "⏰", "⌛", "⏳", "📡", "🔋", "🔌", "💡", "🔦", "🕯️", "💸",
    "💵", "💴", "💶", "💷", "💰", "💳", "💎", "⚖️", "🔧", "🔨",
    "⚒️", "🛠️", "⛏️", "🔩", "⚙️", "🔫", "💣", "🔪", "🗡️", "⚔️",
    "🛡️", "🔑", "🗝️", "🔒", "🔓", "📦", "📫", "📬", "📭", "📮",
    "📝", "📁", "📂", "📅", "📆", "📌", "📎", "🖇️", "📏", "📐",
    "✂️", "🗑️", "🔍", "🔎", "🔬", "🔭", "📰", "🏷️", "🔖", "💰"
  )),
  EmojiCategory("🏁", listOf(
    "🏳️", "🏴", "🏁", "🚩", "🏳️‍🌈", "🏴‍☠️", "🇨🇳", "🇺🇸", "🇬🇧", "🇯🇵",
    "🇰🇷", "🇩🇪", "🇫🇷", "🇪🇸", "🇮🇹", "🇷🇺", "🇧🇷", "🇮🇳", "🇦🇺", "🇨🇦",
    "✅", "❌", "❓", "❗", "‼️", "⁉️", "💯", "🔥", "✨", "⭐",
    "🌟", "💫", "⚡", "💥", "🎵", "🎶", "➕", "➖", "➗", "✖️",
    "♾️", "💲", "©️", "®️", "™️", "🔴", "🟠", "🟡", "🟢", "🔵",
    "🟣", "⚫", "⚪", "🟤", "🔶", "🔷", "🔸", "🔹", "🔺", "🔻",
    "▪️", "▫️", "◾", "◽", "◼️", "◻️", "⬛", "⬜", "🟥", "🟧"
  ))
) }

private const val RECENT_PREFS = "kerynex_emoji_recent"
private const val RECENT_KEY = "recent_emojis"
private const val MAX_RECENT = 32

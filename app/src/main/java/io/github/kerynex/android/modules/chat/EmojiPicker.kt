package io.github.kerynex.android.modules.chat

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.*
import androidx.recyclerview.widget.GridLayoutManager
import io.github.kerynex.android.base.*
import io.github.kerynex.android.modules.theme.*
import io.github.kerynex.android.widgets.*

internal fun Context.emojiPicker(insert: (String) -> Unit): View {
  val prefs = getSharedPreferences(RECENT_PREFS, Context.MODE_PRIVATE)
  var recent = prefs.getString(RECENT_KEY, "").orEmpty().split(",").filter { it.isNotEmpty() }
  val tabs = row()
  val grid = items().apply {
    this.layoutManager = GridLayoutManager(this@emojiPicker, 8)
  }
  fun select(index: Int) {
    val values = if (0 == index) recent else categories[index - 1].emojis
    for (i in 0 until tabs.childCount) {
      tabs.getChildAt(i).background = box(if (i == index) colors.primaryContainer else Color.TRANSPARENT)
    }
    grid.showRows(values.mapIndexed { position, emoji ->
      ListRow("$position-$emoji", emoji) {
        label(emoji, 23).center().apply {
          this.minHeight = dp(46)
          press {
            insert(emoji)
            recent = (listOf(emoji) + recent.filter { it != emoji }).take(MAX_RECENT)
            prefs.edit().putString(RECENT_KEY, recent.joinToString(",")).apply()
          }
        }
      }
    })
    grid.scrollToPosition(0)
  }
  (listOf("🕐") + categories.map { it.icon }).forEachIndexed { index, text ->
    tabs.put(label(text, 20).center().apply { press { select(index) } }, dp(48), dp(44))
  }
  select(if (recent.isEmpty()) 1 else 0)
  return column().apply {
    setBackgroundColor(colors.surfaceVariant)
    put(HorizontalScrollView(this@emojiPicker).apply { addView(tabs) })
    grow(grid)
  }
}

private data class EmojiCategory(
  val icon: String,
  val emojis: List<String>
)

private val categories = listOf(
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
)

private const val RECENT_PREFS = "kerynex_emoji_recent"
private const val RECENT_KEY = "recent_emojis"
private const val MAX_RECENT = 32

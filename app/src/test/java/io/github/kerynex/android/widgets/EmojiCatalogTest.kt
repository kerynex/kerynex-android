package io.github.kerynex.android.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EmojiCatalogTest {
  private val index = File("src/main/assets/emoji/index.tsv")
  private val catalog = EmojiCatalog(index.bufferedReader())

  private fun matches(value: String) = buildList<String> {
    catalog.visit(value) { start, end, _ ->
      add(value.substring(start, end))
    }
  }

  @Test
  fun eachEntryRoundTripsAsOneImageWithOriginalOffsets() {
    var next = 0
    index.forEachLine { line ->
      val (glyph, start, size) = line.split('\t')
      assertEquals(next, start.toInt())
      assertTrue(EmojiCatalog.hasCandidate(glyph))
      val result = mutableListOf<EmojiImage>()
      catalog.visit("a${glyph}b") { from, until, image ->
        assertEquals(1, from)
        assertEquals(1 + glyph.length, until)
        result.add(image)
      }
      assertEquals(listOf(EmojiImage(next, size.toInt())), result)
      next += size.toInt()
    }
    val pack = File(index.parentFile, "emoji.pack")
    assertEquals(pack.length(), next.toLong())
  }

  @Test
  fun handlesSkinTonesFlagsKeycapsAndOptionalVariationSelectors() {
    val expected = listOf("👍🏽", "🇨🇳", "1️⃣", "👨‍👩‍👧‍👦", "❤", "❤️", "❤️‍🔥", "🏳️‍🌈")
    assertEquals(expected, matches(expected.joinToString("")))
  }

  @Test
  fun unknownJoinsAndExplicitTextPresentationStayIntact() {
    assertEquals(listOf("😀"), matches("© ® ™ ❤︎ 👋‍🥝 😀"))
  }
}

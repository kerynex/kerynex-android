package io.github.kerynex.android.modules.chat

import io.github.kerynex.android.core.MediaFileData
import io.github.kerynex.android.core.MessageContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatInputTest {
  @Test fun markdownCommandRequiresStandaloneContent() {
    assertEquals("**bold**", markdownInput("/md **bold**", null, false))
    assertNull(markdownInput("/md @user", null, true))
    assertNull(markdownInput("/md reply", 1L, false))
    assertNull(markdownInput("/md   ", null, false))
    assertNull(markdownInput("ordinary", null, false))
  }

  @Test fun uploadedMetadataReplacesLocalEstimates() {
    val picked = PickedMediaMetadata("photo", "image/jpeg", 10, 40, 20, 0)
    val uploaded = MediaFileData("id", "photo", "image/png", 80, 64, 0, 0, "thumb", "")
    val expected = MessageContent.Image("id", 64, 20, 80, "image/png", "thumb")
    assertEquals(expected, picked.content(uploaded, uploaded.thumbnailFileId))
  }
}

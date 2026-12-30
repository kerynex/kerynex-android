package io.github.kerynex.android.ui.screens.settings

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kerynex.android.R
import io.github.kerynex.android.ui.theme.KerynexTheme
import org.junit.Rule
import org.junit.Test

class NoticeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun openOfflineNoticesAndReturnToAbout() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val title = context.getString(R.string.about_notices)
        val back = context.getString(R.string.back)
        compose.setContent { KerynexTheme { AboutScreen { error("Unexpected exit") } } }
        compose.onNodeWithText(title).performScrollTo().performClick()
        fun awaitText(text: String) = compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        awaitText("Abseil")
        compose.onNodeWithText("Abseil").performClick()
        awaitText("Apache License")
        compose.onNodeWithContentDescription(back).performClick()
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.onNodeWithContentDescription(back).performClick()
        compose.onNodeWithText(context.getString(R.string.about_title)).assertIsDisplayed()
    }

    @Test
    fun searchArchiveAndSupplementalNoticesOffline() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.setContent { KerynexTheme { AboutScreen { error("Unexpected exit") } } }
        compose.onNodeWithText(context.getString(R.string.about_notices)).performScrollTo().performClick()
        val input = hasSetTextAction()
        fun awaitText(text: String) = compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        awaitText(context.getString(R.string.notice_search))
        compose.onNode(input).performTextReplacement("missing.library.example")
        awaitText(context.getString(R.string.notice_empty))
        for ((query, label, body) in listOf(
            Triple("libyuv (CameraX)", "libyuv (CameraX)", "The LibYuv Project Authors"),
            Triple("SLF4J-API", "org.slf4j:slf4j-api:", "QOS.ch"),
            Triple("protobuf-javalite", "com.google.protobuf:protobuf-javalite:", "Copyright 2008 Google Inc."),
            Triple("com.google.mlkit:barcode-scanning:", "com.google.mlkit:barcode-scanning:", "ML Kit Terms of Service")
        )) {
            compose.onNode(input).performTextReplacement(query)
            val row = hasText(label, substring = true) and hasClickAction() and !input
            compose.waitUntil(10_000) { compose.onAllNodes(row).fetchSemanticsNodes().size == 1 }
            compose.onNode(row).performClick()
            awaitText(body)
            compose.onNodeWithContentDescription(context.getString(R.string.back)).performClick()
            compose.onNode(input).assertTextContains(query)
        }
    }
}

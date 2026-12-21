package com.engcamera.editor

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.engcamera.data.*
import com.engcamera.i18n.AppLanguageMode
import com.engcamera.i18n.I18n
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NoteHistoryTest {
    @get:Rule val compose = createComposeRule()
    private val originalLanguage = I18n.mode
    private val history = (1..49).map { "第 $it 栋配电房电表安装并完成调试" } + "南门井房\n复核水表读数"
    private var submitted: String? = null

    @After fun restoreLanguage() { I18n.mode = originalLanguage }

    private fun show() {
        I18n.mode = AppLanguageMode.ZH
        compose.setContent {
            MaterialTheme {
                EditFieldDialog(
                    field = WatermarkField("note", FieldType.NOTE, "备注", "原备注"),
                    history = history, autoWeather = "", frozen = false, refreshingWeather = false,
                    weatherError = "", currentTime = "", weatherEmojiOn = false,
                    onWeatherEmojiChange = {}, onRefreshWeather = {}, timeFormatSupported = false,
                    timeFormat = "", onTimeFormatChange = {}, logoSupported = false, logoEnabled = false,
                    logoFile = "", logoSize = 1f, onLogoEnabledChange = {}, onPickLogo = {},
                    onResetLogo = {}, onLogoSizeChange = {}, highlightSupported = true,
                    templateStyle = WatermarkStyle(), previewState = WatermarkState(),
                    previewDynamic = DynamicValues(), onHighlightChange = { _, _, _, _, _, _ -> },
                    onDismiss = {}, onConfirm = { _, value, _ -> submitted = value },
                    onConfirmAndSave = { _, value, _ -> submitted = value },
                    onResetField = { _, _, _ -> }, onPickImage = { _, _ -> },
                )
            }
        }
    }

    @Test fun recentNotesSwipeBothWaysAndReachTheLastSavedNoteWithoutExpanding() {
        show()
        val key = SemanticsProperties.HorizontalScrollAxisRange
        val row = compose.onNode(SemanticsMatcher.keyIsDefined(key) and hasScrollToIndexAction())
        row.performScrollTo()
        row.performTouchInput { swipeLeft() }
        val afterLeft = row.fetchSemanticsNode().config[key].value()
        assertTrue(afterLeft > 0f)
        row.performTouchInput { swipeRight() }
        assertTrue(row.fetchSemanticsNode().config[key].value() < afterLeft)
        compose.onNode(hasSetTextAction() and hasText("原备注")).assertExists()
        row.performScrollToIndex(5)
        compose.onNodeWithText(history[5]).assertIsDisplayed()
        row.performScrollToIndex(history.lastIndex)
        compose.onNodeWithText(history.last()).assertIsDisplayed().performClick()
        compose.onNode(hasSetTextAction() and hasText(history.last())).assertIsDisplayed()
        compose.onNodeWithText("收起").assertDoesNotExist()
        compose.runOnIdle { assertNull(submitted) }
    }

    @Test fun selectingEvenTheSameExpandedNoteReturnsToTopAndWaitsForConfirmation() {
        show()
        compose.onNodeWithText("最近使用").performScrollTo().performClick()
        val key = SemanticsProperties.VerticalScrollAxisRange
        val body = compose.onNode(SemanticsMatcher.keyIsDefined(key) and hasAnyDescendant(hasText("最近使用")))
        val note = history.last()
        repeat(2) {
            val entry = compose.onNode(hasText(note) and !hasSetTextAction())
            entry.performScrollTo().assertIsDisplayed()
            assertTrue(body.fetchSemanticsNode().config[key].value() > 0f)
            entry.performClick()
            compose.onNode(hasSetTextAction() and hasText(note)).assertIsDisplayed()
            assertEquals(0f, body.fetchSemanticsNode().config[key].value(), 0f)
            compose.runOnIdle { assertNull(submitted) }
        }
        compose.onNodeWithText("确定").performClick()
        compose.runOnIdle { assertEquals(note, submitted) }
    }
}

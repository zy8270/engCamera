package com.engcamera.editor

import androidx.compose.material3.MaterialTheme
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
class LocationFieldDialogTest {
    @get:Rule val compose = createComposeRule()
    private val originalLanguage = I18n.mode
    private var submitted = false
    private var saved: Boolean? = null
    private var edited: WatermarkField? = null
    private var dismissed = false
    private var requestedPermission = false
    private val toggle = isToggleable() and hasText("持续定位")

    @After fun restoreLanguage() { I18n.mode = originalLanguage }

    private fun show(enabled: Boolean = false, frozen: Boolean = false, precise: Boolean = true,
                     field: WatermarkField = WatermarkField("loc", FieldType.LOCATION, "位置", "")) {
        I18n.mode = AppLanguageMode.ZH
        compose.setContent {
            MaterialTheme {
                LocationFieldDialog(
                    field = field, initialStyle = WatermarkStyle(),
                    dynamic = DynamicValues(addressParts = AddressParts(city = "广州")),
                    frozen = frozen, initialContinuousLocation = enabled, preciseLocationGranted = precise,
                    busy = false, hint = null, hintAction = null, error = "",
                    onHint = {}, onRequestPrecision = { requestedPermission = true },
                    onRefresh = {}, onDismiss = { dismissed = true },
                    onApply = { result, _, _, _, continuous ->
                        submitted = true
                        saved = continuous
                        edited = result
                    },
                )
            }
        }
    }

    @Test fun continuousSwitchFollowsTheEntireCoordinatesPanel() {
        show()
        val coordinates = compose.onNodeWithContentDescription("显示经纬度")
        val tracking = compose.onNode(toggle)
        tracking.performScrollTo().assertIsOff()
        assertTrue(tracking.getUnclippedBoundsInRoot().top >= coordinates.getUnclippedBoundsInRoot().bottom)
        coordinates.performScrollTo().performClick()
        tracking.performScrollTo().assertIsOff()
        val precision = compose.onNodeWithText("小数位")
        assertTrue(tracking.getUnclippedBoundsInRoot().top >= precision.getUnclippedBoundsInRoot().bottom)
    }

    @Test fun enablingRequiresWarningAndReplacesTheRefreshButton() {
        show()
        compose.onNode(toggle).assertIsOff().performClick()
        compose.onNodeWithText("增加耗电", substring = true).assertIsDisplayed()
        compose.onAllNodesWithText("取消").onLast().performClick()
        compose.onNode(toggle).assertIsOff()
        compose.onNodeWithText("自动定位").assertExists()
        compose.onNodeWithContentDescription("刷新定位").assertExists()
        compose.onNode(toggle).performClick()
        compose.onNodeWithText("开启").performClick()
        compose.onNode(toggle).assertIsOn()
        compose.onNodeWithText("自动定位").assertDoesNotExist()
        compose.onNodeWithContentDescription("刷新定位").assertDoesNotExist()
        compose.onNodeWithContentDescription("持续定位已开启").assertIsDisplayed().assertHasNoClickAction()
        assertFalse(submitted)
        compose.onNodeWithText("确定并保存").performClick()
        compose.runOnIdle {
            assertEquals(true, saved)
            assertEquals("", edited?.value)
        }
    }

    @Test fun disablingNeedsNoWarningAndCancellingDoesNotCommit() {
        show(enabled = true)
        compose.onNode(toggle).assertIsOn().performClick()
        compose.onNodeWithText("开启持续定位？").assertDoesNotExist()
        compose.onNodeWithContentDescription("刷新定位").assertExists()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertTrue(dismissed); assertFalse(submitted) }
    }

    @Test fun frozenPhotoKeepsItsOwnLocationAndDoesNotChangeProjectPreference() {
        show(enabled = true, frozen = true)
        compose.onNode(toggle).assertDoesNotExist()
        compose.onNodeWithText("拍摄位置").assertExists()
        compose.onNodeWithContentDescription("持续定位已开启").assertDoesNotExist()
        compose.onNodeWithText("确定").performClick()
        compose.runOnIdle { assertTrue(submitted); assertNull(saved) }
    }

    @Test fun manualAddressAndCoordinatesSurviveDisabling() {
        val field = WatermarkField("loc", FieldType.LOCATION, "位置", "北门",
            customCoordinates = WatermarkCoordinates(23.1291, 113.2644))
        show(enabled = true, field = field)
        compose.onNodeWithText("手动输入").assertExists()
        compose.onNodeWithContentDescription("恢复持续定位").assertHasClickAction()
        compose.onNode(toggle).performClick()
        compose.onNodeWithText("确定").performClick()
        compose.runOnIdle { assertEquals(false, saved); assertEquals(field, edited) }
    }

    @Test fun approximatePermissionExplainsHowToEnablePrecision() {
        show(enabled = true, precise = false)
        compose.onNodeWithText("高精度定位需要允许使用精确位置").assertExists()
        compose.onNodeWithText("去授权").performClick()
        compose.runOnIdle { assertTrue(requestedPermission) }
    }
}

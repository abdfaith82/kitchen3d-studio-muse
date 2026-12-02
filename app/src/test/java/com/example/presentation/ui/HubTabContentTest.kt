package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Render-hub overlap bug (2026-12-02): the old `Modifier.size(0.dp)`
 * keep-alive in [HubTabContent] did not hide the inactive tab — Compose
 * does not clip children to a 0-size parent, so Text, ScrollableTabRow
 * and Lazy layouts measured at 0dp still drew at full intrinsic size on
 * top of the active tab (Abd's screenshot: the Render Studio title,
 * "4K / 8K" chip and tab row painted over the Cinematic Pro content).
 *
 * The hidden tab must never be laid out (no semantics node, no draw,
 * no input) while staying composed so its state survives tab switches.
 * With the old code the hidden text was still measured and placed (at
 * 0x0 bounds) so its semantics node existed — `assertDoesNotExist`
 * fails on the old code and passes on the fix.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HubTabContentTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `hidden tab content is never laid out while visible tab is displayed`() {
        composeRule.setContent {
            Box(Modifier.fillMaxSize()) {
                HubTabContent(visible = true) {
                    Text("visible", Modifier.testTag("visible_text"))
                }
                HubTabContent(visible = false) {
                    Text("hidden", Modifier.testTag("hidden_text"))
                }
            }
        }
        composeRule.onNodeWithTag("visible_text").assertIsDisplayed()
        composeRule.onNodeWithTag("hidden_text").assertDoesNotExist()
    }

    @Test
    fun `hidden tab appears when it becomes visible again`() {
        var showSecond by mutableStateOf(false)
        composeRule.setContent {
            Box(Modifier.fillMaxSize()) {
                HubTabContent(visible = true) {
                    Text("first", Modifier.testTag("first_text"))
                }
                HubTabContent(visible = showSecond) {
                    Text("second", Modifier.testTag("second_text"))
                }
            }
        }
        composeRule.onNodeWithTag("first_text").assertIsDisplayed()
        composeRule.onNodeWithTag("second_text").assertDoesNotExist()
        composeRule.runOnIdle { showSecond = true }
        composeRule.onNodeWithTag("second_text").assertIsDisplayed()
    }
}

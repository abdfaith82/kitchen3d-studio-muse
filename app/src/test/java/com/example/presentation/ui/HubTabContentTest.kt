package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
 * The hidden tab must never be laid out (no draw, no input) while staying
 * composed so its state survives tab switches. The fix skips measuring the
 * hidden child entirely (`Modifier.layout { _, _ -> layout(0, 0) {}}`).
 *
 * NOTE on asserting this: the hidden child's semantics node still EXISTS
 * (it is composed, only never measured), so `assertDoesNotExist` fails on
 * the fixed code too — the first version of this test used it, and CI run
 * 46940024459 proved it wrong. The discriminating observable is PLACEMENT:
 * `onGloballyPositioned` fires only for a measured and placed node. The
 * old code measured and placed the hidden child (0x0 at the origin), so
 * the callback fired; the fix never measures it, so it never fires.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HubTabContentTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `hidden tab content is never laid out while visible tab is displayed`() {
        val visiblePlacements = AtomicInteger(0)
        val hiddenPlacements = AtomicInteger(0)
        composeRule.setContent {
            Box(Modifier.fillMaxSize()) {
                HubTabContent(visible = true) {
                    Text(
                        "visible",
                        Modifier.testTag("visible_text")
                            .onGloballyPositioned { visiblePlacements.incrementAndGet() }
                    )
                }
                HubTabContent(visible = false) {
                    Text(
                        "hidden",
                        Modifier.testTag("hidden_text")
                            .onGloballyPositioned { hiddenPlacements.incrementAndGet() }
                    )
                }
            }
        }
        composeRule.onNodeWithTag("visible_text").assertIsDisplayed()
        composeRule.waitForIdle()
        assertTrue(visiblePlacements.get() >= 1)
        assertEquals(0, hiddenPlacements.get())
    }

    @Test
    fun `hidden tab appears when it becomes visible again`() {
        var showSecond by mutableStateOf(false)
        val secondPlacements = AtomicInteger(0)
        composeRule.setContent {
            Box(Modifier.fillMaxSize()) {
                HubTabContent(visible = true) {
                    Text("first", Modifier.testTag("first_text"))
                }
                HubTabContent(visible = showSecond) {
                    Text(
                        "second",
                        Modifier.testTag("second_text")
                            .onGloballyPositioned { secondPlacements.incrementAndGet() }
                    )
                }
            }
        }
        composeRule.onNodeWithTag("first_text").assertIsDisplayed()
        composeRule.waitForIdle()
        assertEquals(0, secondPlacements.get())
        composeRule.runOnIdle { showSecond = true }
        composeRule.onNodeWithTag("second_text").assertIsDisplayed()
        assertTrue(secondPlacements.get() >= 1)
    }
}

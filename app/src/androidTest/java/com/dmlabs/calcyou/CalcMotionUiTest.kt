package com.dmlabs.calcyou

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.dmlabs.calcyou.ui.theme.CalcYouTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class CalcMotionUiTest {
    @get:Rule val rule = createComposeRule()

    private fun key() = rule.onNode(hasText("7") and hasClickAction())

    @Test fun quickRetapsCommitWithoutWaitingForSpring() {
        val clicks = AtomicInteger()
        rule.setContent {
            CalcYouTheme {
                CalcButtonView(CalcButton("7",ButtonType.NUMBER), { clicks.incrementAndGet() },
                    modifier = Modifier.size(96.dp))
            }
        }
        rule.mainClock.autoAdvance = false
        repeat(4) { index ->
            key().performTouchInput { down(center); advanceEventTime(12); up() }
            rule.mainClock.advanceTimeBy(16)
            assertEquals(index + 1, clicks.get())
        }
        rule.mainClock.advanceTimeBy(700)
        assertEquals(4, clicks.get())
    }

    @Test fun cancelledGestureDoesNotCommitAndNextTapWorks() {
        val clicks = AtomicInteger()
        rule.setContent {
            CalcYouTheme {
                CalcButtonView(CalcButton("7",ButtonType.NUMBER), { clicks.incrementAndGet() },
                    modifier = Modifier.size(96.dp))
            }
        }
        key().performTouchInput { down(center); advanceEventTime(30); cancel() }
        rule.runOnIdle { assertEquals(0, clicks.get()) }
        key().performTouchInput { click(center) }
        rule.runOnIdle { assertEquals(1, clicks.get()) }
    }

    @Test fun reducedMotionStillHasImmediateAccessibleClick() {
        val clicks = AtomicInteger()
        rule.setContent {
            CalcYouTheme {
                CompositionLocalProvider(LocalCalcReducedMotion provides true) {
                    CalcButtonView(CalcButton("7",ButtonType.NUMBER), { clicks.incrementAndGet() },
                        modifier = Modifier.size(96.dp))
                }
            }
        }
        key().performClick()
        rule.runOnIdle { assertEquals(1, clicks.get()) }
        key().performTouchInput { click(center) }
        rule.runOnIdle { assertEquals(2, clicks.get()) }
    }
}

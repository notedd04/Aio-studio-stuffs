package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.network.CornerAnchor
import com.example.network.GovernorSettings
import com.example.network.NetworkType
import com.example.ui.components.CornerPulseHandle
import com.example.ui.theme.StudioPulseTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun appNameMatchesStudioPulse() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("StudioPulse", appName)
    }

    @Test
    fun cornerPulseHandleShowsLiveStateAndOpensOnTap() {
        var opened = false
        composeRule.setContent {
            StudioPulseTheme {
                CornerPulseHandle(
                    anchor = CornerAnchor.BOTTOM_RIGHT,
                    networkType = NetworkType.CELLULAR_METERED,
                    isAiRunning = true,
                    queuedCount = 0,
                    budgetExceeded = false,
                    cellularMbUsed = 12.4f,
                    onOpenDrawer = { opened = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("corner_pulse_handle").assertIsDisplayed()
        composeRule.onNodeWithText("RUN").assertIsDisplayed()
        composeRule.onNodeWithTag("corner_pulse_handle").performClick()
        assertEquals(true, opened)
    }
}

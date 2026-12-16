package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.network.NetworkType
import com.example.ui.components.FloatingPulseOrb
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
    fun floatingPulseOrbIsDisplayedAndOpensSheetOnTap() {
        var opened = false
        composeRule.setContent {
            StudioPulseTheme {
                FloatingPulseOrb(
                    xFraction = 1f,
                    yFraction = 0.8f,
                    networkType = NetworkType.CELLULAR_METERED,
                    isAiRunning = true,
                    frozenCount = 2,
                    activeDownloadCount = 1,
                    budgetExceeded = false,
                    isPageFrozen = true,
                    onPositionCommitted = { _, _ -> },
                    onOpenSheet = { opened = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("floating_pulse_orb").assertIsDisplayed()
        composeRule.onNodeWithTag("floating_pulse_orb").performClick()
        assertEquals(true, opened)
    }
}

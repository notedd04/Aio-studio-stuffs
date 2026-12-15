package com.example

import com.example.network.CooldownScheduler
import com.example.network.GateDecision
import com.example.network.GovernorMode
import com.example.network.GovernorSettings
import com.example.network.NetworkType
import com.example.network.RequestAction
import com.example.network.TrafficCategory
import com.example.network.TrafficClassifier
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GovernorEngineTest {

    @Test
    fun classifierIdentifiesStreamsAuthTelemetryAndAiRuns() {
        assertEquals(
            TrafficCategory.AUTH_CORE,
            TrafficClassifier.classify("https://accounts.google.com/v3/signin/identifier", "GET")
        )
        assertEquals(
            TrafficCategory.MEDIA_STREAM,
            TrafficClassifier.classify("https://cdn.example.com/video/segment_004.m4s", "GET")
        )
        assertEquals(
            TrafficCategory.TELEMETRY,
            TrafficClassifier.classify("https://play.google.com/log?format=json", "POST")
        )
        assertEquals(
            TrafficCategory.AI_GENERATION,
            TrafficClassifier.classify("https://alkalimakersuite-pa.clients6.google.com/$" + "rpc/GenerateContent", "POST")
        )
    }

    @Test
    fun adaptivePolicyCutsStreamsOnCellularAndAllowsCoreAuth() = runTest {
        val scheduler = CooldownScheduler(backgroundScope)
        val settings = GovernorSettings(
            dataBudgetMb = 100f,
            cooldownIntervalMs = 5_000L,
            mode = GovernorMode.ADAPTIVE_CELLULAR,
            blockMediaStreams = true,
            blockTelemetry = true
        )

        val videoDecision = scheduler.evaluate(
            url = "https://example.com/stream.mp4",
            method = "GET",
            category = TrafficCategory.MEDIA_STREAM,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 1_000L
        )
        assertTrue(videoDecision is GateDecision.Reject)
        assertEquals(RequestAction.BLOCKED_STREAM, (videoDecision as GateDecision.Reject).action)

        val authDecision = scheduler.evaluate(
            url = "https://accounts.google.com/ServiceLogin",
            method = "GET",
            category = TrafficCategory.AUTH_CORE,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 200L * 1024L * 1024L
        )
        assertTrue(authDecision is GateDecision.Proceed)
    }

    @Test
    fun deduplicatesRapidPollingAndSupportsManualQueueRelease() = runTest {
        val scheduler = CooldownScheduler(backgroundScope)
        val settings = GovernorSettings(
            cooldownIntervalMs = 5_000L,
            mode = GovernorMode.STRICT_ALL,
            deduplicatePolling = true
        )

        val first = scheduler.evaluate(
            url = "https://aistudio.google.com/api/poll?id=1",
            method = "GET",
            category = TrafficCategory.POLLING,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 0L,
            nowMs = 10_000L
        )
        assertTrue(first is GateDecision.Proceed)

        val duplicate = scheduler.evaluate(
            url = "https://aistudio.google.com/api/poll?id=1",
            method = "GET",
            category = TrafficCategory.POLLING,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 0L,
            nowMs = 11_000L
        )
        assertTrue(duplicate is GateDecision.Reject)
        assertEquals(RequestAction.DEDUPLICATED, (duplicate as GateDecision.Reject).action)

        val queuedDeferred = async {
            scheduler.evaluate(
                url = "https://aistudio.google.com/api/poll?id=2",
                method = "GET",
                category = TrafficCategory.POLLING,
                settings = settings,
                networkType = NetworkType.CELLULAR_METERED,
                cellularBytesUsed = 0L,
                nowMs = 11_500L
            )
        }
        delay(200L)
        val queued = scheduler.queuedItems.value
        assertEquals(1, queued.size)
        scheduler.releaseRequest(queued.first().id)

        val released = queuedDeferred.await()
        assertTrue(released is GateDecision.Proceed)
        assertEquals(
            RequestAction.RELEASED_AFTER_COOLDOWN,
            (released as GateDecision.Proceed).action
        )
    }

    @Test
    fun backgroundHoldAllowsAiCompletionWhileBlockingBudgetExcess() = runTest {
        val scheduler = CooldownScheduler(backgroundScope)
        val settings = GovernorSettings(
            dataBudgetMb = 10f,
            mode = GovernorMode.ADAPTIVE_CELLULAR,
            backgroundHoldEnabled = true
        )
        scheduler.setAppBackgrounded(true)

        val aiCompletion = scheduler.evaluate(
            url = "https://alkalimakersuite-pa.clients6.google.com/GenerateContent",
            method = "POST",
            category = TrafficCategory.AI_GENERATION,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 15L * 1024L * 1024L
        )
        assertTrue(aiCompletion is GateDecision.Proceed)

        val heavyAsset = scheduler.evaluate(
            url = "https://cdn.example.com/banner.png",
            method = "GET",
            category = TrafficCategory.GENERAL,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 15L * 1024L * 1024L
        )
        assertTrue(heavyAsset is GateDecision.Reject)
        assertEquals(RequestAction.BLOCKED_BUDGET, (heavyAsset as GateDecision.Reject).action)
    }

    @Test
    fun budgetCalculationIncludesGraceBurst() {
        val settings = GovernorSettings(dataBudgetMb = 100f, graceBonusMb = 25f)
        assertEquals(125L * 1024L * 1024L, settings.effectiveBudgetBytes)
    }
}

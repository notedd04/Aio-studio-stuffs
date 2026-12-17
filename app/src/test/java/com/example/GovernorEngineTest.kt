package com.example

import com.example.network.CooldownScheduler
import com.example.network.GateDecision
import com.example.network.GovernorMode
import com.example.network.GovernorSettings
import com.example.network.LowQualityGate
import com.example.network.MediaCollectionMetadata
import com.example.network.MediaMetaComparator
import com.example.network.MediaTrackSummary
import com.example.network.NetworkType
import com.example.network.RequestAction
import com.example.network.TrafficCategory
import com.example.network.TrafficClassifier
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GovernorEngineTest {

    @Test
    fun classifierIdentifiesStreamsAuthTelemetryJsBundlesAndAiRuns() {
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
        assertEquals(
            TrafficCategory.APP_SHELL,
            TrafficClassifier.classify("https://cdn.thirdparty.dev/chunk-abc123.js", "GET")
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
    fun deduplicatesRapidPollingFreezesBurstsAndSupportsManualThaw() = runTest {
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
    fun pageFreezeHoldsNonEssentialTrafficAndThawsOnInteraction() = runTest {
        val scheduler = CooldownScheduler(backgroundScope)
        val settings = GovernorSettings(
            cooldownIntervalMs = 1_000L,
            mode = GovernorMode.ADAPTIVE_CELLULAR,
            autoFreezeAfterLoad = true
        )

        scheduler.setPageFrozen(true)

        val frozenDeferred = async {
            scheduler.evaluate(
                url = "https://m.youtube.com/youtubei/v1/browse",
                method = "POST",
                category = TrafficCategory.POLLING,
                settings = settings,
                networkType = NetworkType.CELLULAR_METERED,
                cellularBytesUsed = 0L
            )
        }
        delay(150L)
        assertEquals(1, scheduler.queuedItems.value.size)

        // Thawing releases held request cleanly
        scheduler.setPageFrozen(false)
        val thawed = frozenDeferred.await()
        assertTrue(thawed is GateDecision.Proceed)
        assertEquals(RequestAction.RELEASED_AFTER_COOLDOWN, (thawed as GateDecision.Proceed).action)

        // When frozen and not thawed, POLLING heartbeats drop at 0 bytes while genuine GENERAL requests serialize & proceed
        scheduler.setPageFrozen(true)
        val droppedPolling = scheduler.evaluate(
            url = "https://m.youtube.com/youtubei/v1/log_heartbeat",
            method = "GET",
            category = TrafficCategory.POLLING,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 0L
        )
        assertTrue(droppedPolling is GateDecision.Reject)
        assertEquals(RequestAction.FROZEN, (droppedPolling as GateDecision.Reject).action)

        val serializedGeneral = scheduler.evaluate(
            url = "https://m.youtube.com/youtubei/v1/player_api",
            method = "POST",
            category = TrafficCategory.GENERAL,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 0L
        )
        assertTrue(serializedGeneral is GateDecision.Proceed)
        assertEquals(RequestAction.RELEASED_AFTER_COOLDOWN, (serializedGeneral as GateDecision.Proceed).action)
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
    fun fastBootAllowsInitialPageAssetsWithoutDelayWhileStillCuttingStreams() = runTest {
        val scheduler = CooldownScheduler(backgroundScope)
        val settings = GovernorSettings(
            cooldownIntervalMs = 5_000L,
            mode = GovernorMode.STRICT_ALL,
            freezeNonEssential = true,
            blockMediaStreams = true
        )

        scheduler.beginFastBoot(3_500L, nowMs = 1_000L)

        // Two GENERAL asset loads within fast boot succeed without artificial 5s delay
        val firstGeneral = scheduler.evaluate(
            url = "https://example.com/api/feed?p=1",
            method = "GET",
            category = TrafficCategory.GENERAL,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 0L,
            nowMs = 1_100L
        )
        assertTrue(firstGeneral is GateDecision.Proceed)

        val secondGeneral = scheduler.evaluate(
            url = "https://example.com/api/feed?p=2",
            method = "GET",
            category = TrafficCategory.GENERAL,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 0L,
            nowMs = 1_200L
        )
        assertTrue(secondGeneral is GateDecision.Proceed)

        // Media streams are still blocked immediately during fast boot
        val blockedVideo = scheduler.evaluate(
            url = "https://example.com/intro.mp4",
            method = "GET",
            category = TrafficCategory.MEDIA_STREAM,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 0L,
            nowMs = 1_300L
        )
        assertTrue(blockedVideo is GateDecision.Reject)
    }

    @Test
    fun lowQualityGateDownscalesCdnImagesAndStripsHtmlBloat() {
        assertEquals(
            "https://lh3.googleusercontent.com/a/avatar1234567890=w160-rw",
            LowQualityGate.rewriteImageUrl("https://lh3.googleusercontent.com/a/avatar1234567890=s1024-c")
        )
        assertEquals(
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/mqdefault.jpg",
            LowQualityGate.rewriteImageUrl("https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg")
        )
        assertEquals(
            "https://i.scdn.co/image/ab67616d000048511234567890",
            LowQualityGate.rewriteImageUrl("https://i.scdn.co/image/ab67616d0000b2731234567890")
        )
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Photo.jpg/220px-Photo.jpg",
            LowQualityGate.rewriteImageUrl("https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Photo.jpg/1200px-Photo.jpg")
        )
        assertEquals(
            "https://avatars.githubusercontent.com/u/1234?s=64",
            LowQualityGate.rewriteImageUrl("https://avatars.githubusercontent.com/u/1234?s=400")
        )

        val rawHtml = """
            <html><head>
            <link rel="preload" href="/heavy.js" as="script">
            <link rel="prefetch" href="/next.html">
            </head><body>
            <video autoplay src="movie.mp4"></video>
            <audio src="track.mp3"></audio>
            <img src="low.jpg" srcset="hi.jpg 2x">
            <div>Hello</div></body></html>
        """.trimIndent()
        val stripped = LowQualityGate.stripHtmlBloat(rawHtml)
        assertFalse(stripped.contains("rel=\"preload\""))
        assertFalse(stripped.contains("rel=\"prefetch\""))
        assertFalse(stripped.contains("<video"))
        assertFalse(stripped.contains("<audio"))
        assertFalse(stripped.contains("srcset="))
        assertTrue(stripped.contains("<div>Hello</div>"))
    }

    @Test
    fun mediaComparatorComputesPlaylistIntersectionAndDiff() {
        val playlistA = MediaCollectionMetadata(
            source = "Spotify Lite",
            url = "https://open.spotify.com/playlist/a",
            title = "Chill A",
            author = "Spotify",
            bytesFetched = 10_240L,
            tracks = listOf(
                MediaTrackSummary("Track One", "Artist A"),
                MediaTrackSummary("Shared Song", "Artist B")
            )
        )
        val playlistB = MediaCollectionMetadata(
            source = "Spotify Lite",
            url = "https://open.spotify.com/playlist/b",
            title = "Chill B",
            author = "Spotify",
            bytesFetched = 10_240L,
            tracks = listOf(
                MediaTrackSummary("shared song", "artist b"),
                MediaTrackSummary("Track Two", "Artist C")
            )
        )

        val diff = MediaMetaComparator.compareCollections(playlistA, playlistB)
        assertEquals(1, diff.inBoth.size)
        assertEquals("Shared Song", diff.inBoth.first().title)
        assertEquals(1, diff.onlyInA.size)
        assertEquals("Track One", diff.onlyInA.first().title)
        assertEquals(1, diff.onlyInB.size)
        assertEquals("Track Two", diff.onlyInB.first().title)
    }

    @Test
    fun budgetCalculationIncludesGraceBurst() {
        val settings = GovernorSettings(dataBudgetMb = 100f, graceBonusMb = 25f)
        assertEquals(125L * 1024L * 1024L, settings.effectiveBudgetBytes)
    }

    @Test
    fun staticFastFilterBlocksStreamsAndRangedMediaPrefetchAtZeroBytes() {
        val scheduler = CooldownScheduler()
        val settings = GovernorSettings(
            mode = GovernorMode.ADAPTIVE_CELLULAR,
            blockMediaStreams = true,
            blockTelemetry = true
        )

        val hlsManifest = scheduler.evaluateStaticFast(
            url = "https://cdn.example.com/live/master.m3u8",
            method = "GET",
            category = TrafficCategory.MEDIA_STREAM,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 0L
        )
        assertTrue(hlsManifest is GateDecision.Reject)
        assertEquals(RequestAction.BLOCKED_STREAM, (hlsManifest as GateDecision.Reject).action)

        val rangedVideoPrefetch = scheduler.evaluateStaticFast(
            url = "https://rr3---sn-4g5e6nsz.googlevideo.com/videoplayback?itag=18",
            method = "GET",
            category = TrafficCategory.GENERAL,
            settings = settings,
            networkType = NetworkType.CELLULAR_METERED,
            cellularBytesUsed = 0L,
            hasRangeHeader = true
        )
        assertTrue(rangedVideoPrefetch is GateDecision.Reject)
        assertEquals(RequestAction.BLOCKED_STREAM, (rangedVideoPrefetch as GateDecision.Reject).action)
    }

    @Test
    fun stillwaterHoldNeverExceedsEightSecondSafetyCap() = runTest {
        assertEquals(8_000L, CooldownScheduler.STILLWATER_MAX_SAFETY_MS)
        val scheduler = CooldownScheduler(backgroundScope)
        val settings = GovernorSettings(
            cooldownIntervalMs = 45_000L,
            mode = GovernorMode.STRICT_ALL,
            autoFreezeAfterLoad = true
        )
        scheduler.setPageFrozen(true)

        val pending = async {
            scheduler.evaluate(
                url = "https://example.com/api/long_hold",
                method = "GET",
                category = TrafficCategory.GENERAL,
                settings = settings,
                networkType = NetworkType.CELLULAR_METERED,
                cellularBytesUsed = 0L
            )
        }
        delay(100L)
        val item = scheduler.queuedItems.value.firstOrNull()
        assertTrue(item != null)
        assertTrue(item!!.totalWaitMs <= CooldownScheduler.STILLWATER_MAX_SAFETY_MS)
        scheduler.setPageFrozen(false)
        val result = pending.await()
        assertTrue(result is GateDecision.Proceed)
    }
}

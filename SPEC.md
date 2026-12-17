# HALO — Project Specification & Milestone State

## Core Decisions
- **Engine**: Android System WebView + `androidx.webkit` (`DOCUMENT_START_SCRIPT` + `ServiceWorkerControllerCompat`), Chromium-native HTTP/2 + Brotli + cookies, ~3 MB release APK.
- **Notifications**: Zero persistent tray icons (`setOngoing` removed); one-shot alerts on background AI completion or 3m idle timeout.
- **Stillwater**: Subtracts frozen milliseconds from `Date.now()`, `performance.now()`, and `requestAnimationFrame` at document-start; automatic **8s safety thaw** cap; per-site allowlist support.
- **Hush**: 3 layers — (1) `document-start` `preload="none"` + strip `autoplay` + `MutationObserver` feed guard, (2) `.m3u8`/`.mpd`/`.ts`/`.m4s`/ranged media + `MediaSource`/`appendBuffer` cut, (3) clickable `Play (Lite)` poster overlay.
- **Telemetry**: OS `TrafficStats.getUidRxBytes`/`TxBytes` calibrated UID delta metering (no double-counting).

## Key File Map
- `MainActivity.kt` — Edge-to-edge full-screen WebView canvas, First-Breath launch ring, Stillwater pale veil shimmer, Halo orb & frosted circular-reveal sheet.
- `browser/BrowserEngineController.kt` — Persistent WebView tabs, crash auto-recovery (`onRenderProcessGone`), tab Bundle save/restore, `DOCUMENT_START_SCRIPT` injection.
- `browser/PulseBridgeScript.kt` — Stillwater virtual clock + 8s cap, Hush DOM/MSE/feed guard + poster pills, AI run detection (AI Studio / ChatGPT / Gemini).
- `browser/PulseJsBridge.kt` — JS <-> Kotlin bridge for AI completion alerts, Hush stream counts, and interaction thaw.
- `network/NetworkGovernor.kt` — Zero-block `shouldInterceptRequest`, `ImmutableAssetCache`, `LowQualityGate` URL rewriter, OS `TrafficStats` delta calibration.
- `network/CooldownScheduler.kt` — Non-blocking burst pacing & per-site Freeze state (8s max wait).
- `service/NotificationHelper.kt` & `service/RunMonitorService.kt` — Clean one-shot completion & idle-timeout alerts without sticky tray icon clutter.
- `ui/components/FloatingPulseOrb.kt` — Living 52dp glass Halo orb (squish/pop magnet snap, 3s idle dim to 35%, live data ring, horizontal/up flicks, long-press radial wheel).
- `ui/components/StudioPulseSheet.kt` — Frosted circular-reveal sheet, kinetic search bar, Ledger orb savings ring, constellation tabs, Rooms toggle & Shield controls.

## Milestones
- [x] Pre-HALO foundation (Room DB, DataStore, OkHttp downloader, playlist comparator, relay server).
- [x] Milestone 1 (Complete): HALO First-Breath + 52dp Living Orb & Gestures + Circular-Reveal Frosted Sheet + Zero-Tray Completion & Idle Timeout Notifications + Stillwater Clock Subtraction (8s cap) + Hush 3-Layer Cut + OS `TrafficStats` Telemetry + Ledger Ring.
- [ ] Milestone 2: Installable pinned Web Apps & floating pinch-to-group tab constellation.
- [ ] Milestone 3: Scenes (dominant-color dynamic site tinting), Rooms (long-press live per-site editor), & Theme Studio (Glass/AMOLED/Paper/Neon + share codes).

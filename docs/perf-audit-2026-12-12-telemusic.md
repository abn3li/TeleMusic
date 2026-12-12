# Compose Performance Audit — 2026-12-12 — TeleMusic (addons branch)

## Environment
- Compose BOM 2024.12.01 (Compose UI 1.7.6), Kotlin 2.5.0, AGP 8.13.2
- Release + R8 (minify, shrinkResources, proguard-android-optimize), wildcard baseline-prof.txt
- Device: Samsung SM-S936B, API 37, 120 Hz (frame budget 8.3 ms)
- Measured by hand (gfxinfo, top -H, perfetto, simpleperf on a profileable copy of the release build).
  Macrobenchmark / connected tests are not used on this phone.

## Baseline (Phase 1)
Each scroll run = 8 swipes (4 down, 4 up). Jank = frames that missed their deadline.

| Screen | Frames | Jank | p50 / p90 / p99 | main CPU | RenderThread CPU |
| --- | --- | --- | --- | --- | --- |
| Home, still | 0 | 0 | — | 0% | 0% |
| Home, scroll | 632–649 | 2.3–3.0% | 9 / 12 / 14 ms | 42% | 31% |
| Discover, still | 0 | 0 | — | 0% | 0% |
| Discover, scroll | 138 | 1.5% | 8 / 12 / 13 ms | 9% | 6% |
| Library, still | 0 | 0 | — | 0% | 0% |
| Library → Songs (316), scroll | 755 | 2.0% | 9 / 13 / 16 ms | 56% | 37% |
| Songs page while playing, still | 194 | 0.5% | 6 / 6 / 7 ms | 5% | 11% |
| Player open, still | 22 | (open animation inside the window) | 11 / 12 / 15 ms | 2% | 1% |

- GPU time per frame on Home scroll: p50 3 ms, p99 4 ms. The live blur (FrostedBackdrop) is not the bottleneck.
- Nothing costs CPU when the screen is still. Playing adds about 16% CPU in total (bars and progress).

## Diagnosis (Phase 2)
Main-thread work while scrolling (perfetto, Home, ~650 frames): about 2.7 ms per frame on average.

1. **Accessibility work, ~35% of main-thread work.** `checkForSemanticsChanges` and
   `sendAccessibilitySemanticsStructureChangeEvents` run about every 100 ms during scroll
   (Songs: 560 + 525 ms in a 9 s trace; Home: 252 + 232 ms).
   - Compose only does this when an accessibility service is on.
   - On this phone the service is Alarmy's ShutdownBlockerService.
   - simpleperf confirms it: `AndroidComposeViewAccessibilityDelegateCompat` shows up under most main-thread samples, along with the Matrix / sin / cos work that computes each node's on-screen bounds.
   - Compose 1.8 and later made this path much cheaper.
2. **Layout during scroll**: `measureAndLayout` takes ~245–390 ms per trace, which is normal for a lazy list bringing in new rows.
3. **Recomposition is cheap**: `Recomposer:recompose` ~75–85 ms per trace. This is not a stability problem.
4. **RenderThread ~31–37% CPU** for recording and issuing draw commands. This is normal at 120 Hz with many rounded pictures.

The compiler stability reports came out empty on Kotlin 2.5, so they were skipped. Recomposition is not where the time goes anyway.

## Check: Alarmy's accessibility service off (same swipes, same build)
| Screen | Jank | p50 / p90 / p99 | main CPU | RenderThread CPU | main-thread ms per trace |
| --- | --- | --- | --- | --- | --- |
| Home, service on | 2.3–3.0% | 9 / 12 / 14 ms | 42% | 31% | 1812 |
| Home, service off | 1.8–2.3% | 7–8 / 9–10 / 11–12 ms | 12–15% | 32–44% | 881 |
| Songs, service on | 2.0% | 9 / 13 / 16 ms | 56% | 37% | — |
| Songs, service off | 1.0–1.2% | 8 / 10–11 / 13 ms | 17–18% | 56–58% | 1060 |

- The accessibility service alone costs about half to two thirds of the main thread's work while scrolling.
- Songs "off" runs had the mini player showing (paused); the "on" runs did not. That explains part of the higher RenderThread number.
- What is left on RenderThread (simpleperf, Songs, service off):
  - ~30% re-renders offscreen layers each frame. This is mostly the frosted glass: the page is drawn again into a 1/3-size layer and blurred (~7%).
  - The frosted glass is already reduced: one blur shared by the dock capsules, 0.33 scale, clipped to the glass.
  - Any cheaper version would change the look, so nothing is proposed without a mockup.

## Proposed fixes (not applied — waiting for approval)
| # | Change | Expected effect | Risk |
| --- | --- | --- | --- |
| 1 | Check first: scroll the same screens with Alarmy's accessibility service off (the user toggles it) | Shows how much of the "heavy" feel comes from it | None |
| 2 | Move Compose BOM from 2024.12.01 to a current stable release | Cheaper accessibility path, faster lazy lists (pausable prefetch) | Medium: API changes; the "no paragraph" crash history is on 1.7.6 |

## Open items
- The player-open animation got 82% janky frames in a 22-frame window. It needs its own test (open and close only).
- Lyrics were not measured: the test song had no lyrics.
- The installed build is a profileable copy of the addons HEAD. The manifest change was reverted in the source; nothing is committed.

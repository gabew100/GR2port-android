<!--
SPDX-FileCopyrightText: 2026 GR2port Android contributors
SPDX-License-Identifier: GPL-2.0-or-later
-->

# Companion improvement work log

Review baseline: `d36bd3c3214c5bc2efe5f4f1584e928d1da7ba49`.
Integration target: `android/companion-iteration`. No changes to `main` or public releases.
An unchecked item may have verified partial work; complete it only when its original acceptance tests pass.

## Evidence

| ID | Status | Revision and evidence | Remaining work |
|---|---|---|---|
| A01 | Verified | Local and GitHub branch tips match the review baseline; clean checkout. Reviewed repository guidelines and branched from the baseline without altering upstream remotes. | None |
| A02 | Partial | At the baseline, Temurin 17.0.20.1 and Android SDK 36: `bash android/tests/run-companion-ui-tests.sh` (27), `bash android/tests/run-companion-presentation-tests.sh` (30, offline Robolectric 4.14.1), `python android/tests/test_companion_map_trace.py` (2), and `git diff --check origin/main...HEAD` passed. [Desktop build](https://github.com/gabew100/GR2port-android/actions/runs/47581233923) passed. | Confirm [ARM64 and APK CI](https://github.com/gabew100/GR2port-android/actions/runs/47581233924); physical Thor acceptance is separate. |
| A03 / H07 | Open | No physical run for this baseline. No regular installation or saves altered. | Use an isolated package and copied v1.11 fixtures; follow the existing [physical checks](companion-qa.md). |
| B03 / B04 / B09 / B10 / B11 / C03 | Partial at baseline | Local tests cover the District objective transition, stable waypoint controls while pending, companion-only capture retirement, button transition guards, interrupted pan/pinch, and notice dismissal. | Native acknowledgements, full capture identity, gesture routing and physical checks remain open. |
| B11 | Gesture fallback verified locally | [00e6c83a4](https://github.com/gabew100/GR2port-android/commit/00e6c83a4287d02cfd85e721bf711ba219dee1b9): new Robolectric regression failed before the change and passed after it. District, World, and Quick Menu reject unintended directional input; ordinary pause-map navigation still works in the fixture. 27 logic checks, 31 presentation tests, 2 trace-query tests, Java compilation, D8 and aapt2 passed. | Test the actual native pause-map takeover and interrupted gestures on Thor; no device claims yet. |
| B12 | Partial | `46b2378b8`: malformed, absent and ambiguous empty native payloads preserve recorded progress and disable live actions. Robolectric covers failure, valid empty lists and recovery. | Authoritative save/session identity, partial-snapshot signaling and localized JNI encoding. |
| B01 / B09 | Partial | `85cb6ae44`: dedicated map frames carry native page/view generations and boot-clock production time. Native and Android reject stale frames, including a round trip and a rebuild with unchanged mode bits. 27 logic checks, 33 Robolectric tests, 2 trace-query tests, Java/D8/aapt2, and Android ARM64 and Windows syntax checks for affected units passed. | Projection revision, distinct ordinary pause-map ownership, full hosted links and device reproduction. |
| H06 | Partial | `b05696395`: Android CI now runs all three synthetic suites. The Maven/Robolectric wrapper passed offline using the pinned versions. | Confirm cold dependency resolution and ARM64/APK checks in hosted CI. |
| B02 | Partial | `095772cd0`: a tap uses the marker projection shown at finger-down. Native revalidates that marker before changing the waypoint and does not retarget a stale or disappeared marker. Robolectric verifies tap binding across two draws; a native helper harness passed ten timing and marker cases. | Verify a crowded moving district and guest waypoint mutation on Thor. |
| B07 | Partial | `095772cd0`: Hide/Show Viewfinder now waits for a native result, expires across suspend, and retires on tab exit or presentation stop. Two Robolectric cases cover acknowledgement and late-result retirement. | Activity pause-before-stop; authoritative Camera open/close, Picture Roll, and PNG save results; physical controls. |
| B09 | Partial | `f95f43398`: separate Camera, pause-map, and Companion-map preview queues, with cancellation on tab exit, view change, timeout or disconnect. Four C++ queue tests cover owner isolation, cancellation, supersession, and fairness alongside deliberate saves. | Positively tag ordinary pause-map pixels at production; validate screenshot and preview collisions on Thor. |
| B01 / B09 | Partial | Ordinary pause-map previews now require a real, foreground game-picture write and preserve its source time through Java. Readback latency cannot make expired pixels interactive. Nine native preview/capture checks, 370 Robolectric cases, and Android ARM64 syntax checks passed; the new source gate test failed on the prior queue. | Verify the actual pause-map on Thor. The source time does not prove the exact guest pause-map draw or change the dedicated-map trace metric. |
| B01 / B09 | Partial | A freshly requested ordinary pause-map preview waits for a stamped picture produced strictly after the request. The native regression rejects buffered and same-tick packets, verifies retries still complete, and exercises Camera, dedicated map, and saves independently. All 10 native queue checks and Android ARM64 syntax passed. | Still not positive identification of the guest pause-map draw. Verify picture cadence and input takeover in the physical QA fixture. |
| H06 / H07 | Exact build verified offline | At `1dfd458c2`, [Companion preflight](https://github.com/gabew100/GR2port-android/actions/runs/47641797991), [Android ARM64](https://github.com/gabew100/GR2port-android/actions/runs/47641797978), and [desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47641798071) passed. The [QA APK](https://github.com/gabew100/GR2port-android/actions/runs/47641797978/artifacts/15985301527) matched SHA-256 `c3fff2509d9192383495d77334429c303bc7741534801cd21bcee2208f2569d4`; Android SDK checks verified the isolated app ID, ARM64 ABI, 16 KiB alignment and v3 signature. Its signing certificate differs from the prepared Thor build, whose exact original APK was independently reverified. | Latest fixes have not run on Thor. Keep the prepared QA install and its fixture; record its older commit in hardware results. |
| B07 / E04 | Partial | A Companion PNG request claims only a freshly written game picture produced after the request in the same foreground session. Native checks reject buffered, same-clock-tick, wrong-session and superseded-request pictures. Ten native queue/receipt checks and Android ARM64 syntax passed. | Verify the PNG and guest Picture Roll separately on Thor. This does not verify the exact guest Camera mode or change ordinary screenshots. |
| B07 / C02 | Partial | A queued Camera toggle or Picture Roll press now rechecks its Camera-tab session under the lock that commits the down edge. Leaving and reopening Camera cannot replay an old press, while a committed press still releases normally. Eleven native ownership checks and Android ARM64 JNI syntax passed. | Verify tab switches, Picture Roll and simultaneous physical inputs on Thor. |
| H06 | Hosted checks passed | At e26748a86, [Companion preflight](https://github.com/gabew100/GR2port-android/actions/runs/47652853396), [Android ARM64](https://github.com/gabew100/GR2port-android/actions/runs/47652853422), and [desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47652853470) passed. | No on-device result. |
| G06 | Partial | When neither previews nor saves are queued, Android render capture skips target inspection, source freshness checks and queue locks. Lock-free pending hints do not replace locked ownership validation or retire in-flight and ready results. Twelve native checks and Android ARM64 syntax passed. | Measure idle CPU cost and game frame pacing on Thor; no observed performance gain is claimed. |
| H06 | Hosted checks passed | At aba6ea495, [Companion preflight](https://github.com/gabew100/GR2port-android/actions/runs/47664792423), [Android ARM64](https://github.com/gabew100/GR2port-android/actions/runs/47664792507), and [desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47664792419) passed. | No on-device result. |
| B14 / G06 | Partial | With no fresh picture and no Android receipt poll, the render path now expires queued PNG requests instead of continuing capture planning. A missing picture cannot start a save; claimed writes retain their prior receipt rules. Thirteen native checks and an Android ARM64 syntax check passed. | Verify a stalled Camera feed on Thor. |
| H06 | Hosted checks passed | At ce95decbf, [Companion preflight](https://github.com/gabew100/GR2port-android/actions/runs/47671028430), [Android ARM64](https://github.com/gabew100/GR2port-android/actions/runs/47671028439), and [desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47671028422) passed. | No on-device result. |
| H06 / H07 | Offline update guard verified | Eight host cases and the 11 existing device-probe tests passed. The SDK verifier accepted the original a48dbd121 APK against itself and rejected the [ce95decbf candidate](https://github.com/gabew100/GR2port-android/actions/runs/47671028439/artifacts/15997986804) (manifest SHA-256 6806c3b7e52a5cd6364b493254cbda06d464f2841525b874914b3024221ea207) because the certificates differ. | Keep the isolated installation unchanged; no device was accessed or tested. |
| H06 | Hosted checks passed | At f9d56d53f, [Companion preflight](https://github.com/gabew100/GR2port-android/actions/runs/47676649307), [Android ARM64](https://github.com/gabew100/GR2port-android/actions/runs/47676649300), and [desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47676649364) passed. | No on-device result. |
| B07 / C02 | Partial | The native Hide/Show Viewfinder callback commits only under its original Camera-tab and foreground leases, including a native pause before Java disarms the tab. `CompanionPreviewQueueTest.cpp` (14 checks), `CompanionControlReadinessTest.cpp`, and Android NDK r30 ARM64 `-fsyntax-only android/app/companion_jni.cpp` passed. | Verify background/resume and viewfinder handoff with live Camera on the isolated Thor package. No ADB device was available. |
| H06 | Hosted checks passed | At bd0585cff, [Companion preflight](https://github.com/gabew100/GR2port-android/actions/runs/47658066020), [Android ARM64](https://github.com/gabew100/GR2port-android/actions/runs/47658065866), and [desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47658065919) passed. | No on-device result. |
| B13 | Verified locally | `f95f43398`: exact native waypoint IDs; story aliases normalize only in journal fields. `eps` stays distinct, with `ep` used only for a title fallback. 43 new pure checks. | Verify aliases with supported save fixtures as part of device QA. |
| B07 / C02 | Partial | `f95f43398`: Activity pause disarms viewfinder commands before Presentation stop, and resume re-arms only the active Camera tab. | Other Camera commands, system lifecycle and physical inputs. |
| H06 | Hosted preflight passed | [Android run](https://github.com/gabew100/GR2port-android/actions/runs/47584065456) passed both Companion test steps including cold dependency resolution. Latest patch adds the native queue test. [Desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47584065476) passed Linux, but its repository-wide formatter flags pre-existing files and a few touched blocks. | Confirm full ARM64/APK and Windows CI; fix touched style blocks without formatting unrelated code. |
| B04 | Partial | `a8a573a09`: Set/Clear reports the observed guest selection and a revision shared with journal observations. Android updates existing buttons before re-enabling them; old journal samples cannot roll back a newer outcome. Extended Robolectric coverage includes rapid reversal, late journal data, newer external changes, and acknowledgements while off-tab. 70 logic, 38 Robolectric, 2 SQL tests, Android/D8/aapt2, and Android/Windows native syntax checks passed. | Verify actual HUD acknowledgement on Thor, and test a failed guest read. B05 active-mission Clear and B06 command cancellation remain open. |
| A03 / H07 | Test matrix prepared | [Companion QA](companion-qa.md) has six mapped fixture scenarios and the evidence to collect. No device or save was used. | Run the scenarios in an isolated install with copied v1.11 saves. |
| A03 / H07 | Fixture installed | The isolated QA APK from a48dbd121 received a device-local copy of the installed game. File lists and sizes plus both title metadata checksums matched. The QA launcher recognized v1.11 and a fresh save export imported 12 slots into the private QA sandbox without replacing existing slots. | Verify the intended scenes in gameplay; the Thor is not currently attached to ADB. |
| A03 / H07 | Host prerequisite | The read-only QA preflight optionally checks for matching title folders and save metadata in QA storage after verifying the APK. Seven synthetic preflight cases cover success, missing slots, invalid title IDs and sandbox redirects. | Run the new fixture probe on the connected Thor; it does not verify guest load or physical acceptance. |
| A03 / H07 | Host shell verified | `python -B android/tests/test_companion_qa_preflight.py` passed all 11 tests in offline POSIX. Four cases execute the actual probe against disposable files: both installation layouts, incomplete import precedence, redirected metadata and slot symlinks. The dangling slot regression failed before the fix. | Not an Android or guest check; run the read-only probe on the isolated Thor when available. |
| H06 | Hosted checks passed | At e2586af30, [Companion preflight](https://github.com/gabew100/GR2port-android/actions/runs/47616224095), [Android ARM64](https://github.com/gabew100/GR2port-android/actions/runs/47616224097) and [desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47616224130) passed. | No on-device result. |
| H06 / H07 | New APK verified offline | For b337f3403, [Companion preflight](https://github.com/gabew100/GR2port-android/actions/runs/47606238467), [Android packaging](https://github.com/gabew100/GR2port-android/actions/runs/47606238447), and [desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47606238404) passed. The downloaded QA APK matched its SHA-256 manifest. SDK checks confirmed v3 signing, 16 KiB alignment, QA ID, and ARM64; the signer differs from the installed a48dbd121 build. | Do not replace or uninstall the prepared QA app to use the newer CI APK. Start hardware checks with the installed build and document its source SHA. |
| H06 | Hosted checks passed | At 09c9a253d, [Companion preflight](https://github.com/gabew100/GR2port-android/actions/runs/47621343991), [Android ARM64](https://github.com/gabew100/GR2port-android/actions/runs/47621343960) and [desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47621343907) passed. | No on-device result. |
| H06 | Hosted checks passed | At de6cf8302, [Companion preflight](https://github.com/gabew100/GR2port-android/actions/runs/47625987650), [Android ARM64](https://github.com/gabew100/GR2port-android/actions/runs/47625987657) and [desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47625987699) passed. | No on-device result. |
| B12 / C06 | Partial | A host pause retires in-flight Android journal and metrics callbacks, keeps recorded progress, and waits for a new JNI read after resume. Robolectric reproduces delivery during pause and after a rapid resume, and verifies Mission details stays inactive before the new read. All 368 presentation tests and 207 logic checks passed offline. | Verify on Thor. This Java change alone does not identify a save slot. |
| H06 | Hosted checks passed | At 05f4d5fed, [Companion preflight](https://github.com/gabew100/GR2port-android/actions/runs/47631284473), [Android ARM64](https://github.com/gabew100/GR2port-android/actions/runs/47631284478) and [desktop CI](https://github.com/gabew100/GR2port-android/actions/runs/47631284485) passed. | No on-device result. |
| B12 / C06 | Partial | Native cache records the foreground session of its producer. Resume or display recreation cannot make pre-boundary journal data live or resurrect old metrics, even if they are within their normal time window. Native readiness, title and mailbox tests plus an Android ARM64 NDK r30 syntax check passed. | Verify with actual pause/resume on Thor; this still does not detect an in-session save-slot change. |
| C01 | Partial | `4619152a7`: inspect supported panel modes, refuse ambiguous automatic matches, and retain the successfully selected display through sleep and mode changes instead of switching to a different matching display. Four new resolution checks and Android compilation passed. | Verify actual Thor and HDMI/casting behavior; a different ID on re-enumeration needs explicit recovery. Reliable built-in identification and external display selection remain open. |
| B03 | Partial | `90f056b75`: objective command gets an independent request/result. Android waits for the game to process the Quick Menu action and produce a fresh District frame; failure, interruption and timeouts are visible. | No verified guest flag proves exactly where the map centered. Verify on Thor; this is not a waypoint change. |
| B05 | Partial | `90f056b75`: active mission keeps Clear only when its exact mission ID is still tracked. It updates in place after guest confirmation; duplicate localized titles do not alias. | Reproduce track → start → clear in actual gameplay. |
| B06 | Partial | `90f056b75`: cancel or expire before the setter is claimed; after that, return the actual guest result. Native mailbox tests verify cancellation, expiry, replacement and late outcomes. | Inject delays in the live guest path and exercise lower-screen teardown. |
| B06 | Partial | Host pause atomically stops accepting mission waypoint commands and retires pending, unclaimed commands. An already claimed setter still returns the real result. Offline C++ mailbox, journal-scope and control-readiness tests plus an Android ARM64 NDK r30 syntax check passed. | Verify pause during actual gesture and setter resolution on Thor. |
| B14 | Partial | `90f056b75`: Camera confirms the PNG only after writing, closing and reopening the final file. Repeat requests and tab navigation are handled separately from previews. C++ fixture covers receipts and filesystem errors. | Open an actual saved PNG on Thor; gallery, sharing and guest Picture Roll are separate. |
| H06 | Build scheduling adjusted | `90f056b75`: Companion push CI lets the running build finish and coalesces queued pushes. Android CI includes native cancellation, preview and capture receipt fixtures. | Verify the latest hosted APK and desktop completion. Other target branches and release behavior are unchanged. |
| C08 | Partial | `21d6e7926`: mission, district and talisman labels use the selected console language. Native fixture covers regional fallback, missing and malformed tables, and UTF-8; NDK r30 syntax check passed. | Companion controls and messages still need translations. Verify actual localized assets and fonts on Thor. |
| A03 / H07 | Isolated packaging prepared | Android packager has a QA-only application ID; production manifest remains unchanged. Four host tests passed and SDK 36 aapt2 confirmed the expected ID, label and launcher. Companion push builds target that isolated APK. | Confirm the hosted APK and run the physical fixtures using copied saves; QA-only staging has four mocked tests; the benchmark still targets production. |
| B08 | Partial | Opening the Camera requires a fresh, observed active-player control tick, with the pause menu closed. Backgrounding and teardown retire queued SDL input; the already-open Camera can still be put away without a player tick. Host tests cover lease age, actor changes and late observations; the view checks keep capture eligibility separate. | Verify actual title/loading/cutscene transitions on Thor and add independent renderable-picture and camera eligibility observations. |
| C09 | Partial | `af591e77b`: fixed a 38 dp map target under overlapping cutout and system bar insets. Actual map/navigation bounds remain inside the safe rectangle with 48 dp map targets in new 320×360 dp API 33/35 tests. All 47 presentation tests passed. | Verify on Thor and extend text-expansion and non-Map checks. |
| H06 | Hosted dependency retry | [Android build #97](https://github.com/gabew100/GR2port-android/actions/runs/47585318137) was rate limited by Maven Central before Robolectric ran. Hosted preflight now uses the Maven Central mirror and a cache keyed to pinned inputs. Checksums and workflow syntax verified; test gates remain enabled. | Verify cold hosted preflight and the exact-tip APK. |
| B10 | Partial | Quick Menu touches and view buttons share a single native command token. The actual guest edge, resulting view generation and captured frame determine when input resumes. Regression checks cover duplicate touches, tap then drag, missing and same-view replies, and objective return from World. | Confirm native row effects and physical controller interactions on Thor; no-switch rows are not reported as successful transitions. |
| E02 | Partial | `1071a2ad5`: confirmed port PNGs get a bounded eight-photo session filmstrip and in-place review. Real API 33/35 PNG tests cover private path validation, exact saved pixels, stale callbacks, and missing originals. | Verify touch behavior and saved PNGs on Thor. A persistent gallery and export are separate. |
| F07 | Partial | Gear browses the validated slot inventory in 16-item pages with shape and skill filters. It preserves equipment uncertainty, revalidates detail when a slot changes, and leaves existing Talismans and Power Up intact. Offline model and view tests include 999 slots, malformed/empty data and tab changes. | Verify a large real inventory on Thor. No equip commands were added. |
| G02 | Partial | Dedicated map previews use their actual measured view and crop to size copies that already need a blit. Original map geometry and crop are preserved. Other captures and small direct-copy maps are unchanged; obsolete resize requests cannot publish. | Measure copy bytes, GPU cost, sharpness and main-screen frame pacing on Thor. No FPS claim. |
| C02 | Partial | Companion recreation restores the tab, mission filter, Gear section, socket/category, Clean Map and viewfinder guide. The seven saved keys do not restore guest actions, IDs, captures, map holds or smoother preview settings. Seventeen focused Android cases passed. | Verify real hotplug and sleep; save-specific state and cross-recreation list scroll remain open. |
| F08 | Partial | Compare two observed Gear items. Local UI/host tests cover common, gained/lost and duplicate skills, known/unknown shape, and invalidated pins after replacement or a disconnect. No inventory writes. | Verify with real items on Thor; the guest does not yet expose unique instance IDs for visually identical replacements. |
| G04 | Partial | Artwork and game text have their own worker. Gear keeps decoded icons and makes at most three reads 30 seconds apart, requesting only missing slots while visible and discarding obsolete callbacks. Ten Android asset scheduling cases passed. | Measure real decode/polling costs on Thor; no cross-session language/version cache is introduced. |
| B08 | Partial | Camera preview and deliberate screenshots require an actual game-picture write. A rendered frame has a source time and foreground session before submission; stalled or reused frames cannot become fresh at JNI. Failed command recording and submit discard readbacks. Host fixtures and 98 local presentation tests passed. | Verify title/loading, pause, camera modes, and real captures on Thor; dedicated camera eligibility and journal context still need independent evidence. |
| C07 | Partial | The launcher has a Companion entry before and after import. It reuses the Graphics setting and explains the existing four-finger shortcut. Twelve launcher cases passed locally on API 33 and 35 and are included in CI. | Verify the gesture with the overlay and touch modes on hardware; an optional controller binding is still open. |
| E05 | Partial | Optional thirds, square and cinematic guides overlay only the live Camera view and default to Off. Native-canvas API 33/35 tests confirm that guide pixels do not touch originals or saved review, and follow the letterboxed preview. | Verify Thor control layout and real saved captures. No level is shown without a verified orientation source. |
| G06 | Partial | Lower display stops repeated polling and map demand on backgrounding, releases its keep-awake flag, retires transient preview input, and resumes on fresh frames. Saved-photo review and intentional screenshot receipt remain separate. Lifecycle fixtures and the existing presentation tests passed. | Measure actual suspended/idle renderer load and power on Thor; verify physical holds and wake transitions. |
| F10 | Partial | Gear can mark the next level for each live, verified category below its current cap. Plans are read-only and expire with stale or changed levels. Eight API 33/35 cases passed. | The source does not yet establish upgrade costs or affordability; verify actual values and plans on a copied save. |
| D01 / C05 | Partial | The District Markers inspector opens without setting anything, reports missing or incomplete data, and offers explicit waypoint actions only for exact visible candidates. Accessible controls use distinct names. Synthetic cold, stale, crop, 320 dp and large-text checks passed. | Verify Thor TalkBack focus and rendered targets. Native categories and semantic marker names remain unavailable. |
| B12 | Partial | The known v1.11 title boundary invalidates native and Java journal/metric data and guards late callbacks with a process-local generation. Already claimed game work is not reported as undone. Synthetic and host fixtures passed, including the old-journal gems display. | A title transition is not a save ID or load completion proof. In-session slot changes, partial per-section data and live save fixtures remain open. |
| D05 | Math fixture passed | Tests cover an immutable District pinch anchor, screen-Y sign, independent clamping, centroid drift, and a return without accumulated error. Existing live gestures are unchanged. | Bind anchors to the displayed source and actual accepted zoom; World map and Thor gesture acceptance remain open. |
| C04 | Ownership fixture passed | An off-by-default per-device model tracks paired key edges, resets on disconnect, and preserves releases from presses already sent to gameplay. All 88 host cases passed. | Android routing, focus affordance, D-pad hat-axis handling and hardware tests are not connected. |
| F06 | Partial | Optional Missions objective history keeps five distinct live steps for the current mission. Missing or changed mission, title transition and opt-out clear the buffer. Ten API 33/35 tests passed; no subtitle guessing or persistence. | Verify repeated objectives, cutscenes and replay on Thor. The HUD string and mission ID are sampled separately; exact attribution across replay or a mission transition needs a game-side revision or reset signal. |
| E06 | Partial | Camera defaults to one preview per second. With a verified open camera, opt-in framing can request up to four per second, but backs off on late or slow frames. Background, saved review and hidden tabs stop demand. Source age is shown; 69 focused and regression cases passed locally. | Compare real game frame pacing and temperature on Thor before increasing defaults. |
| D09 | Partial | Optional clean map collapses gauges/info without hiding active waypoint Clear, Markers, or navigation. One tap restores the layout. Sixty focused/regression tests passed locally, including 320 dp and 200% text. | Verify physical lower-screen thumb reach and TalkBack on Thor. |
| F11 | Partial | Gear shows only live, typed episode/side counters and inventory count when the native inventory was fully read. Missing data is not zero, and the card clears on disconnect or title. Fourteen focused and regression tests passed. | Trophy ownership is not verified, so no trophy or overall completion totals are shown. Compare real saves on Thor. |
| B12 | Partial | Incomplete state, lock or completion reads omit the ready mission list rather than assert it is empty. Android does not enable a new waypoint without verified ready evidence; a separately observed tracked waypoint remains clearable. Host and 145 combined Android cases passed. | Validate live tables at early/late checkpoints and measure guest sampling cost. |
| A03 / H06 | First isolated artifact verified | The [older QA checkpoint](https://github.com/gabew100/GR2port-android/actions/runs/47586692237/artifacts/15961678631) completed ARM64, APK packaging and upload. Local checks confirmed the separate QA package ID, v3 signing and SHA-256 `1dac7ac3e8387041a14b3df7640d161d4eedc5b627d4251c4a74c027f2a7e3a7`. | Newer exact-tip APK is separate. No ADB connection or physical acceptance verified. |
| D05 | Native prerequisite | Opt-in metadata can copy the displayed District frame's pan, true zoom, scale, caps and session; a tested gesture handoff rejects old and canceled work. Capture is disabled unless a future gesture consumer opts in. Existing live input remains unchanged. | Pair a consumed native update with actual post-update zoom and retire pre-correction previews. Verify whether tile and marker corrections land on the same frame in motion and at the caps on Thor; do not infer zoom from the requested gesture. |
| F03 | Partial | The replay badge is shown only when a live replay ID matches the exact active mission. The UI no longer labels another mission's card or an old recorded sample as a current replay. | Completed/replay archive needs independent guest proof; current-state and stage-clear counts are not replay eligibility. |
| F02 / B04 | Partial | Mission waypoint setting now rechecks the exact live HUD registry ID before using a cached key. Live fallback requires a unique eligible key and cannot replace a waypoint with a different mission whose key was reused. Host and Android ARM64 checks passed. | District labels and comparable-distance sorting need their own source evidence; verify resets/transitions with copied saves. |
| G05 | Instrumentation prepared | QA-only guest sections cover metrics, markers, objective and journal sampling. Separate wall and sampler-thread CPU timings account for scheduler coverage; offline SQL and native checks passed. The normal build has no trace calls. | Collect actual matched Thor traces; no frame-rate, power, or overhead improvement is claimed. |
| B07 | Partial | Camera opening/closing stays pending until the game shows the requested state, or times out. Foreground, tab and session changes retire old feedback. Picture Roll says requested, not opened. Twenty-two local Camera and lifecycle tests passed. | Simultaneous physical input and authoritative Picture Roll-open evidence still require Thor validation. |
| F05 | Partial | Optional touch-only search filters live observed mission IDs and their exact localized titles without revealing undiscovered titles or taking gameplay keyboard focus. Twelve API 33/35 tests passed. | District search and a verified completed/replay archive are not exposed. Confirm lower-screen browsing and focus on Thor. |
| C06 | Partial | Map and Camera distinguish actual host pause from waiting, interruption or deadline expiry. Missions and Gear do not turn unreadable data into an empty list or zero level. Camera status does not change preview cadence or saved review. Focused Android checks, including 134 Camera/regression cases, passed. | Verify TalkBack and actual game transitions on Thor. |
| D04 | Partial | `e316a7bf5`: Clear references the exact displayed District frame. A live target change, including a clear/reselection of the same marker, retires the old request. The Android binding regression and 23 native no-mutation cases passed; optimized Android ARM64 source compiled. | Test the real HUD on Thor; named marker selection remains separate. |
| F09 | Partial | Gear can bookmark one live inventory item per verified shape in a named session plan. Explicit replacements update only that plan, never the game's equipped items. Missing data, stale controls and title transitions cannot carry plans forward. All 32 local Gear cases passed. | Verify the slots and workflows on Thor. The game does not expose a unique ID for identical replacements or a durable save ID. |
| D02 | Partial | The isolated QA app offers an opt-in Hold mode on District. A fresh frame actually shown on screen and a real clamped pan are required; Center and source/lifecycle changes retire the hold. Auto keeps the five-second behavior. Ninety-two focused Android cases and native policy checks passed. | Verify the guest draw retains the pan and exercises Center, Quick Menu, district transitions and touch reach on Thor. No hold is persisted or exposed in the normal app. |
| C08 | Partial | Tab names, headings and TalkBack labels follow the running game's language in Spanish, French, Brazilian Portuguese, German, Italian and Japanese, with English fallback. Ten focused API 33/35 cases passed, including large text and display recreation. | Translate remaining controls, statuses and messages; verify actual fonts and TalkBack on Thor. |
| G01 | Partial | Per-process Map trace reports accepted Java preview publications and p50/p95/p99 spacing. An exact nested child measures dedicated-frame age from the native post-draw stamp to Java acceptance; unstamped and stale views yield no age. Six host and eight Android focused tests passed, including real Perfetto import. | Request/input latency, hardware scanout, main-screen FPS and thermal data require separate measurement. |
| F01 | Partial | Missions keeps the active objective separate from the confirmed tracked waypoint. Map → Mission details reveals the exact live row without changing filters, controller focus or guest state. Twelve focused API 33/35 cases passed. | Verify an externally changed waypoint and large lower-screen mission lists on Thor. |
| F01 | Partial | Map distinguishes an empty ready list or unrecognized active mission from a confirmed empty active-mission field. The host regression covers successive partial, malformed, and confirmed-empty observations. | Verify actual partial journal updates on Thor. |
| E07 | Source gate | A saved PNG receipt confirms the original capture but carries no verified location from its render packet. No bookmark is inferred from a later area sample or a shortened display label. | Prove exact capture-time area identity and a stable map projection before placing a map pin. |
| E03 | Partial | Saved gallery indexes 64 acknowledged port PNGs and up to 32 explicit favorites, with eight per page. Favorites survive recent rollover. The isolated QA build can save an unchanged confirmed PNG to a destination the player picks. Seventy-four focused Android cases and 12 launcher checks passed. | Verify the picker appears on Thor's game display, controller input is fenced, and the exported file matches. Normal app export and deletion remain unavailable. |
| C09 | Partial | Eight synthetic Android 13/15 cases validate scroll reachability and touch targets in Missions, Gear and Camera at 320 × 360, 480 × 420 with 150% and 200% text, and 800 × 480. Long labels and inventory paging remain usable in these layouts. | Verify hardware insets, touch and TalkBack on Thor and supported external displays. |
| D01 | Partial | Direct taps and explicit Marker N waypoint controls reject stale, off-crop, incomplete or ambiguous targets before mutation. The inspector binds its original exact observation to the current displayed frame and confirms the HUD only after the guest readback. Fourteen focused Android and native fixtures passed. | Verify overlapping markers, actual HUD feedback and TalkBack on Thor. Semantic names and categories are not yet verified; an unobserved same-address/same-pair replacement remains indistinguishable. |
| C01 | Partial | Android prefers one positively reported built-in secondary display, rejects known external sinks, and does not switch when the pinned display sleeps. After removal, only a uniquely identified built-in can rebind. Forty-five pure routing cases and SDK app compilation passed. | Verify Thor's advertised metadata. If unavailable, a unique known-size display is only a cold-start Thor heuristic, not hardware identity. No external display picker yet. |
| C03 | Partial | Live Missions refreshes retain the visible exact row and pixel offset. A pressed row defers replacement and retires stale actions. Twenty-four Android cases passed jointly with the Map details reveal. | Verify real touch and TalkBack focus preservation on Thor; rebuilt elements do not promise retained focus. |
| E01 | Partial | An opt-in expanded viewfinder reuses the same fitted live image and preview budget, with pinned Return and shutter. Twenty-two Android layout, cadence and capture tests passed. | Verify with an actual Thor picture, TalkBack and the original file. The expansion adds no default reads and does not change PNG rendering. |
| D08 | Host prerequisite | Short-lived trail geometry and source-epoch retirement pass synthetic host cases, including width-based crop and reprojection against a new trusted anchor. No trail is rendered in the app. | Verify the native player anchor under pan/zoom and travel. A distance threshold cannot prove a same-area teleport, nor does this prove flight state. |
| F04 | Open | Current journal data identifies available or tracked challenges, not verified personal results. Online leaderboard fields cannot supply an exact local challenge record. | Establish exact identity, units, medal and best-versus-latest semantics using timed and scored v1.11 challenges. |
| E04 | Open | Port PNGs capture the composed game picture. The guest Picture Roll has a separate in-game JPEG path and is not a source for port screenshots. No separate clean PNG mode is exposed. | Verify viewfinder, HUD, subtitle and letterbox behavior with fixed-state real captures; do not infer omission from the Hide button alone. |
| H06 | Partial | Companion-only preflight is separate from APK packaging. Its [hosted retry](https://github.com/gabew100/GR2port-android/actions/runs/47593845384) passed native, Python, real Java 11 compile and Android UI checks after replacing a flaky export test barrier. | The preflight does not build, publish or sign an APK; exact ARM64 packaging and hardware acceptance remain separate. |
| H06 | Host prerequisite | A QA-only FFmpeg cache helper validates a thin set of headers and six ARM64 libraries with exact input fingerprints. Synthetic checks and a byte-matched round trip of an existing local prefix passed. It is not used by APK or release builds. | Verify a fresh build from the exact pinned sources and a reproduced game link before enabling any CI cache. The manifest detects corruption, not an untrusted producer. |

Latest full local Android verification at `13156c5eb`: 74 pure UI, 88 input ownership and 45 display routing checks, 366 Robolectric Companion checks and
12 launcher cases passed locally, along with native ownership, preview sizing,
journal scope and marker snapshot fixtures. Android Java/D8/aapt2 compilation,
Android ARM64 NDK r30 and affected desktop source checks passed. Full hosted
APK, runtime and physical Thor results remain separate.

Hosted Android, desktop, and Companion preflight passed for the build source `a48dbd121`. The [isolated APK](https://github.com/gabew100/GR2port-android/actions/runs/47595067774/artifacts/15966081111) matched the same artifact's checksum; offline SDK checks verified the v3 signature, alignment, QA application ID and ARM64 ABI. Installed over wireless ADB on AYN Thor (Android 13). The post-install `verify_companion_qa.py` check confirmed the exact artifact SHA-256 (`06b0e7b6cefbfb01add1ce51a755704797085192e8b3c7ae0cc6cd929b7aad10`) and the separate debuggable app sandbox. The regular package remained installed at the same path and no saves were accessed. This verifies installation only. The separate fixture-copy row records the game and save setup; physical gameplay is still open.

Next: run the isolated APK on Thor, handle per-section journal availability, and
continue verified marker actions, controls, and camera workflow.

## Checklist index

### Baseline and process

- [x] A01: Establish the base
- [ ] A02: Establish the baseline
- [ ] A03: Set up repeatable scenes
- [ ] A04: Organize incremental changes
- [ ] A05: Track completion here

### Correctness

- [ ] B01: Give map frames a native identity
- [ ] B02: Bind a map tap to what the player saw
- [ ] B03: Confirm the entire objective command
- [ ] B04: Confirm mission waypoint identity immediately
- [ ] B05: Keep Clear available when a tracked mission starts
- [ ] B06: Order cancellation and waypoint application
- [ ] B07: Put Camera actions on an acknowledged path
- [ ] B08: Use real game readiness
- [ ] B09: Give every capture its own owner
- [ ] B10: Make native Quick Menu touches and buttons share transition handling
- [ ] B11: Route gestures by view capability
- [ ] B12: Handle a bad journal sample
- [ ] B13: Align mission identifiers
- [ ] B14: Confirm screenshot writes

### Lifecycle and accessibility

- [ ] C01: Select the correct display
- [ ] C02: Keep useful view state through recreation
- [ ] C03: Preserve mission row focus and layout
- [ ] C04: Design controller and keyboard focus explicitly
- [ ] C05: Expose real map actions to TalkBack
- [ ] C06: Differentiate waiting, paused, and failed
- [ ] C07: Make the toggle discoverable
- [ ] C08: Localize the companion
- [ ] C09: Fit the lower screen and keep controls reachable

### Map

- [ ] D01: Marker inspector
- [ ] D02: Follow Kat and Browse
- [ ] D03: Marker legend and filters
- [ ] D04: Readable persistent waypoint. Clear now binds to the District frame actually on screen and cannot erase a replacement waypoint; exact marker naming/selection and Thor verification remain open.
- [ ] D05: Finger-anchored zoom
- [ ] D06: Direct World district selection
- [ ] D07: Favourite places
- [ ] D08: Optional flight trail
- [ ] D09: Clean map mode

### Camera

- [ ] E01: Give Camera the whole viewfinder it can use
- [ ] E02: Add immediate review and a filmstrip
- [ ] E03: Add a persistent gallery
- [ ] E04: Offer truthful capture modes
- [ ] E05: Optional composition guides
- [ ] E06: Match preview update rate to use
- [ ] E07: Photo location bookmarks

### Missions and Gear

- [ ] F01: Make the active objective and tracked waypoint distinct
- [ ] F02: Group missions by district and show tracking eligibility
- [ ] F03: Build a spoiler-aware mission journal
- [ ] F04: Add challenge records
- [ ] F05: Add search in the full journal
- [ ] F06: Add optional objective history
- [ ] F07: Build the talisman inventory
- [ ] F08: Add talisman comparison
- [ ] F09: Add loadout planning
- [ ] F10: Add upgrade planning
- [ ] F11: Add collection progress

### Performance

- [ ] G01: Measure the full path on Thor
- [ ] G02: Size previews to what the surface can show
- [ ] G03: Reduce measured copy and allocation churn
- [ ] G04: Separate live data from asset loading
- [ ] G05: Profile guest-side sampling
- [ ] G06: Make hidden, paused, and idle states cheap
- [ ] G07: Untangle the presentation incrementally

### Acceptance

- [ ] H01: Reliability change group
- [ ] H02: Thor experience change group
- [ ] H03: Map feature change group
- [ ] H04: Camera feature change group
- [ ] H05: Journal and Gear change group
- [ ] H06: Wire preflight checks into Android CI
- [ ] H07: Complete physical-device acceptance
- [ ] H08: Refresh docs and captures

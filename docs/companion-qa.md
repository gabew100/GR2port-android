<!--
SPDX-FileCopyrightText: 2026 GR2port Android contributors
SPDX-License-Identifier: GPL-2.0-or-later
-->

# Companion regression checks

See the [Companion preview guide](companion-preview-guide.md) for the current controls and scope.

Run `android/tests/run-companion-ui-tests.sh` with JDK 11 or newer for the logic checks. To exercise the Android views without a device, set `ANDROID_JAR` to an Android SDK platform jar and `ROBOLECTRIC_CLASSPATH` to the Robolectric 4.14.1 and JUnit 4 dependencies (including the AndroidX test classes). Run `android/tests/run-companion-presentation-tests.sh` with JDK 17 or newer. Use Robolectric's normal dependency resolution for its Android SDK simulations, or point it at a local cache via `JAVA_TOOL_OPTIONS`.

The presentation suite checks the World map at 320 × 360 dp with an active waypoint: all five map controls must be visible, at least 48 dp tall, and inside the map without overlapping.
It also checks 150% and 200% text at 480 × 420 dp with a live objective. Tabs and map controls remain usable; on the most constrained layout the gauges move off the map but remain available on the other tabs.
The presentation suite simulates a live-data disconnect and reconnect. Recorded progress stays visible, pending map actions are dropped, and mission actions remain unavailable until a fresh sample arrives.
Camera regression checks cover busy controls, expired previews, and reconnecting without showing a previous screenshot request or frame.
The map gesture test verifies that losing a fresh map frame cancels the pinch detector, and that remaining touches from the canceled gesture cannot zoom after a new frame arrives.
An interrupted gesture also clears pan motion waiting in the native queue. A normal drag release still allows its final movement to be applied.
The Clear tests verify that the command binds to the displayed District frame and declines to erase a different or reselected waypoint, even when the change happens while rendering. On Thor, confirm that Clear removes the matching HUD waypoint during a normal refresh, then change selection before Clear is consumed and verify that the replacement survives.
The synthetic Android accessibility fixtures exercise distinct map-control names, an accessible Set on the exact marker row, and polite status changes. The inspector is unavailable on expired or wrongly stamped imagery. The French marker-inspector fixture distinguishes a disappeared marker, an action awaiting acknowledgment, a failed acknowledgment, and a confirmed waypoint. These fixtures are not a replacement for a real TalkBack run on Thor.
The map capture test verifies that switching views retires an outstanding capture immediately. Its late callback is discarded, and only a new frame for the active view restores controls.
Companion view-switch buttons and Quick Menu taps lock the old view as soon as the request is accepted, then wait for the game to handle it and present a matching native frame. A rejected request or unusable reply requires a new frame; an acknowledged same-view result is not a successful switch. The ordinary pause map still uses its own controller path.
Show objective uses the same switch guard. It can close the quick menu, return from World, and then find the objective only after District has a fresh frame.
Time spent waiting for the Android UI thread counts toward a map frame's freshness; a delayed callback cannot make an expired frame interactive again.
A Camera preview that expires in the Android UI queue is also dropped, without delaying the next capture.
Leaving Map cancels a queued map-only capture without canceling Camera previews or screenshots. An already-submitted GPU copy may finish, but its result will not be presented on another tab.
Idle World view skips a new capture for 80 ms after a fresh frame. District tracking, capturing the first frame of a new view, and visible navigation interactions retain the normal cadence. Measure actual rendering cost on hardware before claiming an FPS improvement.

Physical dual-screen checks on AYN Thor (Android 13), using a test installation and copied save:

1. Start gameplay and check the district map, gauges, and objective on the lower display. Tap a marker and clear its waypoint. Drag and pinch, then switch tabs mid-gesture and return; no movement should persist.
2. Open World and Quick menu, then return to District. Interact immediately after each change: only the currently visible map frame should accept input. Enter and leave the regular pause map; its controller behavior and tutorial must stay intact.
3. Track a different ready mission while one is active. The map should still show the current objective; the selected waypoint remains visible under Missions.
4. Switch to Camera and check the live preview, controls, and screenshot action. Suspend/resume or disconnect the lower screen; the last tab should reopen, and a missing live view should not leave behind an apparently usable old picture.
5. Compare equivalent gameplay with the Companion enabled and disabled before drawing any FPS or battery conclusions.

## Isolated Thor acceptance matrix

Do not use or replace the player's normal installation. Use a separately identified QA build,
its own game/config directories, and a disposable copy of a matching v1.11 save. Before writing
anything, verify the target device, APK application ID, and QA save destination, and make sure
no one is using the device. If isolation or a matching fixture cannot be verified, leave the
row unrun. Never attach APK signing material, game dumps, or saves to the report.

Push builds on `android/companion-iteration` package `gr2port-companion-qa.apk` with a
separate debug app ID (`org.gr2port.android.companionqa`) and launcher label
**GR2port Companion QA**. For a locally linked ARM64 build, use the usual
`android/scripts/package_game.py` inputs plus `--companion-qa` instead of
`--unsigned-release`. Confirm the expected ID before installation with
`aapt2 dump badging gr2port-companion-qa.apk` and verify its checksum against the
same build's artifact. After installing the identified QA package, run
`python android/scripts/verify_companion_qa.py --serial <QA-device> --apk-sha256 <expected-checksum>`
to verify the device model, application identity, debuggable QA sandbox, and
exact installed bytes without opening a screen or changing files. This is an
identity check only; separately verify the device is idle before any test input.
Add `--fixture-title CUSA03694` (or the corresponding supported title ID) to
also check that the QA copy has base/update metadata and at least one save slot
in its private storage. To verify that the installed base and update metadata match known local fixtures, add
`--base-metadata-sha256 <local-base-param.sfo-SHA256>` and
`--patch-metadata-sha256 <local-update-param.sfo-SHA256>`. Either option may be used alone.
Compute each digest from its own local fixture, not the device under test. The probe reports each
requested match and the slot count without exporting metadata or saves. This does not verify
every game file, a playable checkpoint, or gameplay.
Use fresh imports and copies of saves in QA app storage.
To copy an already-extracted local dump, open the QA launcher first to create its
game folder, then run `python android/scripts/stage_game.py --companion-qa
--serial <QA-device> --title-id <CUSAxxxxx> --base <local-base> --update <local-update>`.
The QA option requires a verified QA `run-as` sandbox and refuses shell fallback.
It copies game data only; import a disposable save separately through the QA
launcher's Save Data screen. Do not use `thor_benchmark.py` here; it still targets
production. For repeated local builds into different output directories, pass
`--companion-qa-keystore <existing-directory>/gr2-companion-qa-debug.keystore`.
Keep that dedicated debug key outside Git and reuse the key that signed the installed
local QA APK. The option never creates or replaces the supplied key and does not
make a local build compatible with a CI-signed installation.
CI debug keys may differ between runs. Before updating a prepared QA
install, compare the original and candidate APKs with `apksigner verify --verbose
--print-certs <apk>`, after checking both against their build manifests. Compare
the signer certificate SHA-256, not the APK file SHA-256. If the signers differ
or the original cannot be verified, keep the prepared QA install and do not try
an in-place update. Never uninstall or replace production to resolve a QA
signing mismatch.
To automate that offline check with the SDK Build Tools, run:

```text
python android/scripts/verify_companion_qa_update.py --installed-apk old/gr2port-companion-qa.apk --installed-sha256 <installed-artifact-sha256> --candidate-apk new/gr2port-companion-qa.apk --candidate-sha256 <candidate-artifact-sha256> --aapt2 <aapt2-executable> --apksigner-jar <build-tools/lib/apksigner.jar>
```

Use the known digest of the verified installed build and the candidate digest
from its own CI build. The script checks both files, rejects non-QA packages,
checks for a single verified matching signer, and rejects an older version code.
It does not contact ADB, evaluate device state, back up data, or install anything.

To exercise real SDK signing without a device, set `GR2_QA_SIGNING_SDK` to the
installed Android SDK Build Tools directory and `ANDROID_JAR` to the platform
jar. With JDK tools on PATH, run
`python -B android/tests/test_companion_qa_package.py`. The optional test
creates its own disposable keys and manifest-only APKs. It checks a matching
signer, an unrelated signer, and a version rollback, and never signs game data.

The locations below are fixture suggestions from the port plan and checked-in benchmark routes.
They're not claims that these checks have passed on Thor. Record the verified scene at run time
and choose an equivalent fixture if a marker, activity, or camera mode is unavailable.

| Scene / fixture | Exercise and expected result | Run / evidence |
|---|---|---|
| Title → Episode 4 checkpoint, with a confirmed live objective | Cold start, start gameplay, locate its objective from Missions, return to title, and load again. Title/loading must not leave an actionable stale map or camera. Record the active objective before and after loading. | Not run |
| Auldnoir, with two revealed markers visible together and one identified by name (e.g. Supply Depot) | Move Kat with Follow active; pan or pinch, then tap the intended visible marker. Compare the gameplay HUD to the selected marker; tapping blank space or a now-hidden marker must not replace an existing waypoint. | Not run |
| Auldnoir World/District route | From District, open Quick Menu, go to World, then select a district. Double-tap during the switch, then test ordinary pause-map takeover and return. Confirm original controller navigation, caption/tutorial and subtitles are unaffected. | Not run |
| Auldnoir live District, isolated QA app | Drag in Auto and confirm the expected five-second return. Switch to Hold, drag on a fresh displayed map and confirm it remains held beyond five seconds. Check that Center releases it, and a different district, tab exit, or suspend/resume cannot restore the old hold. On a crowded view, compare the marker inspector's explicit Set with the matching gameplay HUD target. | Not run |
| Bungua after Episode 3, with **Fly Me to the Storm** or another confirmed ready mission | Track the ready mission, immediately clear/retrack, then start it. Check that the HUD agrees, selection is not replayed after a page switch, and Clear stays reachable if the guest preserves it. | Not run |
| Camera-capable free roam and a copied save with equipped talismans and a large inventory | Open/close the viewfinder while holding and releasing a controller input. Capture a companion PNG, reopen it, and compare it with the guest Picture Roll separately. Inspect Gear with large text and ensure camera shutdown does not leave a stale image or held input. | Not run |
| Repeatable gameplay route, e.g. the [Episode 4 benchmark](../android/benchmarks/thor-episode-04.json) | Switch tabs mid-gesture; sleep/wake the lower display; background/resume and test controller hotplug. Repeat the same route with Companion off, idle World, active World, District follow and active Camera. Record both screens and timing/thermal samples for each mode. | Not run |

For each run, record the commit SHA, APK SHA-256, model/Android version, display mode, graphics
profile, fixture identifier (no save contents), exact command or actions, and result with a
trace/log/screenshot reference. Label each result as compile, mocked UI, native integration,
or on-device. For timing samples include the mode, route, run order, sample window length,
starting/ending temperatures, FPS, p95/p99 frame intervals, and companion preview age/delivery
rate where measured. Report missing metrics as not measured, not zero.

## Verify capture targets on Thor

With the in-game camera open in one fixed scene, save a port PNG before and
after hiding the viewfinder. Wait for a fresh preview before the second save.
Compare the original files' dimensions, HUD, subtitle, gesture, filter, and
letterbox pixels. Separately take an actual in-game shot and open Picture Roll
to confirm the guest JPEG path. The port PNG captures the composed game picture,
not Android or Companion UI. Hide is not a distinct clean capture target; no
bar-free or subtitle-free behavior is claimed without a matched fixture.

In the isolated **GR2port Companion QA** app, open a confirmed saved capture
and choose **Save original PNG**. Android's chooser should open on the game
screen. Cancel once while moving a controller to check input isolation, then
select a destination and compare the exported PNG's SHA-256 with the original.
Also disconnect/reconnect the lower display while the chooser is open and
verify that one result creates at most one copy. A provider failure may leave a
partial destination; the original must remain unchanged. This QA action is not
exposed in the normal package, and the Thor chooser test is not yet run.

## Map performance comparison

Use `android/scripts/companion_qa_benchmark_plan.py --help` for a host-only
dry run. It binds an explicit Thor serial, expected QA APK hash, copied-fixture
hash and standalone checkpoint to the planned Off, idle World, active World,
District follow and Camera windows, with a separate guest-Camera-only control.
The plan reports the upper-screen route duration and remaining neutral-input
time separately from warm-up. Begin capture after warm-up, then keep the
upper-screen controls neutral after the last step until the fixed window ends.
Use the twelve run labels to distinguish both pass orders and the matched
guest-Camera runs. Total recording time excludes warm-up, cooling and reset
time. Reset to the same copied checkpoint between comparable captures.
The planner does not launch, send input, collect traces, verify the device or
unpack the save.
Add `--format worksheet-csv` to print a blank capture worksheet in the same
order without the serial, fixture identifiers, hashes, paths or route steps.
Record the actual window and confirm the mode before comparing results.
Leave missing metrics blank, not zero; preview updates are not game FPS.
The CSV does not validate measurements. Keep the private JSON plan and raw
captures local, and review any filled-in worksheet before sharing.
Treat the disposable-fixture confirmation as an operator attestation and verify
the running QA app and copied checkpoint before any real measurement. Do not
run the production-oriented `thor_benchmark.py` against the Companion QA app.

Capture Android system traces from debuggable builds using the same graphics profile, save, device power settings, and starting temperature. Use an instrumented baseline with only the idle pacing change disabled, so both captures have the same trace sections. Once warmed up, record equal windows for an idle World map, World panning/zooming, and live District tracking. Repeat in alternating order.

- `GR2MapRequest`: count attempts to request a new capture per second. The idle World view should request fewer captures, but active World and District should stay close to baseline.
- `GR2MapRead`: worker time retrieving and converting a frame. This includes attempts that have no ready frame yet, so use `GR2MapPresent` counts for the delivered rate.
- `GR2MapPresent`: count accepted frames and compare their time spacing and the UI time spent publishing them. This does not measure GPU completion or touch-to-photon latency.

Compare main-screen frame pacing on the same repeatable gameplay route, using an isolated QA trace with an identifiable gameplay surface. If the trace does not identify that surface, mark frame pacing unmeasured. Do not substitute preview-delivery rates or run the production Thor benchmark. Check touch response manually while the World and District maps are visible.

With the [Perfetto Trace Processor](https://perfetto.dev/docs/reference/trace-processor-cli), run `trace_processor query -f android/scripts/companion_map_trace.sql sample.pftrace` for each capture. The query isolates each normal or QA app process, omits unfinished and cropped slices, and reports section counts plus p50/p95/p99 gaps between accepted Java publications. These are preview updates, not gameplay FPS or proof of physical scanout. Requests include unsuccessful attempts and reads include empty polls. An exact child sample measures time from the native post-draw stamp to Java acceptance for a dedicated map frame; ordinary pause-map images and missing trace evidence have no age sample. This is not a request or input latency measurement. Validate locally with `python android/tests/test_companion_map_trace.py`; setting `TRACE_PROCESSOR` also runs a synthetic native Perfetto fixture.

In an isolated QA build, `android/scripts/companion_map_ticket_trace.sql` can
join an enqueue-call start, the first observed successful fence check on the
matching capture, and accepted Java publication by process and request ID. It
keeps dedicated and ordinary pause-map captures separate and omits latency for
partial or ambiguous traces. A fence observation bounds readiness; it is not
GPU execution time or physical scanout. Synthetic traces verify the joins, but
actual Thor captures are still required.

## Guest sampler timing (QA builds)

The Companion push build enables guest trace sections; normal builds leave this
instrumentation off. Capture one warmed scenario per trace. Enable app ATrace
for `org.gr2port.android.companionqa` and scheduler `sched/sched_switch` events.
Run `trace_processor query -f android/scripts/companion_guest_trace.sql scenario.pftrace`
to measure the metrics, marker, objective and journal sampling regions
separately. Counts are sampling invocations, not successful observations.
Wall time includes preemption; CPU time covers only the sampler thread. Missing
scheduler coverage is not a zero-cost sample. Pair with matching Companion-off
or scene controls and separately measured main-screen GPU/frame pacing.

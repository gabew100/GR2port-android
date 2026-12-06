// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

// g++ -std=c++20 -pthread -Isrc android/tests/CompanionPreviewQueueTest.cpp -o /tmp/preview-test
#include "graphics/gr2port/preview_queue.h"
#include "graphics/gr2port/capture_receipt.h"
#include "graphics/gr2port/companion_camera_commands.h"
#include "graphics/gr2port/companion_control_readiness.h"
#include "graphics/gr2port/companion_map_ticket_trace.h"
#include "graphics/gr2port/screenshot_file.h"

#include <cassert>
#include <cstdio>
#include <iterator>
#include <vector>

using Gr2Port::Screenshot::PreviewOwner;
using Gr2Port::Screenshot::Detail::PreviewQueue;

namespace {
constexpr auto Camera = PreviewOwner::Camera;
constexpr auto PauseMap = PreviewOwner::PauseMap;
constexpr auto CompanionMap = PreviewOwner::CompanionMap;

void CameraPressCannotOutliveItsTabSession() {
    Gr2Port::CompanionCameraCommands commands;
    assert(!commands.Active() && !commands.Accepts(commands.Current()));
    commands.SetActive(true);
    const auto queued = commands.Current();
    assert(queued && commands.Accepts(queued));
    commands.SetActive(true);
    assert(commands.Accepts(queued));
    commands.SetActive(false);
    assert(!commands.Accepts(queued) && !commands.Current());
    commands.SetActive(true);
    assert(!commands.Accepts(queued));
    assert(commands.Accepts(commands.Current()));
}

void CameraResultCannotOutliveItsForegroundOrTab() {
    Gr2Port::CompanionCameraCommands commands;
    Gr2Port::PlayerControl::Detail::CompanionControlReadiness readiness;
    commands.SetActive(true);
    readiness.SetHost(true);
    readiness.SetPresentation(true);
    const auto tab = commands.Current();
    const auto foreground = readiness.Epoch(false, 0);
    assert(foreground && commands.AcceptsResult(tab, foreground, foreground));
    assert(!commands.AcceptsResult(tab, 0, 0));
    readiness.SetHost(false);
    assert(!commands.AcceptsResult(tab, foreground, readiness.Epoch(false, 0)));
    readiness.SetHost(true);
    const auto resumed = readiness.Epoch(false, 0);
    assert(resumed && resumed != foreground);
    assert(!commands.AcceptsResult(tab, foreground, resumed));
    assert(commands.AcceptsResult(tab, resumed, resumed));
    commands.SetActive(false);
    commands.SetActive(true);
    assert(!commands.AcceptsResult(tab, resumed, resumed));
    assert(commands.AcceptsResult(commands.Current(), resumed, resumed));
}

void CameraMutationRequiresTheExactTabAndForeground() {
    Gr2Port::CompanionCameraCommands commands;
    Gr2Port::PlayerControl::Detail::CompanionControlReadiness readiness;
    commands.SetActive(true);
    readiness.SetHost(true);
    readiness.SetPresentation(true);
    const auto tab = commands.Current();
    const auto foreground = readiness.Epoch(false, 0);
    int mutations = 0;
    int attempts = 0;
    const auto apply = [&](std::uint64_t expected) {
        ++attempts;
        if (!readiness.AcceptsSession(expected)) return false;
        ++mutations;
        return true;
    };
    assert(!commands.Commit(tab, 0, apply) && attempts == 0);
    readiness.SetHost(false); // Native pause happens before Java disarms the Camera tab.
    assert(!commands.Commit(tab, foreground, apply) && mutations == 0);
    readiness.SetHost(true);
    assert(!commands.Commit(tab, foreground, apply) && mutations == 0);
    const auto resumed = readiness.Epoch(false, 0);
    assert(resumed != foreground && commands.Commit(tab, resumed, apply) && mutations == 1);
    commands.SetActive(false);
    commands.SetActive(true);
    const auto before = attempts;
    assert(!commands.Commit(tab, resumed, apply) && attempts == before);
    assert(commands.Commit(commands.Current(), resumed, apply) && mutations == 2);
    readiness.SetPresentation(false);
    assert(!commands.Commit(commands.Current(), resumed, apply) && mutations == 2);
}

void TraceLabelsKeepOwnerAndSignedTicketIdentity() {
    using namespace Gr2Port::Screenshot::Detail;
    constexpr auto MaxTicket = (std::uint64_t{1} << 63) - 1;
    assert(MapQueueSection(Camera) == nullptr);
    assert(std::string_view(MapQueueSection(CompanionMap)) == "GR2MapQueueDedicated");
    assert(std::string_view(MapQueueSection(PauseMap)) == "GR2MapQueuePause");
    assert(!MapTicketLabel(MapFencePrefix(Camera), 12));
    const auto dedicated = MapTicketLabel(MapFencePrefix(CompanionMap), MaxTicket);
    assert(dedicated &&
           std::string_view(dedicated->data()) == "GR2MapFenceObservedDedicated=9223372036854775807");
    const auto pause = MapTicketLabel(MapFencePrefix(PauseMap), 12);
    assert(pause && std::string_view(pause->data()) == "GR2MapFenceObservedPause=12");
    const auto queued = MapTicketLabel("GR2MapTicket=", 42);
    assert(queued && std::string_view(queued->data()) == "GR2MapTicket=42");
    assert(!MapTicketLabel("GR2MapTicket=", 0));
    assert(!MapTicketLabel("GR2MapTicket=", MaxTicket + 1));
}

void PreviewOwnersDoNotOverwriteEachOther() {
    PreviewQueue<int> queue;
    const auto camera = queue.Request(Camera);
    const auto pause = queue.Request(PauseMap, {}, 100);
    const auto map = queue.Request(CompanionMap);
    const auto first = queue.Plan(true, true, true, 101);
    assert(first.save && first.preview && first.preview->id == camera);
    assert(queue.Publish(*first.preview, 101));
    const auto second = queue.Plan(true, true, false, 101);
    assert(!second.save && second.preview && second.preview->id == pause);
    assert(queue.Publish(*second.preview, 102));
    const auto third = queue.Plan(true, true, false, 101);
    assert(!third.save && third.preview && third.preview->id == map);
    assert(queue.Publish(*third.preview, 103));
    assert(!queue.Take(PauseMap, camera));
    assert(queue.Take(Camera, camera) == 101);
    assert(!queue.Take(Camera, camera));
    assert(queue.Take(CompanionMap, map) == 103);
    assert(queue.Take(PauseMap, pause) == 102);
}

void CancellationRetiresOnlyItsOwnQueuedInflightAndReadyData() {
    PreviewQueue<int> queue;
    queue.Request(PauseMap, {}, 100);
    queue.Cancel(PauseMap);
    assert(!queue.HasPending(PauseMap));
    const auto old_map = queue.Request(CompanionMap);
    assert(!queue.Plan(true, false, false, 101).preview); // No actual map draw yet.
    const auto submitted = queue.Plan(true, true, false, 101);
    assert(submitted.preview && submitted.preview->id == old_map);
    queue.Cancel(CompanionMap);
    const auto new_map = queue.Request(CompanionMap);
    assert(!queue.IsCurrent(*submitted.preview));
    assert(!queue.Publish(*submitted.preview, 103));
    assert(!queue.Take(CompanionMap, old_map));
    assert(queue.HasPending(CompanionMap));
    const auto camera = queue.Request(Camera);
    const auto saved_picture = queue.Plan(true, true, true, 101);
    assert(saved_picture.save && saved_picture.preview && saved_picture.preview->id == camera);
    queue.Cancel(PauseMap);
    assert(queue.Publish(*saved_picture.preview, 104));
    const auto map = queue.Plan(true, true, false, 101);
    assert(map.preview && map.preview->id == new_map);
    assert(queue.Publish(*map.preview, 201));
    queue.Cancel(CompanionMap);
    assert(!queue.Take(CompanionMap, new_map));
    assert(queue.Take(Camera, camera) == 104);
}

void ANewerRequestRetiresOlderWorkWithoutCancel() {
    PreviewQueue<int> queue;
    const auto before = queue.Request(Camera);
    const auto submitted = queue.Plan(true, false, false, 101);
    assert(submitted.preview && submitted.preview->id == before);
    assert(queue.IsCurrent(*submitted.preview));
    const auto after = queue.Request(Camera); // A newer request arrived during the pixel copy.
    assert(!queue.Publish(*submitted.preview, 101));
    const auto replacement = queue.Plan(true, false, false, 101);
    assert(replacement.preview && replacement.preview->id == after);
    assert(queue.Publish(*replacement.preview, 202));
    queue.Request(Camera);
    assert(!queue.Take(Camera, after));
}

void MapResizeRetainsItsOwnTicketSize() {
    PreviewQueue<int> queue;
    const auto old = queue.Request(CompanionMap, {800, 450, true});
    const auto before = queue.Plan(true, true, false, 101).preview;
    assert(before && before->id == old && before->map_hint.width == 800 &&
           before->map_hint.height == 450 && before->map_hint.crop_header);
    const auto resized = queue.Request(CompanionMap, {520, 400, false});
    assert(!queue.Publish(*before, 1));
    const auto camera = queue.Request(Camera, {300, 300, true}); // Cannot resize Camera.
    const auto picture = queue.Plan(true, true, true, 101);
    assert(picture.save && picture.preview->id == camera && picture.preview->map_hint.width == 0);
    const auto after = queue.Plan(true, true, false, 101).preview;
    assert(after && after->id == resized && after->map_hint.width == 520 &&
           after->map_hint.height == 400 && !after->map_hint.crop_header);
    assert(queue.Publish(*after, 2));
    assert(queue.Take(CompanionMap, resized) == 2);
}

void GeneralPicturePreviewsRequireAStampedWrite() {
    PreviewQueue<int> queue;
    const auto camera = queue.Request(Camera);
    const auto pause = queue.Request(PauseMap, {}, 100);
    assert(!queue.Plan(true, false, false, 0).preview);
    assert(queue.HasPending(Camera) && queue.HasPending(PauseMap));
    const auto draw = queue.Request(CompanionMap);
    const auto dedicated = queue.Plan(true, true, false, 0);
    assert(dedicated.preview && dedicated.preview->id == draw);
    const auto first = queue.Plan(true, false, false, 101);
    const auto second = queue.Plan(true, false, false, 101);
    assert(first.preview && first.preview->id == camera);
    assert(second.preview && second.preview->id == pause);
}

void PauseMapWaitsForPixelsProducedAfterItsOwnRequest() {
    PreviewQueue<int> queue;
    assert(queue.Request(PauseMap) == 0 && !queue.HasPending(PauseMap));
    queue.Request(PauseMap, {}, 100);
    const auto pause = queue.Request(PauseMap, {}, 110);
    assert(!queue.Plan(true, false, false, 101).preview);
    assert(!queue.Plan(true, false, false, 110).preview);
    const auto camera = queue.Request(Camera);
    const auto saved = queue.Plan(true, false, true, 109);
    assert(saved.save && saved.preview && saved.preview->id == camera);
    const auto map = queue.Request(CompanionMap);
    const auto dedicated = queue.Plan(false, true, false, 0);
    assert(dedicated.preview && dedicated.preview->id == map);
    assert(queue.HasPending(PauseMap));
    const auto fresh = queue.Plan(true, false, false, 111);
    assert(fresh.preview && fresh.preview->id == pause);
}

void RenderDemandClearsWithoutRetiringInflightWork() {
    PreviewQueue<int> queue;
    assert(!queue.HasPending());
    assert(!queue.Request(PauseMap));
    assert(!queue.HasPending());
    const auto camera = queue.Request(Camera);
    queue.Request(CompanionMap);
    queue.Cancel(CompanionMap);
    assert(queue.HasPending() && queue.HasPending(Camera) && !queue.HasPending(CompanionMap));
    assert(!queue.Plan(true, true, false, 0).preview && queue.HasPending());
    const auto plan = queue.Plan(true, false, false, 101);
    assert(!queue.HasPending() && plan.preview && plan.preview->id == camera);
    assert(queue.Publish(*plan.preview, 42) && !queue.HasPending());
    assert(queue.Take(Camera, camera) == 42);
}

void NoCaptureOwnerStarvesUnderContinuousDemand() {
    PreviewQueue<int> queue;
    std::array<int, 3> delivered{};
    int saves = 0;
    for (int i = 0; i < 30; ++i) {
        for (const auto owner : {Camera, PauseMap, CompanionMap}) {
            if (!queue.HasPending(owner)) queue.Request(owner, {}, 100);
        }
        const auto result = queue.Plan(true, true, true, 101);
        assert(result.preview || result.save);
        if (result.preview) ++delivered[static_cast<std::size_t>(result.preview->owner)];
        if (result.save) ++saves;
    }
    for (const int count : delivered) assert(count >= 8);
    assert(saves >= 15);
}
void ExplicitSaveRequiresTheCorrectFrameAndWriter() {
    using Receipt = Gr2Port::Screenshot::Detail::CaptureReceipt;
    const auto now = Receipt::Clock::now();
    using Gr2Port::CompanionPicture::Source;
    constexpr Source request{3, 100}, picture{3, 101}, next_picture{3, 104};
    Receipt save;
    PreviewQueue<int> previews;
    assert(save.Request({0, 100}, now) == 0 && save.Request({3, 0}, now) == 0);
    assert(!save.HasPending());
    const auto id = save.Request(request, now);
    assert(save.HasPending());
    assert(id && save.Latest() == id && !save.Poll(id, now));
    assert(save.Request({3, 102}, now) == 0); // Cannot coalesce or retimestamp the first.
    assert(save.Queued({3, 99}, now) == 0);
    assert(save.Queued(request, now) == 0);
    assert(save.Queued({4, 103}, now) == 0);
    assert(!save.Claim(id, request, now));
    previews.Request(CompanionMap);
    auto plan = previews.Plan(true, true, save.Queued(picture, now) != 0, 101);
    assert(!plan.save && plan.preview->owner == CompanionMap);
    assert(save.Queued(picture, now) == id); // The map cannot be written as the requested picture.
    previews.Request(Camera);
    plan = previews.Plan(true, true, save.Queued(picture, now) != 0, 101);
    assert(plan.save && plan.preview->owner == Camera && save.Claim(id, picture, now));
    assert(!save.HasPending());
    previews.Cancel(Camera);
    assert(save.BeginWrite(id, now) && !save.Poll(id, now));
    assert(!save.Poll(id, now + std::chrono::minutes(1))); // Writing, not falsely "failed".
    save.Saved(id + 1, "wrong.png");
    assert(!save.Poll(id, now));
    save.Saved(id, "one.png");
    assert(save.Poll(id, now) == "one.png");
    const auto next = save.Request({3, 103}, now);
    assert(next && next != id && !save.Claim(id, next_picture, now));
    assert(!save.Claim(next, picture, now) && save.Claim(next, next_picture, now));
    const auto late = now + std::chrono::seconds(11);
    assert(save.Poll(next, late) == "" && !save.BeginWrite(next, late));
    const auto retry = save.Request(request, late);
    save.Fail(next);
    assert(!save.Poll(retry, late) && save.Queued(picture, late) == retry);
    save.Fail(retry);
    assert(save.Poll(retry, late) == "" && !save.HasPending());
    const auto expires = save.Request(request, late);
    assert(expires && save.HasPending());
    assert(save.Poll(expires, late + std::chrono::seconds(10)) == "" && !save.HasPending());
}

void QueuedSaveTimesOutWithoutAPictureOrReceiptPoll() {
    using Receipt = Gr2Port::Screenshot::Detail::CaptureReceipt;
    const auto now = Receipt::Clock::now();
    Receipt save;
    const auto id = save.Request({3, 100}, now);
    assert(id && save.HasPending());
    assert(save.Queued({}, now + std::chrono::seconds(9)) == 0 && save.HasPending());
    assert(save.Queued({}, now + std::chrono::seconds(10)) == 0 && !save.HasPending());
    assert(save.Poll(id, now + std::chrono::seconds(10)) == "");
    assert(!save.Claim(id, {3, 101}, now + std::chrono::seconds(10)));
}

void ScreenshotFileReopensAndFailedOutputIsNotPublished() {
    namespace fs = std::filesystem;
    using Gr2Port::Screenshot::Detail::WriteScreenshotFile;
    const auto dir = fs::temp_directory_path() /
        ("gr2port-capture-test-" + std::to_string(
            std::chrono::steady_clock::now().time_since_epoch().count()));
    assert(fs::create_directory(dir));
    const auto path = dir / "shot.png";
    const std::vector<unsigned char> bytes{0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a};
    assert(!WriteScreenshotFile(path, {}) && !fs::exists(path));
    assert(WriteScreenshotFile(path, bytes));
    std::ifstream data(path, std::ios::binary);
    const std::vector<unsigned char> actual{std::istreambuf_iterator<char>(data), {}};
    assert(actual == bytes);
    data.close();
    assert(!WriteScreenshotFile(path / "bad.png", bytes)); // An existing file is not a folder.
    const auto blocked = dir / "target-directory";
    assert(fs::create_directory(blocked));
    assert(!WriteScreenshotFile(blocked, bytes) && !fs::exists(dir / "target-directory.part"));
    fs::remove(blocked);
    fs::remove(path);
    fs::remove(dir);
}
} // namespace

int main() {
    CameraPressCannotOutliveItsTabSession();
    CameraMutationRequiresTheExactTabAndForeground();
    CameraResultCannotOutliveItsForegroundOrTab();
    TraceLabelsKeepOwnerAndSignedTicketIdentity();
    PreviewOwnersDoNotOverwriteEachOther();
    CancellationRetiresOnlyItsOwnQueuedInflightAndReadyData();
    ANewerRequestRetiresOlderWorkWithoutCancel();
    MapResizeRetainsItsOwnTicketSize();
    GeneralPicturePreviewsRequireAStampedWrite();
    PauseMapWaitsForPixelsProducedAfterItsOwnRequest();
    RenderDemandClearsWithoutRetiringInflightWork();
    NoCaptureOwnerStarvesUnderContinuousDemand();
    ExplicitSaveRequiresTheCorrectFrameAndWriter();
    QueuedSaveTimesOutWithoutAPictureOrReceiptPoll();
    ScreenshotFileReopensAndFailedOutputIsNotPublished();
    std::puts("15 Companion preview, camera session, trace and screenshot ownership checks passed");
}

// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

// g++ -std=c++20 -pthread -Isrc android/tests/CompanionPreviewQueueTest.cpp -o /tmp/preview-test
#include "graphics/gr2port/preview_queue.h"

#include <cassert>
#include <cstdio>

using Gr2Port::Screenshot::PreviewOwner;
using Gr2Port::Screenshot::Detail::PreviewQueue;

namespace {
constexpr auto Camera = PreviewOwner::Camera;
constexpr auto PauseMap = PreviewOwner::PauseMap;
constexpr auto CompanionMap = PreviewOwner::CompanionMap;

void PreviewOwnersDoNotOverwriteEachOther() {
    PreviewQueue<int> queue;
    const auto camera = queue.Request(Camera);
    const auto pause = queue.Request(PauseMap);
    const auto map = queue.Request(CompanionMap);
    const auto first = queue.Plan(true, true, true);
    assert(first.save && first.preview && first.preview->id == camera);
    assert(queue.Publish(*first.preview, 101));
    const auto second = queue.Plan(true, true, false);
    assert(!second.save && second.preview && second.preview->id == pause);
    assert(queue.Publish(*second.preview, 102));
    const auto third = queue.Plan(true, true, false);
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
    queue.Request(PauseMap);
    queue.Cancel(PauseMap);
    assert(!queue.HasPending(PauseMap));
    const auto old_map = queue.Request(CompanionMap);
    assert(!queue.Plan(true, false, false).preview); // No actual map draw yet.
    const auto submitted = queue.Plan(true, true, false);
    assert(submitted.preview && submitted.preview->id == old_map);
    queue.Cancel(CompanionMap);
    const auto new_map = queue.Request(CompanionMap);
    assert(!queue.IsCurrent(*submitted.preview));
    assert(!queue.Publish(*submitted.preview, 103));
    assert(!queue.Take(CompanionMap, old_map));
    assert(queue.HasPending(CompanionMap));
    const auto camera = queue.Request(Camera);
    const auto saved_picture = queue.Plan(true, true, true);
    assert(saved_picture.save && saved_picture.preview && saved_picture.preview->id == camera);
    queue.Cancel(PauseMap);
    assert(queue.Publish(*saved_picture.preview, 104));
    const auto map = queue.Plan(true, true, false);
    assert(map.preview && map.preview->id == new_map);
    assert(queue.Publish(*map.preview, 201));
    queue.Cancel(CompanionMap);
    assert(!queue.Take(CompanionMap, new_map));
    assert(queue.Take(Camera, camera) == 104);
}

void ANewerRequestRetiresOlderWorkWithoutCancel() {
    PreviewQueue<int> queue;
    const auto before = queue.Request(Camera);
    const auto submitted = queue.Plan(true, false, false);
    assert(submitted.preview && submitted.preview->id == before);
    assert(queue.IsCurrent(*submitted.preview));
    const auto after = queue.Request(Camera); // A newer request arrived during the pixel copy.
    assert(!queue.Publish(*submitted.preview, 101));
    const auto replacement = queue.Plan(true, false, false);
    assert(replacement.preview && replacement.preview->id == after);
    assert(queue.Publish(*replacement.preview, 202));
    queue.Request(Camera);
    assert(!queue.Take(Camera, after));
}

void NoCaptureOwnerStarvesUnderContinuousDemand() {
    PreviewQueue<int> queue;
    std::array<int, 3> delivered{};
    int saves = 0;
    for (int i = 0; i < 30; ++i) {
        for (const auto owner : {Camera, PauseMap, CompanionMap}) {
            if (!queue.HasPending(owner)) queue.Request(owner);
        }
        const auto result = queue.Plan(true, true, true);
        assert(result.preview || result.save);
        if (result.preview) ++delivered[static_cast<std::size_t>(result.preview->owner)];
        if (result.save) ++saves;
    }
    for (const int count : delivered) assert(count >= 8);
    assert(saves >= 15);
}
} // namespace

int main() {
    PreviewOwnersDoNotOverwriteEachOther();
    CancellationRetiresOnlyItsOwnQueuedInflightAndReadyData();
    ANewerRequestRetiresOlderWorkWithoutCancel();
    NoCaptureOwnerStarvesUnderContinuousDemand();
    std::puts("4 Companion preview ownership checks passed");
}

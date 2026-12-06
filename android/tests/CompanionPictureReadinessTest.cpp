// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include <array>
#include <cassert>
#include <cstdio>
#include "graphics/gr2port/companion_picture_readiness.h"

using namespace Gr2Port::CompanionPicture;

int main() {
    Heartbeat picture;
    const auto source = PublishedSource({7, 100}, 7);
    assert(!picture.ProducedAtMs(7));
    picture.Submitted(source, 10, false, 7); // No write, even with a retained target image.
    assert(!picture.ProducedAtMs(7));
    picture.Submitted(PublishedSource({7, 100}, 8), 10, true, 8);
    assert(!picture.ProducedAtMs(8)); // Pause/resume while the packet was being produced.
    picture.Submitted(source, 10, true, 8);
    assert(!picture.ProducedAtMs(8)); // Old kept packet drained after resume.
    picture.Submitted({7, 0}, 10, true, 7);
    assert(!picture.ProducedAtMs(7)); // Clock failed.
    picture.Submitted(source, 10, true, 7);
    assert(picture.ProducedAtMs(7) == 100);
    picture.Submitted({7, 300}, 10, true, 7); // A re-present cannot move the source clock.
    picture.Submitted({7, 200}, 9, true, 7);  // Nor can a delayed older packet.
    picture.Submitted({7, 99}, 11, true, 7);
    picture.Submitted({7, 350}, 12, false, 7);
    assert(picture.ProducedAtMs(7) == 100);
    assert(!picture.ProducedAtMs(0) && !picture.ProducedAtMs(8));
    picture.Submitted({8, 500}, 1, true, 8); // Fresh foreground session with reset frame IDs.
    picture.Submitted({7, 600}, 15, true, 7); // Late completion after replacement.
    assert(picture.ProducedAtMs(8) == 500 && !picture.ProducedAtMs(7));

    assert(TouchesTarget(0, 100, 100, -100, 100, 100)); // Vulkan Y-flipped.
    assert(!TouchesTarget(100, 0, 50, 50, 100, 100));   // Scissor excludes it.
    assert(!TouchesTarget(0, -80, 50, 50, 100, 100));
    assert(!TouchesTarget(0, 0, 50, 0, 100, 100));

    struct Command { unsigned vertex_count, instance_count; };
    constexpr std::array<Command, 4> draws{{{3, 0}, {0, 1}, {2, 1}, {3, 1}}};
    unsigned reads = 0;
    const auto read = [&](unsigned i) {
        ++reads;
        return draws.at(i);
    };
    assert(!NonemptyPictureRun(1, 2, 0, 4, 4, read));
    assert(!NonemptyPictureRun(2, 2, 1, 0, 4, read));
    assert(!NonemptyPictureRun(2, 2, 4, 1, 4, read));
    assert(!NonemptyPictureRun(2, 2, 3, ~0u, 4, read));
    assert(reads == 0);
    assert(!NonemptyPictureRun(2, 2, 0, 3, 4, read));
    assert(NonemptyPictureRun(2, 2, 2, 2, 4, read));
    std::puts("Companion picture: source age, foreground epochs, re-presents, actual UI draws passed.");
}

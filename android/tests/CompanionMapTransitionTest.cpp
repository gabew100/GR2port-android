// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/companion_map_transition.h"

#include <cassert>
#include <chrono>
#include <cstdio>
#include <limits>

int main() {
  using namespace std::chrono_literals;
  using Clock = std::chrono::steady_clock;
  using Box = Gr2Port::PlayerControl::Detail::MapTransitionMailbox<Clock>;
  using Gr2Port::PlayerControl::Detail::QuickMenuHit;
  for (unsigned i = 0; i < 5; ++i) {
    assert(QuickMenuHit(-.2f, (-.073f + .0292f * (i + .5f)) * 1.8f, -.55f, 1.8f,
                        5) == i);
  }
  assert(!QuickMenuHit(.25f, 0, -.55f, 1.8f, 5));
  assert(!QuickMenuHit(-.2f, .2f, -.55f, 1.8f, 5));
  assert(!QuickMenuHit(std::numeric_limits<float>::quiet_NaN(), 0, -.55f, 1.8f,
                       5));
  const Clock::time_point t{};
  const Box::Frame quick{1, 2, 9, 5}, world{1, 3, 11, 2};
  Box box;
  const auto id = box.Begin(quick, t);
  assert(id &&
         !box.Begin(quick,
                    t + 1ms)); // Double tap cannot displace the accepted row.
  box.Draw({1, 2, 10, 5}, t + 300ms);
  assert(box.Queued(
      t + 300ms)); // More old frames do not acknowledge a held/pending input.
  box.Edge(5, t + 350ms);
  box.Draw({1, 3, 10, 0}, t + 360ms);
  assert(!box.Queued(t + 360ms) &&
         box.Pending(t + 360ms)); // Transition animation is not ready.
  box.Draw(world, t + 400ms);
  const auto changed = box.Result(id, t + 401ms);
  assert(changed.status == 1 && changed.frame.page == 1 &&
         changed.frame.view == 3 && changed.frame.projection == 11);

  const auto unchanged = box.Begin(quick, t + 1s);
  box.Edge(5, t + 1001ms);
  box.Draw({1, 2, 10, 5}, t + 1100ms);
  assert(box.Pending(t + 1100ms));
  box.Draw({1, 2, 12, 5}, t + 1501ms);
  assert(box.Result(unchanged, t + 1501ms).status == -4);
  assert(box.Result(unchanged, t + 1501ms).frame.projection == 12);

  const auto replaced = box.Begin(quick, t + 2s);
  box.Draw({2, 2, 15, 5}, t + 2001ms);
  assert(box.Result(replaced, t + 2002ms).status == -2);
  const auto switched = box.Begin(quick, t + 3s);
  box.Draw(world, t + 3001ms); // Changed externally without the delivered edge.
  assert(box.Result(switched, t + 3002ms).status == -2);
  const auto expired = box.Begin(quick, t + 4s);
  box.Edge(5, t + 6s);
  assert(box.Result(expired, t + 6s).status == -3);
  const auto cancelled = box.Begin(quick, t + 7s);
  box.Cancel(expired);
  assert(box.Queued(t + 7001ms));
  box.Cancel(cancelled);
  box.Edge(5, t + 7002ms);
  assert(box.Result(cancelled, t + 7002ms).status == -2);
  const auto invalid = box.Begin(quick, t + 8s);
  box.Reject(); // Hidden/disabled row, moved page or expired source projection.
  assert(box.Result(invalid, t + 8s).status == -1);
  std::puts("Map transition edge, single admission, stable draw and recovery "
            "checks passed.");
}

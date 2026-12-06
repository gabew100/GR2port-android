// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#include "graphics/gr2port/companion_district_pinch_gesture.h"
#include <cstdio>
#include <cstdlib>
#include <limits>

using namespace Gr2Port::PlayerControl;
using namespace Gr2Port::PlayerControl::Detail;
#define CHECK(...) do { if (!(__VA_ARGS__)) { std::fprintf(stderr, "pinch frame: line %d\n", __LINE__); std::abort(); } } while (0)
static bool near(float x, float y) { return std::abs(x - y) < 1.e-5f; }

int main() {
    MarkerFrame draw{2, 3, 17, 40, true};
    auto capture = [&](MarkerFrame f, unsigned surface, std::uint64_t session, float zoom,
                       float scale, float pan_x = 3, float limit_x = 10) {
        return CaptureDistrictPinchFrame(f, surface, session, {pan_x,1}, {limit_x,10}, zoom, scale);
    };
    auto start = capture(draw, 1, 9, 2, 1);
    CHECK(start && start->zoom == 2 && start->pan[0] == 3);
    for (unsigned surface : {0u,2u,5u,6u,9u,10u})
        CHECK(!capture(draw,surface,9,2,1));
    auto not_ready = draw; not_ready.district = false;
    CHECK(!capture(not_ready,1,9,2,1));
    CHECK(!capture(draw,1,0,2,1));
    for (float z : {1.39f,6.41f,std::numeric_limits<float>::infinity()})
        CHECK(!capture(draw,1,9,z,1));
    CHECK(capture(draw,1,9,1.4f,1) && capture(draw,1,9,6.4f,1));
    CHECK(!capture(draw,1,9,2,0) && !capture(draw,1,9,2,1,11,10));
    CHECK(!capture(draw,1,9,2,1,0,-1) && capture(draw,1,9,2,1,0,0));
    auto newer = draw; newer.projection += 64; newer.produced_at_ms = 70;
    CHECK(MatchesDistrictPinchFrame(*start,newer,2,3,17,9,539));
    CHECK(!MatchesDistrictPinchFrame(*start,newer,2,3,17,9,540));
    CHECK(!MatchesDistrictPinchFrame(*start,newer,2,3,17,10,70));
    CHECK(!MatchesDistrictPinchFrame(*start,newer,2,3,81,9,70));
    CHECK(!MatchesDistrictPinchFrame(*start,not_ready,2,3,17,9,70));
    for (int i = 0; i < 3; ++i) {
        auto wrong = newer;
        if (i == 0) ++wrong.page;
        if (i == 1) ++wrong.view;
        if (i == 2) wrong.projection = 16;
        CHECK(!MatchesDistrictPinchFrame(*start,wrong,2,3,17,9,70));
    }

    DistrictPinchGesture g;
    constexpr DistrictPinchAnchor::Point focus{.2f,-.1f};
    const auto id = g.Begin(*start,7,focus,50); CHECK(id);
    // After >500ms and even after original ring slot was reused, fresh displayed updates work.
    newer.produced_at_ms = 700;
    auto later = *capture(newer,1,9,2,1);
    CHECK(g.Offer(id,later,7,focus,1.1f,false,705));
    CHECK(g.Offer(id,later,7,focus,3.f,true,706));
    CHECK(!g.Offer(id,later,7,focus,3.2f,true,706));
    auto sample = g.Take(id,later,7,707); CHECK(sample && sample->requested_zoom == 6.f);
    CHECK(!g.Take(id,later,7,708));
    CHECK(!g.SolveAfterReadback(id,sample->ticket,later,7,708)); // pre-write draw is not read-back
    newer.projection++; newer.produced_at_ms = 710;
    const auto actual = *capture(newer,1,9,4,1); // accepted 4 (u1=5), not requested 6
    const auto pan = g.SolveAfterReadback(id,sample->ticket,actual,7,713);
    CHECK(pan && near(pan->pan.x,2) && near(pan->pan.y,.5f));
    CHECK(!g.SolveAfterReadback(id,sample->ticket,actual,7,713)); // consumed once
    for (int i=0;i<8;++i) {
        const auto n = g.Begin(actual,7,focus,713);
        CHECK(g.Offer(n,actual,7,focus,2.f,false,713));
        const auto request = g.Take(n,actual,7,713); CHECK(request);
        auto bad = actual; ++bad.projection;
        if (i==0) ++bad.session;
        if (i==1) ++bad.view;
        if (i==2) bad.district_scale=2;
        if (i==3) g.Cancel(n);
        if (i==4) CHECK(g.Begin(actual,7,focus,713)); // replacement invalidates old readback
        if (i==5) CHECK(g.Offer(n,actual,7,focus,3.f,true,713)); // newer pending sample
        CHECK(!g.SolveAfterReadback(n,request->ticket,bad,i==6?8:7,i==7?1210:714));
    }
    const auto second = g.Begin(actual,8,focus,715);
    g.Cancel(id);
    CHECK(g.Offer(second,actual,8,focus,100,false,715));
    CHECK(g.Take(second,actual,8,715)->requested_zoom == 6.4f);
    CHECK(g.Offer(second,actual,8,focus,.01f,false,715));
    CHECK(g.Take(second,actual,8,715)->requested_zoom == 1.4f);
    CHECK(g.Offer(second,actual,8,focus,1.f,true,715));
    g.Cancel(second); CHECK(!g.Take(second,actual,8,716));
    for (int i=0;i<6;++i) {
        const auto n = g.Begin(actual,8,focus,715); CHECK(n);
        auto bad = actual;
        if (i==0) ++bad.session;
        if (i==1) ++bad.page;
        if (i==2) ++bad.view;
        if (i==3) --bad.projection;
        if (i==4) bad.district_scale*=2;
        CHECK(!g.Offer(n,bad,i==5?9:8,focus,1.f,false,716));
        CHECK(!g.Offer(n,actual,8,focus,1.f,false,717));
    }
    const auto expired = g.Begin(actual,8,focus,715);
    CHECK(g.Offer(expired,actual,8,focus,2.f,false,715));
    auto fresh = actual; ++fresh.projection; fresh.produced_at_ms=1211;
    CHECK(!g.Take(expired,fresh,8,1211));
    CHECK(!g.Begin(actual,8,focus,1211));
    std::puts("District pinch frame and gesture handoff tests passed");
}

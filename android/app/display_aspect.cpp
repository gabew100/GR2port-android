// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

#include <jni.h>
#include <mutex>

#include "android/app/display_aspect.h"

namespace Gr2Port::Android {
namespace {
std::mutex g_surface_mutex;
GameplaySurface g_surface{};
GameplaySurface g_fullscreen_surface{};
} // namespace

GameplaySurface GetGameplaySurface() {
  const std::scoped_lock lock{g_surface_mutex};
  return g_surface;
}

GameplaySurface GetFullscreenSurface() {
  const std::scoped_lock lock{g_surface_mutex};
  return g_fullscreen_surface;
}

} // namespace Gr2Port::Android

extern "C" JNIEXPORT void JNICALL
Java_org_gr2port_android_GameActivity_nativeGameplaySurface(
    JNIEnv *, jclass, jint width, jint height, jint left, jint top, jint right,
    jint bottom, jint fullscreen_width, jint fullscreen_height,
    jint fullscreen_left, jint fullscreen_top, jint fullscreen_right,
    jint fullscreen_bottom) {
  using namespace Gr2Port::Android;
  const std::scoped_lock lock{g_surface_mutex};
  g_surface = {width, height, left, top, right, bottom};
  g_fullscreen_surface = {fullscreen_width, fullscreen_height,
                          fullscreen_left,  fullscreen_top,
                          fullscreen_right, fullscreen_bottom};
}

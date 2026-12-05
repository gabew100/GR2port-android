// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

namespace Gr2Port::Android {

struct GameplaySurface {
  int width;
  int height;
  int left;
  int top;
  int right;
  int bottom;
};

GameplaySurface GetGameplaySurface();
GameplaySurface GetFullscreenSurface();

} // namespace Gr2Port::Android

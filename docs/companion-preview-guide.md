<!--
SPDX-FileCopyrightText: 2026 GR2port Android contributors
SPDX-License-Identifier: GPL-2.0-or-later
-->

# Try the second-screen Companion

The Companion puts Gravity Rush 2's own map on the lower screen, alongside mission, gear and camera tools. In the launcher, open **Companion**, turn on **Second Screen Companion**, and tap **Save**. During gameplay, a four-finger tap on the top screen toggles it without leaving the game.

## Map and Missions

- **See more map:** On **Map**, tap **Clean map** (**Focus** on a narrow screen) to hide the objective and gauges. **Restore info** or **Restore** brings them back. On a live District map, **Markers** opens a read-only list for that view. Tap **Refresh** after moving the map. An unavailable marker list is not proof there are no markers.
- **Find the current objective:** In **Missions**, **Show objective on map** asks the game to find the active objective in District view. An applied action means the game handled the request and returned a fresh map, not that the Companion independently verified the marker is centered.
- **Track a different mission:** Use **Set waypoint** on an eligible mission; **Clear waypoint** removes the selection. Setting a waypoint does not change the active mission or its objective text. **Show objective history** remembers up to five distinct steps observed for the current mission while enabled. It cannot recover objectives you passed earlier.

## Gear

In **Gear > Talismans**, filter the live inventory by shape or skill. Open one stone, tap **Compare with another talisman**, then pick the second. **Lost** means a skill on the first stone only; **Gained** means one on the second only. This view does not equip anything. Progress shows the episode and side-mission counts and inventory the game reports, not a completion percentage.

In **Gear > Power Up**, select a category and tap **Mark next upgrade** if the game reports a next level within the current cap. This is a reminder, not a purchase or an estimate of gem cost.

## Camera

**Save screenshot** saves a port PNG. After a save is confirmed, **Session photos** lets you review up to eight recent shots; **Back to live view** returns to framing. **Picture roll** requests the game's own roll on the main screen. It is separate from the port PNGs.

**Guides** cycles through Off, Thirds, Square 1:1 and Cinema 2.39:1. The lines and crop guides change only the preview, never the saved PNG. The preview defaults to one frame per second. Tap **Preview: 1 fps** to request up to four while the in-game camera is open and supplying frames. This affects the lower-screen preview, not the gameplay frame-rate target.

## Which build?

This guide describes branch `android/companion-iteration` at `3acaee8dc`, not a public release. The [first hosted QA APK](https://github.com/gabew100/GR2port-android/actions/runs/47586692237/artifacts/15961678631) is from **`e61dde826`**, an **older** commit. Do not use it to verify every feature above. A hosted APK for the guide's revision was still pending when this guide was written.

For hardware testing, use **GR2port Companion QA** with its separate app storage and a copied save; don't replace your normal installation. The [QA checklist](companion-qa.md#isolated-thor-acceptance-matrix) explains how to verify the APK and run the checks. Local tests do not yet establish how these features behave on a physical Thor or what they cost in gameplay FPS.

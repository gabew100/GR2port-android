// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

// A shadow caster's vertex, for shadow.vert and, with ALPHA_TEST, shadow_alpha.vert.

#include "scene.glsl"
#include "vertex.glsl"

layout(constant_id = 106) const uint PackedStride = 0u;

layout(push_constant) uniform Constants {
    Casters scene_casters;
    uint cascade;
};

#ifdef ALPHA_TEST
layout(location = 0) out vec2 texcoord;
layout(location = 1) flat out uint texture_index;
layout(location = 2) flat out float alpha_reference;
#endif

// A caster in one cascade, with depth clamped to the near plane (pancaking).
void main() {
    Casters casters = scene_casters;
    const uint i = gl_BaseInstance;
    // A blanked record draws nothing.
    const uint64_t vertices = casters.casters[i].vertices;
    const uint bones = PackedStride == 0u ? casters.casters[i].bones : 0u;
    const uint64_t skin = PackedStride == 0u ? casters.casters[i].skin : 0ul;
    const uint64_t palette = PackedStride == 0u ? casters.casters[i].palette : 0ul;
    if (!Loadable(vertices, bones, skin, palette)) {
        gl_Position = vec4(0.0);
        return;
    }
    const uint stride = PackedStride == 0u ? casters.casters[i].stride : PackedStride;
    const uint position = PackedStride == 0u ? casters.casters[i].position
                                           : PackedStride == 8u ? FormatRgba16Float << 8 : 0u;
    vec3 model = LoadPosition(vertices, stride, position);
    if (bones != 0u) {
        model = SkinPosition(model, skin, palette, bones);
    }
    vec4 clip = casters.casters[i].clip_from_model[cascade] * vec4(model, 1.0);
    if (clip.w > 0.5) {
        clip.z = max(-clip.w, clip.z);
    }
    // OpenGL depth, -w to w, to Vulkan depth, 0 to w.
    clip.z = 0.5 * (clip.z + clip.w);
    gl_Position = clip;
#ifdef ALPHA_TEST
    texcoord = LoadTexcoord(casters.casters[i].vertices, casters.casters[i].stride,
                            casters.casters[i].texcoord);
    texture_index = casters.casters[i].texture;
    alpha_reference = casters.casters[i].alpha_reference;
#endif
}

// SPDX-FileCopyrightText: Copyright 2026 GR2port
// SPDX-License-Identifier: GPL-2.0-or-later

#version 460
#extension GL_GOOGLE_include_directive : require

#include "scene.glsl"
#include "vertex.glsl"

layout(constant_id = 104) const bool SimpleMaterial = false;

layout(push_constant) uniform Constants {
    Draws scene_draws;
    Materials scene_materials;
#ifdef WORLD_PUSH_DRAW
    layout(offset = 32) Draw pushed_draw;
#endif
};

#ifdef WORLD_PUSH_DRAW
#define WORLD_DRAW pushed_draw
#else
#define WORLD_DRAW scene_draws.draws[gl_BaseInstance]
#endif

layout(location = 0) out vec3 normal;
// The tangent, and in w the sign of the bitangent.
layout(location = 1) out vec4 tangent;
// Texture coordinates, and in zw the parallax direction.
layout(location = 2) out vec4 texcoord;
layout(location = 3) out vec4 vertex_color;
layout(location = 4) out vec3 gradation;
layout(location = 5) flat out uint draw_index;

// The game's G2_BG_Main vertex programs without their velocity: the view-space frame, the parallax
// direction in the frame's tangent plane, and the colour the model's height blends to.
void main() {
    draw_index = gl_BaseInstance;
    const uint64_t vertices = WORLD_DRAW.vertices;
    const uint stride = WORLD_DRAW.stride;
    const uint bones = WORLD_DRAW.bones;
    const uint64_t skin = WORLD_DRAW.skin;
    const uint64_t palette = WORLD_DRAW.palette;
    // A blanked record draws nothing.
    if (!Loadable(vertices, bones, skin, palette)) {
        gl_Position = vec4(0.0);
        return;
    }
    const vec3 unskinned = LoadPosition(vertices, stride, WORLD_DRAW.position);
    const mat3x4 blend = bones != 0u ? SkinRows(skin, palette, bones) : mat3x4(1.0);
    const vec3 model = bones != 0u ? SkinnedPosition(unskinned, blend) : unskinned;
    const mat4 world_view = WORLD_DRAW.world_view;
    const vec3 view_position = (world_view * vec4(model, 1.0)).xyz;
    vec4 clip = WORLD_DRAW.world_view_projection * vec4(model, 1.0);
    // OpenGL depth, -w near to w far, to reverse depth, 1 near to 0 far.
    clip.z = 0.5 * (clip.w - clip.z);
    gl_Position = clip;

    const vec4 transform = WORLD_DRAW.texcoord_transform;
    const vec2 uv = LoadTexcoord(vertices, stride, WORLD_DRAW.texcoord);
    const uint material = WORLD_DRAW.material;
    texcoord = vec4(material != 0u ? uv : transform.xy + transform.zw * uv, 0.0, 0.0);

    const uint normal_element = WORLD_DRAW.normal;
    const uint tangent_element = WORLD_DRAW.tangent;
    normal = vec3(0.0);
    tangent = vec4(0.0);
    vec3 model_normal = vec3(0.0);
    if ((normal_element >> 8) != 0u) {
        vec3 n = LoadNormal(vertices, stride, normal_element);
        n = bones != 0u ? SkinnedDirection(n, blend) : n;
        model_normal = n;
        normal = normalize(mat3(world_view) * n);
    }
    if ((normal_element >> 8) != 0u && (tangent_element >> 8) != 0u) {
        const vec4 t = LoadTangent(vertices, stride, tangent_element);
        const vec3 turned = bones != 0u ? SkinnedDirection(t.xyz, blend) : t.xyz;
        tangent = vec4(normalize(mat3(world_view) * turned), t.w);
        if (!SimpleMaterial) {
            const vec3 eye = normalize(view_position);
            const float facing = 1.0 / dot(normal, eye);
            texcoord.zw = 0.1 * facing *
                          vec2(dot(tangent.xyz, eye), t.w * dot(eye, cross(normal, tangent.xyz)));
        }
    }
    const uint color_element = WORLD_DRAW.vertex_color;
    vertex_color = !SimpleMaterial && (color_element >> 8) != 0u
                       ? LoadVertexColor(vertices, stride, color_element)
                       : vec4(1.0);
    gradation = vec3(1.0);
    uint flags = 0u;
    if (material != 0u) {
        flags = scene_materials.materials[material - 1u].flags;
    }
    // The pixels of a material with one of these flags read the gradation.
    const uint uses_gradation = SimpleMaterial ? MaterialGradation
                                               : MaterialGradation | MaterialGem | MaterialRooms;
    if ((flags & uses_gradation) != 0u) {
        const uint index = material - 1u;
        const vec4 low = scene_materials.materials[index].gradation_low;
        const vec4 high = scene_materials.materials[index].gradation_high;
        gradation = mix(low.rgb, high.rgb, clamp(high.w * (unskinned.y - low.w), 0.0, 1.0));
        // A gem has no gradation: its pixels refract the view ray instead.
        if (!SimpleMaterial && (flags & MaterialGem) != 0u) {
            gradation = view_position;
        }
        // Nor do rooms: their pixels look into rooms laid out in the model's space, from the
        // position and normal there.
        if (!SimpleMaterial && (flags & MaterialRooms) != 0u) {
            gradation = model;
            vertex_color = vec4(model_normal, 0.0);
        }
    }
}

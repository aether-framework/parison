/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/**
 * The shaders of the account screens' background: ink glass with a cold light shining through it.
 *
 * @packageDocumentation
 */

/**
 * Vertex shader of the background.
 *
 * @remarks
 * Emits a single triangle that covers the clip volume, derived from the vertex index, so the renderer needs neither a
 * vertex buffer nor an attribute binding.
 */
export const glassVertexShader = `#version 300 es

void main(void) {
    vec2 corner = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    gl_Position = vec4(corner * 2.0 - 1.0, 0.0, 1.0);
}
`;

/**
 * Vertex shader of the panes' frost.
 *
 * @remarks
 * Emits one rectangle per frame of the stack, two triangles from six vertex indices each, so a pass covers one pane in
 * every frame with a single draw: `uQuad` is the rectangle in the target's pixels within the lowest frame, and each
 * frame above lies `uQuadStep` pixels higher in a target `uTarget` pixels large.
 */
export const glassQuadVertexShader = `#version 300 es
uniform vec4 uQuad;
uniform float uQuadStep;
uniform vec2 uTarget;

void main(void) {
    int frame = gl_VertexID / 6;
    int corner = gl_VertexID - frame * 6;
    vec2 unit = vec2(corner == 1 || corner == 4 || corner == 5 ? 1.0 : 0.0, corner == 2 || corner == 3 || corner == 5 ? 1.0 : 0.0);
    vec2 position = uQuad.xy + unit * uQuad.zw + vec2(0.0, float(frame) * uQuadStep);
    gl_Position = vec4(position / uTarget * 2.0 - 1.0, 0.0, 1.0);
}
`;

/**
 * The fields, noise and colors every pass of the background shares, with the uniforms they read.
 *
 * @remarks
 * Several frames can be drawn at once, stacked from the bottom of the buffer, each `uFrameStep` seconds after the one
 * below it and `uFrameHeight` pixels tall; `uResolution` is the size of one frame. A single frame is a stack of one,
 * with `uFrameHeight` the buffer's height and a step of zero.
 *
 * The third octave carries the weight `uDetail` in the lowest frame and `uDetailStep` more in each frame above, from
 * zero to one: the folds change shape with it, so it fades in and out over many frames instead of switching.
 *
 * Every precision is declared. A fragment shader's whole numbers and texture reads default to less than 32 bits, which
 * phones take at its word: the noise hash would lose its upper half and draw other folds, and the warp read back from
 * its float texture would grain.
 */
const glassLibrary = `#version 300 es
precision highp float;
precision highp int;
precision highp sampler2D;

uniform vec2 uResolution;
uniform float uTime;
uniform float uFrameHeight;
uniform float uFrameStep;
uniform int uOctaves;
uniform float uDetail;
uniform float uDetailStep;
uniform float uDay;

out vec4 fragColor;

// How much of the third octave the frame being drawn carries; every pass that sums noise sets it first.
float detail = 1.0;

// Rotation combined with a scale of two between octaves, so the sum does not line up on the axes.
const mat2 FOLD = mat2(1.6, -1.2, 1.2, 1.6);

// Ink glass, from the shadow inside a fold to the cool gray of an edge catching light.
const vec3 GLASS[4] = vec3[4](
    vec3(0.024, 0.027, 0.043),
    vec3(0.071, 0.078, 0.110),
    vec3(0.157, 0.173, 0.227),
    vec3(0.498, 0.525, 0.600)
);

// Light in Parison's blues, from deep indigo to the blue of the mark, which it never passes: no white core, so the
// light reads as glass lit from below rather than a bright spot.
const vec3 LIGHT[3] = vec3[3](
    vec3(0.110, 0.137, 0.345),
    vec3(0.165, 0.290, 0.620),
    vec3(0.212, 0.430, 0.860)
);

// The same glass by day: frosted, from the pale shadow inside a fold to the white of an edge catching light.
const vec3 GLASS_DAY[4] = vec3[4](
    vec3(0.800, 0.835, 0.910),
    vec3(0.870, 0.896, 0.950),
    vec3(0.929, 0.945, 0.975),
    vec3(0.985, 0.990, 1.000)
);

// The light by day: a faint wash of sky blue, close to the frosted glass around it.
const vec3 LIGHT_DAY[3] = vec3[3](
    vec3(0.835, 0.870, 0.950),
    vec3(0.745, 0.815, 0.965),
    vec3(0.900, 0.925, 0.985)
);

// How much of the glass the light takes over at most, by night and by day: the folds always stay visible through it.
const vec2 LIGHT_REACH = vec2(0.78, 0.6);

// Where the light source sits, in units of the screen height from the lower left corner, scaled by the aspect in x.
const vec2 SOURCE = vec2(0.5, -0.12);

/**
 * Bit mixing hash over the integer lattice. A sine based hash loses precision once the folded coordinates grow large,
 * which shows as grain across the whole image.
 */
vec2 hash(vec2 p) {
    uvec2 lattice = uvec2(ivec2(floor(p)));
    uint h = (lattice.x * 0x27d4eb2du) ^ (lattice.y * 0x165667b1u);
    h = (h ^ (h >> 15u)) * 0x2545f491u;
    float a = float((h >> 8u) & 0xffffu) / 32768.0 - 1.0;
    h = (h ^ (h >> 13u)) * 0x27d4eb2du;
    float b = float((h >> 8u) & 0xffffu) / 32768.0 - 1.0;
    return vec2(a, b);
}

/** Simplex gradient noise in two dimensions, roughly in [-1, 1]. */
float gradientNoise(vec2 p) {
    const float K1 = 0.366025404;
    const float K2 = 0.211324865;

    vec2 lattice = floor(p + (p.x + p.y) * K1);
    vec2 a = p - lattice + (lattice.x + lattice.y) * K2;
    float m = step(a.y, a.x);
    vec2 o = vec2(m, 1.0 - m);
    vec2 b = a - o + K2;
    vec2 c = a - 1.0 + 2.0 * K2;

    vec3 falloff = max(0.5 - vec3(dot(a, a), dot(b, b), dot(c, c)), 0.0);
    vec3 contribution = falloff * falloff * falloff * falloff
        * vec3(dot(a, hash(lattice)), dot(b, hash(lattice + o)), dot(c, hash(lattice + 1.0)));
    return 70.0 * (contribution.x + contribution.y + contribution.z);
}

/**
 * Fractal sum of noise octaves, two or three as the renderer allows. Written out rather than as a loop: a software
 * renderer runs a loop with an early exit for every pixel at the cost of its longest path.
 */
float fbm(vec2 p) {
    float sum = 0.5 * gradientNoise(p);
    p = FOLD * p;
    sum += 0.25 * gradientNoise(p);
    if (uOctaves > 2) {
        p = FOLD * p;
        sum += detail * 0.125 * gradientNoise(p);
    }
    return sum;
}

/** The weight of the third octave in a frame of the stack. */
float detailOf(float frameIndex) {
    return clamp(uDetail + frameIndex * uDetailStep, 0.0, 1.0);
}

/** Blends two colors with a smooth step. */
vec3 smoothBlend(vec3 from, vec3 to, float blend) {
    return mix(from, to, blend * blend * (3.0 - 2.0 * blend));
}

/**
 * Samples a ramp of four colors with smooth steps between the stops. The stop is chosen by comparison rather than by
 * an index into the array, which a software renderer can only resolve pixel by pixel.
 */
vec3 ramp4(const vec3 stops[4], float t) {
    float position = clamp(t, 0.0, 1.0) * 3.0;
    if (position < 1.0) {
        return smoothBlend(stops[0], stops[1], position);
    }
    return position < 2.0 ? smoothBlend(stops[1], stops[2], position - 1.0) : smoothBlend(stops[2], stops[3], min(position - 2.0, 1.0));
}

/** Samples a ramp of three colors with smooth steps between the stops, chosen by comparison as in ramp4. */
vec3 ramp3(const vec3 stops[3], float t) {
    float position = clamp(t, 0.0, 1.0) * 2.0;
    return position < 1.0 ? smoothBlend(stops[0], stops[1], position) : smoothBlend(stops[1], stops[2], min(position - 1.0, 1.0));
}

float dither(vec2 fragment) {
    return fract(sin(dot(fragment, vec2(12.9898, 78.233))) * 43758.5453) - 0.5;
}

/** The two warps of the fold field at a point and a time: the folds of a viscous mass, drifting as it turns over. */
vec2 warp(vec2 p, float t) {
    vec2 q = vec2(fbm(p + vec2(0.0, t)), fbm(p + vec2(5.2, 1.3) - vec2(t * 0.7, 0.0)));
    return vec2(fbm(p + 2.2 * q + vec2(1.7, 9.2) + 0.6 * t), fbm(p + 2.2 * q + vec2(8.3, 2.8) - 0.4 * t));
}

/** The height of the fold field at a point, warped by its warp there. */
float foldHeight(vec2 p, vec2 r) {
    return 0.5 + 0.55 * fbm(p + 1.9 * r);
}

/**
 * The color of the glass at a pixel of a frame, from the fold height there and its slope: the change of the height
 * from one pixel to the next, across and up.
 */
vec3 shade(vec2 fragment, float height, vec2 slope) {
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    vec2 uv = fragment / uResolution.y;

    // Light: strongest at the source, fading outward, carried a little along the folds.
    // On a portrait screen the card covers the middle, so the light rises from below it instead of shining through it.
    vec2 source = aspect < 1.0 ? vec2(0.5 * aspect, -0.16) : vec2(SOURCE.x * aspect, SOURCE.y);
    float distanceToSource = length((uv - source) * vec2(0.9, 1.25));
    // The light falls off quickly and never reaches full strength, so it stays a glow in the glass below the card.
    float light = clamp(0.95 - distanceToSource * 1.5 + 0.22 * (height - 0.5), 0.0, 1.0);
    light = light * light * (3.0 - 2.0 * light);

    // The palette is night or day, never between, so only the ramps of the one drawn are sampled.
    bool day = uDay > 0.5;
    vec3 color = day ? ramp4(GLASS_DAY, height * 0.8 - 0.02) : ramp4(GLASS, height * 0.8 - 0.02);
    // The light shines through the glass: the folds stay visible inside it, lit from within.
    float depth = mix(0.55 + 0.7 * height, 0.86 + 0.2 * height, uDay);
    vec3 lit = (day ? ramp3(LIGHT_DAY, smoothstep(0.3, 1.0, light)) : ramp3(LIGHT, smoothstep(0.3, 1.0, light))) * depth;
    color = mix(color, lit, smoothstep(0.08, 0.9, light) * mix(LIGHT_REACH.x, LIGHT_REACH.y, uDay));

    // Light on the crests of the folds: the normal comes from the slope of the height field.
    vec3 normal = normalize(vec3(-slope.x, -slope.y, 7.0 / uResolution.y));
    vec3 lamp = normalize(vec3(-0.45, 0.6, 0.65));
    float specular = pow(max(dot(normal, lamp), 0.0), 10.0);
    color += specular * mix(vec3(0.62, 0.68, 0.80), vec3(0.85, 0.94, 1.0), light) * mix(0.2, 0.12, uDay);

    // A quiet falloff toward the corners keeps the eye on the form and the light.
    vec2 centered = fragment / uResolution - 0.5;
    color *= mix(0.86, 0.93, uDay) + mix(0.14, 0.07, uDay) * (1.0 - smoothstep(0.35, 0.95, length(centered * vec2(aspect * 0.8, 1.0))));

    // Eight bits per channel over ramps this shallow band visibly; one step of noise removes it.
    return color + dither(fragment) / 255.0;
}
`;

/**
 * Fragment shader of the background in one pass.
 *
 * @remarks
 * The surface is a viscous mass folded by twice domain-warped fractal noise: warping the coordinates of the noise by
 * noise again gives slow, rolling folds of molten glass rather than the bands of water. The mass drifts slowly, so the
 * folds turn over without ever repeating visibly.
 *
 * Color comes from two fields. The fold height samples an ink ramp, from the shadow inside a fold to the cool gray
 * of an edge. The light field is strongest at the source below the screen and fades outward quickly; it tints the
 * ink toward the blue of the mark and never past it, and it never takes over more than part of the glass, so the folds
 * stay visible inside it and nothing reads as a bright spot behind the page. The form sits in the middle and the
 * light rises from below it, so the glow frames the card instead of shining through its text. By day the same fields
 * run on a frosted, pale ramp with an even fainter light, and the specular term is quieter. The pre-rendered still
 * images are this shader's frozen frame by night.
 *
 * The folds read as glass because they catch light: the normal of the fold surface comes from the slope of its height,
 * and a tight specular term puts a highlight on every crest. Here the slope comes from screen-space derivatives, which
 * cost no extra noise evaluation but hold for a block of two by two pixels: on a buffer smaller than the screen those
 * blocks show as squares crawling along the highlights.
 *
 * The octave count is a uniform rather than a constant, because the renderer lowers it when the measured frame time
 * says the device cannot keep up.
 *
 * That is why this single pass is only the fallback where the context cannot draw into float textures, which the three
 * passes below need. It draws one frame onto the canvas, or a stack of frames like the library describes; stacked
 * frames have an even height, so no two by two block of pixels, over which the derivatives of the highlight are taken,
 * straddles two frames.
 */
export const glassFragmentShader = `${glassLibrary}
void main(void) {
    float frameIndex = floor(gl_FragCoord.y / uFrameHeight);
    vec2 fragment = vec2(gl_FragCoord.x, gl_FragCoord.y - frameIndex * uFrameHeight);
    vec2 p = fragment / uResolution.y * 0.72;
    float t = (uTime + frameIndex * uFrameStep) * 0.045;
    detail = detailOf(frameIndex);
    float height = foldHeight(p, warp(p, t));
    fragColor = vec4(shade(fragment, height, vec2(dFdx(height), dFdy(height))), 1.0);
}
`;

/**
 * The first of the three passes that draw the background: the fold field's warp, on a coarse grid.
 *
 * @remarks
 * The warp is four of the five noise sums per pixel and changes slowly across the screen, so it is drawn on a grid a
 * quarter of the frame's size each way, `uWarpSize` cells per frame, and the next pass reads it back with smoothing
 * between the cells. That keeps the folds and their motion as they are at about a third of the cost.
 */
export const glassWarpShader = `${glassLibrary}
uniform vec2 uWarpSize;

void main(void) {
    float frameIndex = floor(gl_FragCoord.y / uWarpSize.y);
    vec2 cell = vec2(gl_FragCoord.x, gl_FragCoord.y - frameIndex * uWarpSize.y);
    vec2 fragment = cell * uResolution / uWarpSize;
    vec2 p = fragment / uResolution.y * 0.72;
    float t = (uTime + frameIndex * uFrameStep) * 0.045;
    detail = detailOf(frameIndex);
    fragColor = vec4(warp(p, t), 0.0, 1.0);
}
`;

/**
 * The second pass: the fold height of every pixel, warped by the coarse warp read back with smoothing, and never across
 * two stacked frames.
 */
export const glassHeightShader = `${glassLibrary}
uniform sampler2D uWarp;
uniform float uFrames;

void main(void) {
    float frameIndex = floor(gl_FragCoord.y / uFrameHeight);
    vec2 fragment = vec2(gl_FragCoord.x, gl_FragCoord.y - frameIndex * uFrameHeight);
    vec2 p = fragment / uResolution.y * 0.72;
    vec2 within = fragment / uResolution;
    float halfCell = 0.5 / float(textureSize(uWarp, 0).y);
    float v = clamp((frameIndex + within.y) / uFrames, frameIndex / uFrames + halfCell, (frameIndex + 1.0) / uFrames - halfCell);
    vec2 r = texture(uWarp, vec2(within.x, v)).xy;
    detail = detailOf(frameIndex);
    fragColor = vec4(foldHeight(p, r), 0.0, 0.0, 1.0);
}
`;

/**
 * The last pass: the color of every pixel from its height and the heights beside it.
 *
 * @remarks
 * The slope comes from the neighbors' heights on either side rather than from screen-space derivatives: those are taken
 * once per block of two by two pixels, by graphics cards and software renderers alike, and on a small buffer, scaled
 * up, the blocks would show as squares in the highlights.
 */
export const glassShadeShader = `${glassLibrary}
uniform sampler2D uHeight;

void main(void) {
    float frameIndex = floor(gl_FragCoord.y / uFrameHeight);
    vec2 fragment = vec2(gl_FragCoord.x, gl_FragCoord.y - frameIndex * uFrameHeight);
    ivec2 at = ivec2(gl_FragCoord.xy);
    int width = int(uResolution.x);
    int bottom = int(frameIndex * uFrameHeight);
    int top = bottom + int(uFrameHeight) - 1;
    ivec2 left = ivec2(max(at.x - 1, 0), at.y);
    ivec2 right = ivec2(min(at.x + 1, width - 1), at.y);
    ivec2 below = ivec2(at.x, max(at.y - 1, bottom));
    ivec2 above = ivec2(at.x, min(at.y + 1, top));
    float height = texelFetch(uHeight, at, 0).r;
    vec2 slope = vec2(
        (texelFetch(uHeight, right, 0).r - texelFetch(uHeight, left, 0).r) / float(max(right.x - left.x, 1)),
        (texelFetch(uHeight, above, 0).r - texelFetch(uHeight, below, 0).r) / float(max(above.y - below.y, 1))
    );
    fragColor = vec4(shade(fragment, height, slope), 1.0);
}
`;

/**
 * The frost of the glass panes over the background where the processor draws: a blur and a saturation, the way the
 * panes' backdrop filter has them, painted into the background under each pane.
 *
 * @remarks
 * A backdrop filter over a background that moves is computed again on every frame, by the compositor, at the screen's
 * full size; where that runs on the processor it costs more than the background itself. The background knows where
 * the panes lie, so it blurs its own small frames there instead and the panes keep only their translucent fill.
 *
 * Frost is soft, so it is blurred at half the frame's size and laid back at full size with smoothing, in three modes
 * of `uMode`, each over one pane:
 * - 0, across: reads the frame with smoothing at the corner of every two by two pixels, which halves it, and blurs
 *   across over `uReach` half pixels to either side with the Gaussian weights `uWeights`;
 * - 1, up: blurs that result upward the same way;
 * - 2, lay: reads the blur back at full size with smoothing inside the pane's rounded corners (`uRect`, `uRadius`),
 *   applies `uSaturation` as the CSS saturate filter does and lays `uTint`, a color and its opacity, over it: the
 *   tint of a tile that lies behind a pane, which the pane's own frost then blurs as its backdrop filter would.
 *
 * No mode reads across two frames of the stack.
 */
export const glassFrostShader = `${glassLibrary}
uniform sampler2D uImage;
uniform int uMode;
uniform int uReach;
uniform float uWeights[25];
uniform float uSaturation;
uniform vec4 uRect;
uniform float uRadius;
uniform vec4 uTint;

void main(void) {
    vec2 size = vec2(textureSize(uImage, 0));
    float halfHeight = uFrameHeight * 0.5;
    if (uMode == 2) {
        float frameIndex = floor(gl_FragCoord.y / uFrameHeight);
        vec2 fragment = vec2(gl_FragCoord.x, gl_FragCoord.y - frameIndex * uFrameHeight);
        vec2 halfSize = 0.5 * uRect.zw;
        vec2 corner = abs(fragment - uRect.xy - halfSize) - halfSize + uRadius;
        if (length(max(corner, 0.0)) > uRadius) {
            discard;
        }
        vec2 source = vec2(fragment.x * 0.5, clamp(fragment.y * 0.5, 0.5, halfHeight - 0.5) + frameIndex * halfHeight);
        vec3 blurred = texture(uImage, source / size).rgb;
        float s = uSaturation;
        mat3 saturation = mat3(
            0.213 + 0.787 * s, 0.213 - 0.213 * s, 0.213 - 0.213 * s,
            0.715 - 0.715 * s, 0.715 + 0.285 * s, 0.715 - 0.715 * s,
            0.072 - 0.072 * s, 0.072 - 0.072 * s, 0.072 + 0.928 * s);
        fragColor = vec4(mix(clamp(saturation * blurred, 0.0, 1.0), uTint.rgb, uTint.a), 1.0);
        return;
    }
    float frameIndex = floor(gl_FragCoord.y / halfHeight);
    vec2 cell = vec2(gl_FragCoord.x, gl_FragCoord.y - frameIndex * halfHeight);
    vec3 sum;
    if (uMode == 0) {
        float y = frameIndex * uFrameHeight + 2.0 * cell.y;
        float right = size.x - 1.0;
        sum = texture(uImage, vec2(2.0 * cell.x, y) / size).rgb * uWeights[0];
        for (int offset = 1; offset <= uReach; offset++) {
            float reach = 2.0 * float(offset);
            sum += uWeights[offset] * (
                texture(uImage, vec2(clamp(2.0 * cell.x + reach, 1.0, right), y) / size).rgb
                + texture(uImage, vec2(clamp(2.0 * cell.x - reach, 1.0, right), y) / size).rgb);
        }
    } else {
        ivec2 at = ivec2(gl_FragCoord.xy);
        int bottom = int(frameIndex * halfHeight);
        int top = bottom + int(halfHeight) - 1;
        sum = texelFetch(uImage, at, 0).rgb * uWeights[0];
        for (int offset = 1; offset <= uReach; offset++) {
            sum += uWeights[offset] * (
                texelFetch(uImage, ivec2(at.x, min(at.y + offset, top)), 0).rgb
                + texelFetch(uImage, ivec2(at.x, max(at.y - offset, bottom)), 0).rgb);
        }
    }
    fragColor = vec4(sum, 1.0);
}
`;

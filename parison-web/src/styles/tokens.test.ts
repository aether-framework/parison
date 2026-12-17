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

/*
 * Checks the colors and the type scale of the theme variables against the values actually written in tokens.css: the
 * state marks and cobalt as one categorical palette (lightness band, chroma floor, separation under protanopia and
 * deuteranopia, separation in normal vision, 3:1 against the card and the glass), the identity colors likewise and at
 * 3:1 against their own tile, 4.5:1 for every text color on both kinds of glass, the foreground on every wash, that no
 * variable that existed before has gone, and that no size of the type scale is under 12 px.
 *
 * The color math follows the categorical palette checks of a data-visualization style guide: OKLab and OKLCH from
 * linear sRGB, Machado, Oliveira and Fernandes (2009) at severity 1 for the color vision deficiencies, differences as
 * the Euclidean OKLab distance times 100, and the WCAG 2 contrast ratio.
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, it } from "node:test";

import { IDENTITY_COLORS, identitiesFor, identityColor, OTHER_IDENTITY, SHELL_IDENTITY, SHELL_IDENTITY_COLORS } from "../lib/palette.ts";

/** A color as linear sRGB, each channel from 0 to 1. */
type Linear = readonly [number, number, number];

/** The stylesheet under test. */
const CSS = readFileSync(new URL("./tokens.css", import.meta.url), "utf8").replace(/\/\*[\s\S]*?\*\//g, "");

/**
 * Reads the declarations of the first rule with exactly this selector.
 *
 * @param selector - the selector, as written
 * @returns the variables of the rule, by name
 */
function block(selector: string): Map<string, string> {
  const start = CSS.search(new RegExp(`(^|\\n)${selector.replace(".", "\\.")}\\s*\\{`));
  assert.ok(start >= 0, `no rule for ${selector}`);
  const open = CSS.indexOf("{", start);
  const body = CSS.slice(open + 1, CSS.indexOf("}", open));
  const variables = new Map<string, string>();
  for (const match of body.matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)) {
    variables.set(match[1] ?? "", (match[2] ?? "").trim());
  }
  return variables;
}

/** The light theme. */
const LIGHT = block(":root");
/** The dark theme, which overrides the light one. */
const DARK = new Map([...LIGHT, ...block(".dark")]);
/** The variables both themes share. */
const SHARED = (() => {
  const all = [...CSS.matchAll(/(^|\n):root\s*\{([^}]*)\}/g)];
  assert.equal(all.length, 2, "expected the light theme and one shared :root rule");
  const variables = new Map<string, string>();
  for (const match of (all[1]?.[2] ?? "").matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)) {
    variables.set(match[1] ?? "", (match[2] ?? "").trim());
  }
  return variables;
})();

/**
 * Resolves a variable to a hex color, following `var()` references through the theme and the shared rule.
 *
 * @param theme - the theme's variables
 * @param name - the variable
 * @returns the hex color
 */
function hex(theme: Map<string, string>, name: string): string {
  const value = theme.get(name) ?? SHARED.get(name);
  assert.ok(value !== undefined, `${name} is not defined`);
  const reference = /^var\((--[\w-]+)\)$/.exec(value);
  if (reference !== null) {
    return hex(theme, reference[1] ?? "");
  }
  assert.match(value, /^#[0-9a-f]{6}$/i, `${name} is not a hex color: ${value}`);
  return value.toLowerCase();
}

/**
 * Converts an sRGB channel to linear light.
 *
 * @param channel - the channel, from 0 to 1
 * @returns the linear channel
 */
function toLinear(channel: number): number {
  return channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4;
}

/**
 * Converts a linear channel to sRGB.
 *
 * @param channel - the linear channel
 * @returns the sRGB channel, clamped to 0 to 1
 */
function fromLinear(channel: number): number {
  const c = Math.max(0, Math.min(1, channel));
  return c <= 0.0031308 ? 12.92 * c : 1.055 * c ** (1 / 2.4) - 0.055;
}

/**
 * Reads a hex color as linear sRGB.
 *
 * @param color - the hex color
 * @returns the linear channels
 */
function linear(color: string): Linear {
  const digits = color.replace("#", "");
  return [0, 2, 4].map((i) => toLinear(parseInt(digits.slice(i, i + 2), 16) / 255)) as unknown as Linear;
}

/**
 * Converts linear sRGB to OKLab.
 *
 * @param rgb - the linear channels
 * @returns L, a and b
 */
function oklab([r, g, b]: Linear): Linear {
  const l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
  const m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
  const s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
  return [
    0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s,
    1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s,
    0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s,
  ];
}

/**
 * Converts OKLab to a hex color.
 *
 * @param lab - L, a and b
 * @returns the hex color
 */
function fromOklab([L, a, b]: Linear): string {
  const l = (L + 0.3963377774 * a + 0.2158037573 * b) ** 3;
  const m = (L - 0.1055613458 * a - 0.0638541728 * b) ** 3;
  const s = (L - 0.0894841775 * a - 1.291485548 * b) ** 3;
  const rgb = [
    4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
    -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
    -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s,
  ];
  return `#${rgb.map((c) => Math.round(fromLinear(c) * 255).toString(16).padStart(2, "0")).join("")}`;
}

/** The color vision deficiency simulations of Machado, Oliveira and Fernandes (2009) at severity 1, on linear sRGB. */
const DEFICIENCIES: Record<"protan" | "deutan", readonly Linear[]> = {
  protan: [
    [0.152286, 1.052583, -0.204868],
    [0.114503, 0.786281, 0.099216],
    [-0.003882, -0.048116, 1.051998],
  ],
  deutan: [
    [0.367322, 0.860646, -0.227968],
    [0.280085, 0.672501, 0.047413],
    [-0.01182, 0.04294, 0.968881],
  ],
};

/**
 * How a color looks with a color vision deficiency.
 *
 * @param color - the hex color
 * @param kind - the deficiency
 * @returns the simulated linear channels
 */
function simulate(color: string, kind: "protan" | "deutan"): Linear {
  const [r, g, b] = linear(color);
  return DEFICIENCIES[kind].map(([x, y, z]) => Math.max(0, Math.min(1, x * r + y * g + z * b))) as unknown as Linear;
}

/**
 * The difference of two colors: the Euclidean OKLab distance times 100.
 *
 * @param one - a hex color
 * @param other - another hex color
 * @param kind - the deficiency to simulate, or none for normal vision
 * @returns the difference
 */
function difference(one: string, other: string, kind?: "protan" | "deutan"): number {
  const a = oklab(kind === undefined ? linear(one) : simulate(one, kind));
  const b = oklab(kind === undefined ? linear(other) : simulate(other, kind));
  return 100 * Math.hypot(a[0] - b[0], a[1] - b[1], a[2] - b[2]);
}

/**
 * The WCAG 2 contrast ratio of two colors.
 *
 * @param one - a hex color
 * @param other - another hex color
 * @returns the ratio, from 1 to 21
 */
function contrast(one: string, other: string): number {
  const luminance = (color: string): number => {
    const [r, g, b] = linear(color);
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
  };
  const [high, low] = [luminance(one), luminance(other)].sort((x, y) => y - x);
  return ((high ?? 0) + 0.05) / ((low ?? 0) + 0.05);
}

/**
 * Mixes two colors in OKLab, as CSS `color-mix(in oklab, one share%, other)` does.
 *
 * @param one - the first hex color
 * @param share - the first color's share, from 0 to 1
 * @param other - the second hex color
 * @returns the mixed hex color
 */
function mix(one: string, share: number, other: string): string {
  const a = oklab(linear(one));
  const b = oklab(linear(other));
  return fromOklab([0, 1, 2].map((i) => (a[i] ?? 0) * share + (b[i] ?? 0) * (1 - share)) as unknown as Linear);
}

/**
 * Lays a translucent color over an opaque one, as a browser composites it: the channels blended in sRGB.
 *
 * @param one - the translucent hex color
 * @param alpha - its opacity, from 0 to 1
 * @param below - the opaque hex color below it
 * @returns the composited hex color
 */
function composite(one: string, alpha: number, below: string): string {
  const channels = (color: string): number[] => [1, 3, 5].map((i) => parseInt(color.slice(i, i + 2), 16));
  const top = channels(one);
  const bottom = channels(below);
  return `#${top.map((c, i) => Math.round(c * alpha + (bottom[i] ?? 0) * (1 - alpha)).toString(16).padStart(2, "0")).join("")}`;
}

/** The share of the identity color in a module's tile: `color-mix(in oklab, <identity> 16%, transparent)`. */
const IDENTITY_TILE_SHARE = 0.16;

/**
 * Checks a categorical palette: every color inside the lightness band and above the chroma floor, every pair at
 * least 8 apart under protanopia and deuteranopia and 15 apart in normal vision, and every color at least 3:1
 * against each surface.
 *
 * @param palette - the hex colors
 * @param band - the lowest and highest OKLCH lightness
 * @param surfaces - the hex colors the marks stand on
 */
function assertCategorical(palette: readonly string[], band: readonly [number, number], surfaces: readonly string[]): void {
  for (const color of palette) {
    const [L, a, b] = oklab(linear(color));
    assert.ok(L >= band[0] && L <= band[1], `${color}: lightness ${L.toFixed(3)} outside ${band[0]}–${band[1]}`);
    assert.ok(Math.hypot(a, b) >= 0.1, `${color}: chroma ${Math.hypot(a, b).toFixed(3)} reads gray`);
    for (const surface of surfaces) {
      assert.ok(contrast(color, surface) >= 3, `${color} on ${surface}: ${contrast(color, surface).toFixed(2)}:1`);
    }
  }
  palette.forEach((one, i) => {
    for (const other of palette.slice(i + 1)) {
      for (const kind of ["protan", "deutan"] as const) {
        const d = difference(one, other, kind);
        assert.ok(d >= 8, `${one} and ${other} are ${d.toFixed(1)} apart (${kind})`);
      }
      const d = difference(one, other);
      assert.ok(d >= 15, `${one} and ${other} are ${d.toFixed(1)} apart in normal vision`);
    }
  });
}

/** The five states with their own hue. */
const STATES = ["missing", "progress", "outdated", "problem", "done"] as const;

describe("theme variables", () => {
  const themes = [
    { name: "light", theme: LIGHT, band: [0.43, 0.78] as const },
    { name: "dark", theme: DARK, band: [0.48, 0.7] as const },
  ];

  for (const { name, theme, band } of themes) {
    describe(`${name} theme`, () => {
      const surfaces = [hex(theme, "--card"), hex(theme, "--glass-solid")];

      it("keeps the state marks and cobalt apart as one categorical palette", () => {
        assertCategorical([...STATES.map((state) => hex(theme, `--state-${state}`)), hex(theme, "--primary")], band, surfaces);
      });

      it("keeps the module identity colors apart and matches the palette module", () => {
        const identities = [1, 2, 3, 4].map((slot) => hex(theme, `--identity-${slot}`));
        assertCategorical(identities, band, surfaces);
        assert.deepEqual(identities, name === "light" ? IDENTITY_COLORS.light : IDENTITY_COLORS.dark);
      });

      it("keeps every identity icon at 3:1 against its own tile", () => {
        // The tile is the identity at 16 % over whatever lies below it, the card or the solid glass. A browser
        // composites the translucent fill in sRGB; the OKLab mix is checked too, as it comes out a little lighter.
        for (const slot of [1, 2, 3, 4]) {
          const identity = hex(theme, `--identity-${slot}`);
          for (const surface of surfaces) {
            for (const tile of [composite(identity, IDENTITY_TILE_SHARE, surface), mix(identity, IDENTITY_TILE_SHARE, surface)]) {
              const ratio = contrast(identity, tile);
              assert.ok(ratio >= 3, `--identity-${slot} ${identity} on its tile ${tile} over ${surface}: ${ratio.toFixed(2)}:1`);
            }
          }
        }
      });

      it("keeps Parison's own identity at 3:1 against the glass and its tile, and matches the palette module", () => {
        const shell = hex(theme, "--identity-shell");
        assert.equal(shell, name === "light" ? SHELL_IDENTITY_COLORS.light : SHELL_IDENTITY_COLORS.dark);
        for (const surface of surfaces) {
          assert.ok(contrast(shell, surface) >= 3, `--identity-shell ${shell} on ${surface}`);
          for (const tile of [composite(shell, IDENTITY_TILE_SHARE, surface), mix(shell, IDENTITY_TILE_SHARE, surface)]) {
            assert.ok(contrast(shell, tile) >= 3, `--identity-shell ${shell} on its tile ${tile}`);
          }
        }
      });

      it("gives every text color at least 4.5:1 on both kinds of glass", () => {
        const texts = [
          "--foreground",
          "--text-secondary",
          "--muted-foreground",
          ...STATES.map((state) => `--state-${state}-text`),
          "--state-unsaved-text",
          "--state-offline-text",
          "--state-readonly-text",
        ];
        for (const text of texts) {
          for (const surface of surfaces) {
            const ratio = contrast(hex(theme, text), surface);
            assert.ok(ratio >= 4.5, `${text} on ${surface}: ${ratio.toFixed(2)}:1`);
          }
        }
      });

      it("orders the three steps of text from the strongest to the quietest", () => {
        const solid = hex(theme, "--glass-solid");
        const steps = ["--foreground", "--text-secondary", "--muted-foreground"].map((text) => contrast(hex(theme, text), solid));
        assert.ok((steps[0] ?? 0) > (steps[1] ?? 0) && (steps[1] ?? 0) > (steps[2] ?? 0), `steps: ${steps.join(", ")}`);
      });

      it("keeps the foreground readable on every wash", () => {
        const share = name === "light" ? 0.1 : 0.16;
        const solid = hex(theme, "--glass-solid");
        for (const state of [...STATES, "readonly"]) {
          assert.equal(theme.get(`--state-${state}-wash`), `color-mix(in oklab, var(--state-${state}) ${share * 100}%, var(--glass-solid))`);
          const wash = mix(hex(theme, `--state-${state}`), share, solid);
          const ratio = contrast(hex(theme, "--foreground"), wash);
          assert.ok(ratio >= 12, `foreground on the ${state} wash ${wash}: ${ratio.toFixed(2)}:1`);
        }
      });
    });
  }

  it("points the borrowed states and the warning at their hues", () => {
    assert.equal(SHARED.get("--state-unsaved"), "var(--state-progress)");
    assert.equal(SHARED.get("--state-offline"), "var(--state-outdated)");
    assert.equal(SHARED.get("--state-readonly"), "var(--muted-foreground)");
    assert.equal(LIGHT.get("--warning"), "var(--state-outdated)");
    assert.equal(DARK.get("--warning"), "var(--state-outdated)");
  });

  it("keeps every variable that existed before, in both themes", () => {
    const earlier = [
      "--radius", "--background", "--foreground", "--card", "--card-foreground", "--primary", "--primary-foreground",
      "--secondary", "--secondary-foreground", "--muted", "--muted-foreground", "--accent", "--accent-foreground",
      "--destructive", "--destructive-foreground", "--border", "--input", "--field-edge", "--ring", "--accent-text",
      "--live", "--warning", "--rail", "--rail-foreground", "--rail-muted", "--rail-raised", "--pane-fill",
      "--pane-edge", "--pane-tile", "--glass-fill", "--glass-fill-strong", "--glass-edge", "--glass-shine",
      "--glass-hover", "--glass-selected", "--glass-solid",
    ];
    for (const name of earlier) {
      assert.ok(LIGHT.has(name), `${name} is missing from the light theme`);
      assert.ok(name === "--radius" || block(".dark").has(name), `${name} is missing from the dark theme`);
    }
  });

  it("sets no size of the type scale under 12 px, in rising order", () => {
    const sizes = ["caption", "ui", "heading", "reading", "title", "feature", "count", "display"].map((step) => {
      const value = SHARED.get(`--text-${step}`) ?? "";
      assert.match(value, /^\d*\.?\d+rem$/, `--text-${step}: ${value}`);
      assert.ok(SHARED.has(`--text-${step}--line-height`) && SHARED.has(`--text-${step}--font-weight`), `--text-${step}`);
      return parseFloat(value) * 16;
    });
    assert.deepEqual(sizes, [12, 13, 15, 15, 17, 19, 22, 28]);
  });
});

describe("identity colors", () => {
  it("gives the first four modules their slot and every other module the neutral ink", () => {
    assert.equal(identityColor(0), "var(--identity-1)");
    assert.equal(SHELL_IDENTITY, "var(--identity-shell)");
    assert.equal(identityColor(3), "var(--identity-4)");
    assert.equal(identityColor(4), OTHER_IDENTITY);
    assert.equal(identityColor(-1), OTHER_IDENTITY);
    assert.equal(identityColor(1.5), OTHER_IDENTITY);
  });

  it("assigns by the sorted module ids", () => {
    const identityOf = identitiesFor(["core.translation", "core.maps", "core.maps"]);
    assert.equal(identityOf("core.maps"), "var(--identity-1)");
    assert.equal(identityOf("core.translation"), "var(--identity-2)");
    assert.equal(identityOf("core.unknown"), OTHER_IDENTITY);
  });
});

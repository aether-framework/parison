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

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { pickClip, pickScreenshot } from "./releases.ts";
import type { ReleaseClip, ReleaseClipVariant, ReleaseScreenshot, ReleaseScreenshotVariant } from "./types.ts";

function variant(language: string | null, theme: "light" | "dark", url?: string): ReleaseScreenshotVariant {
  const name = `bulk${language === null ? "" : `.${language}`}${theme === "dark" ? ".dark" : ""}.png`;
  return { language, theme, url: url ?? `/api/v1/releases/acme.herald/screenshots/${name}?v=0a1b`, mediaType: "image/png" };
}

function shot(...variants: ReleaseScreenshotVariant[]): ReleaseScreenshot {
  return { name: "bulk", alt: { text: "Three pages", translations: {} }, width: 1440, height: 900, variants };
}

describe("picking a screenshot variant", () => {
  const full = shot(variant(null, "light"), variant(null, "dark"), variant("de", "light"), variant("de", "dark"));

  it("takes the person's language and theme", () => {
    assert.equal(pickScreenshot(full, "de", "dark")?.url, "/api/v1/releases/acme.herald/screenshots/bulk.de.dark.png?v=0a1b");
    assert.equal(pickScreenshot(full, "de-AT", "light")?.language, "de");
  });

  it("falls back to the owner's own language, and to the light theme within a language", () => {
    assert.equal(pickScreenshot(full, "ja", "dark")?.url, "/api/v1/releases/acme.herald/screenshots/bulk.dark.png?v=0a1b");
    const lightOnly = shot(variant(null, "light"), variant("de", "light"));
    assert.equal(pickScreenshot(lightOnly, "de", "dark")?.language, "de");
    assert.equal(pickScreenshot(lightOnly, "de", "dark")?.theme, "light");
  });

  it("answers null without a screenshot, so the illustration shows", () => {
    assert.equal(pickScreenshot(undefined, "de", "light"), null);
  });

  it("never follows a listed path outside the screenshot endpoint", () => {
    const foreign = shot(variant(null, "light", "https://example.com/bulk.png"));
    assert.equal(pickScreenshot(foreign, "en", "light"), null);
  });
});

describe("picking a clip variant", () => {
  const variant = (language: string | null, theme: "light" | "dark", url = `/api/v1/releases/acme.maps/clips/water${language === null ? "" : `.${language}`}${theme === "dark" ? ".dark" : ""}.webm?v=1a`): ReleaseClipVariant => ({
    language,
    theme,
    url,
    mediaType: "video/webm",
    size: 1_500_000,
    durationMillis: 9000,
    poster: url.replace(".webm", ".poster.webp"),
    posterType: "image/webp",
  });
  const clip = (variants: readonly ReleaseClipVariant[]): ReleaseClip => ({
    name: "water",
    alt: { text: "Water", translations: {} },
    transcript: { text: "It plays.", translations: {} },
    width: 1440,
    height: 900,
    durationMillis: 9000,
    variants,
  });

  it("takes the person's language and theme by the rule of a screenshot", () => {
    const full = clip([variant(null, "light"), variant(null, "dark"), variant("de", "light")]);

    assert.equal(pickClip(full, "de", "dark")?.url, "/api/v1/releases/acme.maps/clips/water.de.webm?v=1a");
    assert.equal(pickClip(full, "ja", "dark")?.theme, "dark");
    assert.equal(pickClip(undefined, "en", "light"), null);
  });

  it("never follows a video or poster outside the clip endpoint", () => {
    const foreign = clip([{ ...variant(null, "light"), url: "https://example.com/water.webm" }, { ...variant("de", "light"), poster: "/api/v1/modules/x" }]);

    assert.equal(pickClip(foreign, "de", "light"), null);
  });
});

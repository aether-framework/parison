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
 * Tests of the Map module's live demo: its script finds every place it points at in the real view, in each language,
 * and its map is stored in parts with the way through the dunes.
 *
 * @packageDocumentation
 */

import { checkDemo } from "@parison/module-sdk/host";
import { decodeGridChunk } from "@parison/module-sdk";
import { renderDemo } from "@parison/module-sdk/testing";
import { describe, expect, test } from "vitest";

import { DEMOS, paintPathDemo } from "./demo.ts";
import definition from "./index.ts";

describe("the Map module's live demo", () => {
  test("paint a path is a valid demo with a real sheet and a map stored in parts", () => {
    const value = paintPathDemo.value;
    expect(checkDemo(value)).toEqual([]);
    expect(value.document?.parted).toBe(true);
    expect([...(value.assets?.[0]?.bytes.slice(1, 4) ?? [])]).toEqual([0x50, 0x4e, 0x47]);
    const content = value.document?.content as { readonly parts: Readonly<Record<string, { readonly cells: string }>> };
    const cells = decodeGridChunk(content.parts["tiles/ground/0,0"]?.cells ?? "");
    // The middle cell of the map lies on the trodden way the bucket fills.
    expect(cells?.[4 * 32 + 7]).toBe(2);
  });

  for (const language of ["en", "de", "ja"]) {
    test(`paint a path points at the dock, the cobblestones, the bucket and the map (${language})`, async () => {
      const run = await renderDemo(definition, DEMOS.paintPath, { language });
      expect((await run.play()).status).toBe("done");
      // The script chose a tile and the bucket fill in the real rail; the browser test of the shell sees the stones.
      const bucket = run.container.querySelector("[role='toolbar'] [aria-pressed='true']");
      expect(bucket?.getAttribute("aria-label")).toMatch(/\(F\)$/);
      run.unmount();
    });
  }
});

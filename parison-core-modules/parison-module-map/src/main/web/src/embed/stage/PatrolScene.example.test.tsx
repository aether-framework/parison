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
 * Tests of the guide's worked example of an embedded stage: it works on the real stage as the guide says, writes
 * nothing, and the guide shows its code word for word.
 *
 * @packageDocumentation
 */

import { readFileSync } from "node:fs";
import { resolve } from "node:path";

import { defineModule, documentType } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { afterEach, beforeAll, describe, expect, test } from "vitest";

import definition from "../../index.ts";
import { StageEnvironmentContext } from "../../view/context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../../view/fixture.test-support.ts";

import { PatrolScene } from "./PatrolScene.example.tsx";

/** The map of the tests, 640 by 640 world pixels in cells of 16. */
const MAP_ID = "019a0000-0000-7000-8000-0000000000e1";

/** The module that embeds the stage. */
const guards = defineModule({ id: "acme.guards", views: [], contributions: [] });

/**
 * Renders the example on a map.
 *
 * @returns the view
 */
async function renderScene(): Promise<Awaited<ReturnType<typeof renderView>>> {
  const env = fakeStage();
  const host = createFakeHost({ modules: [definition], assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  const view = await renderView(
    () => (
      <StageEnvironmentContext value={env}>
        <PatrolScene map={MAP_ID} name="Bram" sheet={null} from={{ x: 40, y: 48 }} to={{ x: 136, y: 48 }} />
      </StageEnvironmentContext>
    ),
    {
      documentType: documentType<unknown>("acme.guards", "patrol"),
      content: {},
      module: guards,
      host,
      projectWork: [{ id: MAP_ID, module: "core.map", type: "map", name: "Village", parted: true, content: MAP_CONTENT }],
    },
  );
  await view.host.clock.advance(0);
  await waitFor(() => expect(view.getByRole("button", { name: "Bram turns here" })).toBeTruthy(), { timeout: patience(5000) });
  return view;
}

// The stage's code is loaded when a stage is first shown, which takes long on a busy machine.
beforeAll(() => import("../MapStageEmbed.tsx"), patience(60_000));

afterEach(cleanup);

describe("the guide's patrol scene", () => {
  test("pauses, switches to winter, moves its handle by keyboard and gives the camera back, writing nothing", async () => {
    const view = await renderScene();
    const version = view.host.server.get(MAP_ID)?.summary.version;
    fireEvent.click(view.getByRole("button", { name: "Pause" }));
    expect(view.getByRole("button", { name: "Play" })).toBeTruthy();
    const winter = view.getByRole("button", { name: "Winter" });
    fireEvent.click(winter);
    expect(winter.getAttribute("aria-pressed")).toBe("true");

    const handle = view.getByRole("button", { name: "Bram turns here" });
    const before = handle.style.translate;
    act(() => handle.focus());
    fireEvent.keyDown(handle, { key: "ArrowRight" });
    fireEvent.keyDown(handle, { key: "Enter" });
    // The drop is kept: the handle stays one cell further on.
    await waitFor(() => expect(view.getByRole("button", { name: "Bram turns here" }).style.translate).not.toBe(before));

    // The right button on the stage takes the camera, and the stage offers the way back under the scene's words.
    const box = view.getByRole("application", { name: "Patrol of Bram" });
    fireEvent.pointerDown(box, { pointerId: 1, button: 2, buttons: 2, clientX: 100, clientY: 100 });
    fireEvent.pointerMove(box, { pointerId: 1, button: 2, buttons: 2, clientX: 80, clientY: 90 });
    fireEvent.pointerUp(box, { pointerId: 1, button: 2, clientX: 80, clientY: 90 });
    const back = await view.findByRole("button", { name: "Follow Bram" });
    fireEvent.click(back);
    await waitFor(() => expect(view.queryByRole("button", { name: "Follow Bram" })).toBeNull());
    expect(view.host.server.get(MAP_ID)?.summary.version).toBe(version);
  });

  // Tests run in the module's web folder, five levels below the repository.
  test("the guide shows the example's code word for word", () => {
    const source = readFileSync(resolve(process.cwd(), "src/embed/stage/PatrolScene.example.tsx"), "utf8");
    const region = /\/\/ #region patrol-scene\n([\s\S]*?)\/\/ #endregion patrol-scene/.exec(source)?.[1];
    const guide = readFileSync(resolve(process.cwd(), "../../../../../docs/module-ui/maps.md"), "utf8");
    const shown = /<!-- patrol-scene -->\n```tsx\n[\s\S]*?\n\n([\s\S]*?)```/.exec(guide)?.[1];
    expect(region).toBeDefined();
    expect(shown).toBe(region);
  });
});

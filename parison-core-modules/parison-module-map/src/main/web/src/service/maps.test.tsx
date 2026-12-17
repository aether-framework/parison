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
 * Tests of the service `core.map/maps@1` as another module's view uses it: the Map module's real bundle definition in
 * the fake host, and a quest module whose view shows the maps, a cell and the doors of an area.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, useService } from "@parison/module-sdk";
import type { DocumentViewDefinition } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { cleanup, waitFor } from "@testing-library/react";
import { type ReactElement, useEffect, useState } from "react";
import { afterEach, describe, expect, test } from "vitest";

import mapModule from "../index.ts";
import { MAP_CONTENT } from "../view/fixture.test-support.ts";

afterEach(() => {
  cleanup();
});

/** The quest module's document type. */
const QUEST = documentType<{ readonly map: string }>("acme.quest", "quest");

/**
 * The quest view: the maps by name, the ground cell at 2,2 and the named objects of the area around it.
 *
 * @returns the answers
 */
function QuestView(): ReactElement {
  const maps = useService("core.map/maps@1", "^1.1");
  const [shown, setShown] = useState<string | null>(null);
  useEffect(() => {
    if (maps === null) {
      return undefined;
    }
    let live = true;
    void (async () => {
      const all = await maps.maps();
      const first = all[0];
      if (first === undefined) {
        setShown("no maps");
        return;
      }
      const [cell, region, hidden] = await Promise.all([
        maps.cell(first.id, "ground", 2, 2),
        maps.region(first.id, { x: 0, y: 0, width: 8, height: 8 }),
        maps.map("019a0000-0000-7000-8000-00000000dead"),
      ]);
      const named = region?.objects.map((placed) => `${placed.object.name}@${placed.cell.x},${placed.cell.y}`).join(",") ?? "none";
      if (live) {
        setShown(`${all.map((map) => `${map.name}:${map.layers.length}`).join(",")} cell=${String(cell)} ${named} hidden=${String(hidden)}`);
      }
    })();
    return () => {
      live = false;
    };
  }, [maps]);
  return <output aria-label="maps">{maps === null ? "no service" : (shown ?? "…")}</output>;
}

/** The quest view's definition. */
const questView: DocumentViewDefinition<{ readonly map: string }> = { id: "quest", documentType: QUEST, load: async () => QuestView };

/** The quest module. */
const quest = defineModule({ id: "acme.quest", views: [questView as DocumentViewDefinition<unknown>] });

describe("the Map module's maps service in another module's view", () => {
  test("lists the maps, reads a cell and an area's objects from the parts it touches, and never a hidden map", async () => {
    const host = createFakeHost({ modules: [mapModule] });
    const view = await renderView(questView, {
      content: { map: "" },
      host,
      module: quest,
      projectWork: [{ module: "core.map", type: "map", name: "Meadow", parted: true, content: MAP_CONTENT }],
    });
    await waitFor(() => expect(view.getByLabelText("maps").textContent).toBe("Meadow:5 cell=3 Bakery door@2,2 hidden=null"));
  });

  test("offers no service while the Map module is turned off", async () => {
    const host = createFakeHost({ modules: [{ definition: mapModule, enabled: false }] });
    const view = await renderView(questView, { content: { map: "" }, host, module: quest });
    expect(view.getByLabelText("maps").textContent).toBe("no service");
  });
});

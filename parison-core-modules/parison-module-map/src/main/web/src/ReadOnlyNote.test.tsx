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
 * Tests of the Map module's definition and of the note project types still open in.
 *
 * @packageDocumentation
 */

import { renderView } from "@parison/module-sdk/testing";
import { cleanup } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition, { views } from "./index.ts";

describe("the Map module's views", () => {
  afterEach(cleanup);

  test("declares one view for each of the four document types, its saved views, overlay switches, kept view, where the person left the map, the first hint put away and camera moves played as preferences", () => {
    expect(definition.views.map((view) => [view.id, view.documentType.name])).toEqual([
      ["map", "map"],
      ["tileset", "tileset"],
      ["world", "world"],
      ["types-view", "types"],
    ]);
    expect(Object.keys(definition.preferences ?? {})).toEqual(["views", "overlays", "view", "place", "firstHintDone", "playCameraMoves", "collisionColor"]);
  });

  test("project types say they cannot be shown yet, in the reader's language", async () => {
    const types = views[3];
    if (types === undefined) {
      throw new Error("the module declares no view of project types");
    }
    const english = await renderView(types, { content: {}, module: definition });
    expect(english.getByRole("heading", { name: "This document can't be shown here yet" })).toBeTruthy();
    expect(english.getByText(/export the project and open the files in Tiled/)).toBeTruthy();
    cleanup();

    const german = await renderView(types, { content: {}, module: definition, language: "de" });
    expect(german.getByRole("heading", { name: "Dieses Dokument kann hier noch nicht angezeigt werden" })).toBeTruthy();
  });
});

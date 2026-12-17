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
 * Tests that the module opens its three documents.
 *
 * @packageDocumentation
 */

import { renderView } from "@parison/module-sdk/testing";
import { cleanup } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "./index.ts";
import { EMPTY_ARC } from "./model/arcs.ts";
import { EMPTY_POINT } from "./model/points.ts";

describe("the Story module's views", () => {
  afterEach(cleanup);

  test("declares one view for each of its document types", () => {
    expect(definition.views.map((view) => [view.id, view.documentType.name])).toEqual([["story", "story"], ["point", "point"], ["arc", "arc"]]);
  });

  test("a point opens with its title and what happens, saved as they are typed", async () => {
    const [, point] = definition.views;
    if (point === undefined) throw new Error("no view of a point");
    const view = await renderView(point, { content: EMPTY_POINT, module: definition, language: "de" });

    await view.user.type(view.getByRole("textbox", { name: "Titel" }), "Das Tor");
    await view.user.type(view.getByRole("textbox", { name: "Was passiert" }), "Es geht auf.");

    expect(view.content()).toEqual({ ...EMPTY_POINT, title: "Das Tor", summary: "Es geht auf." });
    expect(view.getByRole("heading", { level: 1, name: "Das Tor" })).toBeTruthy();
  });

  test("an arc opens with its six answers", async () => {
    const [, , arc] = definition.views;
    if (arc === undefined) throw new Error("no view of an arc");
    const view = await renderView(arc, { content: EMPTY_ARC, module: definition });

    expect(view.getAllByRole("textbox")).toHaveLength(6);
    await view.user.type(view.getByRole("textbox", { name: "What do they want?" }), "Sleep");
    expect(view.content()).toEqual({ ...EMPTY_ARC, want: "Sleep" });
  });
});

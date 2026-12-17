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
import { cleanup } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import type { DialogContent, NodeJson } from "../script/document.ts";
import { openDialog } from "../testing/openDialog.tsx";

const CAST: DialogContent["cast"] = [
  { id: "mira", who: { extra: "Mira" } },
  { id: "you", who: { player: true } },
];

const NODES: readonly NodeJson[] = [
  { id: "a", kind: "line", line: { speaker: "mira" } },
  { id: "z", kind: "line", line: { speaker: "you" } },
];

afterEach(() => cleanup());

describe("a reader's ways of looking", () => {
  test("somebody who may only read gets the graph and the play-through beside the script, and they change nothing", async () => {
    const { view, dialog } = await openDialog({ cast: CAST, nodes: NODES }, { role: "VIEWER" });
    expect(view.getAllByRole("tab").map((tab) => tab.textContent)).toEqual(["Conversation", "Graph", "Play"]);
    await view.user.click(view.getByRole("tab", { name: "Play" }));
    await view.user.click(view.getByRole("tab", { name: "Graph" }));
    expect(view.queryByRole("tree")).toBeNull();
    expect(dialog().nodes.map((node) => node.id)).toEqual(NODES.map((node) => node.id));
    await view.user.click(view.getByRole("tab", { name: "Conversation" }));
    expect(view.container.textContent).toContain("Here you can read the conversation");
  });
});


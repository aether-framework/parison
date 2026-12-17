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

import { cleanup, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";
import type { NodeKindJson } from "../api.ts";
import { STRANGE } from "../edit/randomEdit.ts";
import type { ToldWays, WaysRequest } from "../play/wire.ts";
import type { NodeJson } from "../script/document.ts";
import { openDialog } from "../testing/openDialog.tsx";

const WAYS = "core.dialog.ways";

/** What a part says while only the ways in use are known. */
const ONLY_USED = /Only the ways in use are shown here/;

/** A kind whose ways depend on the data of each part. */
const HAGGLE = { type: "acme.shop:haggle", title: { en: "Haggles" }, sentence: { en: "Haggles" }, version: 7, container: true, schema: {} } as NodeKindJson;

const NODES: readonly NodeJson[] = [
  { id: "shop", ...STRANGE } as NodeJson,
  { id: "won", kind: "line", line: {}, in: { node: "shop", outcome: "won" } },
];

/** The server's answer: the haggling can be lost or won. */
const TOLD: ToldWays = { nodes: { shop: { state: "known", ways: [{ outcome: "lost", title: { text: "Lost the haggle", translations: {} } }, { outcome: "won", title: { text: "Won the haggle", translations: {} } }] } } };

afterEach(() => cleanup());

describe("the ways of another module's part", () => {
  test("come from the server as the part's data makes them, and show with their titles", async () => {
    const { view, dialog, keys } = await openDialog({ nodes: NODES }, { kinds: [HAGGLE], prepare: (host) => host.setAction(WAYS, () => TOLD) });
    await screen.findByText("Lost the haggle");
    expect(screen.getByText("Won the haggle")).toBeTruthy();
    expect((view.host.actionRuns(WAYS)[0] as WaysRequest).content).toEqual(dialog());
    expect(keys()).toContain("shop/lost");
    expect(screen.queryByText(ONLY_USED)).toBeNull();
  });

  test("a part the server cannot read keeps what stands in it and offers no new way", async () => {
    const { keys } = await openDialog({ nodes: NODES }, { kinds: [HAGGLE], prepare: (host) => host.setAction(WAYS, () => ({ nodes: { shop: { state: "unreadable", ways: [] } } })) });
    await screen.findByText(ONLY_USED);
    await waitFor(() => expect(screen.queryByText(ONLY_USED)).toBeNull());
    expect(keys()).toContain("won");
    expect(keys()).not.toContain("shop/lost");
  });

  test("a failed answer leaves the ways in use, and a conversation without such parts asks nothing", async () => {
    const failing = await openDialog({ nodes: NODES }, { kinds: [HAGGLE], prepare: (host) => host.setAction(WAYS, () => { throw new Error("down"); }) });
    await waitFor(() => expect(failing.view.host.actionRuns(WAYS).length).toBe(1));
    expect(failing.keys()).toContain("won");
    expect(failing.keys()).not.toContain("shop/lost");
    expect(screen.getByText(ONLY_USED)).toBeTruthy();
    cleanup();
    const plain = await openDialog({ nodes: [{ id: "a", kind: "line", line: {} }] }, { kinds: [HAGGLE], prepare: (host) => host.setAction(WAYS, () => TOLD) });
    await new Promise((resolve) => setTimeout(resolve, 600));
    expect(plain.view.host.actionRuns(WAYS)).toEqual([]);
  });
});

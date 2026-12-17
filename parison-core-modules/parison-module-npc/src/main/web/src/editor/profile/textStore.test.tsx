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
 * Tests that the texts of characters follow the person: what the session refused is sent when they are back.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, expect, test } from "vitest";

import definition from "../../index.ts";
import { CHARACTER_DOCUMENT } from "../../service/documents.ts";

import { useTextEdits } from "./textStore.ts";

afterEach(cleanup);

test("a text the session refused reaches the server when the person is back", async () => {
  const host = createFakeHost({ modules: [definition], storage: localStorage });
  host.setAction("core.npc.character_text", (input) => ({ key: "k", text: (input as { text: string }).text, linked: false }));
  const seen: { texts?: ReturnType<typeof useTextEdits> } = {};
  const Texts = (): null => {
    seen.texts = useTextEdits();
    return null;
  };
  await renderView(Texts, { documentType: CHARACTER_DOCUMENT, content: { key: "tom", values: {} }, module: definition, host });
  act(() => host.person.leave());
  act(() => {
    seen.texts?.type("tom", "name", "Mira");
    seen.texts?.commit("tom", "name");
  });
  await waitFor(() => expect(seen.texts?.field("tom", "name").refusal).not.toBeNull());
  expect(host.actionRuns("core.npc.character_text")).toEqual([]);
  act(() => host.person.comeBack());
  await waitFor(() => expect(seen.texts?.hasDrafts("tom")).toBe(false));
  expect(host.actionRuns("core.npc.character_text")).toHaveLength(1);
  expect(host.person.waiting()).toBe(0);
});

test("a text an earlier version of the module kept reaches the server", async () => {
  const host = createFakeHost({ modules: [definition], storage: localStorage, user: { username: "earlier" } });
  const sent: unknown[] = [];
  host.setAction("core.npc.character_text", (input) => {
    sent.push(input);
    return { key: "k", text: (input as { text: string }).text, linked: false };
  });
  localStorage.setItem("parison.npc.textDrafts:earlier:project-1", JSON.stringify({ "tom/name": { text: "Mira", base: "Tom" } }));
  localStorage.setItem("parison.npc.textDrafts:earlier:project-10", "{}");
  const Texts = (): null => {
    useTextEdits();
    return null;
  };
  await renderView(Texts, { documentType: CHARACTER_DOCUMENT, content: { key: "tom", values: {} }, module: definition, host });
  await waitFor(() => expect(sent).toEqual([{ character: "tom", slot: "name", text: "Mira", base: "Tom" }]));
  expect(localStorage.getItem("parison.npc.textDrafts:earlier:project-1")).toBeNull();
  expect(localStorage.getItem("parison.npc.textDrafts:earlier:project-10"), "another project waits for its turn").toBe("{}");
  localStorage.removeItem("parison.npc.textDrafts:earlier:project-10");
});

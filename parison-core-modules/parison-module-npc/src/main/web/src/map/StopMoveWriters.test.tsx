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
 * Tests what the writer of a moved stop makes of the document's handles, with the document handed to it step by step.
 *
 * @packageDocumentation
 */

import type { ModuleDocumentState } from "@parison/module-sdk";
import type * as Sdk from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { act } from "@testing-library/react";
import type { ReactElement } from "react";
import { expect, test, vi } from "vitest";

import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";
import definition from "../index.ts";
import { ALWAYS } from "../schedule/model/schedule.ts";
import type { ScheduleJson, StopJson } from "../schedule/model/schedule.ts";
import { CHARACTER_DOCUMENT } from "../service/documents.ts";

import type { StopMove } from "./model/stops.ts";
import { StopMoveWriters } from "./StopMoveWriters.tsx";

/** What the writer is handed as the character's document. */
const handed = vi.hoisted((): { state: unknown } => ({ state: { status: "loading" } }));

vi.mock("@parison/module-sdk", async (original) => ({ ...(await original<typeof Sdk>()), useModuleDocument: () => handed.state }));

const STOP: StopJson = { id: "t1", at: { map: { document: "map" }, object: "bakery" }, time: { leaveAt: 480 } };
const SCHEDULE: ScheduleJson = {
  planSets: [{ id: "set", name: "Always", when: ALWAYS, onNoPlan: "STAY_HOME", plans: [{ id: "work", name: "Work", when: ALWAYS, body: { stops: [STOP] } }] }],
};

test("a move stays kept while the writer knows only the handle it was made on, which still reads as saved", async () => {
  const key = "parison.personal.steps/waiting/core.npc/stopMoves/project-1/tom/t1";
  const move: StopMove = { character: "tom", plan: "work", stop: "t1", before: STOP, map: "map", object: "well" };
  localStorage.setItem(key, JSON.stringify(move));
  let content = { key: "tom", values: { schedule: SCHEDULE } } as unknown as CharacterJson;
  let changes = 0;
  /**
   * Makes the handle of the character as it is now.
   *
   * @param status - where saving stands
   * @returns the open document
   */
  const handle = (status: "saved" | "saving"): ModuleDocumentState<CharacterJson> => {
    const document = {
      content,
      canEdit: true,
      saveState: { status },
      conflicts: [],
      flush: () => Promise.resolve(),
      change: (update: (current: CharacterJson) => CharacterJson) => {
        content = update(content);
        changes += 1;
        return "applied";
      },
    };
    return { status: "ready", id: "tom", name: "Tom", headOnly: false, document } as unknown as ModuleDocumentState<CharacterJson>;
  };
  handed.state = handle("saved");
  const Page = (): ReactElement => <StopMoveWriters project="project-1" />;
  const host = createFakeHost({ modules: [definition], user: { username: "steps" }, storage: localStorage });
  await renderView(Page, { documentType: CHARACTER_DOCUMENT, content: { key: "probe" }, module: definition, host });
  expect(changes).toBe(1);

  // Another language makes the writer look again before the document says anything new.
  act(() => host.setLanguage("de"));
  expect(localStorage.getItem(key)).not.toBeNull();
  handed.state = handle("saving");
  act(() => host.setLanguage("en"));
  expect(localStorage.getItem(key)).not.toBeNull();
  handed.state = handle("saved");
  act(() => host.setLanguage("de"));
  expect(localStorage.getItem(key)).toBeNull();
  expect(changes).toBe(1);
  expect(host.toasts).toEqual([]);
});

test.each([
  ["gone", false, "Tom's stop could not move: the character no longer exists, or you may no longer open it"],
  ["gone", true, "Tom's stop could not move: the character no longer exists, or you may no longer open it"],
  ["role", false, "Tom's stop could not move: you may only read this character"],
  ["role", true, "Tom's moved stop could not be stored. Open Tom to see why."],
])("a move whose character turns read-only as %s, with the move made already: %s, is told of truly", async (reason, made, said) => {
  const username = `final-${reason}-${String(made)}`;
  const move: StopMove = { character: "tom", name: "Tom", plan: "work", stop: "t1", before: STOP, map: "map", object: "well" };
  localStorage.setItem(`parison.personal.${username}/waiting/core.npc/stopMoves/project-1/tom/t1`, JSON.stringify(move));
  const content = { key: "tom", values: { schedule: SCHEDULE } } as unknown as CharacterJson;
  /**
   * Makes a handle of the character.
   *
   * @param saveState - where saving stands
   * @returns the open document
   */
  const handle = (saveState: { readonly status: string; readonly reason?: string }): unknown => ({
    status: "ready",
    id: "tom",
    name: "Tom",
    headOnly: false,
    document: { content, canEdit: saveState.status !== "readOnly", saveState, conflicts: [], flush: () => Promise.resolve(), change: () => "applied" },
  });
  handed.state = handle(made ? { status: "saved" } : { status: "readOnly", reason });
  const Page = (): ReactElement => <StopMoveWriters project="project-1" />;
  const host = createFakeHost({ modules: [definition], user: { username }, storage: localStorage });
  // Changing the language makes the writer look at what it is handed.
  if (made) host.setLanguage("de");
  await renderView(Page, { documentType: CHARACTER_DOCUMENT, content: { key: "probe" }, module: definition, host });
  if (made) {
    expect(host.toasts).toEqual([]);
    handed.state = handle({ status: "readOnly", reason });
    act(() => host.setLanguage("en"));
  }
  expect(host.toasts.map((toast) => toast.message)).toEqual([said]);
  expect(localStorage.getItem(`parison.personal.${username}/waiting/core.npc/stopMoves/project-1/tom/t1`)).toBeNull();
});

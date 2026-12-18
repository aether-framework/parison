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
 * Ada types in the fields of a scene while Ben deletes its lines, brings them back and writes in the same ones, at
 * random: every word she typed is in the table, in a field, or was let go by her.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent } from "@testing-library/react";
import { afterEach, expect, test } from "vitest";

import { patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { random } from "./outbox.test-support.ts";
import { openScene, reloadScene, row, storedText, TABLE_ID } from "./scene.test-support.tsx";
import type { Scene } from "./scene.test-support.tsx";
import type { TranslationTable } from "../table.ts";

/** Someone else in the project. */
const BEN = { id: "ben", username: "ben", displayName: "Ben" };

/** The lines of the scene. */
const LINES: readonly string[] = ["a", "b", "c"];

/** The seeds; each is one run. */
const SEEDS = seedRange(1, 120, 12);

type View = Awaited<ReturnType<typeof openScene>>;

/**
 * Finds the field of a line, also the one in the question about a deleted line.
 *
 * @param view - the view
 * @param line - the line's id
 * @returns the field, or `null` when there is none
 */
function field(view: View, line: string): HTMLTextAreaElement | null {
  return view.queryByRole("textbox", { name: `Line ${line}` }) as HTMLTextAreaElement | null;
}

afterEach(cleanup);

/**
 * Runs one seed.
 *
 * @param seed - the seed
 * @returns how many questions about deleted lines were answered
 */
async function run(seed: number): Promise<number> {
  const pick = random(seed);
  let view = await openScene();
  let answered = 0;
  const wants = new Map<string, string>();
  const held = new Set<string>();
  const trace: string[] = [];
  const advance = async (ms: number): Promise<void> => {
    await view.document.refresh();
    await view.host.clock.advance(ms);
  };
  const check = (): void => {
    LINES.forEach((line) => held.add(`${line} ${storedText(view.host, line) ?? ""}`));
    for (const [line, text] of wants) {
      const shown = field(view, line)?.value;
      if (shown !== text && !held.has(`${line} ${text}`)) {
        throw new Error(`Seed ${String(seed)}: "${text}" in ${line} is nowhere, the field shows "${String(shown)}"\n${trace.join("\n")}`);
      }
    }
  };
  const press = async (name: string): Promise<boolean> => {
    const button = view.queryAllByRole("button", { name })[0];
    if (button !== undefined) {
      await act(async () => {
        button.click();
      });
    }
    return button !== undefined;
  };
  const setLines = (change: (ids: readonly string[]) => readonly string[]): void => {
    view.host.server.edit(view.documentId, (content) => {
      const scene = content as Scene;
      return { ...scene, lines: change(scene.lines.map(({ id }) => id)).map((id) => ({ id })) };
    }, BEN);
  };
  for (let turn = 0; turn < 30; turn++) {
    const line = LINES[pick(LINES.length)] ?? "a";
    const action = pick(10);
    trace.push(`${String(turn)} ${line} ${String(action)}`);
    const box = field(view, line);
    if (action < 4 && box !== null && !box.readOnly) {
      const text = `ada ${String(turn)}`;
      act(() => box.focus());
      fireEvent.change(box, { target: { value: text } });
      wants.set(line, text);
    } else if (action === 4) {
      setLines((ids) => ids.filter((id) => id !== line));
    } else if (action === 5) {
      setLines((ids) => (ids.includes(line) ? ids : [...ids, line]));
    } else if (action === 6 && storedText(view.host, line) !== null) {
      const entry = row(view.documentId, line, `ben ${String(turn)}`);
      view.host.server.edit(TABLE_ID, (content) => {
        const table = content as TranslationTable;
        return { ...table, entries: table.entries.map((each) => (each.id === entry.id ? entry : each)) };
      }, BEN);
    } else if (action === 7) {
      answered += (await press("Bring it back")) ? 1 : 0;
    } else if (action === 8) {
      await press("Keep mine");
    } else if (action === 9 && pick(3) === 0) {
      // A question holds the only field of a line that is gone.
      const asked = LINES.filter((each) => field(view, each)?.closest("section") !== null && field(view, each) !== null);
      view = await reloadScene(view);
      const there = (view.host.server.get(view.documentId)?.content as Scene).lines.map(({ id }) => id);
      const forgotten = asked.filter((each) => !there.includes(each) && field(view, each) === null);
      if (forgotten.length > 0) {
        throw new Error(`Seed ${String(seed)}: the reload forgot the question about ${forgotten.join()}\n${trace.join("\n")}`);
      }
    }
    // Sometimes nothing arrives between two steps, sometimes the pause of typing passes.
    if (pick(3) > 0) {
      await advance(pick(2) === 0 ? 100 : 2_000);
    }
    check();
  }
  for (let round = 0; round < 12; round++) {
    await advance(5_000);
    answered += (await press("Bring it back")) ? 1 : 0;
    await press("Keep mine");
  }
  await advance(60_000);
  check();
  for (const line of (view.host.server.get(view.documentId)?.content as Scene).lines) {
    expect(field(view, line.id)?.value, `seed ${String(seed)}, line ${line.id}\n${trace.join("\n")}`).toBe(storedText(view.host, line.id) ?? "");
  }
  cleanup();
  return answered;
}

test(`no word typed into a line is lost, ${seedsTitle(SEEDS, 120)}`, { timeout: patience(600_000) }, async () => {
  let answered = 0;
  for (const seed of SEEDS) {
    answered += await run(seed);
  }
  expect(answered).toBeGreaterThan(SEEDS.length / 4);
});

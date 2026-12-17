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
 * Tests of the grid navigation reducer: the key mapping, every movement at the edges, hidden columns, filters, focus
 * repair and the F8 search with its wrap.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { isMissing, type TranslationTable } from "../table.ts";
import {
  NO_FOCUS,
  commandForKey,
  findWork,
  focusAt,
  focusOn,
  navigate,
  resolveFocus,
  type GridFocus,
  type GridView,
  type NavigationCommand,
  type NavigationKey,
} from "./navigation.ts";

/**
 * Makes a grid of `rows` rows `r0…` and the columns `a`, `b`, `c`, `d`.
 *
 * @param rows - the number of rows
 * @param missing - the cells that hold a text that needs work, as `row:column`
 * @returns the view
 */
function grid(rows: number, missing: readonly string[] = []): GridView {
  const cells = new Set(missing);
  return {
    rowIds: Array.from({ length: rows }, (_, index) => `r${index}`),
    columnIds: ["a", "b", "c", "d"],
    pageSize: 3,
    needsWork: (rowId, columnId) => cells.has(`${rowId}:${columnId}`),
  };
}

/**
 * Builds a key event.
 *
 * @param key - the key
 * @param modifiers - the modifiers held
 * @returns the event
 */
function key(key: string, modifiers: Partial<Omit<NavigationKey, "key">> = {}): NavigationKey {
  return { key, ctrlKey: false, metaKey: false, shiftKey: false, altKey: false, ...modifiers };
}

/**
 * Names a focus as `row:column@rowIndex,columnIndex`, for readable assertions.
 *
 * @param focus - the focus
 * @returns the name
 */
function where(focus: GridFocus): string {
  return `${focus.rowId}:${focus.columnId}@${focus.rowIndex},${focus.columnIndex}`;
}

/**
 * Applies movements one after another.
 *
 * @param focus - the start
 * @param view - the view
 * @param commands - the movements
 * @returns the end
 */
function run(focus: GridFocus, view: GridView, ...commands: NavigationCommand[]): GridFocus {
  return commands.reduce((current, command) => navigate(current, view, command), focus);
}

describe("commandForKey", () => {
  test("maps the WAI-ARIA grid keys", () => {
    const cases: ReadonlyArray<readonly [NavigationKey, NavigationCommand]> = [
      [key("ArrowUp"), "up"],
      [key("ArrowDown"), "down"],
      [key("ArrowLeft"), "left"],
      [key("ArrowRight"), "right"],
      [key("Home"), "rowStart"],
      [key("End"), "rowEnd"],
      [key("Home", { ctrlKey: true }), "gridStart"],
      [key("End", { ctrlKey: true }), "gridEnd"],
      [key("Home", { metaKey: true }), "gridStart"],
      [key("End", { metaKey: true }), "gridEnd"],
      [key("PageUp"), "pageUp"],
      [key("PageDown"), "pageDown"],
      [key("F8"), "nextWork"],
      [key("F8", { shiftKey: true }), "previousWork"],
    ];
    for (const [event, command] of cases) {
      assert.equal(commandForKey(event), command, JSON.stringify(event));
    }
  });

  test("leaves every other key and combination to the editor and the browser", () => {
    for (const event of [
      key("a"),
      key("Enter"),
      key("F2"),
      key("Tab"),
      key("Escape"),
      key("Delete"),
      key("F7"),
      key("ArrowDown", { shiftKey: true }),
      key("ArrowDown", { ctrlKey: true }),
      key("ArrowDown", { altKey: true }),
      key("Home", { shiftKey: true }),
      key("Home", { altKey: true, ctrlKey: true }),
      key("PageDown", { ctrlKey: true }),
      key("F8", { ctrlKey: true }),
      key("F8", { altKey: true }),
      key("f", { ctrlKey: true }),
    ]) {
      assert.equal(commandForKey(event), null, JSON.stringify(event));
    }
  });
});

describe("placing the focus", () => {
  test("counts an index that is not a number as 0 and truncates fractions", () => {
    const view = grid(5);
    assert.equal(where(focusAt(view, Number.NaN, 2)), "r0:c@0,2");
    assert.equal(where(focusAt(view, 3, Number.NaN)), "r3:a@3,0");
    assert.equal(where(focusAt(view, 2.9, 1.2)), "r2:b@2,1");
    assert.equal(where(focusAt(view, Number.POSITIVE_INFINITY, Number.NEGATIVE_INFINITY)), "r4:a@4,0");
    const stale: GridFocus = { rowId: "gone", columnId: "b", rowIndex: Number.NaN, columnIndex: 1 };
    assert.equal(where(resolveFocus(stale, view)), "r0:b@0,1");
  });

  test("clamps a position to the visible cells", () => {
    const view = grid(5);
    assert.equal(where(focusAt(view, 0, 0)), "r0:a@0,0");
    assert.equal(where(focusAt(view, -3, 9)), "r0:d@0,3");
    assert.equal(where(focusAt(view, 99, 1.7)), "r4:b@4,1");
    assert.equal(focusAt(grid(0), 0, 0), NO_FOCUS);
    assert.equal(focusAt({ ...grid(3), columnIds: [] }, 0, 0), NO_FOCUS);
  });

  test("finds a cell by its ids", () => {
    const view = grid(5);
    assert.equal(where(focusOn(view, "r3", "c") as GridFocus), "r3:c@3,2");
    assert.equal(focusOn(view, "r9", "c"), null);
    assert.equal(focusOn(view, "r3", "z"), null);
  });
});

describe("navigate", () => {
  test("moves one cell with the arrows and stops at the edges without wrapping", () => {
    const view = grid(3);
    const start = focusAt(view, 0, 0);
    assert.equal(navigate(start, view, "up"), start);
    assert.equal(navigate(start, view, "left"), start);
    assert.equal(where(run(start, view, "down", "right")), "r1:b@1,1");
    assert.equal(where(run(start, view, "down", "down", "down", "down")), "r2:a@2,0");
    assert.equal(where(run(start, view, "right", "right", "right", "right", "right")), "r0:d@0,3");
    const corner = focusAt(view, 2, 3);
    assert.equal(navigate(corner, view, "down"), corner);
    assert.equal(navigate(corner, view, "right"), corner);
  });

  test("moves to the ends of the row with Home and End and of the grid with Ctrl", () => {
    const view = grid(6);
    const middle = focusAt(view, 3, 2);
    assert.equal(where(navigate(middle, view, "rowStart")), "r3:a@3,0");
    assert.equal(where(navigate(middle, view, "rowEnd")), "r3:d@3,3");
    assert.equal(where(navigate(middle, view, "gridStart")), "r0:a@0,0");
    assert.equal(where(navigate(middle, view, "gridEnd")), "r5:d@5,3");
  });

  test("moves a page of rows and stops at the first and last row", () => {
    const view = grid(8);
    const start = focusAt(view, 1, 2);
    assert.equal(where(navigate(start, view, "pageDown")), "r4:c@4,2");
    assert.equal(where(run(start, view, "pageDown", "pageDown", "pageDown")), "r7:c@7,2");
    assert.equal(where(navigate(start, view, "pageUp")), "r0:c@0,2");
    assert.equal(where(navigate(focusAt(view, 0, 0), { ...view, pageSize: 0 }, "pageDown")), "r1:a@1,0");
    assert.equal(where(navigate(focusAt(view, 0, 0), { ...view, pageSize: 2.9 }, "pageDown")), "r2:a@2,0");
  });

  test("skips hidden columns, because they are not in the view", () => {
    const view = { ...grid(2), columnIds: ["a", "c"] };
    assert.equal(where(navigate(focusAt(view, 0, 0), view, "right")), "r0:c@0,1");
    assert.equal(where(navigate(focusAt(view, 0, 0), view, "rowEnd")), "r0:c@0,1");
  });

  test("moves within the filtered rows only", () => {
    const view = { ...grid(10), rowIds: ["r1", "r4", "r9"] };
    const start = focusOn(view, "r4", "b") as GridFocus;
    assert.equal(where(navigate(start, view, "down")), "r9:b@2,1");
    assert.equal(where(navigate(start, view, "up")), "r1:b@0,1");
    assert.equal(where(navigate(start, view, "pageDown")), "r9:b@2,1");
  });

  test("returns NO_FOCUS while the grid has no visible cell, never a cell that is not shown", () => {
    const focus = focusAt(grid(5), 3, 1);
    const noRows = { ...grid(5), rowIds: [] };
    const noColumns = { ...grid(5), columnIds: [] };
    for (const command of ["down", "gridEnd", "nextWork"] as const) {
      assert.equal(navigate(focus, noRows, command), NO_FOCUS);
      assert.equal(navigate(focus, noColumns, command), NO_FOCUS);
      assert.equal(navigate(NO_FOCUS, noRows, command), NO_FOCUS);
    }
  });

  test("places a focus that was never placed instead of moving it, so the first key skips no cell", () => {
    const view = grid(4, ["r0:a", "r3:d"]);
    for (const command of ["down", "up", "left", "right", "rowStart", "gridStart", "pageDown", "pageUp"] as const) {
      assert.equal(where(navigate(NO_FOCUS, view, command)), "r0:a@0,0", command);
    }
    assert.equal(where(navigate(NO_FOCUS, view, "rowEnd")), "r0:d@0,3");
    assert.equal(where(navigate(NO_FOCUS, view, "gridEnd")), "r3:d@3,3");
    assert.equal(where(navigate(NO_FOCUS, view, "nextWork")), "r0:a@0,0");
    assert.equal(where(navigate(NO_FOCUS, view, "previousWork")), "r3:d@3,3");
    assert.equal(navigate(NO_FOCUS, grid(4), "nextWork"), NO_FOCUS);
    const unplaced: GridFocus = { rowId: null, columnId: null, rowIndex: 2, columnIndex: 2 };
    assert.equal(where(navigate(unplaced, view, "down")), "r0:a@0,0");
  });

  test("moves one row for a page size that is not a number, and to the edge for an infinite one", () => {
    const view = { ...grid(10), pageSize: Number.NaN };
    const start = focusAt(view, 4, 1);
    assert.equal(where(navigate(start, view, "pageDown")), "r5:b@5,1");
    assert.equal(where(navigate(start, view, "pageUp")), "r3:b@3,1");
    assert.equal(where(navigate(start, { ...view, pageSize: 0 }, "pageDown")), "r5:b@5,1");
    assert.equal(where(navigate(start, { ...view, pageSize: Number.POSITIVE_INFINITY }, "pageDown")), "r9:b@9,1");
    assert.equal(where(navigate(start, { ...view, pageSize: Number.POSITIVE_INFINITY }, "pageUp")), "r0:b@0,1");
  });
});

describe("resolveFocus", () => {
  test("returns the focus itself while its cell is where it was", () => {
    const view = grid(5);
    const focus = focusAt(view, 2, 1);
    assert.equal(resolveFocus(focus, view), focus);
    assert.equal(resolveFocus(focus, { ...view }), focus);
  });

  test("follows its row when rows are inserted or removed above it", () => {
    const view = grid(5);
    const focus = focusAt(view, 2, 1);
    const inserted = { ...view, rowIds: ["new", ...view.rowIds] };
    assert.equal(where(resolveFocus(focus, inserted)), "r2:b@3,1");
    const removed = { ...view, rowIds: ["r1", "r2", "r3", "r4"] };
    assert.equal(where(resolveFocus(focus, removed)), "r2:b@1,1");
  });

  test("moves to the row now at its place when its row is removed or filtered out", () => {
    const view = grid(5);
    const focus = focusAt(view, 2, 1);
    assert.equal(where(resolveFocus(focus, { ...view, rowIds: ["r0", "r1", "r3", "r4"] })), "r3:b@2,1");
    assert.equal(where(resolveFocus(focusAt(view, 4, 1), { ...view, rowIds: ["r0", "r1"] })), "r1:b@1,1");
  });

  test("moves to the column now at its place when its column is hidden", () => {
    const view = grid(2);
    const focus = focusAt(view, 0, 3);
    assert.equal(where(resolveFocus(focus, { ...view, columnIds: ["a", "b", "c"] })), "r0:c@0,2");
    assert.equal(where(resolveFocus(focusAt(view, 0, 1), { ...view, columnIds: ["a", "c", "d"] })), "r0:c@0,1");
    assert.equal(where(resolveFocus(focusAt(view, 0, 2), { ...view, columnIds: ["c", "a"] })), "r0:c@0,0");
  });

  test("is NO_FOCUS while the grid has no visible cell or the focus was never placed", () => {
    const view = grid(5);
    const focus = focusAt(view, 3, 2);
    assert.equal(resolveFocus(focus, { ...view, rowIds: [] }), NO_FOCUS);
    assert.equal(resolveFocus(focus, { ...view, columnIds: [] }), NO_FOCUS);
    assert.equal(resolveFocus(NO_FOCUS, view), NO_FOCUS);
  });

  test("returns to its cell when a filter that matched nothing is cleared, if the last focus is kept", () => {
    const view = grid(5);
    const empty = { ...view, rowIds: [] };
    let last = focusAt(view, 3, 2);
    for (const command of ["down", "nextWork"] as const) {
      const next = navigate(last, empty, command);
      last = next === NO_FOCUS ? last : next;
    }
    assert.equal(resolveFocus(last, empty), NO_FOCUS);
    assert.equal(where(resolveFocus(last, view)), "r3:c@3,2");
  });

  test("moves a stale focus from where it resolves to", () => {
    const view = grid(5);
    const focus = focusAt(view, 2, 0);
    assert.equal(where(navigate(focus, { ...view, rowIds: ["r0", "r1", "r3", "r4"] }, "down")), "r4:a@3,0");
  });
});

describe("texts that need work", () => {
  test("finds the next text that needs work in reading order and wraps at the end", () => {
    const view = grid(4, ["r0:c", "r2:a", "r2:d"]);
    const start = focusAt(view, 0, 0);
    assert.equal(where(navigate(start, view, "nextWork")), "r0:c@0,2");
    assert.equal(where(run(start, view, "nextWork", "nextWork")), "r2:a@2,0");
    assert.equal(where(run(start, view, "nextWork", "nextWork", "nextWork")), "r2:d@2,3");
    assert.equal(where(run(start, view, "nextWork", "nextWork", "nextWork", "nextWork")), "r0:c@0,2");
    const match = findWork(focusAt(view, 3, 0), view, "forward");
    assert.equal(match?.wrapped, true);
    assert.equal(where(match?.focus as GridFocus), "r0:c@0,2");
    assert.equal(findWork(start, view, "forward")?.wrapped, false);
  });

  test("finds the previous text that needs work and wraps at the start", () => {
    const view = grid(4, ["r0:c", "r2:a", "r2:d"]);
    const start = focusAt(view, 2, 1);
    assert.equal(where(navigate(start, view, "previousWork")), "r2:a@2,0");
    assert.equal(where(run(start, view, "previousWork", "previousWork")), "r0:c@0,2");
    const match = findWork(focusAt(view, 0, 1), view, "backward");
    assert.equal(match?.wrapped, true);
    assert.equal(where(match?.focus as GridFocus), "r2:d@2,3");
    assert.equal(findWork(start, view, "backward")?.wrapped, false);
  });

  test("finds a single text that needs work under the focus after a full lap", () => {
    const view = grid(3, ["r1:b"]);
    const focus = focusAt(view, 1, 1);
    const match = findWork(focus, view, "forward");
    assert.equal(match?.wrapped, true);
    assert.equal(where(match?.focus as GridFocus), "r1:b@1,1");
    assert.equal(navigate(focus, view, "nextWork"), focus);
  });

  test("stays when nothing needs work or no test is given", () => {
    const view = grid(3);
    const focus = focusAt(view, 1, 1);
    assert.equal(navigate(focus, view, "nextWork"), focus);
    assert.equal(navigate(focus, view, "previousWork"), focus);
    assert.equal(findWork(focus, view, "forward"), null);
    const withoutTest: GridView = { rowIds: view.rowIds, columnIds: view.columnIds, pageSize: 3 };
    assert.equal(findWork(focus, withoutTest, "forward"), null);
    assert.equal(findWork(focus, { ...view, rowIds: [] }, "forward"), null);
  });

  test("counts every cell from the first or the last when the focus was never placed, without wrapping", () => {
    const view = grid(2, ["r0:a", "r1:d"]);
    assert.deepEqual(findWork(NO_FOCUS, view, "forward"), { focus: focusAt(view, 0, 0), wrapped: false });
    assert.deepEqual(findWork(NO_FOCUS, view, "backward"), { focus: focusAt(view, 1, 3), wrapped: false });
    const middle = grid(2, ["r1:b"]);
    assert.deepEqual(findWork(NO_FOCUS, middle, "forward"), { focus: focusAt(middle, 1, 1), wrapped: false });
    assert.equal(findWork(NO_FOCUS, grid(2), "backward"), null);
  });

  test("sees only visible cells: hidden columns and filtered rows are skipped", () => {
    const base = grid(6, ["r1:b", "r3:c", "r5:a"]);
    const filtered = { ...base, rowIds: ["r0", "r3", "r4", "r5"], columnIds: ["a", "b", "d"] };
    const start = focusAt(filtered, 0, 0);
    assert.equal(where(navigate(start, filtered, "nextWork")), "r5:a@3,0");
    assert.equal(where(navigate(start, filtered, "previousWork")), "r5:a@3,0");
  });

  test("works on a real table, with the source locale and blank texts", () => {
    const table: TranslationTable = {
      sourceLocale: "en",
      locales: ["en", "de"],
      entries: [
        { id: "01900000-0000-7000-8000-000000000001", key: "a", texts: { en: { text: "A" }, de: { text: "A" } } },
        { id: "01900000-0000-7000-8000-000000000002", key: "b", texts: { en: { text: "B" }, de: { text: "  " } } },
        { id: "01900000-0000-7000-8000-000000000003", key: "c", texts: { de: { text: "C" } } },
      ],
    };
    const byId = new Map(table.entries.map((entry) => [entry.id, entry]));
    const view: GridView = {
      rowIds: table.entries.map((entry) => entry.id),
      columnIds: ["key", "text:en", "text:de", "note"],
      pageSize: 10,
      needsWork: (rowId, columnId) => {
        const entry = byId.get(rowId);
        return entry !== undefined && columnId.startsWith("text:") && isMissing(entry, columnId.slice(5));
      },
    };
    const first = navigate(focusAt(view, 0, 0), view, "nextWork");
    assert.equal(where(first), "01900000-0000-7000-8000-000000000002:text:de@1,2");
    assert.equal(where(navigate(first, view, "nextWork")), "01900000-0000-7000-8000-000000000003:text:en@2,1");
  });
});

describe("properties", () => {
  test("random movements on random views always land on a visible cell", () => {
    let state = 12345;
    const random = (): number => {
      state = (Math.imul(state, 1103515245) + 12345) >>> 0;
      return state / 4294967296;
    };
    const commands: readonly NavigationCommand[] = [
      "up", "down", "left", "right", "rowStart", "rowEnd", "gridStart", "gridEnd", "pageUp", "pageDown",
      "nextWork", "previousWork",
    ];
    let focus: GridFocus = NO_FOCUS;
    for (let step = 0; step < 5000; step++) {
      const all = grid(20, ["r3:b", "r7:d", "r15:a", "r19:c"]);
      const view: GridView = {
        ...all,
        rowIds: all.rowIds.filter(() => random() < 0.8),
        columnIds: all.columnIds.filter(() => random() < 0.8),
        pageSize: 1 + Math.floor(random() * 6),
      };
      const before = resolveFocus(focus, view);
      const command = commands[Math.floor(random() * commands.length)] as NavigationCommand;
      const wasPlaced = focus.rowId !== null;
      focus = navigate(focus, view, command);
      if (view.rowIds.length === 0 || view.columnIds.length === 0) {
        assert.equal(focus, NO_FOCUS);
        continue;
      }
      if (focus === NO_FOCUS) {
        assert.ok(!wasPlaced && (command === "nextWork" || command === "previousWork"));
        assert.equal(findWork(NO_FOCUS, view, "forward"), null);
        continue;
      }
      assert.equal(view.rowIds[focus.rowIndex], focus.rowId);
      assert.equal(view.columnIds[focus.columnIndex], focus.columnId);
      assert.ok(Math.abs(focus.rowIndex - before.rowIndex) <= Math.max(view.pageSize, view.rowIds.length));
    }
  });
});

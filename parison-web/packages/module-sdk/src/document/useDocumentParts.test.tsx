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
 * Tests of `useDocumentParts` in a view rendered on the fake host.
 *
 * @packageDocumentation
 */

import { cleanup } from "@testing-library/react";
import { type ReactElement, useState } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { DOCUMENT_TIMING } from "../contracts/protocol.ts";
import { documentType } from "../define/define.ts";
import { createDocumentStoreRegistry } from "../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";
import { useDocument } from "./useDocument.ts";
import { partsSaveState, useDocumentParts } from "./useDocumentParts.ts";
import type { PartsSnapshot } from "./parts/parts.ts";

/** The head. */
interface Head {
  readonly title: string;
}

/** A part. */
interface Cells {
  readonly values: readonly number[];
}

/** The whole form of the test document. */
interface Board {
  readonly head: Head;
  readonly parts: Readonly<Record<string, Cells>>;
}

/** The test document type. */
const BOARD = documentType<Board>("acme.board", "board");

/** The content: a head and three parts. */
const CONTENT: Board = {
  head: { title: "Board" },
  parts: { "cells/0": { values: [0] }, "cells/1": { values: [1] }, "cells/2": { values: [2] } },
};

/**
 * A view that loads the parts of a window it can move, and paints into the first loaded one.
 *
 * @returns the view
 */
function BoardView(): ReactElement {
  const [from, setFrom] = useState(0);
  const board = useDocumentParts<Head, Cells>({ keys: [`cells/${from}`, `cells/${from + 1}`] });
  const { saveState } = useDocument(BOARD);
  const [painted, setPainted] = useState<boolean | null>(null);
  return (
    <div>
      <output aria-label="title">{board.head?.title ?? ""}</output>
      <output aria-label="loaded">{[...board.parts.keys()].join(" ")}</output>
      <output aria-label="status">{board.status}</output>
      <output aria-label="readOnly">{board.readOnly ?? ""}</output>
      <output aria-label="writer">{board.writer}</output>
      <output aria-label="header">{saveState.status}</output>
      <output aria-label="painted">{String(painted)}</output>
      <button type="button" onClick={() => setFrom(from + 1)}>
        Move
      </button>
      <button type="button" onClick={() => setPainted(board.editPart(`cells/${from}`, (cells) => ({ values: [...(cells?.values ?? []), 9] })))}>
        Paint
      </button>
    </div>
  );
}

/**
 * The board in a page the person can leave and return to.
 *
 * @returns the page
 */
function LeavableBoard(): ReactElement {
  const [open, setOpen] = useState(true);
  return (
    <div>
      {open ? <BoardView /> : null}
      <button type="button" onClick={() => setOpen(!open)}>
        Leave or return
      </button>
    </div>
  );
}

afterEach(() => {
  cleanup();
});

describe("useDocumentParts", () => {
  test("loads the head and the parts in view, and more when the view moves", async () => {
    const view = await renderView(BoardView, { documentType: BOARD, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    expect(view.getByLabelText("title").textContent).toBe("Board");
    expect(view.getByLabelText("loaded").textContent).toBe("cells/0 cells/1");
    await view.user.click(view.getByRole("button", { name: "Move" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("loaded").textContent).toBe("cells/0 cells/1 cells/2");
  });

  test("saves only the painted part", async () => {
    const view = await renderView(BoardView, { documentType: BOARD, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    expect(view.getByLabelText("status").textContent).toBe("pending");
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
    expect(view.host.server.partSaves.map((save) => save.changes.parts.map((part) => part.key))).toEqual([["cells/0"]]);
    expect(view.getByLabelText("status").textContent).toBe("saved");
    const stored = view.host.server.get(view.documentId)?.content as Board;
    expect(stored.parts["cells/0"]).toEqual({ values: [0, 9] });
  });

  test("a person who leaves and returns while the save is under way keeps what they do next", async () => {
    const view = await renderView(LeavableBoard, { documentType: BOARD, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    const release = view.host.server.hold("parts");
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    await view.user.click(view.getByRole("button", { name: "Leave or return" }));
    await view.host.clock.advance(0);
    expect(view.queryByRole("button", { name: "Paint" })).toBeNull();
    await view.user.click(view.getByRole("button", { name: "Leave or return" }));
    await view.host.clock.advance(0);
    expect(view.getByLabelText("writer").textContent, "the view knows not to offer editing yet").toBe("opening");
    expect(view.getByLabelText("readOnly").textContent, "no other tab is named").toBe("");
    expect(view.getByLabelText("status").textContent).toBe("loading");
    expect(view.getByLabelText("header").textContent, "the unstored change shows").toBe("pending");
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    expect(view.getByLabelText("painted").textContent, "an edit is refused before the latest state is read").toBe("false");
    release();
    await view.host.clock.advance(0);
    expect(view.getByLabelText("writer").textContent).toBe("here");
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    expect(view.getByLabelText("painted").textContent, "the returned view has the parts and takes the edit").toBe("true");
    view.host.server.editPart(view.documentId, "cells/0", (cells) => ({ ...(cells as Cells), label: "theirs" }));
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect((view.host.server.get(view.documentId)?.content as Board).parts["cells/0"]).toEqual({ values: [0, 9, 9], label: "theirs" });
    expect(view.getByLabelText("status").textContent).toBe("saved");
    expect(view.getByLabelText("header").textContent).toBe("saved");
  });

  test("opens with the head alone and never saves the head-only content whole", async () => {
    const view = await renderView(WholeChange, { documentType: BOARD, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    expect(view.content()).toEqual({ head: { title: "Board" }, parts: {} });
    const warned: unknown[] = [];
    const warn = console.warn;
    console.warn = (...args: unknown[]) => warned.push(args);
    try {
      await view.user.click(view.getByRole("button", { name: "Rename" }));
      await view.host.clock.advance(DOCUMENT_TIMING.quietMs * 2);
    } finally {
      console.warn = warn;
    }
    expect(warned).toHaveLength(1);
    expect(view.host.server.saves).toEqual([]);
    expect(Object.keys((view.host.server.get(view.documentId)?.content as Board).parts)).toEqual(["cells/0", "cells/1", "cells/2"]);
  });

  test("a second tab of the person only reads: edits are refused and nothing is saved until the writing tab lets go", async () => {
    // The person's first tab has the document open and writes.
    const first = createFakeHost();
    const seed = first.server.add({ module: BOARD.module, type: BOARD.name, content: CONTENT, parted: true });
    const registry = createDocumentStoreRegistry(fakeHostBridge(first));
    registry.open("project-1", first.server.opened(seed.summary.id), BOARD as never);
    await first.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    // The view opens in the second tab.
    const view = await renderView(BoardView, { documentType: BOARD, content: CONTENT, host: createFakeHost({ peer: first }), reopen: seed.summary.id });
    await view.host.clock.advance(0);
    expect(view.getByLabelText("readOnly").textContent).toBe("otherTab");
    expect(view.getByLabelText("writer").textContent).toBe("otherTab");
    expect(view.getByLabelText("status").textContent).toBe("readOnly");
    expect(view.getByLabelText("loaded").textContent, "a reading tab shows the document").toBe("cells/0 cells/1");
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    expect(view.getByLabelText("painted").textContent, "the edit is refused").toBe("false");
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(view.host.server.partSaves, "nothing is sent").toEqual([]);
    // The first tab closes: the second one takes the document over, re-reads, and takes edits.
    await registry.close(seed.summary.id);
    await view.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    expect(view.getByLabelText("readOnly").textContent).toBe("");
    expect(view.getByLabelText("writer").textContent).toBe("here");
    await view.user.click(view.getByRole("button", { name: "Paint" }));
    expect(view.getByLabelText("painted").textContent).toBe("true");
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
    expect(view.getByLabelText("status").textContent).toBe("saved");
    expect((view.host.server.get(view.documentId)?.content as Board).parts["cells/0"]).toEqual({ values: [0, 9] });
  });
});

/** About 800 KB of cells: three of them do not fit into the backups together. */
const LARGE: readonly number[] = Array.from({ length: 160_000 }, (_, index) => index % 100_000);

/**
 * A view that fills three parts with many cells at once.
 *
 * @returns the view
 */
function FillingBoard(): ReactElement {
  const board = useDocumentParts<Head, Cells>({ keys: ["cells/0", "cells/1", "cells/2"] });
  const { saveState } = useDocument(BOARD);
  return (
    <div>
      <output aria-label="header">{saveState.status === "failed" ? `failed: ${saveState.message}` : saveState.status}</output>
      <button type="button" onClick={() => ["cells/0", "cells/1", "cells/2"].forEach((key) => board.editPart(key, () => ({ values: LARGE })))}>
        Fill
      </button>
    </div>
  );
}

describe("unsaved parts beyond the backup", () => {
  test("the person is told at once, and the header shows them as not safe until they are saved", async () => {
    const view = await renderView(FillingBoard, { documentType: BOARD, content: CONTENT, parted: true });
    await view.host.clock.advance(0);
    const release = view.host.server.hold("parts");
    await view.user.click(view.getByRole("button", { name: "Fill" }));
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
    const warning = "Unsaved changes to “Document” aren’t all backed up in this browser: there is no room left for them. Keep this tab open until they’re saved.";
    expect(view.host.toasts.map((toast) => [toast.kind, toast.message])).toEqual([["error", warning]]);
    expect(view.getByLabelText("header").textContent).toBe(`failed: ${warning}`);
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
    expect(view.host.toasts).toHaveLength(1);
    release();
    await view.host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    expect(view.getByLabelText("header").textContent).toBe("saved");
    expect((view.host.server.get(view.documentId)?.content as Board).parts["cells/2"]?.values).toHaveLength(LARGE.length);
  });
});

describe("partsSaveState", () => {
  /** A store with nothing unsaved. */
  const CLEAN: PartsSnapshot<Head, Cells> = {
    status: "saved",
    readOnly: null,
    message: null,
    head: CONTENT.head,
    parts: new Map(),
    loadedKeys: new Set(),
    dirtyKeys: [],
    backupFull: false,
    restoredFromBackup: 0,
    conflicts: [],
    rejected: new Map(),
  } as PartsSnapshot<Head, Cells>;

  test("an unsaved change never counts as saved while the store reads or refuses changes", () => {
    const unsaved = { ...CLEAN, dirtyKeys: ["cells/0"] };
    expect(partsSaveState({ ...unsaved, status: "loading" })).toEqual({ status: "pending" });
    expect(partsSaveState({ ...unsaved, status: "loading", message: "offline" })).toEqual({ status: "failed", message: "offline", retryable: true });
    expect(partsSaveState({ ...unsaved, status: "readOnly", readOnly: "otherTab" })).toEqual({ status: "pending" });
    expect(partsSaveState({ ...unsaved, status: "readOnly", readOnly: "role", message: "no longer an editor" })).toEqual({ status: "failed", message: "no longer an editor", retryable: false });
  });

  test("unsaved parts beyond the backup are not safe, whatever else the store does", () => {
    const full = { ...CLEAN, dirtyKeys: ["cells/0"], backupFull: true };
    const warning = "not backed up";
    for (const status of ["pending", "saving", "failed", "loading"] as const) {
      expect(partsSaveState({ ...full, status }, warning)).toEqual({ status: "failed", message: warning, retryable: true });
    }
    expect(partsSaveState({ ...full, status: "rejected", rejected: new Map([["cells/0", "refused"]]) }, warning)).toEqual({ status: "failed", message: "refused", retryable: false });
    expect(partsSaveState({ ...CLEAN, backupFull: true }, warning)).toBeNull();
  });

  test("a store that reads or refuses changes with nothing unsaved says nothing", () => {
    expect(partsSaveState({ ...CLEAN, status: "loading", message: "offline" })).toBeNull();
    expect(partsSaveState({ ...CLEAN, status: "readOnly", readOnly: "role" })).toBeNull();
  });
});

/**
 * A view that tries to change a parted document whole, as a view written for whole documents would.
 *
 * @returns the view
 */
function WholeChange(): ReactElement {
  const document = useDocument(BOARD);
  return (
    <button type="button" onClick={() => document.change((board) => ({ ...board, head: { title: "Renamed" } }))}>
      Rename
    </button>
  );
}

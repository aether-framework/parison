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
 * Typing still held in a field when the person loses the right to edit stays in the field when the document is then
 * deleted, and a parts store that finds the document back out of the trash loads what was wanted meanwhile and drops
 * a failure nothing is left of.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, expect, test } from "vitest";

import { DOCUMENT_TIMING } from "../contracts/protocol.ts";
import { documentType } from "../define/define.ts";
import { createFakeHost, fakeHostBridge, FAKE_PROJECT_ID } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";
import { PartsStore } from "./parts/parts.ts";
import { useDocument } from "./useDocument.ts";
import { useDocumentParts } from "./useDocumentParts.ts";
import { useDraft } from "./useDraft.ts";

/** The fake host the tests run on. */
type FakeHost = ReturnType<typeof createFakeHost>;

/** A note's content. */
interface Title {
  /** The title. */
  readonly title: string;
}

/** The content of a board's head. */
interface Head {
  /** The head's title. */
  readonly title: string;
}

/** A chunk of a board. */
interface Chunk {
  /** Its text. */
  readonly t: string;
  /** Another text it keeps. */
  readonly u?: string;
}

const NOTE = documentType<Title>("acme.note", "note");
const BOARD = documentType<Head>("acme.board", "board");

/**
 * A field that keeps typing in a draft until it loses focus and is flushed by the document.
 *
 * @param props - the stored text, whether the field is fixed, and where its text goes
 * @returns the field
 */
function Field({ stored, fixed, store }: { stored: string; fixed: boolean; store: (title: string) => void }): ReactElement {
  const [draft, setDraft] = useState<string | null>(null);
  const commit = (): void => {
    if (draft !== null) {
      store(draft);
    }
    setDraft(null);
  };
  useDraft("title", draft === null || draft === stored ? null : { flush: commit });
  return <input aria-label="Title" readOnly={fixed} value={draft ?? stored} onChange={(event) => setDraft(event.target.value)} onBlur={commit} />;
}

/**
 * A view of a whole document with the title field.
 *
 * @returns the view
 */
function NoteView(): ReactElement {
  const note = useDocument(NOTE);
  const state = note.saveState;
  return (
    <>
      <Field stored={note.content.title} fixed={state.status === "readOnly"} store={(title) => void note.change((content) => ({ ...content, title }))} />
      <output aria-label="state">{state.status === "readOnly" ? state.reason : state.status}</output>
    </>
  );
}

/**
 * A view of a document in parts with the title field on a part.
 *
 * @returns the view
 */
function BoardView(): ReactElement {
  const board = useDocumentParts<Head, Chunk & { readonly title?: string }>({ keys: ["notes/0"] });
  return (
    <Field stored={board.parts.get("notes/0")?.title ?? ""} fixed={board.readOnly !== null} store={(title) => void board.editPart("notes/0", () => ({ t: "", title }))} />
  );
}

afterEach(() => {
  cleanup();
});

test.each([
  ["whole", NoteView, NOTE, { title: "Old" }, false],
  ["parts", BoardView, BOARD, { head: { title: "B" }, parts: { "notes/0": { t: "", title: "Old" } } }, true],
] as const)("%s: role lost, then deleted: the typed text stays in the field", async (_kind, View, type, content, parted) => {
  const view = await renderView(View, { documentType: type, content: content as never, parted });
  await act(() => view.host.clock.advance(0));
  const field = (): HTMLInputElement => view.getByLabelText("Title") as HTMLInputElement;
  act(() => field().focus());
  fireEvent.change(field(), { target: { value: "My last words" } });
  await act(async () => {
    view.host.setRole("VIEWER");
    await view.host.clock.advance(0);
  });
  view.host.server.remove(view.documentId);
  await act(() => view.host.clock.advance(2 * DOCUMENT_TIMING.refreshMs));
  expect(field().value).toBe("My last words");
});

const OWNER = Symbol("owner");

/**
 * Opens a board of two chunks with one of them wanted.
 *
 * @param host - the host
 * @returns the store
 */
async function openBoard(host: FakeHost): Promise<PartsStore<Head, Chunk>> {
  host.server.add({ id: "board", module: "acme.board", type: "board", parted: true, version: 3, content: { head: { title: "B" }, parts: { a: { t: "a", u: "u" }, b: { t: "b" } } } });
  const store = new PartsStore<Head, Chunk>(fakeHostBridge(host), FAKE_PROJECT_ID, "board");
  await host.clock.advance(0);
  store.want(OWNER, ["a"]);
  await host.clock.advance(0);
  return store;
}

/**
 * Puts the board back on the server, as out of the trash.
 *
 * @param host - the host
 * @param content - what it holds
 * @param version - its version
 */
function putBack(host: FakeHost, content: unknown, version: number): void {
  host.server.add({ id: "board", module: "acme.board", type: "board", parted: true, version, content });
}

test("parts: a chunk wanted while the document was gone is loaded after its return", async () => {
  const host = createFakeHost();
  const store = await openBoard(host);
  const kept = host.server.get("board");
  host.server.remove("board");
  store.want(OWNER, ["a", "b"]);
  await host.clock.advance(100);
  putBack(host, kept?.content, kept?.summary.version ?? 3);
  await host.clock.advance(4 * DOCUMENT_TIMING.refreshMs);
  expect(store.getSnapshot().loadedKeys.has("b")).toBe(true);
});

test("parts: a failed poll while the document was gone leaves no failed state after its return", async () => {
  const host = createFakeHost();
  const store = await openBoard(host);
  const kept = host.server.get("board");
  host.server.remove("board");
  store.editPart("a", (part) => ({ t: "mine", u: part?.u }));
  await store.flush();
  for (const operation of ["parts", "read"] as const) {
    host.server.failNext(operation, { problem: "network" });
  }
  await host.clock.advance(DOCUMENT_TIMING.refreshMs + 10);
  putBack(host, { head: { title: "B" }, parts: { a: { t: "mine", u: "u" }, b: { t: "b" } } }, 9);
  await host.clock.advance(5 * DOCUMENT_TIMING.refreshMs);
  expect(kept).not.toBeNull();
  expect(store.getSnapshot().status).toBe("saved");
});

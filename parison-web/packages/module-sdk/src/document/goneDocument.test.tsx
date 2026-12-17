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
 * What happens to the last words when someone else deletes the whole document while the person types: they stay on the
 * page, readable, and when the document comes back out of the trash they are saved, also after a reload. Played on a
 * document saved as a whole and on one saved in parts, as a map is.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent } from "@testing-library/react";
import { useContext, useEffect, useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { DOCUMENT_TIMING } from "../contracts/protocol.ts";
import { documentType } from "../define/define.ts";
import { ViewScopeContext } from "../host/bridge-helpers.ts";
import type { DocumentStore } from "../contracts/host.ts";
import type { RenderViewResult } from "../contracts/testing.ts";
import type { HostDocumentStore } from "./store/store.ts";
import { renderView } from "../testing/renderView.ts";
import { useDocument } from "./useDocument.ts";
import { useDocumentParts } from "./useDocumentParts.ts";
import { useDraft } from "./useDraft.ts";

/** A document saved as a whole. */
interface Note {
  readonly title: string;
}

/** A document saved in parts. */
interface Board {
  readonly head: { readonly title: string };
  readonly parts: Readonly<Record<string, Note>>;
}

/** The type saved as a whole. */
const NOTE = documentType<Note>("acme.note", "note");
/** The type saved in parts. */
const BOARD = documentType<Board>("acme.board", "board");

/** The store of the view rendered last, which a reload closes as the browser drops the page. */
let shown: DocumentStore | null = null;

/**
 * A title stored only on blur, as many fields of the modules are; read-only while the document is.
 *
 * @param props - the stored title, whether it may be changed, and what stores it
 * @returns the field
 */
function TitleField({ stored, fixed, store }: { stored: string; fixed: boolean; store: (title: string) => void }): ReactElement {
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
 * Remembers the document's store for a reload.
 */
function useShownStore(): void {
  const store = useContext(ViewScopeContext)?.store ?? null;
  useEffect(() => {
    shown = store;
  }, [store]);
}

/**
 * The view of the document saved as a whole.
 *
 * @returns the view
 */
function NoteView(): ReactElement {
  const note = useDocument(NOTE);
  useShownStore();
  const state = note.saveState;
  return (
    <>
      <TitleField stored={note.content.title} fixed={state.status === "readOnly"} store={(title) => void note.change((current) => ({ ...current, title }))} />
      <output aria-label="state">{state.status === "readOnly" ? state.reason : state.status}</output>
    </>
  );
}

/**
 * The view of the document saved in parts; its title is in a part.
 *
 * @returns the view
 */
function BoardView(): ReactElement {
  const board = useDocumentParts<Board["head"], Note>({ keys: ["notes/0"] });
  const { saveState } = useDocument(BOARD);
  useShownStore();
  return (
    <>
      <TitleField stored={board.parts.get("notes/0")?.title ?? ""} fixed={board.readOnly !== null} store={(title) => void board.editPart("notes/0", () => ({ title }))} />
      <output aria-label="state">{saveState.status === "readOnly" ? saveState.reason : saveState.status}</output>
    </>
  );
}

/** The two ways a document is saved. */
const KINDS = [
  { kind: "saved as a whole", view: NoteView, type: NOTE, content: { title: "Old" }, parted: false },
  { kind: "saved in parts", view: BoardView, type: BOARD, content: { head: { title: "Board" }, parts: { "notes/0": { title: "Old" } } }, parted: true },
] as const;

afterEach(() => {
  cleanup();
});

describe.each(KINDS)("the last words in a document $kind that someone else deletes", ({ view: View, type, content, parted }) => {
  /**
   * Opens the document, or opens it again as a reload does.
   *
   * @param before - the view before the reload
   * @returns the view
   */
  async function open(before?: RenderViewResult<unknown>): Promise<RenderViewResult<unknown>> {
    const view = await renderView(View as () => ReactElement, {
      documentType: type as typeof NOTE,
      content: content as unknown as Note,
      parted,
      ...(before === undefined ? {} : { host: before.host, reopen: before.documentId }),
    });
    await act(() => view.host.clock.advance(0));
    return view as RenderViewResult<unknown>;
  }

  /**
   * Returns the title field.
   *
   * @param view - the view
   * @returns the field
   */
  const field = (view: RenderViewResult<unknown>): HTMLInputElement => view.getByLabelText("Title") as HTMLInputElement;

  /**
   * Puts the document into the trash, and lets the open page notice.
   *
   * @param view - the view
   * @returns takes it out of the trash again
   */
  async function trash(view: RenderViewResult<unknown>): Promise<() => void> {
    const server = view.host.server;
    const kept = server.get(view.documentId);
    const summary = kept?.summary;
    if (kept === null || summary === undefined) {
      throw new Error("The document is not there");
    }
    server.remove(view.documentId);
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.refreshMs + DOCUMENT_TIMING.maxDelayMs));
    return () => {
      server.add({ id: view.documentId, module: summary.module, type: summary.type, name: summary.name, content: kept.content, version: summary.version, parted });
    };
  }

  /**
   * Types last words and leaves the field or not, loses the document, and reloads the page.
   *
   * @param leave - whether the person leaves the field before the document goes
   * @returns the view after the reload, with the kept changes restored
   */
  async function typeAndReload(leave: boolean): Promise<RenderViewResult<unknown>> {
    const view = await open();
    act(() => field(view).focus());
    fireEvent.change(field(view), { target: { value: "My last words" } });
    if (leave) {
      act(() => field(view).blur());
    }
    const back = await trash(view);
    const store = shown as HostDocumentStore | null;
    view.unmount();
    await act(async () => {
      await store?.close(false);
      await view.host.clock.advance(DOCUMENT_TIMING.refreshMs);
    });
    back();
    const again = await open(view);
    const opened = shown as HostDocumentStore | null;
    await act(async () => {
      await opened?.restoreBackup();
      await again.host.clock.advance(DOCUMENT_TIMING.refreshMs + DOCUMENT_TIMING.maxDelayMs);
    });
    return again;
  }

  /**
   * Reads the title the server has.
   *
   * @param view - the view
   * @returns the title
   */
  function storedTitle(view: RenderViewResult<unknown>): string | undefined {
    const now = view.host.server.get(view.documentId)?.content as (Note & Board) | undefined;
    return parted ? now?.parts["notes/0"]?.title : now?.title;
  }

  test("stay on the page after the field is left, and can be selected and copied", async () => {
    const view = await open();
    act(() => field(view).focus());
    fireEvent.change(field(view), { target: { value: "My last words" } });
    await trash(view);
    expect(view.getByLabelText("state").textContent).toBe("gone");
    act(() => field(view).blur());
    expect(field(view).value).toBe("My last words");
    expect(field(view).disabled).toBe(false);
  });

  test.each([{ leave: false }, { leave: true }])("are kept in the browser over a reload and come back with the document (field left first: $leave)", async ({ leave }) => {
    const again = await typeAndReload(leave);
    expect(field(again).value).toBe("My last words");
    expect(storedTitle(again)).toBe("My last words");
  });

  test.each([{ leave: false }, { leave: true }])("are saved once the document is back while the page stays open (field left first: $leave)", async ({ leave }) => {
    const view = await open();
    act(() => field(view).focus());
    fireEvent.change(field(view), { target: { value: "My last words" } });
    if (leave) {
      act(() => field(view).blur());
    }
    const back = await trash(view);
    expect(field(view).value).toBe("My last words");
    back();
    await act(() => view.host.clock.advance(2 * DOCUMENT_TIMING.refreshMs + DOCUMENT_TIMING.maxDelayMs));
    expect(storedTitle(view)).toBe("My last words");
    expect(view.getByLabelText("state").textContent).toBe("saved");
  });
});

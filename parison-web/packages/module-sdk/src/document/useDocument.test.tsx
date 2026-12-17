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
 * Tests of `useDocument` and `renderView`: a view edits, saves and undoes through the host's store, a read-only role,
 * the periodic re-read, two tabs, the wrong type and the error boundary.
 *
 * @packageDocumentation
 */

import { act, cleanup, render } from "@testing-library/react";
import { Component, type ReactElement, type ReactNode } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { DocumentViewDefinition, ViewComponent } from "../contracts/module.ts";
import type { RenderComponentOptions, RenderViewOptions, RenderViewResult } from "../contracts/testing.ts";
import { DOCUMENT_TIMING } from "../contracts/protocol.ts";
import { documentType } from "../define/define.ts";
import { defineMessages } from "../context/i18n.ts";
import { createFakeHost, fakeHostBridge } from "../testing/fakeHost.ts";
import { renderView as renderPlainView } from "../testing/renderView.ts";
import { useDocument } from "./useDocument.ts";

/** The test document. */
interface Note {
  readonly title: string;
  readonly tags: readonly string[];
}

/** The test document type, whose parse fills in missing tags. */
const NOTE = documentType<Note>("acme.notes", "note", {
  parse: (content) => {
    const value = content as Partial<Note>;
    if (typeof value.title !== "string") {
      throw new Error("A note needs a title.");
    }
    return { title: value.title, tags: value.tags ?? [] };
  },
});

/** The module's strings. */
const messages = defineMessages({ en: { title: "Title" }, de: { title: "Titel" } });

/**
 * A view that edits the note's title.
 *
 * @returns the view
 */
function NoteEditor(): ReactElement {
  const note = useDocument(NOTE);
  const t = messages.useT();
  return (
    <div>
      <label>
        {t("title")}
        <input
          value={note.content.title}
          readOnly={!note.canEdit}
          onChange={(event) => note.change((current) => ({ ...current, title: event.target.value }), { coalesce: "title" })}
        />
      </label>
      <output aria-label="state">{note.saveState.status}</output>
      <output aria-label="tags">{note.content.tags.length}</output>
      <button type="button" onClick={() => note.history.undo()} disabled={!note.history.canUndo}>
        Undo
      </button>
    </div>
  );
}

/** The view definition. */
const noteEditor: DocumentViewDefinition<Note> = {
  id: "note-editor",
  documentType: NOTE,
  load: async () => NoteEditor,
};

/** The module the view belongs to. */
const module = { id: "acme.notes", messages, views: [noteEditor as DocumentViewDefinition<unknown>] };

afterEach(() => {
  cleanup();
});

describe.each([false, true])("useDocument through renderView, strict mode %s", (strictMode) => {
  /**
   * Renders like `renderView`, under StrictMode in the second run of every test.
   *
   * @param view - the view definition or the bare component
   * @param options - the options
   * @returns the rendered view
   */
  function renderView(view: DocumentViewDefinition<Note> | ViewComponent, options: RenderViewOptions<Note> | RenderComponentOptions<Note>): Promise<RenderViewResult<Note>> {
    return typeof view === "function"
      ? renderPlainView(view, { ...(options as RenderComponentOptions<Note>), strictMode })
      : renderPlainView(view, { ...options, strictMode });
  }

  test("renders the parsed content and types into the store", async () => {
    const view = await renderView(noteEditor, { content: { title: "Hello" } as Note, module });
    const field = view.getByLabelText("Title");
    expect((field as HTMLInputElement).value).toBe("Hello");
    expect(view.getByLabelText("tags").textContent).toBe("0");
    await view.user.type(field, "!!");
    expect(view.content().title).toBe("Hello!!");
    expect(view.getByLabelText("state").textContent).toBe("pending");
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
    expect(view.getByLabelText("state").textContent).toBe("saved");
    expect(view.host.server.saves).toHaveLength(1);
    expect(view.host.server.get(view.documentId)?.content).toEqual({ title: "Hello!!", tags: [] });
  });

  test("joins the typing into one undo step", async () => {
    const view = await renderView(noteEditor, { content: { title: "", tags: [] }, module });
    await view.user.type(view.getByLabelText("Title"), "abc");
    await view.user.click(view.getByRole("button", { name: "Undo" }));
    expect(view.content().title).toBe("");
    expect(view.document.handle.history.canUndo).toBe(false);
  });

  test("shows a VIEWER the document read-only and ignores changes", async () => {
    const view = await renderView(noteEditor, { content: { title: "Hello", tags: [] }, role: "VIEWER", module });
    expect(view.getByLabelText("state").textContent).toBe("readOnly");
    view.document.handle.change((note) => ({ ...note, title: "x" }));
    expect(view.content().title).toBe("Hello");
  });

  test("renders a bare component with its document type and the module's language", async () => {
    const view = await renderView(NoteEditor, { content: { title: "Hallo", tags: [] }, documentType: NOTE, module, language: "de" });
    expect(view.getByLabelText("Titel")).toBeTruthy();
  });

  test("re-reads every 30 s while the view is mounted", async () => {
    const view = await renderView(noteEditor, { content: { title: "Hello", tags: [] }, module });
    view.host.server.edit(view.documentId, (content) => ({ ...(content as Note), title: "Ada's" }));
    await view.host.clock.advance(DOCUMENT_TIMING.refreshMs);
    expect((view.getByLabelText("Title") as HTMLInputElement).value).toBe("Ada's");
  });

  test("reads another person's save at once, without waiting for the periodic re-read", async () => {
    const view = await renderView(noteEditor, { content: { title: "Hello", tags: [] }, module });
    await view.host.clock.advance(0);
    const stored = view.host.server.get(view.documentId);
    if (stored === null) {
      throw new Error("the document is not stored");
    }
    const ada = createFakeHost({ peer: view.host, user: { username: "ada", displayName: "Ada" } });
    const saved = await fakeHostBridge(ada).saveContent("p", view.documentId, { title: "Ada's", tags: [] }, stored.summary.version, stored.summary.dataVersion);
    expect(saved.kind).toBe("saved");
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
    expect((view.getByLabelText("Title") as HTMLInputElement).value).toBe("Ada's");
  });

  test("holds the person's unsaved edit of a place another person's announced save changed too as a conflict, and takes the rest", async () => {
    const view = await renderView(noteEditor, { content: { title: "Hello", tags: [] }, module });
    await view.host.clock.advance(0);
    const stored = view.host.server.get(view.documentId);
    if (stored === null) {
      throw new Error("the document is not stored");
    }
    act(() => view.document.handle.change((note) => ({ ...note, title: "Mine" })));
    const ada = createFakeHost({ peer: view.host, user: { username: "ada", displayName: "Ada" } });
    await fakeHostBridge(ada).saveContent("p", view.documentId, { title: "Ada's", tags: ["ada"] }, stored.summary.version, stored.summary.dataVersion);
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
    expect(view.content()).toEqual({ title: "Ada's", tags: ["ada"] });
    expect(view.document.handle.conflicts.map((conflict) => [conflict.mine, conflict.theirs, conflict.by?.displayName])).toEqual([["Mine", "Ada's", "Ada"]]);
    act(() => view.document.handle.conflicts[0]?.keepMine());
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs * 6);
    expect((view.host.server.get(view.documentId)?.content as Note).title, "kept, the person's edit is saved").toBe("Mine");
  });

  test("reads saves announced close together once", async () => {
    const view = await renderView(noteEditor, { content: { title: "Hello", tags: [] }, module });
    await view.host.clock.advance(0);
    const ada = createFakeHost({ peer: view.host, user: { username: "ada", displayName: "Ada" } });
    const bridge = fakeHostBridge(ada);
    for (const title of ["one", "two", "three"]) {
      const current = view.host.server.get(view.documentId);
      if (current === null) {
        throw new Error("the document is not stored");
      }
      await bridge.saveContent("p", view.documentId, { title, tags: [] }, current.summary.version, current.summary.dataVersion);
    }
    const before = view.host.server.readCount;
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
    expect(view.host.server.readCount - before).toBe(1);
    expect(view.content().title).toBe("three");
  });

  test("reads saves announced in a steady stream no later than a save waits", async () => {
    const view = await renderView(noteEditor, { content: { title: "Hello", tags: [] }, module });
    await view.host.clock.advance(0);
    const ada = createFakeHost({ peer: view.host, user: { username: "ada", displayName: "Ada" } });
    const bridge = fakeHostBridge(ada);
    const before = view.host.server.readCount;
    const step = Math.floor(DOCUMENT_TIMING.quietMs / 2);
    for (let elapsed = 0, round = 0; elapsed <= DOCUMENT_TIMING.maxDelayMs; elapsed += step, round++) {
      const current = view.host.server.get(view.documentId);
      if (current === null) {
        throw new Error("the document is not stored");
      }
      await bridge.saveContent("p", view.documentId, { title: `round ${String(round)}`, tags: [] }, current.summary.version, current.summary.dataVersion);
      await view.host.clock.advance(step);
    }
    expect(view.host.server.readCount - before, "a stream shorter apart than the pause is still read").toBeGreaterThan(0);
  });

  test("saves when the view unmounts", async () => {
    const view = await renderView(noteEditor, { content: { title: "", tags: [] }, module });
    view.document.handle.change((note) => ({ ...note, title: "Bye" }));
    view.unmount();
    await view.host.clock.advance(0);
    expect(view.host.server.saves).toHaveLength(1);
  });

  test("merges another user's change on refresh and holds the place both changed for the person to decide", async () => {
    const view = await renderView(noteEditor, { content: { title: "Hello", tags: [] }, module });
    view.document.handle.change((note) => ({ ...note, title: "Mine" }));
    view.host.server.edit(view.documentId, (content) => ({ ...(content as Note), title: "Ada's" }));
    await view.document.refresh();
    expect(view.content().title).toBe("Ada's");
    expect(view.document.handle.conflicts.map((conflict) => conflict.mine)).toEqual(["Mine"]);
    expect(view.host.toasts).toEqual([]);
  });

  test("shows a second tab read-only and hands it the document on a claim", async () => {
    const first = await renderView(noteEditor, { content: { title: "Hello", tags: [] }, module });
    await first.host.clock.advance(DOCUMENT_TIMING.heartbeatMs);
    const peer = createFakeHost({ peer: first.host });
    // The second tab renders the same document: open it through a second registry on the peer.
    const { createDocumentStoreRegistry } = await import("../host/documents.ts");
    const { fakeHostBridge } = await import("../testing/fakeHost.ts");
    const registry = createDocumentStoreRegistry(fakeHostBridge(peer));
    const read = peer.server.get(first.documentId);
    if (read === null) {
      throw new Error("missing document");
    }
    const second = registry.open("project-1", read, NOTE as never);
    await first.host.clock.advance(0);
    expect(second.getSnapshot().ownership).toBe("otherTab");
    const claimed = second.claimOwnership();
    await first.host.clock.advance(0);
    await claimed;
    expect(second.getSnapshot().ownership).toBe("owner");
    expect(first.getByLabelText("state").textContent).toBe("readOnly");
  });
});

/**
 * An error boundary that shows the message of what its children threw.
 */
class Boundary extends Component<{ readonly children: ReactNode }, { readonly error: string | null }> {
  state = { error: null };

  static getDerivedStateFromError(error: unknown): { readonly error: string } {
    return { error: error instanceof Error ? error.message : String(error) };
  }

  render(): ReactNode {
    return this.state.error === null ? this.props.children : <p role="alert">{this.state.error}</p>;
  }
}

describe("useDocument errors", () => {
  /** The plain `renderView`. */
  const renderView = renderPlainView;

  test("throws outside a module view", () => {
    const Lonely = (): ReactElement => {
      useDocument(NOTE);
      return <p />;
    };
    const quiet = console.error;
    console.error = () => undefined;
    try {
      const { getByRole } = render(
        <Boundary>
          <Lonely />
        </Boundary>,
      );
      expect(getByRole("alert").textContent).toMatch(/useDocument needs the Parison host/);
    } finally {
      console.error = quiet;
    }
  });

  test("throws when the view asks for another document type", async () => {
    const OTHER = documentType<Note>("acme.notes", "other");
    const Wrong = (): ReactElement => {
      useDocument(OTHER);
      return <p />;
    };
    const Wrapped = (): ReactElement => (
      <Boundary>
        <Wrong />
      </Boundary>
    );
    const quiet = console.error;
    console.error = () => undefined;
    try {
      const view = await renderView(Wrapped, { content: { title: "x", tags: [] }, documentType: NOTE });
      expect(view.getByRole("alert").textContent).toMatch(/useDocument\(acme\.notes\/other\) was called in a view of a acme\.notes\/note document/);
    } finally {
      console.error = quiet;
    }
  });

  test("hands an error of parse on a later read to the view's error boundary", async () => {
    const Wrapped = (): ReactElement => (
      <Boundary>
        <NoteEditor />
      </Boundary>
    );
    const quiet = console.error;
    console.error = () => undefined;
    try {
      const view = await renderView(Wrapped, { content: { title: "x", tags: [] }, documentType: NOTE, module });
      view.host.server.edit(view.documentId, () => ({ broken: true }));
      await view.document.refresh();
      expect(view.getByRole("alert").textContent).toBe("A note needs a title.");
    } finally {
      console.error = quiet;
    }
  });
});

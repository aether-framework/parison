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
 * Tests of `useKeptItems`: what a person types in an entry of a controlled editor survives someone else deleting the
 * entry, also when the editor leaves the page before the person answered.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { defineMessages } from "../context/i18n.ts";
import type { RenderViewResult } from "../contracts/testing.ts";
import { documentType } from "../define/define.ts";
import { renderView } from "../testing/renderView.ts";
import { useKeptItems } from "./keptItems.ts";
import { DOCUMENT_TIMING } from "../contracts/protocol.ts";
import { useDocument } from "./useDocument.ts";
import { useDraft } from "./useDraft.ts";

/** An entry with a text stored on blur. */
interface Item {
  readonly id: string;
  readonly text: string;
}

/** The document. */
interface Plan {
  readonly items: readonly Item[];
}

const PLAN = documentType<Plan>("acme.plans", "plan", { parse: (content) => content as Plan });
const messages = defineMessages({ en: { title: "Plan" } });
const module = { id: "acme.plans", messages, views: [] };
const JONA = { id: "u-jona", username: "jona", displayName: "Jona", role: "USER" } as const;
const item = (id: string): Item => ({ id, text: id });

/**
 * A text that is stored when the person leaves it.
 *
 * @param props - the entry and where its text goes
 * @returns the field
 */
function Text(props: { readonly entry: Item; readonly onStore: (next: Item) => void }): ReactElement {
  const { entry, onStore } = props;
  const [draft, setDraft] = useState<string | null>(null);
  const commit = (): void => {
    if (draft !== null && draft !== entry.text) onStore({ ...entry, text: draft });
    setDraft(null);
  };
  useDraft(`text:${entry.id}`, draft === null ? null : { flush: commit });
  return <input aria-label={entry.id} value={draft ?? entry.text} onChange={(event) => setDraft(event.target.value)} onBlur={commit} />;
}

/** What the editor answers when an entry is brought back. */
let answer: unknown = true;

/**
 * An editor that gets its list as a value.
 *
 * @param props - the list and where a changed one goes
 * @returns the editor
 */
function Editor(props: { readonly items: readonly Item[]; readonly onChange: (items: readonly Item[]) => void }): ReactElement {
  const { items, onChange } = props;
  const rows = useKeptItems(items, {
    place: "kept",
    restore: (entry, at) => {
      if (answer === true) onChange([...items.slice(0, at), entry, ...items.slice(at).filter((each) => each.id !== entry.id)]);
      return answer;
    },
  });
  return (
    <ul>
      {rows.map((row) => (
        <li key={row.key} ref={row.ref} data-testid="row">
          {row.scope(<Text entry={row.entry} onStore={row.change ?? ((next) => onChange(items.map((each) => (each.id === next.id ? next : each))))} />)}
          <button type="button" onClick={() => onChange(items.filter((each) => each.id !== row.entry.id))}>{`remove ${row.entry.id}`}</button>
          {row.removed === null ? null : (
            <>
              <p>{`${row.removed.by?.displayName ?? "someone"}${row.removed.returned ? ", another version" : ""}`}</p>
              <button type="button" onClick={row.removed.keep}>keep</button>
              <button type="button" onClick={row.removed.letGo}>let go</button>
            </>
          )}
        </li>
      ))}
    </ul>
  );
}

/**
 * The editor behind a button that hides it.
 *
 * @returns the view
 */
function PlanView(): ReactElement {
  const plan = useDocument(PLAN);
  const [open, setOpen] = useState(true);
  return (
    <>
      <button type="button" onClick={() => setOpen(!open)}>toggle</button>
      {open ? <Editor items={plan.content.items} onChange={(items) => plan.change(() => ({ items }))} /> : null}
    </>
  );
}

/** An open view. */
type View = RenderViewResult<Plan>;

/**
 * Opens three entries.
 *
 * @returns the view
 */
const open = async (): Promise<View> =>
  renderView<Plan>(PlanView, { documentType: PLAN, content: { items: ["a", "b", "c"].map(item) }, module });

/**
 * Lets Jona store other entries, and this tab hear of it.
 *
 * @param view - the view
 * @param ids - the entries that are left
 */
async function jona(view: View, ids: readonly string[]): Promise<void> {
  view.host.server.edit(view.documentId, () => ({ items: ids.map(item) }), JONA);
  await act(() => view.host.clock.advance(DOCUMENT_TIMING.refreshMs));
}

/**
 * Reads the fields in their order.
 *
 * @param view - the view
 * @returns the texts
 */
const texts = (view: View): readonly string[] => view.getAllByRole("textbox").map((field) => (field as HTMLInputElement).value);

/**
 * Reads the stored texts.
 *
 * @param view - the view
 * @returns the texts
 */
const stored = (view: View): readonly string[] => (view.document.handle.content as Plan).items.map((each) => each.text);

/**
 * Types in "b" and lets Jona delete it.
 *
 * @returns the view
 */
async function deletedWhileTyping(): Promise<View> {
  const view = await open();
  await view.user.type(view.getByRole("textbox", { name: "b" }), "ig");
  await jona(view, ["a", "c"]);
  return view;
}

afterEach(() => {
  answer = true;
  cleanup();
});

describe("an entry someone else deletes while the person types in it", () => {
  test("stays at its place with the text, says who, and takes more text", async () => {
    const view = await deletedWhileTyping();
    expect(texts(view)).toEqual(["a", "big", "c"]);
    expect(stored(view)).toEqual(["a", "c"]);
    expect(view.getByText("Jona")).toBeTruthy();
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.keyboard("ger");
    await view.user.tab();
    expect(texts(view)).toEqual(["a", "bigger", "c"]);
    await view.user.click(view.getByRole("button", { name: "keep" }));
    expect(stored(view)).toEqual(["a", "bigger", "c"]);
    expect(view.queryByRole("button", { name: "keep" })).toBeNull();
    await act(() => view.document.handle.flush());
    expect(view.document.handle.saveState.status).toBe("saved");
  });

  test("goes when the person lets it go", async () => {
    const view = await deletedWhileTyping();
    await view.user.click(view.getByRole("button", { name: "let go" }));
    expect(texts(view)).toEqual(["a", "c"]);
    expect(stored(view)).toEqual(["a", "c"]);
    expect(view.document.handle.saveState.status).toBe("saved");
  });

  test("lets go of the typing still open in its field, so that it is not stored later", async () => {
    const view = await deletedWhileTyping();
    // The first typing is stored and waits; more typing in the field is still open when Jona brings the entry back.
    await view.user.tab();
    await view.user.type(view.getByRole("textbox", { name: "b" }), "ger");
    view.host.server.edit(view.documentId, () => ({ items: [item("a"), { id: "b", text: "theirs" }, item("c")] }), JONA);
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.refreshMs));
    expect(texts(view)).toEqual(["a", "bigger", "c"]);
    // The answer is given without a click that would store the typing first.
    fireEvent.click(view.getByRole("button", { name: "let go" }));
    expect(texts(view)).toEqual(["a", "theirs", "c"]);
    await view.user.tab();
    await act(() => view.document.handle.flush());
    expect(texts(view)).toEqual(["a", "theirs", "c"]);
    expect(stored(view)).toEqual(["a", "theirs", "c"]);
  });

  test("still waits after the editor left the page and came back", async () => {
    const view = await deletedWhileTyping();
    await view.user.click(view.getByRole("button", { name: "toggle" }));
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(view.getByRole("button", { name: "toggle" }));
    expect(texts(view)).toEqual(["a", "big", "c"]);
    await view.user.click(view.getByRole("button", { name: "keep" }));
    expect(stored(view)).toEqual(["a", "big", "c"]);
  });

  test("keeps the text typed last when the editor leaves the page while the person still types", async () => {
    const view = await deletedWhileTyping();
    fireEvent.click(view.getByRole("button", { name: "toggle" }));
    fireEvent.click(view.getByRole("button", { name: "toggle" }));
    expect(texts(view)).toEqual(["a", "big", "c"]);
  });

  test.each([false, Promise.resolve(false)])("keeps asking when it could not be brought back", async (refused) => {
    answer = refused;
    const view = await deletedWhileTyping();
    await view.user.click(view.getByRole("button", { name: "keep" }));
    expect(texts(view)).toEqual(["a", "big", "c"]);
    expect(view.getByRole("button", { name: "keep" })).toBeTruthy();
  });

  test("is the list's again with the text when the other person brings it back", async () => {
    const view = await deletedWhileTyping();
    await view.user.tab();
    await jona(view, ["a", "b", "c"]);
    expect(view.queryByRole("button", { name: "keep" })).toBeNull();
    expect(stored(view)).toEqual(["a", "big", "c"]);
  });

  test.each([
    ["keep", "big"],
    ["let go", "Jona's"],
  ])("asks which version stays when the other person keeps it with another text: %s", async (choice, text) => {
    const view = await deletedWhileTyping();
    await view.user.tab();
    view.host.server.edit(view.documentId, () => ({ items: [item("a"), { id: "b", text: "Jona's" }, item("c")] }), JONA);
    await act(() => view.host.clock.advance(DOCUMENT_TIMING.refreshMs));
    expect(stored(view)).toEqual(["a", "Jona's", "c"]);
    expect(texts(view)).toEqual(["a", "big", "c"]);
    expect(view.getByText("Jona, another version")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: choice }));
    expect(texts(view)).toEqual(["a", text, "c"]);
    expect(stored(view)).toEqual(["a", text, "c"]);
    expect(view.queryByRole("button", { name: "keep" })).toBeNull();
  });
});

describe("an entry changed but not saved yet when someone else deletes it", () => {
  /**
   * Changes "b", lets Jona delete it, and goes on typing.
   *
   * @returns the view
   */
  async function changedThenDeleted(): Promise<View> {
    const view = await open();
    const field = view.getByRole("textbox", { name: "b" });
    await view.user.type(field, "ig");
    await view.user.tab();
    await view.user.click(field);
    await jona(view, ["a", "c"]);
    await view.user.type(field, "ger");
    await view.user.tab();
    expect(texts(view)).toEqual(["a", "bigger", "c"]);
    expect(view.document.handle.conflicts.map((conflict) => conflict.mine)).toEqual([{ id: "b", text: "bigger" }]);
    return view;
  }

  test.each([
    ["keep", ["a", "bigger", "c"]],
    ["let go", ["a", "c"]],
  ])("one answer decides the document's conflict too: %s", async (choice, left) => {
    const view = await changedThenDeleted();
    await view.user.click(view.getByRole("button", { name: choice }));
    expect(view.document.handle.conflicts).toHaveLength(0);
    expect(texts(view)).toEqual(left);
    await act(() => view.document.handle.flush());
    expect(stored(view)).toEqual(left);
    expect(view.document.handle.saveState.status).toBe("saved");
  });

  test("the answer given at the document is the entry's too", async () => {
    const view = await changedThenDeleted();
    act(() => view.document.handle.conflicts[0]?.keepMine());
    expect(texts(view)).toEqual(["a", "bigger", "c"]);
    expect(view.queryByRole("button", { name: "keep" })).toBeNull();
  });

  test("brought back by the other person, it asks which version stays", async () => {
    const view = await changedThenDeleted();
    await jona(view, ["a", "b", "c"]);
    expect(texts(view)).toEqual(["a", "bigger", "c"]);
    await view.user.click(view.getByRole("button", { name: "keep" }));
    expect(stored(view)).toEqual(["a", "bigger", "c"]);
    expect(view.document.handle.conflicts).toHaveLength(0);
  });
});

describe("an entry goes as usual", () => {
  test("when nobody types in it", async () => {
    const view = await open();
    await view.user.type(view.getByRole("textbox", { name: "a" }), "x");
    await jona(view, ["a", "c"]);
    expect(texts(view)).toEqual(["ax", "c"]);
    expect(view.queryByRole("button", { name: "keep" })).toBeNull();
  });

  test("when the person removes it themselves", async () => {
    const view = await open();
    await view.user.type(view.getByRole("textbox", { name: "b" }), "ig");
    await view.user.click(view.getByRole("button", { name: "remove b" }));
    expect(texts(view)).toEqual(["a", "c"]);
  });
});

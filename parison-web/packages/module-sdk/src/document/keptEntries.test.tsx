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
 * Tests of `useKeptEntries`: what a person types in an entry of a list survives someone else deleting the entry. A
 * seeded model-based test plays typing, saving, deletions and edits of someone else, removals of the person and both
 * answers to the question.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent } from "@testing-library/react";
import { useContext, useEffect, useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { defineMessages } from "../context/i18n.ts";
import type { DocumentStore } from "../contracts/host.ts";
import type { KeptEntry } from "../contracts/keptEntries.ts";
import type { RenderViewResult } from "../contracts/testing.ts";
import { documentType } from "../define/define.ts";
import { ViewScopeContext } from "../host/bridge-helpers.ts";
import { renderView } from "../testing/renderView.ts";
import { seedRange, seedsTitle } from "../testing/seeds.ts";
import { useKeptEntries } from "./keptEntries.ts";
import type { HostDocumentStore } from "./store/store.ts";
import { useDocument } from "./useDocument.ts";
import { useDraft } from "./useDraft.ts";

/** An entry: a text stored as it is typed, a note stored on blur, and a count the person does not edit. */
interface Item {
  readonly id: string;
  readonly text: string;
  readonly note: string;
  readonly count: number;
}

/** The document. */
interface Plan {
  readonly items: readonly Item[];
}

const PLAN = documentType<Plan>("acme.plans", "plan", { parse: (content) => content as Plan });
const messages = defineMessages({ en: { title: "Plan" } });
const module = { id: "acme.plans", messages, views: [] };
const JONA = { id: "u-jona", username: "jona", displayName: "Jona", role: "USER" } as const;

/**
 * Changes an entry.
 *
 * @param plan - the document
 * @param id - the entry
 * @param change - its new values
 * @returns the document with them
 */
const changed = (plan: Plan, id: string, change: Partial<Item>): Plan => ({ items: plan.items.map((item) => (item.id === id ? { ...item, ...change } : item)) });
/**
 * Removes an entry.
 *
 * @param plan - the document
 * @param id - the entry
 * @returns the document without it
 */
const without = (plan: Plan, id: string): Plan => ({ items: plan.items.filter((item) => item.id !== id) });

/**
 * A note that is stored only when the person leaves it.
 *
 * @param props - its entry
 * @returns the field
 */
function Note(props: { readonly row: KeptEntry<Plan, Item> }): ReactElement {
  const { row } = props;
  const { entry } = row;
  const [draft, setDraft] = useState<string | null>(null);
  const commit = (): void => {
    if (draft !== null && draft !== entry.note) row.change((plan) => changed(plan, entry.id, { note: draft }));
    setDraft(null);
  };
  useDraft(`note:${entry.id}`, draft === null ? null : { flush: commit });
  return <input aria-label={`note ${entry.id}`} value={draft ?? entry.note} onChange={(event) => setDraft(event.target.value)} onBlur={commit} />;
}

/** The store of the view rendered last, which a reload closes as the browser drops the page. */
let shownStore: DocumentStore | null = null;

/**
 * The list, with the question as two buttons.
 *
 * @returns the view
 */
function PlanView(): ReactElement {
  const plan = useDocument(PLAN);
  const store = useContext(ViewScopeContext)?.store ?? null;
  useEffect(() => {
    shownStore = store;
  }, [store]);
  const rows = useKeptEntries(plan, { path: ["items"], read: (content) => content.items });
  return (
    <ul>
      {rows.map((row) => (
        <li key={row.key} ref={row.ref} data-testid={row.entry.id} data-returned={row.removed?.returned === true ? (row.removed.by?.displayName ?? "someone") : undefined}>
          {row.scope(
            <>
              <input
                aria-label={`text ${row.entry.id}`}
                value={row.entry.text}
                onChange={(event) => row.change((content) => changed(content, row.entry.id, { text: event.target.value }), { label: "Text", coalesce: row.entry.id })}
              />
              <Note row={row} />
            </>,
          )}
          <button type="button" onClick={() => row.change((content) => without(content, row.entry.id), { label: "Remove" })}>{`remove ${row.entry.id}`}</button>
          {row.removed === null ? null : (
            <p>
              <button type="button" onClick={row.removed.keep}>{`keep ${row.entry.id}`}</button>
              <button type="button" onClick={row.removed.letGo}>{`let go ${row.entry.id}`}</button>
            </p>
          )}
        </li>
      ))}
    </ul>
  );
}

/**
 * The list inside an entry of a list that has no text of its own: one group around every item.
 *
 * @returns the view
 */
function GroupedView(): ReactElement {
  const plan = useDocument(GROUPED);
  const groups = useKeptEntries(plan, { path: ["groups"], read: (content) => content.groups });
  const rows = useKeptEntries(plan, { path: ["items"], read: (content) => content.items });
  return (
    <>
      {groups.map((group) => (
        <section key={group.key} ref={group.ref}>
          {group.scope(rows.map((row) => <div key={row.key} ref={row.ref}>{row.scope(<Note row={row as unknown as KeptEntry<Plan, Item>} />)}</div>))}
          {group.removed === null ? null : <p>group gone</p>}
        </section>
      ))}
    </>
  );
}

/** A document with a list whose entries belong to one of another list. */
interface Grouped extends Plan {
  readonly groups: readonly { readonly id: string }[];
}

const GROUPED = documentType<Grouped>("acme.plans", "grouped", { parse: (content) => content as Grouped });

const START: Plan = { items: ["a", "b", "c", "d"].map((id) => ({ id, text: id, note: "", count: 0 })) };

/**
 * Opens the view on a new document, or on one again as a reload does.
 *
 * @param before - the view before the reload
 * @returns the view
 */
const open = (before?: RenderViewResult<Plan>): Promise<RenderViewResult<Plan>> =>
  renderView<Plan>(PlanView, { documentType: PLAN, content: START, module, ...(before === undefined ? {} : { host: before.host, reopen: before.documentId }) });

/**
 * Creates a seeded generator of numbers (mulberry32).
 *
 * @param seed - the seed
 * @returns the generator, numbers from 0 up to 1
 */
function mulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = Math.imul(state ^ (state >>> 15), state | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4_294_967_296;
  };
}

const SEEDS = seedRange(1, 120, 20);

describe("useKeptEntries", () => {
  afterEach(cleanup);

  test("typing stored only on blur is kept too, and the person's own removal of a kept entry lets it go", async () => {
    const view = await open();
    for (const id of ["b", "c"]) {
      const note = view.getByLabelText(`note ${id}`);
      act(() => note.focus());
      fireEvent.change(note, { target: { value: `note of ${id}` } });
      view.host.server.edit(view.documentId, (content) => without(content as Plan, id), JONA);
      await view.document.refresh();
      fireEvent.blur(note);
      expect((view.getByLabelText(`note ${id}`) as HTMLInputElement).value).toBe(`note of ${id}`);
    }
    fireEvent.click(view.getByText("keep b"));
    fireEvent.click(view.getByText("remove c"));
    expect(view.document.handle.conflicts).toHaveLength(0);
    expect((view.content() as Plan).items).toEqual([START.items[0], { ...START.items[1], note: "note of b" }, START.items[3]]);
  });

  test("the changes a reload offers back ask again, with what was typed", async () => {
    const view = await open();
    const text = view.getByLabelText("text b");
    act(() => text.focus());
    view.host.server.edit(view.documentId, (content) => without(content as Plan, "b"), JONA);
    await view.document.refresh();
    fireEvent.change(text, { target: { value: "typed after it went" } });
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    const store = shownStore as HostDocumentStore | null;
    view.unmount();
    await act(async () => void (await store?.close(false)));
    const again = await open(view);
    // The shell offers the changes the closed page kept; the person takes them back.
    const reopened = shownStore as HostDocumentStore | null;
    await act(async () => void (await reopened?.restoreBackup()));
    expect((again.getByLabelText("text b") as HTMLInputElement).value).toBe("typed after it went");
    fireEvent.click(again.getByText("keep b"));
    // The backup knows the entry but not its neighbors: kept after a reload it comes back at the end.
    expect((again.content() as Plan).items).toEqual([...START.items.filter((item) => item.id !== "b"), { ...START.items[1], text: "typed after it went" }]);
  });

  test("typing left in an entry inside another one keeps both", async () => {
    const view = await renderView<Grouped>(GroupedView, { documentType: GROUPED, content: { ...START, groups: [{ id: "g" }] }, module });
    fireEvent.change(view.getByLabelText("note b"), { target: { value: "half a note" } });
    view.host.server.edit(view.documentId, () => ({ items: [], groups: [] }), JONA);
    await view.document.refresh();
    expect(view.getByText("group gone")).toBeTruthy();
    expect((view.getByLabelText("note b") as HTMLInputElement).value).toBe("half a note");
  });

  test("an entry the person only has the keyboard in, deleted and brought back with another value, asks nothing", async () => {
    const view = await open();
    act(() => view.getByLabelText("text b").focus());
    view.host.server.edit(view.documentId, (content) => without(content as Plan, "b"), JONA);
    await view.document.refresh();
    expect(view.queryByText("keep b")).not.toBeNull();
    view.host.server.edit(view.documentId, (content) => ({ items: [...(content as Plan).items, { ...START.items[1], count: 9 }] }), JONA);
    await view.document.refresh();
    expect(view.document.handle.conflicts).toHaveLength(0);
    expect(view.queryByText("keep b")).toBeNull();
    fireEvent.change(view.getByLabelText("text b"), { target: { value: "typed now" } });
    expect((view.content() as Plan).items.find((item) => item.id === "b")).toEqual({ ...START.items[1], count: 9, text: "typed now" });
  });

  test("an entry typed in and typed back to what it was, deleted and brought back with another value, is still asked about", async () => {
    const view = await open();
    const text = view.getByLabelText("text b");
    act(() => text.focus());
    fireEvent.change(text, { target: { value: "typed" } });
    view.host.server.edit(view.documentId, (content) => without(content as Plan, "b"), JONA);
    await view.document.refresh();
    fireEvent.change(view.getByLabelText("text b"), { target: { value: "b" } });
    view.host.server.edit(view.documentId, (content) => ({ items: [...(content as Plan).items, { ...START.items[1], text: "Theirs", count: 9 }] }), JONA);
    await view.document.refresh();
    expect(view.document.handle.conflicts.map((conflict) => [conflict.theirs, conflict.mine])).toEqual([[{ ...START.items[1], text: "Theirs", count: 9 }, START.items[1]]]);
  });

  test("the person's own deletion in another tab asks in nobody's name", async () => {
    const view = await open();
    view.host.server.edit(view.documentId, (content) => changed(content as Plan, "c", { count: 1 }), JONA);
    await view.document.refresh();
    act(() => view.getByLabelText("text b").focus());
    view.host.server.edit(view.documentId, (content) => without(content as Plan, "b"), { username: "mira", displayName: "Mira" });
    await view.document.refresh();
    expect(view.document.handle.conflicts.map((conflict) => conflict.by)).toEqual([null]);
  });

  /**
   * Types in "b", which Jona then deletes.
   *
   * @returns the view
   */
  const typedInDeleted = async (): Promise<RenderViewResult<Plan>> => {
    const view = await open();
    const text = view.getByLabelText("text b");
    act(() => text.focus());
    view.host.server.edit(view.documentId, (content) => without(content as Plan, "b"), JONA);
    await view.document.refresh();
    fireEvent.change(text, { target: { value: "mine" } });
    return view;
  };
  /**
   * Has Jona store "b" again.
   *
   * @param view - the view
   * @param entry - the entry Jona stores
   */
  const broughtBack = (view: RenderViewResult<Plan>, entry: Item): void => {
    view.host.server.edit(view.documentId, (content) => ({ items: [...without(content as Plan, "b").items, entry] }), JONA);
  };
  const jonas = { ...START.items[1], text: "Jona's" } as Item;

  test.each([
    ["at the same time", true],
    ["first", false],
  ] as const)("two people keep the same entry, the other one %s: the person sees their text and chooses between the two", async (_when, meanwhile) => {
    for (const choice of ["keep b", "let go b"]) {
      const view = await typedInDeleted();
      if (meanwhile) {
        fireEvent.click(view.getByText("keep b"));
        broughtBack(view, jonas);
        await act(() => view.document.handle.flush());
      } else {
        broughtBack(view, jonas);
      }
      await view.document.refresh();
      const text = view.getByLabelText("text b") as HTMLInputElement;
      expect(text.value).toBe("mine");
      expect(view.getByTestId("b").dataset["returned"]).toBe("Jona");
      expect((view.document.handle.content as Plan).items.find((item) => item.id === "b")?.text).toBe("Jona's");
      fireEvent.change(text, { target: { value: "mine, longer" } });
      expect(text.value).toBe("mine, longer");
      fireEvent.click(view.getByText(choice));
      expect(view.document.handle.conflicts).toHaveLength(0);
      expect(view.queryByText("keep b")).toBeNull();
      expect((view.content() as Plan).items.find((item) => item.id === "b")?.text).toBe(choice === "keep b" ? "mine, longer" : "Jona's");
      cleanup();
    }
  });

  test("an entry the other person brings back by undo shows what the person typed since, and asks", async () => {
    const view = await typedInDeleted();
    broughtBack(view, START.items[1] as Item);
    await view.document.refresh();
    expect((view.getByLabelText("text b") as HTMLInputElement).value).toBe("mine");
    fireEvent.click(view.getByText("keep b"));
    expect((view.content() as Plan).items.find((item) => item.id === "b")?.text).toBe("mine");
  });

  test("a checkbox or a button that has the keyboard asks nothing", async () => {
    const view = await open();
    act(() => view.getByText("remove b").focus());
    view.host.server.edit(view.documentId, (content) => without(content as Plan, "b"), JONA);
    await view.document.refresh();
    expect(view.queryByTestId("b")).toBeNull();
  });

  test.each(SEEDS)(`nothing typed is lost, whoever deletes what and when ${seedsTitle(SEEDS, 120)}: seed %i`, async (seed) => {
    const random = mulberry32(seed);
    const view = await open();
    /** What the person typed in each entry; an entry leaves when the person lets it go. */
    const typed = new Map<string, string>();
    /** The entries with typing the server does not have. */
    const unsaved = new Set<string>();
    let focused: string | null = null;
    let number = 0;
    const log: string[] = [];
    const box = (id: string): HTMLInputElement | null => view.queryByLabelText(`text ${id}`) as HTMLInputElement | null;
    const asked = (id: string): HTMLElement | null => view.queryByText(`keep ${id}`);
    const onPage = (): readonly string[] => [...view.container.querySelectorAll("li")].map((row) => row.dataset["testid"] ?? "");
    const pick = (): string | undefined => onPage()[Math.floor(random() * onPage().length)];
    for (let step = 0; step < 40; step++) {
      const id = pick();
      const roll = random();
      if (roll < 0.35 && id !== undefined) {
        const field = box(id) as HTMLInputElement;
        act(() => field.focus());
        focused = id;
        const text = `${id}${String(++number)}`;
        fireEvent.change(field, { target: { value: text } });
        typed.set(id, text);
        unsaved.add(id);
        log.push(`type ${text}`);
      } else if (roll < 0.5) {
        await act(async () => void (await view.document.handle.flush()));
        unsaved.clear();
        log.push("save");
      } else if (roll < 0.7 && id !== undefined) {
        const victim = focused !== null && random() < 0.6 ? focused : id;
        const was = box(victim);
        const mustStay = was !== null && (victim === focused || unsaved.has(victim) || asked(victim) !== null);
        view.host.server.edit(view.documentId, (content) => without(content as Plan, victim), JONA);
        await view.document.refresh();
        log.push(`they delete ${victim}`);
        expect(box(victim) !== null, log.join(", ")).toBe(mustStay);
        if (!mustStay) typed.delete(victim);
        else expect(box(victim), log.join(", ")).toBe(was);
      } else if (roll < 0.8) {
        const added = `n${String(++number)}`;
        view.host.server.edit(view.documentId, (content) => ({ items: [{ id: added, text: added, note: "", count: 0 }, ...(content as Plan).items.map((item) => ({ ...item, count: item.count + 1 }))] }), JONA);
        await view.document.refresh();
        log.push(`they add ${added}`);
      } else if (id !== undefined && asked(id) !== null) {
        const keep = random() < 0.6;
        fireEvent.click(view.getByText(`${keep ? "keep" : "let go"} ${id}`));
        log.push(`${keep ? "keep" : "let go"} ${id}`);
        expect(asked(id), log.join(", ")).toBeNull();
        if (keep) unsaved.add(id);
        else {
          typed.delete(id);
          unsaved.delete(id);
          if (focused === id) focused = null;
          expect(box(id), log.join(", ")).toBeNull();
        }
      } else if (id !== undefined && roll > 0.93) {
        // Saved at once: an unsaved removal of an entry someone else edits is a conflict about the removal, not this one.
        fireEvent.click(view.getByText(`remove ${id}`));
        await act(async () => void (await view.document.handle.flush()));
        typed.delete(id);
        unsaved.clear();
        if (focused === id) focused = null;
        log.push(`remove ${id}`);
        expect(box(id), log.join(", ")).toBeNull();
      }
      expect(new Set(onPage()).size, log.join(", ")).toBe(onPage().length);
      for (const [each, text] of typed) {
        expect(box(each)?.value, log.join(", ")).toBe(text);
      }
    }
    for (const id of onPage()) {
      if (asked(id) !== null) fireEvent.click(view.getByText(`keep ${id}`));
    }
    await act(async () => void (await view.document.handle.flush()));
    const stored = view.host.server.get(view.documentId)?.content as Plan;
    for (const [each, text] of typed) {
      expect(stored.items.find((item) => item.id === each)?.text, log.join(", ")).toBe(text);
    }
    expect(stored.items.map((item) => item.id), log.join(", ")).toEqual(onPage());
    expect(view.document.handle.conflicts, log.join(", ")).toHaveLength(0);
  });
});

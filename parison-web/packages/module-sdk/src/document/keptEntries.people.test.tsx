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
 * Tests of `useKeptEntries` with two people: one types in a list while the other deletes, restores, resets and starts
 * the list again. A seeded test plays them in random order and checks what must hold after every step: each text the
 * person typed is in the document, on the page or was let go by the person; no entry of the colleague changes unless
 * the person typed in it or decided so; no two rows share a key.
 *
 * Two people also keep the same entry at once: the colleague's version is stored before the person's answer arrives.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { defineMessages } from "../context/i18n.ts";
import type { KeptEntry } from "../contracts/keptEntries.ts";
import { DOCUMENT_TIMING } from "../contracts/protocol.ts";
import { documentType } from "../define/define.ts";
import { renderView } from "../testing/renderView.ts";
import { seedRange, seedsTitle } from "../testing/seeds.ts";
import { useKeptEntries } from "./keptEntries.ts";
import { REQUEST_TIMEOUT_MS } from "./store/store.ts";
import { useDocument } from "./useDocument.ts";
import { useDraft } from "./useDraft.ts";

/** An entry: a text stored as it is typed, a note stored on blur, and a count the person does not edit. */
interface Item {
  readonly id: string;
  readonly text: string;
  readonly note: string;
  readonly count: number;
}

/** The document; a reset leaves no list at all. */
interface Plan {
  readonly items?: readonly Item[];
}

const PLAN = documentType<Plan>("acme.people", "plan", { parse: (content) => content as Plan });
const module = { id: "acme.people", messages: defineMessages({ en: { title: "Plan" } }), views: [] };
const JONA = { id: "u-jona", username: "jona", displayName: "Jona", role: "USER" } as const;

/**
 * Whether a note typed into an entry that was deleted moves to an entry of the same text that is stated again, as a
 * module may do; it must not when the whole list is what the person is asked about.
 */
const TWIN_NEEDS_NO_WHOLE_QUESTION = true;

// Tells the test that a note moved from an entry to its twin.
let onTwinMove: (from: string, to: string) => void = () => undefined;

// Tells the view whether the person typed the text of an entry, which a twin move must not let go with the note.
let textTyped: (id: string) => boolean = () => false;

// Tells the view whether the person typed a note into an entry: a note that moves there would replace it.
let noteTyped: (id: string) => boolean = () => false;

/**
 * Reads the items of a document.
 *
 * @param plan - the document
 * @returns its items
 */
const itemsOf = (plan: Plan): readonly Item[] => plan.items ?? [];

/**
 * Changes an entry.
 *
 * @param plan - the document
 * @param id - the entry
 * @param change - its new values
 * @returns the document with them
 */
const changed = (plan: Plan, id: string, change: Partial<Item>): Plan => ({ items: itemsOf(plan).map((item) => (item.id === id ? { ...item, ...change } : item)) });

/**
 * A note stored when the person leaves it, and moved to an entry stated again with the same text, as a module may do.
 *
 * @param props - its row and the rows around
 * @returns the field
 */
function Note(props: { readonly row: KeptEntry<Plan, Item>; readonly rows: readonly KeptEntry<Plan, Item>[]; readonly whole: boolean }): ReactElement {
  const { row, rows, whole } = props;
  const { entry } = row;
  const [draft, setDraft] = useState<string | null>(null);
  const commit = (): void => {
    if (draft !== null && draft !== entry.note) {
      const twin = row.removed !== null && !(TWIN_NEEDS_NO_WHOLE_QUESTION && whole) ? rows.find((other) => other.removed === null && other.entry.id !== entry.id && other.entry.text === entry.text && !textTyped(entry.id) && !noteTyped(other.entry.id)) : undefined;
      if (twin !== undefined) {
        if (twin.change((plan) => changed(plan, twin.entry.id, { note: draft })) === "locked") return;
        row.removed?.letGo();
        onTwinMove(entry.id, twin.entry.id);
      } else if (row.change((plan) => changed(plan, entry.id, { note: draft })) === "locked") {
        // The shell said that a question has to be answered first: the text stays in the field.
        return;
      }
    }
    setDraft(null);
  };
  useDraft(`note:${entry.id}`, draft === null ? null : { flush: commit });
  return <input aria-label={`note ${entry.id}`} value={draft ?? entry.note} onChange={(event) => setDraft(event.target.value)} onBlur={commit} />;
}

/**
 * The list, with the question as two buttons.
 *
 * @returns the view
 */
function PlanView(): ReactElement {
  const plan = useDocument(PLAN);
  const rows = useKeptEntries(plan, { path: ["items"], read: itemsOf });
  const whole = plan.conflicts.some((conflict) => conflict.path.length <= 1);
  return (
    <ul>
      {rows.map((row) => (
        <li key={row.key} ref={row.ref} data-testid={row.entry.id}>
          {row.scope(
            <>
              <input aria-label={`text ${row.entry.id}`} value={row.entry.text} onChange={(event) => row.change((content) => changed(content, row.entry.id, { text: event.target.value }), { label: "Text", coalesce: row.entry.id })} />
              <Note row={row} rows={rows} whole={whole} />
            </>,
          )}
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

const START: Plan = { items: ["a", "b", "c", "d"].map((id) => ({ id, text: `text-${id}`, note: "", count: 0 })) };

/** A document whose list stands in an object that can go as a whole. */
interface Boxed {
  readonly box?: { readonly about: string; readonly items: readonly Item[] };
}

const BOXED = documentType<Boxed>("acme.people", "boxed", { parse: (content) => content as Boxed });

/**
 * The list in its object, with the object's description.
 *
 * @returns the view
 */
function BoxView(): ReactElement {
  const boxed = useDocument(BOXED);
  const rows = useKeptEntries(boxed, { path: ["box", "items"], read: (content: Boxed): readonly Item[] => content.box?.items ?? [] });
  const set = (content: Boxed, change: Partial<NonNullable<Boxed["box"]>>): Boxed => (content.box === undefined ? content : { box: { ...content.box, ...change } });
  return (
    <ul>
      <input aria-label="about" value={boxed.held.box?.about ?? ""} onChange={(event) => boxed.change((content) => set(content, { about: event.target.value }))} />
      {rows.map((row) => (
        <li key={row.key} ref={row.ref}>
          {row.scope(<input aria-label={`text ${row.entry.id}`} value={row.entry.text} onChange={(event) => row.change((content) => set(content, { items: (content.box?.items ?? []).map((item) => (item.id === row.entry.id ? { ...item, text: event.target.value } : item)) }))} />)}
          {row.removed === null ? null : (
            <>
              <button type="button" onClick={row.removed.keep}>{`keep ${row.entry.id}`}</button>
              <button type="button" onClick={row.removed.letGo}>{`let go ${row.entry.id}`}</button>
            </>
          )}
        </li>
      ))}
    </ul>
  );
}

/**
 * Opens the view on a new document.
 *
 * @returns the view
 */
const open = () => renderView<Plan>(PlanView, { documentType: PLAN, content: START, module });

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

const SEEDS = seedRange(1, 1600, 12);

describe("useKeptEntries with two people", () => {
  afterEach(cleanup);

  test("a list reset and started anew: keeping adds what the new list lacks and replaces nothing of it", async () => {
    const view = await open();
    const typing = view.getByLabelText("text b");
    act(() => typing.focus());
    fireEvent.change(typing, { target: { value: "typed" } });
    view.host.server.edit(view.documentId, () => ({}), JONA);
    await view.document.refresh();
    expect(view.queryByText("keep b")).not.toBeNull();
    const theirs = [{ id: "x", text: "theirs-x", note: "", count: 0 }, { id: "b", text: "theirs-b", note: "", count: 0 }];
    view.host.server.edit(view.documentId, () => ({ items: theirs }), JONA);
    await view.document.refresh();
    fireEvent.click(view.getByText("keep a"));
    expect(itemsOf(view.content() as Plan).map((item) => [item.id, item.text])).toEqual([["x", "theirs-x"], ["b", "theirs-b"], ["a", "text-a"], ["c", "text-c"], ["d", "text-d"]]);
    expect(view.document.handle.conflicts.map((conflict) => conflict.mine)).toEqual([expect.objectContaining({ id: "b", text: "typed" })]);
  });

  test("a list reset and started anew: leaving it deleted asks only about what the person changed", async () => {
    const view = await open();
    const typing = view.getByLabelText("text b");
    act(() => typing.focus());
    fireEvent.change(typing, { target: { value: "typed" } });
    view.host.server.edit(view.documentId, () => ({}), JONA);
    await view.document.refresh();
    const theirs = ["a", "b", "c"].map((id) => ({ id, text: `theirs-${id}`, note: "", count: 0 }));
    view.host.server.edit(view.documentId, () => ({ items: theirs }), JONA);
    await view.document.refresh();
    act(() => typing.blur());
    fireEvent.click(view.getByText("let go d"));
    expect(view.document.handle.conflicts.map((conflict) => conflict.mine)).toEqual([expect.objectContaining({ id: "b", text: "typed" })]);
    expect(view.queryByText("keep a")).toBeNull();
    expect((view.getByLabelText("text a") as HTMLInputElement).value).toBe("theirs-a");
  });

  describe("one answer lets one entry go", () => {
    /**
     * Types in two entries of the list, resets the list, and lets one untouched entry go.
     *
     * @param then - what the colleague states after the reset, or `null` for nothing
     * @returns the view
     */
    const letGoOfOne = async (then: readonly string[] | null) => {
      const view = await open();
      const first = view.getByLabelText("text b");
      act(() => first.focus());
      fireEvent.change(first, { target: { value: "first more" } });
      view.host.server.edit(view.documentId, () => ({}), JONA);
      await view.document.refresh();
      if (then !== null) {
        view.host.server.edit(view.documentId, () => ({ items: then.map((id) => ({ id, text: `theirs-${id}`, note: "", count: 0 })) }), JONA);
        await view.document.refresh();
      }
      const second = view.getByLabelText("text a");
      act(() => second.focus());
      fireEvent.change(second, { target: { value: "second more" } });
      act(() => second.blur());
      fireEvent.click(view.getByText("let go d"));
      return view;
    };

    test("after a reset, nothing started: the others stay asked, with what was typed", async () => {
      const view = await letGoOfOne(null);
      expect(view.queryByText("let go d")).toBeNull();
      expect((view.getByLabelText("text b") as HTMLInputElement).value).toBe("first more");
      expect((view.getByLabelText("text a") as HTMLInputElement).value).toBe("second more");
      expect(view.queryByText("let go a")).not.toBeNull();
      expect(view.queryByText("let go b")).not.toBeNull();
    });

    test("after a reset and a new list that has both entries, each is asked once", async () => {
      const view = await letGoOfOne(["a", "b", "x"]);
      expect(view.document.handle.conflicts.map((conflict) => (conflict.mine as Item).id).sort()).toEqual(["a", "b"]);
      expect((view.getByLabelText("text a") as HTMLInputElement).value).toBe("second more");
      expect((view.getByLabelText("text b") as HTMLInputElement).value).toBe("first more");
    });

    test("after a reset and a new list that lacks both entries, the others stay asked", async () => {
      const view = await letGoOfOne(["x", "y"]);
      expect((view.getByLabelText("text b") as HTMLInputElement).value).toBe("first more");
      expect((view.getByLabelText("text a") as HTMLInputElement).value).toBe("second more");
      expect(view.queryByText("let go b")).not.toBeNull();
    });

    test.each(["a list that lacks both", "a list that has both"])("while the document is read-only an answer does nothing and loses nothing (%s)", async (which) => {
      const view = await open();
      const first = view.getByLabelText("text b");
      act(() => first.focus());
      fireEvent.change(first, { target: { value: "first more" } });
      view.host.server.edit(view.documentId, () => ({}), JONA);
      await view.document.refresh();
      const ids = which === "a list that has both" ? ["a", "b", "x"] : ["x", "y"];
      view.host.server.edit(view.documentId, () => ({ items: ids.map((id) => ({ id, text: `theirs-${id}`, note: "", count: 0 })) }), JONA);
      await view.document.refresh();
      act(() => first.blur());
      view.host.setRole("VIEWER");
      await view.document.refresh();
      fireEvent.click(view.getByText("let go d"));
      view.host.setRole("EDITOR");
      await view.document.refresh();
      expect((view.getByLabelText("text b") as HTMLInputElement).value).toBe("first more");
      expect(view.document.handle.conflicts.map((conflict) => JSON.stringify(conflict.mine)).join()).toContain("first more");
    });

    test("with the object around the list gone, the fields beside the list stay", async () => {
      const view = await renderView<Boxed>(BoxView, { documentType: BOXED, content: { box: { about: "", items: START.items ?? [] } }, module });
      fireEvent.change(view.getByLabelText("about"), { target: { value: "my words" } });
      fireEvent.change(view.getByLabelText("text b"), { target: { value: "typed" } });
      view.host.server.edit(view.documentId, () => ({}), JONA);
      await view.document.refresh();
      fireEvent.click(view.getByText("let go d"));
      expect((view.getByLabelText("about") as HTMLInputElement).value).toBe("my words");
      expect((view.getByLabelText("text b") as HTMLInputElement).value).toBe("typed");
    });
  });

  test("what holds the list deleted and stated again: keeping brings back all the person typed there, not only the entries", async () => {
    const view = await renderView<Boxed>(BoxView, { documentType: BOXED, content: { box: { about: "", items: START.items ?? [] } }, module });
    fireEvent.change(view.getByLabelText("about"), { target: { value: "my words" } });
    fireEvent.change(view.getByLabelText("text b"), { target: { value: "typed" } });
    view.host.server.edit(view.documentId, () => ({}), JONA);
    await view.document.refresh();
    view.host.server.edit(view.documentId, () => ({ box: { about: "theirs", items: [{ id: "x", text: "theirs-x", note: "", count: 0 }] } }), JONA);
    await view.document.refresh();
    fireEvent.click(view.getByText("keep b"));
    const box = (view.document.handle.held as Boxed).box;
    expect(box?.about).toBe("my words");
    expect(box?.items.find((item) => item.id === "b")?.text).toBe("typed");
    expect(box?.items.find((item) => item.id === "x")?.text).toBe("theirs-x");
  });

  test.each(SEEDS)(`nothing typed is lost and nothing of the colleague is changed, ${seedsTitle(SEEDS, 1600)}: seed %i`, async (seed) => {
    const random = mulberry32(seed);
    const view = await open();
    const server = (): Plan => view.host.server.get(view.documentId)?.content as Plan;
    /** What the person typed last in a field, by `id/field`; it leaves when the person lets the entry go. */
    const typed = new Map<string, string>();
    /** The entries the colleague stated, as they stated them, while they stand. */
    const theirs = new Map<string, Item>();
    /** The entries the person decided about with "keep". */
    const decided = new Set<string>();
    const gone: Item[] = [];
    /** The entry whose note has a draft the person has not left yet. */
    let drafting: string | null = null;
    /** The fields (`id/field`) typed since the last save: someone else deleting their entry asks about them. */
    const unsaved = new Set<string>();
    let release: (() => void) | null = null;
    let number = 0;
    const log: string[] = [];
    textTyped = (id) => typed.has(`${id}/text`);
    noteTyped = (id) => typed.has(`${id}/note`);
    onTwinMove = (from, to) => {
      const text = typed.get(`${from}/note`);
      typed.delete(`${from}/note`);
      if (text !== undefined) typed.set(`${to}/note`, text);
      unsaved.add(`${to}/note`);
    };
    // Only a field whose text the server holds is saved: a draft the save had to refuse is still unsaved.
    const settled = (): void => {
      for (const key of [...unsaved]) {
        const [id, kind] = key.split("/") as [string, "text" | "note"];
        const text = typed.get(key);
        if (text === undefined || itemsOf(server()).some((item) => item?.id === id && item[kind] === text)) unsaved.delete(key);
      }
    };
    const rows = (): readonly string[] => [...view.container.querySelectorAll("li")].map((row) => row.dataset["testid"] ?? "");
    const field = (kind: "text" | "note", id: string): HTMLInputElement | null => view.queryByLabelText(`${kind} ${id}`) as HTMLInputElement | null;
    const asked = (): readonly string[] => rows().filter((id) => view.queryByText(`keep ${id}`) !== null);
    const pick = (ids: readonly string[]): string | undefined => ids[Math.floor(random() * ids.length)];
    // A text an open question holds must stay until it is answered, whatever else happens to its entry.
    const inQuestion = (id: string, kind: "text" | "note"): boolean => typed.has(`${id}/${kind}`) && view.document.handle.conflicts.flatMap((conflict) => conflict.mine as Item | readonly Item[]).some((item) => item?.id === id && item[kind] === typed.get(`${id}/${kind}`));
    // An entry nobody works in goes when someone else deletes it, with what was typed in it.
    const leaves = (ids: readonly string[]): void => {
      const label = (document.activeElement as HTMLElement | null)?.getAttribute("aria-label");
      for (const id of ids) {
        for (const kind of ["text", "note"] as const) {
          if (!unsaved.has(`${id}/${kind}`) && !(kind === "note" && drafting === id && label === `note ${id}`) && !asked().includes(id) && !inQuestion(id, kind)) typed.delete(`${id}/${kind}`);
        }
      }
    };
    const theirEdit = async (update: (plan: Plan) => Plan): Promise<void> => {
      view.host.server.edit(view.documentId, (content) => update(content as Plan), JONA);
      await view.document.refresh();
    };
    const onPage = (text: string): boolean => [...view.container.querySelectorAll("input")].some((box) => box.value === text);
    const state = (): string => JSON.stringify([view.content(), view.document.handle.held, view.document.handle.conflicts.flatMap((conflict) => [conflict.mine, conflict.theirs]), server()]);
    const check = (): void => {
      expect(new Set(rows()).size, log.join(", ")).toBe(rows().length);
      const ids = itemsOf(view.content() as Plan).map((item) => item.id);
      expect(new Set(ids).size, log.join(", ")).toBe(ids.length);
      for (const [key, text] of typed) {
        // What the person typed must be reachable: on the page in some field, or stored on the server.
        expect(onPage(text) || JSON.stringify(server()).includes(JSON.stringify(text)), `${key} = ${text}: ${log.join(", ")}\n${state()}`).toBe(true);
      }
      for (const [id, item] of theirs) {
        if (decided.has(id)) continue;
        const now = itemsOf(view.content() as Plan).find((each) => each.id === id);
        // A note the person typed may have moved to an entry of the same text that the colleague stated.
        const moved = now !== undefined && [...typed.values()].includes(now.note);
        // A field the person typed in is theirs; every other field of the colleague's entry stays as they stated it.
        const left = (kind: "text" | "note", value: string | undefined): string | undefined => (typed.has(`${id}/${kind}`) ? item[kind] : value);
        expect([left("text", now?.text), left("note", moved ? item.note : now?.note)], `${id} of the colleague: ${log.join(", ")}`).toEqual([item.text, item.note]);
      }
    };
    for (let step = 0; step < 45; step++) {
      const id = pick(rows());
      const roll = random();
      if (roll < 0.22 && id !== undefined) {
        const kind = random() < 0.5 ? "text" : "note";
        const box = field(kind, id) as HTMLInputElement;
        act(() => box.focus());
        // Leaving the note moved it to a twin and let this entry go: there is no field to type in any more.
        if (!box.isConnected) continue;
        const text = `${kind}${String(++number)}`;
        fireEvent.change(box, { target: { value: text } });
        // A change of an entry the open question about the list locks is refused, with a notice: nothing was typed then.
        if (kind === "note" || box.value === text) typed.set(`${id}/${kind}`, text);
        unsaved.add(`${id}/${kind}`);
        if (kind === "note") drafting = id;
        log.push(`type ${id}/${kind} ${text}`);
      } else if (roll < 0.3) {
        act(() => (document.activeElement as HTMLElement | null)?.blur());
        log.push("leave the field");
      } else if (roll < 0.36) {
        if (release !== null) continue;
        await act(async () => void (await view.document.handle.flush()));
        settled();
        drafting = null;
        log.push("save");
      } else if (roll < 0.4) {
        if (release === null) {
          release = view.host.server.hold("save");
          await view.host.clock.advance(DOCUMENT_TIMING.quietMs + REQUEST_TIMEOUT_MS);
          log.push("save without an answer");
        } else {
          release();
          release = null;
          await view.host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
          await act(async () => void (await view.document.handle.flush()));
          settled();
          drafting = null;
          log.push("the answer comes");
        }
      } else if (roll < 0.52) {
        const victim = pick(itemsOf(server()).map((item) => item.id));
        if (victim !== undefined) {
          const was = itemsOf(server()).find((item) => item.id === victim) as Item;
          leaves([victim]);
          gone.push(was);
          theirs.delete(victim);
          await theirEdit((plan) => ({ items: itemsOf(plan).filter((item) => item.id !== victim) }));
          log.push(`they delete ${victim}`);
        }
      } else if (roll < 0.6) {
        const back = gone.pop();
        if (back !== undefined && !itemsOf(server()).some((item) => item.id === back.id)) {
          const item = { ...back, text: `theirs${String(++number)}`, count: back.count + 1 };
          theirs.set(item.id, item);
          await theirEdit((plan) => ({ items: [...itemsOf(plan), item] }));
          log.push(`they restore ${item.id}`);
        }
      } else if (roll < 0.66) {
        theirs.clear();
        leaves(rows());
        await theirEdit(() => ({}));
        log.push("they reset the list");
      } else if (roll < 0.74) {
        if (server().items === undefined) {
          const fresh = [{ id: `n${String(++number)}`, text: `new${String(++number)}`, note: "", count: 0 }, ...(random() < 0.5 && id !== undefined ? [{ id, text: `theirs${String(++number)}`, note: "", count: 0 }] : [])];
          fresh.forEach((item) => theirs.set(item.id, item));
          await theirEdit(() => ({ items: fresh }));
          log.push(`they start a new list ${fresh.map((item) => item.id).join(" ")}`);
        }
      } else if (roll < 0.8 && id !== undefined) {
        const like = { id: `s${String(++number)}`, text: (field("text", id) as HTMLInputElement).value, note: "", count: 0 };
        theirs.set(like.id, like);
        await theirEdit((plan) => ({ items: [...itemsOf(plan), like] }));
        log.push(`they add ${like.id} like ${id}`);
      } else if (roll < 0.85 && id !== undefined) {
        await theirEdit((plan) => changed(plan, id, { count: (itemsOf(plan).find((item) => item.id === id)?.count ?? 0) + 1 }));
        log.push(`they count ${id}`);
      } else if (roll < 0.89 && view.document.handle.conflicts.length > 0 && view.document.handle.conflicts.every((conflict) => conflict.path.length <= 1) && asked().length > 0) {
        // The role is taken away, an answer about the whole list is clicked, and the role is given back: nothing was answered.
        act(() => (document.activeElement as HTMLElement | null)?.blur());
        const questioned = asked();
        const target = pick(questioned) as string;
        view.host.setRole("VIEWER");
        await view.document.refresh();
        if (view.queryByText(`let go ${target}`) !== null) fireEvent.click(view.getByText(`let go ${target}`));
        view.host.setRole("EDITOR");
        await view.document.refresh();
        log.push(`let go ${target} while read-only`);
      } else if (asked().length > 0) {
        // A click on an answer takes the keyboard out of the field first, as it does in a browser, and leaving a
        // note may answer the question by moving it to a twin.
        act(() => (document.activeElement as HTMLElement | null)?.blur());
        const questioned = asked();
        if (questioned.length === 0) continue;
        const target = pick(questioned) as string;
        const keep = random() < 0.65;
        // Sometimes the colleague keeps the same entry in their version in the same moment, which this page does not know.
        const atOnce = random() < 0.4 && !itemsOf(server()).some((item) => item.id === target);
        if (atOnce) {
          const item = { id: target, text: `theirs${String(++number)}`, note: "", count: 0 };
          theirs.set(target, item);
          view.host.server.edit(view.documentId, (content) => ({ items: [...itemsOf(content as Plan), item] }), JONA);
        }
        fireEvent.click(view.getByText(`${keep ? "keep" : "let go"} ${target}`));
        // An answer is about the entry that was clicked and no other.
        if (keep) {
          decided.add(target);
          ["text", "note"].forEach((kind) => unsaved.add(`${target}/${kind}`));
        } else ["text", "note"].forEach((kind) => typed.delete(`${target}/${kind}`));
        if (atOnce) await view.document.refresh();
        log.push(`${keep ? "keep" : "let go"} ${target}${atOnce ? ", as they keep it too" : ""}`);
      }
      check();
    }
    release?.();
    await view.host.clock.advance(DOCUMENT_TIMING.retryMaxMs);
    // Every question is answered with "keep", and the colleague keeps the first entry at the same moment.
    for (let round = 0; round < 24 && (asked().length > 0 || view.document.handle.conflicts.length > 0); round++) {
      const target = asked()[0];
      if (target !== undefined) {
        if (round === 0 && !itemsOf(server()).some((item) => item.id === target)) {
          view.host.server.edit(view.documentId, (content) => ({ items: [...itemsOf(content as Plan), { id: target, text: "theirs at the end", note: "", count: 0 }] }), JONA);
        }
        fireEvent.click(view.getByText(`keep ${target}`));
        await view.document.refresh();
      }
      else await act(async () => view.document.handle.conflicts[0]?.keepMine());
    }
    // A note left with a draft that a question had locked is stored now that nothing locks it.
    for (const box of view.container.querySelectorAll("input")) {
      act(() => box.focus());
      act(() => box.blur());
    }
    await act(async () => void (await view.document.handle.flush()));
    log.push("everything kept");
    for (const [key, text] of typed) {
      const [id, kind] = key.split("/") as [string, "text" | "note"];
      // The text may stand in an entry of the same text that the colleague stated, where a note moved to.
      expect(itemsOf(server()).some((item) => item.id === id || item[kind] === text) && itemsOf(server()).some((item) => item[kind] === text), `${key}: ${log.join(", ")}`).toBe(true);
    }
    expect(view.document.handle.conflicts, log.join(", ")).toHaveLength(0);
  });
});

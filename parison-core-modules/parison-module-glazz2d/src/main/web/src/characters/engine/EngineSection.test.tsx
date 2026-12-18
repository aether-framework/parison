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
 * Tests of the engine section in the character editor, with the props the Characters module hands it: own values are
 * changed one field at a time and never dropped without a confirmation, refused text stays with a sentence and is
 * never clamped, an inherited aspect is shown and never written, and a seeded walk of edits by the person and by
 * others keeps the stored data equal to a model.
 *
 * @packageDocumentation
 */

import { ContributionOutlet, documentType } from "@parison/module-sdk";
import type { ResolvedContribution } from "@parison/module-sdk";
import { createFakeHost, patience, renderContribution, renderView, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { useEffect, useReducer, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { random } from "../../chaos.test-support.ts";
import definition from "../../index.ts";
import type { AspectSectionContribution, AspectSectionProps } from "../npcSlots.ts";
import { FIELDS, parseField, ruleOf } from "./engine.ts";
import { EngineSection } from "./EngineSection.tsx";
import type { EngineField } from "./engine.ts";

afterEach(cleanup);

/** The character's aspect as the editor stores it, and what the section asked to store. */
interface Store {
  /** The stored aspect. */
  aspect: { readonly version: number; readonly data: unknown };
  /** Every data the section stored, in order. */
  readonly writes: unknown[];
  /** How often `setData` was called. */
  setCalls: number;
  /** Whether the next change is refused. */
  failNext: boolean;
  /** The re-renders waiting for a change. */
  readonly listeners: Set<() => void>;
}

/**
 * Creates a store.
 *
 * @param data - the stored data
 * @param version - its data version
 * @returns the store
 */
function storeOf(data: unknown, version = 1): Store {
  return { aspect: { version, data }, writes: [], setCalls: 0, failNext: false, listeners: new Set() };
}

/**
 * Changes the stored data as another person would, and re-renders.
 *
 * @param store - the store
 * @param data - the new data
 */
function storeFromOutside(store: Store, data: unknown): void {
  store.aspect = { ...store.aspect, data };
  store.listeners.forEach((listener) => listener());
}

/**
 * Builds the props the Characters module would hand the section, writing into the store.
 *
 * @param store - the store
 * @param inherited - the archetype the aspect is inherited from, or `null`
 * @param canEdit - whether the person may edit
 * @returns the props
 */
function propsOf(store: Store, inherited: string | null, canEdit: boolean): AspectSectionProps {
  return {
    character: { id: "c1", name: "Mira", archetype: false },
    aspect: store.aspect,
    inherited: inherited === null ? null : { from: inherited },
    canEdit,
    problems: [],
    setData: (data) => {
      store.setCalls++;
      store.writes.push(data);
      storeFromOutside(store, data);
      return Promise.resolve(true);
    },
    changeData: (update) => {
      if (store.failNext) {
        store.failNext = false;
        return Promise.resolve(false);
      }
      const next = update(store.aspect.data);
      store.writes.push(next);
      storeFromOutside(store, next);
      return Promise.resolve(true);
    },
  };
}

/** The properties of {@link Harness}. */
interface HarnessProps {
  /** The section's contribution. */
  readonly section: ResolvedContribution<AspectSectionContribution>;
  /** The store. */
  readonly store: Store;
  /** The archetype the aspect is inherited from, or `null` for an own aspect. */
  readonly inherited: string | null;
  /** Whether the person may edit. */
  readonly canEdit: boolean;
}

/**
 * Hands the section the props the Characters module would, from the store.
 *
 * @param props - the harness's properties
 * @returns the section
 */
function Harness({ section, store, inherited, canEdit }: HarnessProps): ReactElement {
  const [, bump] = useReducer((count: number) => count + 1, 0);
  useEffect(() => {
    store.listeners.add(bump);
    return () => {
      store.listeners.delete(bump);
    };
  }, [store]);
  const props = propsOf(store, inherited, canEdit);
  return <ContributionOutlet contribution={section} load={section.value.load} props={props} fallback="failed" />;
}

/**
 * Renders the section.
 *
 * @param store - the store
 * @param options - inheritance, edit right and how confirmations are answered
 * @returns the rendered view and the host
 */
async function renderSection(
  store: Store,
  options: { readonly inherited?: string | null; readonly canEdit?: boolean; readonly confirm?: () => boolean } = {},
): Promise<{ readonly view: Awaited<ReturnType<typeof renderContribution>>; readonly host: ReturnType<typeof createFakeHost> }> {
  const host = createFakeHost({ confirm: options.confirm ?? (() => true) });
  const view = await renderContribution(definition, "core.npc/sections@1", "engine", {
    host,
    render: (section) => <Harness section={section} store={store} inherited={options.inherited ?? null} canEdit={options.canEdit ?? true} />,
  });
  await view.findByText(/How does Mira move/);
  return { view, host };
}

/**
 * Types into a field and presses a key.
 *
 * @param input - the field
 * @param text - the text
 * @param key - the key that ends the typing, or `blur`
 */
async function type(input: HTMLElement, text: string, key: "Enter" | "Escape" | "blur" = "Enter"): Promise<void> {
  await act(async () => {
    fireEvent.change(input, { target: { value: text } });
    if (key === "blur") {
      fireEvent.blur(input);
    } else {
      fireEvent.keyDown(input, { key });
    }
    await Promise.resolve();
  });
}

describe("the engine section", () => {
  test("an out-of-range speed is refused with a sentence, kept in the field and never stored", async () => {
    const store = storeOf({ walk_speed: 70 });
    const { view } = await renderSection(store);
    const walk = view.getByRole("textbox", { name: /Walk speed/ });
    await type(walk, "1200");
    expect(view.getByText("Walk speed goes from 1 to 960 px/s; “1200” was not stored.")).toBeTruthy();
    expect((walk as HTMLInputElement).value).toBe("1200");
    expect(walk.getAttribute("aria-invalid")).toBe("true");
    expect(store.writes).toEqual([]);
  });

  test("a fraction for a pixel size is refused, not rounded", async () => {
    const store = storeOf({});
    const { view } = await renderSection(store);
    await type(view.getByRole("textbox", { name: /Foot box height/ }), "4.5");
    expect(view.getByText(/Foot box height is a whole number of pixels; “4.5” was not stored./)).toBeTruthy();
    expect(store.writes).toEqual([]);
  });

  test("a valid value changes only its field and keeps keys this version does not know", async () => {
    const store = storeOf({ walk_speed: 70, later: { keep: true } });
    const { view } = await renderSection(store);
    await type(view.getByRole("textbox", { name: /Run speed/ }), "150,5", "blur");
    expect(store.aspect.data).toEqual({ walk_speed: 70, later: { keep: true }, run_speed: 150.5 });
    expect(store.setCalls).toBe(0);
  });

  test("Escape takes the typed text back without storing", async () => {
    const store = storeOf({ walk_speed: 70 });
    const { view } = await renderSection(store);
    const walk = view.getByRole("textbox", { name: /Walk speed/ }) as HTMLInputElement;
    await type(walk, "99", "Escape");
    expect(walk.value).toBe("70");
    expect(store.writes).toEqual([]);
  });

  test("emptying a field with an own value asks for the reset instead of dropping the value", async () => {
    const store = storeOf({ walk_speed: 70 });
    const { view } = await renderSection(store);
    await type(view.getByRole("textbox", { name: /Walk speed/ }), "");
    expect(view.getByText(/Walk speed needs a value/)).toBeTruthy();
    expect(store.aspect.data).toEqual({ walk_speed: 70 });
  });

  test("the engine's value comes back only after a confirmation; declining keeps the own value", async () => {
    const answer = { value: false };
    const store = storeOf({ walk_speed: 70, foot_width: 12 });
    const { view, host } = await renderSection(store, { confirm: () => answer.value });
    fireEvent.click(view.getByRole("button", { name: "Use the engine's value for Walk speed" }));
    await waitFor(() => expect(host.confirmations).toHaveLength(1));
    expect(host.confirmations[0]?.description).toContain("70");
    expect(host.confirmations[0]?.destructive).toBe(true);
    await act(async () => Promise.resolve());
    expect(store.aspect.data).toEqual({ walk_speed: 70, foot_width: 12 });
    answer.value = true;
    fireEvent.click(view.getByRole("button", { name: "Use the engine's value for Walk speed" }));
    await waitFor(() => expect(store.aspect.data).toEqual({ foot_width: 12 }));
    expect(view.getByText("Engine value: 60 px/s")).toBeTruthy();
  });

  test("a refused write keeps the typed text with a sentence", async () => {
    const store = storeOf({});
    const { view } = await renderSection(store);
    store.failNext = true;
    const walk = view.getByRole("textbox", { name: /Walk speed/ }) as HTMLInputElement;
    await type(walk, "80");
    await waitFor(() => expect(view.getByText(/Not stored: Mira could not be changed right now. Your “80” stays here/)).toBeTruthy());
    expect(walk.value).toBe("80");
    expect(store.aspect.data).toEqual({});
  });

  test("an inherited aspect is shown as text and never written", async () => {
    const store = storeOf({ walk_speed: 90 });
    const { view } = await renderSection(store, { inherited: "Villager", canEdit: false });
    expect(view.queryAllByRole("textbox")).toHaveLength(0);
    expect(view.queryAllByRole("button")).toHaveLength(0);
    expect(view.getByText(/90/)).toBeTruthy();
    expect(view.getAllByText(/Engine value/).length).toBeGreaterThan(0);
    expect(store.writes).toEqual([]);
    expect(store.setCalls).toBe(0);
  });

  test("data of a newer version and data that is no object are kept and not editable", async () => {
    const newer = storeOf({ walk_speed: 70 }, 2);
    const first = await renderSection(newer);
    expect(first.view.getByText(/A newer Glazz2D stored this data \(version 2\)/)).toBeTruthy();
    expect(first.view.queryAllByRole("textbox")).toHaveLength(0);
    cleanup();
    const odd = storeOf(["kept"]);
    const second = await renderSection(odd);
    expect(second.view.getByText(/can't be shown here/)).toBeTruthy();
    expect(second.view.queryAllByRole("textbox")).toHaveLength(0);
    expect(newer.writes).toEqual([]);
    expect(odd.writes).toEqual([]);
  });

  test("a stored value the engine does not use is shown as such and kept until replaced", async () => {
    const store = storeOf({ foot_width: 999 });
    const { view } = await renderSection(store);
    expect(view.getByText(/Stored “999” is not used; the engine takes 10 px/)).toBeTruthy();
    expect(store.writes).toEqual([]);
  });
});

/** The seeds of the walk. */
const SEEDS = seedRange(1, 120, 6);

/** Texts a person might type, valid or not. */
const TEXTS = ["60", "75", "72,5", "0", "961", "4.5", "12", "-40", "257", "", "fast"];

test(`a seeded walk of edits keeps the stored data equal to a model, ${seedsTitle(SEEDS, 120)}`, async () => {
  for (const seed of SEEDS) {
    const rng = random(seed);
    const answer = { value: true };
    const store = storeOf({ later: "keep", walk_speed: 70 });
    let model: Record<string, unknown> = { later: "keep", walk_speed: 70 };
    const { view, host } = await renderSection(store, { confirm: () => answer.value });
    for (let step = 0; step < 14; step++) {
      const where = `seed ${String(seed)}, step ${String(step)}`;
      const field = rng.pick(FIELDS).field as EngineField;
      const label = new RegExp(`^${{ walk_speed: "Walk speed", run_speed: "Run speed", foot_width: "Foot box width", foot_height: "Foot box height", emote_x: "Right of the feet", emote_y: "Below the feet" }[field]}`);
      const choice = rng.below(4);
      if (choice === 0 || choice === 1) {
        const text = rng.pick(TEXTS);
        const fail = rng.below(6) === 0;
        store.failNext = fail;
        const input = view.getByRole("textbox", { name: label });
        await type(input, text, choice === 0 ? "Enter" : "blur");
        await act(async () => Promise.resolve());
        const parsed = parseField(ruleOf(field), text);
        if (parsed.ok && !fail) {
          model = { ...model, [field]: parsed.value };
        }
        if (!parsed.ok || fail) {
          // Nothing was written; take the typed text back so the next step starts clean.
          store.failNext = false;
          await type(input, text, "Escape");
        }
      } else if (choice === 2) {
        const button = view.queryByRole("button", { name: new RegExp(`^Use the engine's value for ${label.source.slice(1)}`) });
        if (button !== null) {
          answer.value = rng.below(2) === 0;
          const asked = host.confirmations.length;
          fireEvent.click(button);
          await waitFor(() => expect(host.confirmations.length).toBe(asked + 1));
          await act(async () => Promise.resolve());
          if (answer.value) {
            model = Object.fromEntries(Object.entries(model).filter(([key]) => key !== field));
          }
        }
      } else {
        const key = `other_${String(rng.below(2))}`;
        model = { ...model, [key]: step };
        act(() => storeFromOutside(store, { ...(store.aspect.data as object), [key]: step }));
      }
      await waitFor(() => expect(store.aspect.data, where).toEqual(model));
      expect((store.aspect.data as Record<string, unknown>).later, where).toBe("keep");
    }
    cleanup();
  }
}, patience(60_000));

/**
 * Renders the section inside a view, as the Characters editor does, with a button that takes the section away.
 *
 * @param store - the store
 * @returns the rendered view
 */
async function renderInView(store: Store): Promise<Awaited<ReturnType<typeof renderView>>> {
  function Embedding(): ReactElement {
    const [open, setOpen] = useState(true);
    const [, bump] = useReducer((count: number) => count + 1, 0);
    useEffect(() => {
      store.listeners.add(bump);
      return () => {
        store.listeners.delete(bump);
      };
    }, []);
    return (
      <>
        <button type="button" onClick={() => setOpen(false)}>
          Another tab
        </button>
        <button type="button" onClick={() => setOpen(true)}>
          This tab
        </button>
        {open ? <EngineSection {...propsOf(store, null, true)} /> : null}
      </>
    );
  }
  const view = await renderView(Embedding, { documentType: documentType<unknown>("core.glazz2d", "probe"), content: {}, module: definition });
  await view.findByText(/How does Mira move/);
  return view;
}

describe("typing that is not stored yet", () => {
  afterEach(cleanup);

  test("is not shown as saved and is stored when the page goes away", async () => {
    const store = storeOf({ walk_speed: 70 });
    const view = await renderInView(store);
    fireEvent.change(view.getByRole("textbox", { name: /Run speed/ }), { target: { value: "150" } });
    expect(store.writes).toEqual([]);
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(store.aspect.data).toEqual({ walk_speed: 70, run_speed: 150 });
    await waitFor(() => expect(view.document.handle.saveState.status).not.toBe("pending"), { timeout: patience(2000) });
  });

  test("is stored when the section goes away without leaving the field", async () => {
    const store = storeOf({ walk_speed: 70 });
    const view = await renderInView(store);
    fireEvent.change(view.getByRole("textbox", { name: /Run speed/ }), { target: { value: "150" } });
    fireEvent.click(view.getByRole("button", { name: "Another tab" }));
    await view.host.clock.advance(0);
    expect(store.aspect.data).toEqual({ walk_speed: 70, run_speed: 150 });
  });

  test("that is no fitting number stays in the field with its sentence, unsaved, and is never stored", async () => {
    const store = storeOf({ walk_speed: 70 });
    const view = await renderInView(store);
    const field = view.getByRole("textbox", { name: /Pixel size|Run speed/ }) as HTMLInputElement;
    fireEvent.change(field, { target: { value: "abc" } });
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(store.writes).toEqual([]);
    expect(field.value).toBe("abc");
    expect(view.getByRole("alert")).toBeTruthy();
    expect(view.document.handle.saveState.status).toBe("pending");
  });

  test("that is no fitting number is there with its sentence after another section, and a fitting one beside it is stored", async () => {
    const store = storeOf({ walk_speed: 70 });
    const view = await renderInView(store);
    fireEvent.change(view.getByRole("textbox", { name: /Run speed/ }), { target: { value: "abc" } });
    fireEvent.change(view.getByRole("textbox", { name: /Walking speed|Walk speed/ }), { target: { value: "80" } });
    fireEvent.click(view.getByRole("button", { name: "Another tab" }));
    await view.host.clock.advance(0);
    expect(store.aspect.data).toEqual({ walk_speed: 80 });
    expect(view.document.handle.saveState.status).toBe("pending");
    storeFromOutside(store, { walk_speed: 90 });
    fireEvent.click(view.getByRole("button", { name: "This tab" }));
    expect((view.getByRole("textbox", { name: /Run speed/ }) as HTMLInputElement).value).toBe("abc");
    expect((view.getByRole("textbox", { name: /Walking speed|Walk speed/ }) as HTMLInputElement).value).toBe("90");
    expect(view.getAllByRole("alert")).toHaveLength(1);
  });

  test("that fits stays with the document when the section goes away and the change is refused", async () => {
    const store = storeOf({ walk_speed: 70 });
    const view = await renderInView(store);
    fireEvent.change(view.getByRole("textbox", { name: /Run speed/ }), { target: { value: "150" } });
    store.failNext = true;
    fireEvent.click(view.getByRole("button", { name: "Another tab" }));
    await view.host.clock.advance(0);
    expect(store.aspect.data).toEqual({ walk_speed: 70 });
    expect(view.document.handle.saveState.status).toBe("pending");
    fireEvent.click(view.getByRole("button", { name: "This tab" }));
    const field = view.getByRole("textbox", { name: /Run speed/ }) as HTMLInputElement;
    expect(field.value).toBe("150");
    await act(async () => {
      fireEvent.blur(field);
      await Promise.resolve();
    });
    expect(store.aspect.data).toEqual({ walk_speed: 70, run_speed: 150 });
    await waitFor(() => expect(view.document.handle.saveState.status).not.toBe("pending"), { timeout: patience(2000) });
  });

  test("stays and is asked about when the character takes the archetype's values, until the person discards it", async () => {
    const store = storeOf({ walk_speed: 70 });
    function Inheriting(): ReactElement {
      const [from, setFrom] = useState<string | null>(null);
      return (
        <>
          <button type="button" onClick={() => setFrom("Villager")}>Take the archetype</button>
          <EngineSection {...propsOf(store, from, true)} />
        </>
      );
    }
    const view = await renderView(Inheriting, { documentType: documentType<unknown>("core.glazz2d", "probe"), content: {}, module: definition });
    fireEvent.change(await view.findByRole("textbox", { name: /Run speed/ }), { target: { value: "abc" } });
    expect(view.document.handle.saveState.status).toBe("pending");
    fireEvent.click(view.getByRole("button", { name: "Take the archetype" }));
    expect(view.queryByRole("textbox")).toBeNull();
    expect(view.document.handle.saveState.status).toBe("pending");
    expect(view.getByRole("alert").textContent).toContain("“abc”");
    expect(view.queryByRole("button", { name: "Store mine" })).toBeNull();
    fireEvent.click(view.getByRole("button", { name: "Discard mine" }));
    expect(view.queryByRole("alert")).toBeNull();
    expect(view.document.handle.saveState.status).toBe("saved");
    expect(store.writes).toEqual([]);
  });

  test("leaves nothing unsaved when one field changed and another says the stored number again", async () => {
    const store = storeOf({ walk_speed: 70 });
    const view = await renderInView(store);
    fireEvent.change(view.getByRole("textbox", { name: /Run speed/ }), { target: { value: "150" } });
    fireEvent.change(view.getByRole("textbox", { name: /Walking speed|Walk speed/ }), { target: { value: "70.0" } });
    fireEvent.click(view.getByRole("button", { name: "Another tab" }));
    await view.host.clock.advance(0);
    expect(store.aspect.data).toEqual({ walk_speed: 70, run_speed: 150 });
    expect(store.writes).toHaveLength(1);
    await waitFor(() => expect(view.document.handle.saveState.status).not.toBe("pending"), { timeout: patience(2000) });
  });

  test("leaves nothing unsaved once the change that went with the section is taken", async () => {
    const store = storeOf({ walk_speed: 70 });
    const view = await renderInView(store);
    fireEvent.change(view.getByRole("textbox", { name: /Run speed/ }), { target: { value: "150" } });
    fireEvent.click(view.getByRole("button", { name: "Another tab" }));
    await view.host.clock.advance(0);
    await waitFor(() => expect(view.document.handle.saveState.status).not.toBe("pending"), { timeout: patience(2000) });
    fireEvent.click(view.getByRole("button", { name: "This tab" }));
    expect((view.getByRole("textbox", { name: /Run speed/ }) as HTMLInputElement).value).toBe("150");
    expect(store.writes).toHaveLength(1);
  });

  test("never overwrites a value someone stored meanwhile without asking", async () => {
    const store = storeOf({ run_speed: 120 });
    const view = await renderInView(store);
    fireEvent.change(view.getByRole("textbox", { name: /Run speed/ }), { target: { value: "150" } });
    act(() => storeFromOutside(store, { run_speed: 130 }));
    fireEvent.click(view.getByRole("button", { name: "Another tab" }));
    await view.host.clock.advance(0);
    fireEvent.click(view.getByRole("button", { name: "This tab" }));
    expect(store.aspect.data).toEqual({ run_speed: 130 });
    expect(view.getByRole("alert").textContent).toBe("Someone changed this while you typed “150”. It is now “130”.");
    await act(async () => {
      fireEvent.click(view.getByRole("button", { name: "Store mine" }));
      await Promise.resolve();
    });
    expect(store.aspect.data).toEqual({ run_speed: 150 });
    await waitFor(() => expect(view.document.handle.saveState.status).not.toBe("pending"), { timeout: patience(2000) });
  });
});

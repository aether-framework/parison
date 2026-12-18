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
 * Tests of `useDraft`: typing a field holds is never shown as saved, and reaches the document when the page is hidden,
 * before a save, when the field unmounts and when the shell asks before an unload; text that is no value stays a
 * visible, counted draft. A seeded model-based test plays typing, blur, reload, undo and section switches.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, render } from "@testing-library/react";
import { useContext, useEffect, useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { RenderViewResult } from "../contracts/testing.ts";
import { DOCUMENT_TIMING } from "../contracts/protocol.ts";
import { documentType } from "../define/define.ts";
import { defineMessages } from "../context/i18n.ts";
import type { DocumentStore } from "../contracts/host.ts";
import { ViewScopeContext } from "../host/bridge-helpers.ts";
import { createDocumentStoreRegistry } from "../host/documents.ts";
import type { HostDocumentStore } from "./store/store.ts";
import { createFakeHost, fakeHostBridge } from "../testing/fakeHost.ts";
import { patience } from "../testing/patience.ts";
import { renderView } from "../testing/renderView.ts";
import { seedRange, seedsTitle } from "../testing/seeds.ts";
import { useDocument } from "./useDocument.ts";
import { useDraft, useDraftPlaces, useLeftDraft, useLeftPlaces } from "./useDraft.ts";

/** The test document. */
interface Form {
  readonly title: string;
  readonly minutes: number;
}

/** The test document type. */
const FORM = documentType<Form>("acme.forms", "form", { parse: (content) => content as Form });

/** The module's strings. */
const messages = defineMessages({ en: { title: "Title" } });

/** The module the view belongs to. */
const module = { id: "acme.forms", messages, views: [] };

/** Text that is a number of minutes. */
const MINUTES = /^\d{1,4}$/;

/**
 * A title stored only on blur, as many fields of the modules are.
 *
 * @returns the field
 */
function TitleField(): ReactElement {
  const form = useDocument(FORM);
  const [draft, setDraft] = useState<string | null>(null);
  const stored = form.content.title;
  const commit = (): void => {
    if (draft !== null) {
      const text = draft;
      form.change((current) => (current.title === text ? current : { ...current, title: text }));
    }
    setDraft(null);
  };
  useDraft("title", draft === null || draft === stored ? null : { flush: commit });
  return <input aria-label="Title" value={draft ?? stored} onChange={(event) => setDraft(event.target.value)} onBlur={commit} />;
}

/**
 * Minutes typed as text: text that is no number stays the field's draft, with an error.
 *
 * @returns the field
 */
function MinutesField(): ReactElement {
  const form = useDocument(FORM);
  const left = useLeftDraft("minutes");
  const [draft, setDraft] = useState<string | null>(left ?? null);
  const commit = (): boolean => {
    if (draft === null) {
      return true;
    }
    if (!MINUTES.test(draft)) {
      return false;
    }
    const value = Number(draft);
    form.change((current) => (current.minutes === value ? current : { ...current, minutes: value }));
    setDraft(null);
    return true;
  };
  useDraft("minutes", draft === null ? null : { flush: commit, text: draft });
  const shown = draft ?? String(form.content.minutes);
  return (
    <div>
      <input aria-label="Minutes" value={shown} onChange={(event) => setDraft(event.target.value)} onBlur={commit} />
      {draft !== null && !MINUTES.test(draft) ? <p role="alert">not a number</p> : null}
    </div>
  );
}

/**
 * The view: both fields in a section that can be switched away, the save state and an undo button.
 *
 * @returns the view
 */
function FormView(): ReactElement {
  const form = useDocument(FORM);
  const scopeStore = useContext(ViewScopeContext)?.store ?? null;
  useEffect(() => {
    shownStore = scopeStore;
  }, [scopeStore]);
  const [open, setOpen] = useState(true);
  return (
    <div>
      {open ? (
        <section>
          <TitleField />
          <MinutesField />
        </section>
      ) : null}
      <button type="button" onClick={() => setOpen((value) => !value)}>
        Section
      </button>
      <button type="button" onClick={() => form.history.undo()}>
        Undo
      </button>
      <output aria-label="state">{form.saveState.status}</output>
    </div>
  );
}

/** The store of the view rendered last, which a reload closes as the browser drops the page. */
let shownStore: DocumentStore | null = null;

/** The content every test starts from. */
const START: Form = { title: "Tom", minutes: 900 };

/**
 * Renders the view on a new document, or reopens one as a reload does.
 *
 * @param host - the host, for a reopen
 * @param reopen - the document to open again
 * @returns the rendered view
 */
function open(host?: RenderViewResult<Form>["host"], reopen?: string): Promise<RenderViewResult<Form>> {
  return renderView(FormView, {
    documentType: FORM,
    content: START,
    module,
    ...(host === undefined ? {} : { host }),
    ...(reopen === undefined ? {} : { reopen }),
  });
}

/**
 * Returns the value of a field.
 *
 * @param view - the view
 * @param label - the field's label
 * @returns its value
 */
function valueOf(view: RenderViewResult<Form>, label: string): string {
  return (view.getByLabelText(label) as HTMLInputElement).value;
}

/**
 * Hides the page, as a reload, a closed tab or a switch to another program does, and lets the save it starts finish.
 *
 * @param view - the view
 */
async function hide(view: RenderViewResult<Form>): Promise<void> {
  act(() => view.host.emitActivity("hidden"));
  await view.host.clock.advance(0);
}

/**
 * Reloads the page: the hidden page stores and saves what it can, the page goes away with its store, and the view
 * opens the document again.
 *
 * @param view - the view
 * @returns the view of the new page
 */
async function reload(view: RenderViewResult<Form>): Promise<RenderViewResult<Form>> {
  await hide(view);
  const store = shownStore as HostDocumentStore | null;
  view.unmount();
  await act(async () => {
    await store?.close(false);
  });
  return open(view.host, view.documentId);
}

afterEach(() => {
  cleanup();
});

describe("useDraft", () => {
  test("a typed title is never shown as saved before it reaches the document", async () => {
    const view = await open();
    fireEvent.change(view.getByLabelText("Title"), { target: { value: "Tom the miller" } });
    expect(view.content().title).toBe("Tom");
    expect(view.getByLabelText("state").textContent).toBe("pending");
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs * 10);
    expect(view.getByLabelText("state").textContent).toBe("pending");
  });

  test("a reload while the field still has focus keeps the typing: the hidden page stores and saves it", async () => {
    const view = await open();
    fireEvent.change(view.getByLabelText("Title"), { target: { value: "Tom the miller" } });
    await hide(view);
    expect(view.host.server.get(view.documentId)?.content).toEqual({ ...START, title: "Tom the miller" });
    const again = await reload(view);
    expect(valueOf(again, "Title")).toBe("Tom the miller");
  });

  test("a changed time survives closing and reopening the tab", async () => {
    const view = await open();
    fireEvent.change(view.getByLabelText("Minutes"), { target: { value: "960" } });
    const again = await reload(view);
    expect(valueOf(again, "Minutes")).toBe("960");
  });

  test("switching the section away stores the typing of its fields", async () => {
    const view = await open();
    fireEvent.change(view.getByLabelText("Title"), { target: { value: "Mira" } });
    fireEvent.click(view.getByRole("button", { name: "Section" }));
    expect(view.content().title).toBe("Mira");
  });

  test("a save, as Ctrl+S starts it, takes the typing along", async () => {
    const view = await open();
    fireEvent.change(view.getByLabelText("Title"), { target: { value: "Mira" } });
    await act(async () => {
      await view.document.handle.flush();
    });
    expect(view.host.server.get(view.documentId)?.content).toEqual({ ...START, title: "Mira" });
    expect(view.getByLabelText("state").textContent).toBe("saved");
  });

  test("a half-typed value is not stored as garbage, stays visible with its error and keeps the page from claiming saved", async () => {
    const view = await open();
    fireEvent.change(view.getByLabelText("Minutes"), { target: { value: "9x" } });
    fireEvent.blur(view.getByLabelText("Minutes"));
    await hide(view);
    expect(view.content().minutes).toBe(900);
    expect(valueOf(view, "Minutes")).toBe("9x");
    expect(view.getByRole("alert").textContent).toBe("not a number");
    expect(view.getByLabelText("state").textContent).toBe("pending");
  });

  test("a half-typed value survives its field unmounting and comes back with it", async () => {
    const view = await open();
    fireEvent.change(view.getByLabelText("Minutes"), { target: { value: "9x" } });
    fireEvent.click(view.getByRole("button", { name: "Section" }));
    expect(view.getByLabelText("state").textContent).toBe("pending");
    fireEvent.click(view.getByRole("button", { name: "Section" }));
    expect(valueOf(view, "Minutes")).toBe("9x");
    fireEvent.change(view.getByLabelText("Minutes"), { target: { value: "95" } });
    fireEvent.blur(view.getByLabelText("Minutes"));
    expect(view.content().minutes).toBe(95);
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
    expect(view.getByLabelText("state").textContent).toBe("saved");
  });

  test("typing sent on unmount stays with the document until the answer: let go once taken, kept when refused", async () => {
    for (const taken of [true, false]) {
      let answer: (taken: boolean) => void = () => undefined;
      const sent = new Promise<boolean>((resolve) => {
        answer = resolve;
      });
      let text = "both";
      function Sender(): ReactElement {
        useDraft("sent", { flush: () => sent, get text() { return text; } });
        return <p>field</p>;
      }
      function Reader(): ReactElement {
        return <p>left: {useLeftDraft("sent") ?? "nothing"}</p>;
      }
      function Sections(): ReactElement {
        const form = useDocument(FORM);
        const [shown, setShown] = useState(0);
        return (
          <div>
            <button type="button" onClick={() => setShown(shown + 1)}>
              Next
            </button>
            <p>state: {form.saveState.status}</p>
            {shown === 0 ? <Sender /> : shown === 2 ? <Reader /> : null}
          </div>
        );
      }
      const view = await renderView(Sections, { documentType: FORM, content: { title: "Plan", minutes: 5 }, module });
      fireEvent.click(view.getByRole("button", { name: "Next" }));
      expect(view.getByText("state: pending")).toBeTruthy();
      text = "refused";
      await act(async () => {
        answer(taken);
        await sent;
      });
      expect(view.getByText(taken ? "state: saved" : "state: pending")).toBeTruthy();
      fireEvent.click(view.getByRole("button", { name: "Next" }));
      expect(view.getByText(taken ? "left: nothing" : "left: refused")).toBeTruthy();
      cleanup();
    }
  });

  test("typing a save sent stays counted as unsaved until the answer: let go once taken, kept when refused", async () => {
    for (const taken of [true, false]) {
      let answer: (taken: boolean) => void = () => undefined;
      const sent = new Promise<boolean>((resolve) => {
        answer = resolve;
      });
      function Field(): ReactElement {
        const [draft, setDraft] = useState<string | null>("typed");
        useDraft("sent", draft === null ? null : { flush: () => sent, text: draft });
        useEffect(() => void sent.then((stored) => (stored ? setDraft(null) : undefined)), []);
        return <p>holds: {draft ?? "nothing"}</p>;
      }
      const view = await renderView(Field, { documentType: FORM, content: START, module });
      for (let save = 0; save < 2; save += 1) {
        await act(() => view.document.handle.flush());
        expect(view.document.handle.saveState.status).toBe("pending");
      }
      await act(async () => {
        answer(taken);
        await sent;
      });
      expect(view.getByText(taken ? "holds: nothing" : "holds: typed")).toBeTruthy();
      expect(view.document.handle.saveState.status).toBe(taken ? "saved" : "pending");
      await act(() => view.document.handle.flush());
      expect(view.document.handle.saveState.status).toBe(taken ? "saved" : "pending");
      cleanup();
    }
  });

  test("typing sent twice before its field renders again, as hiding the page does, is asked for once and stays unsaved", async () => {
    let asks = 0;
    let answer: (taken: boolean) => void = () => undefined;
    let sent = Promise.resolve(true);
    function Field(): ReactElement {
      useDraft("sent", {
        flush: () => {
          asks += 1;
          // As a field does that believes it handed its typing over already.
          if (asks === 2) return true;
          sent = new Promise<boolean>((resolve) => {
            answer = resolve;
          });
          return sent;
        },
        text: "typed",
      });
      return <p>field</p>;
    }
    const view = await renderView(Field, { documentType: FORM, content: START, module });
    await act(async () => {
      view.host.emitActivity("hidden");
      await view.host.clock.advance(0);
    });
    expect(asks).toBe(1);
    expect(view.document.handle.saveState.status).toBe("pending");
    await act(async () => {
      answer(false);
      await sent;
    });
    expect(view.document.handle.saveState.status).toBe("pending");
    // Once answered, the same typing can be handed over again.
    await act(() => view.document.handle.flush());
    expect(asks).toBe(2);
    expect(view.document.handle.saveState.status).toBe("saved");
  });

  test("the registry counts a store with a draft as unsaved, for the question before an unload", async () => {
    const host = createFakeHost();
    const registry = createDocumentStoreRegistry(fakeHostBridge(host));
    const seed = host.server.add({ module: FORM.module, type: FORM.name, content: START });
    const store = registry.open("p", host.server.opened(seed.summary.id), FORM);
    let flushed = 0;
    const draft = {
      flush: () => {
        flushed++;
        return false;
      },
    };
    store.keepDraft?.("x", draft);
    expect(registry.dirtyStores()).toEqual([store]);
    expect(store.getSnapshot().handle.saveState.status).toBe("pending");
    store.flushDrafts?.();
    expect(flushed).toBe(1);
    expect(registry.dirtyStores()).toEqual([store]);
    store.dropDraft?.("x", { flush: () => true });
    expect(store.hasDrafts?.()).toBe(true);
    store.dropDraft?.("x", draft);
    expect(registry.dirtyStores()).toEqual([]);
    expect(store.getSnapshot().handle.saveState.status).toBe("saved");
  });

  test("outside a module view the hook does nothing", () => {
    /**
     * A field without a view around it.
     *
     * @returns the field
     */
    function Bare(): ReactElement {
      useDraft("x", { flush: () => false, text: "a" });
      return <span>{useLeftDraft("x") ?? "none"}</span>;
    }
    const view = render(<Bare />);
    expect(view.getByText("none")).toBeTruthy();
    view.unmount();
  });
});

/**
 * Creates a seeded generator of numbers (mulberry32).
 *
 * @param seed - the seed
 * @returns a function returning numbers in [0, 1)
 */
function mulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let value = state;
    value = Math.imul(value ^ (value >>> 15), value | 1);
    value ^= value + Math.imul(value ^ (value >>> 7), value | 61);
    return ((value ^ (value >>> 14)) >>> 0) / 4294967296;
  };
}

/** The seeds of the model-based test. */
const SEEDS = seedRange(1, 60, 12);

/**
 * The model: what the document holds, what each field holds, and the undo history. Changes stored by one step that
 * flushes both fields (a hidden page, a section switched away) share a group: their order is not the model's to say.
 */
interface Model {
  committed: Form;
  title: string | null;
  minutes: string | null;
  history: { readonly field: keyof Form; readonly before: string | number; readonly group: number }[];
  group: number;
}

/**
 * Stores the title draft in the model, as its field's blur does.
 *
 * @param model - the model
 */
function commitTitle(model: Model): void {
  if (model.title !== null && model.title !== model.committed.title) {
    model.history.push({ field: "title", before: model.committed.title, group: model.group });
    model.committed = { ...model.committed, title: model.title };
  }
  model.title = null;
}

/**
 * Stores the minutes draft in the model when it is a number, as its field's blur does.
 *
 * @param model - the model
 */
function commitMinutes(model: Model): void {
  if (model.minutes === null || !MINUTES.test(model.minutes)) {
    return;
  }
  const value = Number(model.minutes);
  if (value !== model.committed.minutes) {
    model.history.push({ field: "minutes", before: model.committed.minutes, group: model.group });
    model.committed = { ...model.committed, minutes: value };
  }
  model.minutes = null;
}

/**
 * Plays one seed and checks the invariants after every step.
 *
 * @param seed - the seed
 */
async function play(seed: number): Promise<void> {
  const random = mulberry32(seed);
  const pick = <V,>(values: readonly V[]): V => values[Math.floor(random() * values.length)] as V;
  let view = await open();
  const model: Model = { committed: START, title: null, minutes: null, history: [], group: 0 };
  let sectionOpen = true;
  const log: string[] = [];
  const fail = (what: string): never => {
    throw new Error(`seed ${seed}: ${what} after ${log.join(", ")}`);
  };
  for (let step = 0; step < 24; step++) {
    const op = pick(["typeTitle", "typeMinutes", "blur", "reload", "undo", "section", "section"] as const);
    log.push(op);
    model.group++;
    if (op === "typeTitle" && sectionOpen) {
      const text = pick(["Tom", "Mira", "Ada", "", "Tom the miller"]);
      // A change to the value the field shows already is no input event: the field keeps what it had.
      if (text !== valueOf(view, "Title")) {
        fireEvent.change(view.getByLabelText("Title"), { target: { value: text } });
        model.title = text;
      }
    } else if (op === "typeMinutes" && sectionOpen) {
      const text = pick(["900", "960", "1", "", "9x", "15:0"]);
      if (text !== valueOf(view, "Minutes")) {
        fireEvent.change(view.getByLabelText("Minutes"), { target: { value: text } });
        model.minutes = text;
      }
    } else if (op === "blur" && sectionOpen) {
      fireEvent.blur(view.getByLabelText("Title"));
      commitTitle(model);
      model.group++;
      fireEvent.blur(view.getByLabelText("Minutes"));
      commitMinutes(model);
    } else if (op === "undo" && sectionOpen) {
      // Reaching the undo button takes the focus out of the fields first.
      fireEvent.blur(view.getByLabelText("Title"));
      commitTitle(model);
      model.group++;
      fireEvent.blur(view.getByLabelText("Minutes"));
      commitMinutes(model);
      fireEvent.click(view.getByRole("button", { name: "Undo" }));
      const group = model.history.at(-1)?.group;
      if (group !== undefined) {
        // Undo takes back one change of the last step; within a step that stored both fields, either may come first.
        const candidates = model.history.filter((entry) => entry.group === group);
        const now = view.content();
        const undone = candidates.find((entry) => {
          const before: Form = { ...model.committed, [entry.field]: entry.before };
          return before.title === now.title && before.minutes === now.minutes;
        });
        if (undone === undefined) fail(`undo restored nothing stored before: ${JSON.stringify(view.content())}`);
        else {
          model.history.splice(model.history.lastIndexOf(undone), 1);
          model.committed = { ...model.committed, [undone.field]: undone.before };
        }
      }
    } else if (op === "section") {
      fireEvent.click(view.getByRole("button", { name: "Section" }));
      if (sectionOpen) {
        commitTitle(model);
        commitMinutes(model);
      }
      sectionOpen = !sectionOpen;
    } else if (op === "reload") {
      const unflushed = model.minutes !== null && !MINUTES.test(model.minutes);
      await hide(view);
      commitTitle(model);
      commitMinutes(model);
      if (view.host.server.get(view.documentId)?.content === undefined) fail("the document is gone");
      expect(view.host.server.get(view.documentId)?.content, `seed ${seed}: saved after ${log.join(", ")}`).toEqual(model.committed);
      // Typing that is no value cannot be stored: the shell asks before the page goes, and only then is it gone.
      if ((view.getByLabelText("state").textContent === "pending") !== unflushed) fail("the unload question does not match the drafts");
      view = await reload(view);
      model.title = null;
      model.minutes = null;
      model.history = [];
      sectionOpen = true;
    }
    expect(view.content(), `seed ${seed}: content after ${log.join(", ")}`).toEqual(model.committed);
    if (sectionOpen) {
      expect(valueOf(view, "Title"), `seed ${seed}: title after ${log.join(", ")}`).toBe(model.title ?? model.committed.title);
      expect(valueOf(view, "Minutes"), `seed ${seed}: minutes after ${log.join(", ")}`).toBe(model.minutes ?? String(model.committed.minutes));
    }
    const drafting = (model.title !== null && model.title !== model.committed.title) || model.minutes !== null;
    if (drafting && view.getByLabelText("state").textContent === "saved") fail("saved was shown while a draft exists");
  }
  view.unmount();
}

/**
 * Two fields that take no typing as a value, of which the list shows only those it was told to.
 *
 * @returns the view
 */
function ListView(): ReactElement {
  const [entries, setEntries] = useState<readonly string[]>(["a", "b"]);
  const [known, setKnown] = useState(true);
  useDraftPlaces("entry:", known ? entries : null);
  return (
    <div>
      {known ? entries.map((entry) => <EntryField key={entry} entry={entry} />) : null}
      <button type="button" onClick={() => setKnown((value) => !value)}>
        Hide
      </button>
      <button type="button" onClick={() => setEntries(["b"])}>
        Remove a
      </button>
    </div>
  );
}

/**
 * A field whose text is never a value.
 *
 * @param props - the entry it belongs to
 * @returns the field
 */
function EntryField({ entry }: { readonly entry: string }): ReactElement {
  const left = useLeftDraft(`entry:${entry}`);
  const [text, setText] = useState(left ?? "");
  useDraft(`entry:${entry}`, text === "" ? null : { flush: () => false, text });
  return <input aria-label={entry} value={text} onChange={(event) => setText(event.target.value)} />;
}

test("text left at a place waits while the list is hidden and goes when the place is gone for good", async () => {
  const view = await renderView(ListView, { documentType: FORM, content: START, module });
  fireEvent.change(view.getByLabelText("a"), { target: { value: "one" } });
  fireEvent.change(view.getByLabelText("b"), { target: { value: "two" } });
  fireEvent.click(view.getByRole("button", { name: "Hide" }));
  fireEvent.click(view.getByRole("button", { name: "Hide" }));
  expect(valueOf(view, "a")).toBe("one");
  expect(valueOf(view, "b")).toBe("two");
  fireEvent.change(view.getByLabelText("b"), { target: { value: "" } });
  expect(view.document.handle.saveState.status).toBe("pending");
  fireEvent.click(view.getByRole("button", { name: "Remove a" }));
  expect(view.document.handle.saveState.status).toBe("saved");
});

/**
 * An entry that comes and goes, and the places whose text waits without it until the person lets it go.
 *
 * @returns the view
 */
function WaitingView(): ReactElement {
  const [shown, setShown] = useState(true);
  const [kept, setKept] = useState<readonly string[] | null>(null);
  const waiting = useLeftPlaces("entry:");
  useDraftPlaces("entry:", kept);
  return (
    <div>
      {shown ? <EntryField entry="a" /> : null}
      <output aria-label="waiting">{waiting.join(" ")}</output>
      <button type="button" onClick={() => setShown((value) => !value)}>
        Toggle
      </button>
      <button type="button" onClick={() => setKept([])}>
        Let go
      </button>
    </div>
  );
}

test("the places text waits at are named while no field has it, and no longer once it is let go", async () => {
  const view = await renderView(WaitingView, { documentType: FORM, content: START, module });
  fireEvent.change(view.getByLabelText("a"), { target: { value: "one" } });
  expect(view.getByLabelText("waiting").textContent).toBe("");
  fireEvent.click(view.getByRole("button", { name: "Toggle" }));
  expect(view.getByLabelText("waiting").textContent).toBe("a");
  fireEvent.click(view.getByRole("button", { name: "Toggle" }));
  expect(view.getByLabelText("waiting").textContent).toBe("");
  expect(valueOf(view, "a")).toBe("one");
  fireEvent.click(view.getByRole("button", { name: "Toggle" }));
  fireEvent.click(view.getByRole("button", { name: "Let go" }));
  expect(view.getByLabelText("waiting").textContent).toBe("");
  expect(view.document.handle.saveState.status).toBe("saved");
});

test(`every stored or flushed value survives a reload and undo restores it, ${seedsTitle(SEEDS, 60)}`, async () => {
  for (const seed of SEEDS) {
    await play(seed);
    cleanup();
  }
}, patience(60_000));

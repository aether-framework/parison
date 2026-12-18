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
 * Chaos tests of closing tabs: whatever a document has that is not on the server, the question before closing
 * counts it, and no answer closes a tab over work nobody was asked about.
 *
 * @remarks
 * The editor runs with its real tab marks (`useDirtyDocuments`) and its real question over three scripted document
 * stores. A seeded generator changes what the stores hold (an edit, a save that goes through or fails, a conflict
 * that opens or is decided, the save state of a document's parts store), closes tabs, lets saves end while the
 * question is open, and answers it. A model of the three documents says what must be asked:
 *
 * - a tab closes without the question only when its document has nothing unsaved of any kind;
 * - the question lists every closing document that has something unsaved, and counts every open conflict;
 * - it offers "Close and decide later" only when conflicts are all that is left;
 * - "Save and close" saves every listed document and closes only those whose save went through, "Discard changes"
 *   reverts every listed document and closes only those that hold nothing afterwards (a store cannot take back parts
 *   that are already on their way; such a document stays open, and the question stays and says so), and Cancel
 *   closes nothing;
 * - no tab ever closes while its document still holds something unsaved that was neither saved, reverted nor named
 *   as a conflict to decide later.
 *
 * A failure names its seed, the step and the shortest sequence that still fails.
 *
 * @packageDocumentation
 */

import { patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { MemoryRouter, Route, Routes, useParams } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import type { FolderTree } from "@/api/folders";
import type { DocumentSummary, Project } from "@/api/types";

import { chaos } from "../../../test/chaos.test-support";
import type { ChaosFailure, Random } from "../../../test/chaos.test-support";

/**
 * What one scripted document holds that is not on the server.
 */
interface Doc {
  /** Whether the document's own content has unsaved changes. */
  dirty: boolean;
  /** How many conflicts wait for a decision. */
  conflicts: number;
  /** Whether the last save of the content failed. */
  failed: boolean;
  /** What the document's parts store reports: nothing unsaved, unsaved parts, or parts whose save failed. */
  parts: "saved" | "pending" | "failed";
  /** Whether the next save fails. */
  saveFails: boolean;
}

const state = vi.hoisted(() => ({
  docs: new Map<string, Doc>(),
  listeners: new Set<() => void>(),
  snapshots: new Map<string, unknown>(),
  flushed: [] as string[],
  reverted: [] as string[],
  closed: [] as string[],
}));

/**
 * Tells every subscriber that a store changed.
 */
function changed(): void {
  state.snapshots.clear();
  for (const listener of [...state.listeners]) {
    listener();
  }
}

const project: Project = {
  id: "p1",
  name: "Sonnenbach",
  description: null,
  role: "OWNER",
  organization: null,
  createdAt: "2026-01-01T00:00:00Z",
  updatedAt: "2026-01-01T00:00:00Z",
  updatedBy: null,
  version: 1,
  modules: [],
};

/** The three documents, by id. */
const NAMES: Readonly<Record<string, string>> = { d1: "Harbor", d2: "Forest", d3: "Caves" };

/** The ids of the three documents, in tab order. */
const IDS = ["d1", "d2", "d3"] as const;

/**
 * Returns a document's summary.
 *
 * @param id - the id
 * @returns the summary
 */
function summary(id: string): DocumentSummary {
  return {
    id,
    name: NAMES[id] ?? id,
    module: "acme.tilemap",
    type: "map",
    dataVersion: 1,
    updatedAt: "2026-11-27T10:00:00Z",
    updatedBy: null,
    version: 1,
    progress: [],
    work: [],
    folder: null,
    location: "",
  };
}

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getProject: () => Promise.resolve(project),
  getDocuments: () => Promise.resolve(["d1", "d2", "d3"].map((id) => summary(id))),
  getModules: () => Promise.resolve([]),
}));
vi.mock("@/api/folders", async (original) => ({
  ...(await original<object>()),
  getFolders: (): Promise<FolderTree> =>
    Promise.resolve({ folders: [], canChange: true, limits: { maxDepth: 12, maxLength: 200, lifted: false, liftedAt: null, liftedBy: null } }),
}));
vi.mock("@/routes/project/places/ModulePlace", () => ({ useModulePlaces: () => ({ project: [], settings: [] }) }));
vi.mock("@/modules/runtime/runtime", async (original) => {
  const bridge = {
    knowsProject: () => true,
    setRole: () => undefined,
    latestResume: () => null,
    subscribeShortcuts: () => () => undefined,
    shortcuts: () => null,
  };
  const snapshot = (id: string): unknown => {
    const cached = state.snapshots.get(id);
    if (cached !== undefined) {
      return cached;
    }
    const doc = state.docs.get(id) as Doc;
    // The store's save state as the document store derives it: a failure first, then anything on its way.
    const saveState =
      doc.failed || doc.parts === "failed"
        ? { status: "failed", message: "The server could not be reached.", retryable: true }
        : doc.dirty || doc.parts === "pending"
          ? { status: "pending" }
          : { status: "saved" };
    const made = {
      handle: {
        saveState,
        dirty: doc.dirty,
        conflicts: Array.from({ length: doc.conflicts }, (_, index) => ({ id: `${id}-${String(index)}` })),
        held: {},
        flush: () => {
          state.flushed.push(id);
          // A save with nothing to send goes through; otherwise it ends as scripted.
          const fails = doc.saveFails && (doc.dirty || doc.failed || doc.parts !== "saved");
          if (!fails) {
            doc.dirty = false;
            doc.failed = false;
            doc.parts = "saved";
          } else {
            doc.failed = doc.dirty || doc.failed;
            doc.parts = doc.parts === "saved" ? "saved" : "failed";
          }
          const status = fails ? "failed" : "saved";
          queueMicrotask(() => {
            state.snapshots.clear();
            for (const listener of [...state.listeners]) {
              listener();
            }
          });
          return Promise.resolve({ status });
        },
        revert: () => {
          state.reverted.push(id);
          doc.dirty = false;
          doc.failed = false;
          doc.conflicts = 0;
          // A store tells its subscribers what a revert left; its parts are not the content's to take back.
          state.snapshots.clear();
          queueMicrotask(() => {
            state.snapshots.clear();
            for (const listener of [...state.listeners]) {
              listener();
            }
          });
          return Promise.resolve();
        },
        history: { canUndo: false, canRedo: false, undoLabel: null, redoLabel: null, undo: () => false, redo: () => false },
      },
    };
    state.snapshots.set(id, made);
    return made;
  };
  const store = (id: string): unknown => ({
    documentId: id,
    subscribe: (listener: () => void) => {
      state.listeners.add(listener);
      return () => state.listeners.delete(listener);
    },
    getSnapshot: () => snapshot(id),
  });
  const stores = new Map<string, unknown>();
  return {
    ...(await original<object>()),
    moduleRuntime: () => ({ bridge }),
    findDocument: (id: string) => {
      if (!state.docs.has(id) || state.closed.includes(id)) {
        return null;
      }
      const made = stores.get(id) ?? store(id);
      stores.set(id, made);
      return made;
    },
    closeDocument: (id: string) => {
      state.closed.push(id);
      return Promise.resolve();
    },
    flushDocuments: () => undefined,
    registerDocumentOpener: () => () => undefined,
    registerPlaceOpener: () => () => undefined,
  };
});

const { ProjectEditor } = await import("@/editor/Editor");

/**
 * Stands in for the document's screen.
 *
 * @returns a heading that names the document
 */
function DocumentPane(): ReactElement {
  const { documentId } = useParams();
  return <h1 tabIndex={-1}>Document {documentId}</h1>;
}

/**
 * Renders the editor with the three documents open, the first in front.
 */
async function renderEditor(): Promise<void> {
  window.localStorage.clear();
  window.localStorage.setItem("parison.tabs.p1", JSON.stringify(IDS));
  render(
    <MemoryRouter initialEntries={["/projects/p1/documents/d1"]}>
      <Routes>
        <Route path="/projects/:projectId" element={<ProjectEditor />}>
          <Route index element={<h1 tabIndex={-1}>Start</h1>} />
          <Route path="documents/:documentId" element={<DocumentPane />} />
        </Route>
      </Routes>
    </MemoryRouter>,
  );
  const row = await screen.findByRole("tablist");
  await within(row).findByRole("tab", { name: /Harbor/ });
}

/**
 * One step of a run.
 *
 * @remarks
 * The steps before `close` change what the documents hold; `close` closes tabs; the steps after it happen while the
 * question is open, and `answer` ends the run.
 */
type Op =
  | { readonly op: "edit"; readonly doc: string }
  | { readonly op: "saved"; readonly doc: string }
  | { readonly op: "saveFailed"; readonly doc: string }
  | { readonly op: "conflict"; readonly doc: string }
  | { readonly op: "decided"; readonly doc: string }
  | { readonly op: "partsEdit"; readonly doc: string }
  | { readonly op: "partsSaved"; readonly doc: string }
  | { readonly op: "partsFailed"; readonly doc: string }
  | { readonly op: "nextSaveFails"; readonly doc: string }
  | { readonly op: "close"; readonly which: "all" | "front" | "others" }
  | { readonly op: "answer"; readonly with: "save" | "discard" | "cancel" };

/**
 * Generates the steps of a seed: changes, a close, what happens while the question is open, and the answer.
 *
 * @param rng - the generator
 * @param without - the kinds of steps to leave out, to look past a failure class that is already known
 * @returns the steps
 */
function generate(rng: Random, without: readonly Op["op"][] = []): Op[] {
  const ops: Op[] = [];
  const change = (background: boolean): Op => {
    const doc = rng.pick(IDS);
    const kinds: Op["op"][] = background
      ? ["saved", "saveFailed", "conflict", "decided", "partsSaved", "partsFailed"]
      : ["edit", "edit", "saved", "saveFailed", "conflict", "decided", "partsEdit", "partsEdit", "partsSaved", "partsFailed", "nextSaveFails"];
    return { op: rng.pick(kinds), doc } as Op;
  };
  const before = 2 + rng.below(7);
  for (let index = 0; index < before; index++) {
    ops.push(change(false));
  }
  ops.push({ op: "close", which: rng.pick(["all", "all", "front", "others"] as const) });
  const during = rng.below(3);
  for (let index = 0; index < during; index++) {
    ops.push(change(true));
  }
  ops.push({ op: "answer", with: rng.pick(["save", "save", "discard", "cancel"] as const) });
  return ops.filter((op) => !without.includes(op.op));
}

/**
 * Tells whether a document holds anything that is not on the server.
 *
 * @param doc - the document
 * @returns `true` for unsaved content, an open conflict, a failed save, or unsaved or failed parts
 */
function unsaved(doc: Doc): boolean {
  return doc.dirty || doc.conflicts > 0 || doc.failed || doc.parts !== "saved";
}

/**
 * Describes what a document holds, for a failure message.
 *
 * @param id - the document's id
 * @returns the description
 */
function describeDoc(id: string): string {
  const doc = state.docs.get(id) as Doc;
  return `${NAMES[id] ?? id} ${JSON.stringify({ dirty: doc.dirty, conflicts: doc.conflicts, failed: doc.failed, parts: doc.parts })}`;
}

/**
 * Picks an entry of a tab's menu.
 *
 * @param tab - the tab's name
 * @param label - the entry's label
 */
async function choose(tab: RegExp, label: string): Promise<void> {
  fireEvent.contextMenu(screen.getByRole("tab", { name: tab }));
  const menu = await screen.findByRole("menu");
  const item = within(menu).getAllByRole("menuitem").find((candidate) => candidate.firstElementChild?.firstElementChild?.textContent === label);
  if (item === undefined) {
    throw new Error(`No entry "${label}"`);
  }
  fireEvent.click(item);
}

/**
 * Lets pending promises and effects run.
 */
async function settle(): Promise<void> {
  for (let round = 0; round < 5; round++) {
    await act(async () => {
      await Promise.resolve();
    });
  }
}

/**
 * Runs a sequence of steps against a fresh editor and checks the model.
 *
 * @param ops - the steps
 * @returns the first broken invariant, or `null`
 */
async function run(ops: readonly Op[]): Promise<ChaosFailure | null> {
  cleanup();
  state.docs = new Map(IDS.map((id) => [id, { dirty: false, conflicts: 0, failed: false, parts: "saved", saveFails: false }]));
  state.listeners.clear();
  state.snapshots.clear();
  state.flushed = [];
  state.reverted = [];
  state.closed = [];
  await renderEditor();
  /** The tabs the close asked to close. */
  let closing: readonly string[] = [];
  /** The documents the question listed, or `null` when no question was asked. */
  let listed: readonly string[] | null = null;
  /** Whether the question said how many conflicts wait. */
  let namedConflicts = false;
  /** How many conflicts each closing document had when the question named them. */
  const named = new Map<string, number>();
  /** Whether the question was answered, by the person or by itself. */
  let answered: "save" | "discard" | "cancel" | null = null;
  const dialog = (): HTMLElement | null => screen.queryByRole("dialog");
  try {
    for (let step = 0; step < ops.length; step++) {
      const op = ops[step] as Op;
      if (op.op !== "close" && op.op !== "answer") {
        const doc = state.docs.get(op.doc) as Doc;
        if (state.closed.includes(op.doc)) {
          continue;
        }
        switch (op.op) {
          case "edit":
            doc.dirty = true;
            break;
          case "saved":
            doc.dirty = false;
            doc.failed = false;
            break;
          case "saveFailed":
            doc.failed = doc.dirty;
            break;
          case "conflict":
            // A conflict opens where the person's unsaved change meets another person's save.
            if (doc.dirty) {
              doc.conflicts++;
            }
            break;
          case "decided":
            doc.conflicts = Math.max(0, doc.conflicts - 1);
            break;
          case "partsEdit":
            doc.parts = "pending";
            break;
          case "partsSaved":
            doc.parts = "saved";
            break;
          case "partsFailed":
            doc.parts = doc.parts === "saved" ? "saved" : "failed";
            break;
          case "nextSaveFails":
            doc.saveFails = true;
            break;
          default:
            break;
        }
        act(() => changed());
        await settle();
        continue;
      }
      if (op.op === "close") {
        if (closing.length > 0) {
          continue;
        }
        closing = op.which === "all" ? [...IDS] : op.which === "front" ? ["d1"] : ["d2", "d3"];
        const expected = closing.filter((id) => unsaved(state.docs.get(id) as Doc));
        const sum = expected.reduce((total, id) => total + (state.docs.get(id) as Doc).conflicts, 0);
        if (op.which === "front") {
          fireEvent.keyDown(document.body, { key: "w", code: "KeyW", altKey: true });
        } else {
          await choose(/Harbor/, op.which === "all" ? "Close all" : "Close others");
        }
        await settle();
        const asked = dialog();
        if (asked === null) {
          if (expected.length > 0) {
            return {
              step,
              message: `${String(closing.length)} tabs closed without a question although these hold unsaved work: ${expected.map(describeDoc).join("; ")}`,
            };
          }
          await waitFor(() => expect(state.closed.toSorted()).toEqual([...closing].toSorted()));
          return null;
        }
        const rows = within(within(asked).getByRole("list", { name: "Documents with unsaved changes" })).getAllByRole("listitem").map((item) => item.textContent ?? "");
        listed = closing.filter((id) => rows.some((row) => row.startsWith(NAMES[id] ?? id)));
        if (listed.join(",") !== expected.join(",")) {
          return {
            step,
            message: `the question lists [${rows.join(" | ")}], but these closing documents hold unsaved work: ${expected.map(describeDoc).join("; ") || "none"}`,
          };
        }
        for (const id of expected) {
          named.set(id, (state.docs.get(id) as Doc).conflicts);
        }
        namedConflicts = sum > 0 && (asked.textContent ?? "").includes(sum === 1 ? "1 conflict waits" : `${String(sum)} conflicts wait`);
        if (sum > 0 && !namedConflicts) {
          return { step, message: `the question does not say that ${String(sum)} conflicts wait: "${asked.textContent ?? ""}"` };
        }
        const onlyConflicts = expected.every((id) => {
          const doc = state.docs.get(id) as Doc;
          return doc.conflicts > 0 && !doc.dirty && !doc.failed && doc.parts === "saved";
        });
        const offersLater = within(asked).queryByRole("button", { name: "Close and decide later" }) !== null;
        if (offersLater !== onlyConflicts) {
          return {
            step,
            message: `the question ${offersLater ? "offers" : "does not offer"} "Close and decide later", but ${onlyConflicts ? "only conflicts are left" : "more than conflicts is unsaved"}: ${expected.map(describeDoc).join("; ")}`,
          };
        }
        continue;
      }
      // The answer.
      if (listed === null) {
        continue;
      }
      const asked = dialog();
      if (asked === null || state.flushed.length > 0) {
        // Every listed document's changes reached the server meanwhile: the question answered itself with saving.
        answered = "save";
      } else {
        const name = op.with === "save" ? /^(Save and close|Close and decide later)$/ : op.with === "discard" ? /^(Discard changes|Drop my versions)$/ : /^Cancel$/;
        fireEvent.click(within(asked).getByRole("button", { name }));
        answered = op.with;
      }
      await settle();
    }

    if (listed === null || answered === null) {
      return null;
    }
    const last = ops.length - 1;
    if (answered === "cancel") {
      return state.closed.length === 0 && state.flushed.length === 0 && state.reverted.length === 0
        ? null
        : { step: last, message: `Cancel closed [${state.closed.join(",")}], saved [${state.flushed.join(",")}] and reverted [${state.reverted.join(",")}]` };
    }
    if (answered === "discard") {
      if (state.reverted.toSorted().join(",") !== [...listed].toSorted().join(",")) {
        return { step: last, message: `discarding reverted [${state.reverted.join(",")}], the question listed [${listed.join(",")}]` };
      }
    } else {
      for (const id of listed) {
        if (!state.flushed.includes(id)) {
          return { step: last, message: `saving and closing never saved ${describeDoc(id)}` };
        }
      }
    }
    // Whatever closed holds nothing unsaved, but conflicts the question named for later.
    for (const id of state.closed) {
      const doc = state.docs.get(id) as Doc;
      // A conflict that opened while the question was open was never named: its tab stays for a new question.
      if (doc.dirty || doc.failed || doc.parts !== "saved" || (doc.conflicts > 0 && !(answered === "save" && namedConflicts && doc.conflicts <= (named.get(id) ?? 0)))) {
        return { step: last, message: `the tab of ${describeDoc(id)} closed over unsaved work after "${answered}"` };
      }
    }
    for (const id of closing) {
      const doc = state.docs.get(id) as Doc;
      const changes = doc.dirty || doc.failed || doc.parts !== "saved";
      const mayStay = changes || doc.conflicts > (named.get(id) ?? 0);
      if (!state.closed.includes(id) && !mayStay) {
        return { step: last, message: `the tab of ${describeDoc(id)} stayed open after "${answered}" although nothing kept it` };
      }
      if (!state.closed.includes(id)) {
        // A tab that stays is still asked about, and the question says why it stayed.
        const still = dialog();
        const rows = still === null ? [] : within(within(still).getByRole("list", { name: "Documents with unsaved changes" })).getAllByRole("listitem").map((item) => item.textContent ?? "");
        if (!rows.some((row) => row.startsWith(NAMES[id] ?? id))) {
          return { step: last, message: `the tab of ${describeDoc(id)} stayed open after "${answered}", but the question no longer lists it: [${rows.join(" | ")}]` };
        }
        const why = within(still as HTMLElement).queryByRole("alert")?.textContent ?? "";
        if (!changes) {
          if (!(still?.textContent ?? "").includes("conflict")) {
            return { step: last, message: `the tab of ${describeDoc(id)} stayed open for a new conflict, but the question does not name it: "${still?.textContent ?? ""}"` };
          }
        } else if (!(answered === "save" ? /could not be saved/ : /cannot be discarded/).test(why)) {
          return { step: last, message: `the tab of ${describeDoc(id)} stayed open after "${answered}", and the question says "${why}"` };
        }
      }
    }
    return null;
  } catch (error: unknown) {
    return { step: ops.length - 1, message: `threw: ${error instanceof Error ? (error.message.split("\n")[0] ?? "") : String(error)}` };
  } finally {
    cleanup();
  }
}

afterEach(() => {
  cleanup();
});

/** The seeds of the sequences with every kind of document: 1 to 80 in the long run, the first 10 of them in the gate. */
const SEEDS = seedRange(1, 80, 10);

/** The seeds of the sequences without parts: 5001 to 5080 in the long run, the first 10 of them in the gate. */
const WHOLE_SEEDS = seedRange(5001, 80, 10);

describe("closing tabs under chaos", () => {
  it(`asks about every unsaved thing and closes nothing over unsaved work: ${seedsTitle(SEEDS, 80)}`, { timeout: patience(90_000) }, async () => {
    await chaos(SEEDS, (rng) => generate(rng), run);
  });

  it(`does so while no document is stored in parts: ${seedsTitle(WHOLE_SEEDS, 80)}`, { timeout: patience(90_000) }, async () => {
    await chaos(WHOLE_SEEDS, (rng) => generate(rng, ["partsEdit", "partsSaved", "partsFailed"]), run);
  });
});

describe("the failure classes, one by one", () => {
  it("asks before closing a document whose parts are unsaved", async () => {
    expect(await run([{ op: "partsEdit", doc: "d1" }, { op: "close", which: "front" }])).toBeNull();
  });

  it("does not offer to close and decide later while parts are unsaved beside the conflict", async () => {
    expect(
      await run([
        { op: "edit", doc: "d1" },
        { op: "conflict", doc: "d1" },
        { op: "saved", doc: "d1" },
        { op: "partsEdit", doc: "d1" },
        { op: "close", which: "front" },
      ]),
    ).toBeNull();
  });

  it("counts the conflicts of every closing document and offers to decide later when nothing else is left", async () => {
    expect(
      await run([
        { op: "edit", doc: "d1" },
        { op: "conflict", doc: "d1" },
        { op: "conflict", doc: "d1" },
        { op: "saved", doc: "d1" },
        { op: "edit", doc: "d2" },
        { op: "conflict", doc: "d2" },
        { op: "saved", doc: "d2" },
        { op: "close", which: "all" },
        { op: "answer", with: "save" },
      ]),
    ).toBeNull();
  });

  it("keeps a document open whose parts a discard cannot take back, and says so", async () => {
    expect(
      await run([
        { op: "edit", doc: "d1" },
        { op: "partsEdit", doc: "d1" },
        { op: "edit", doc: "d2" },
        { op: "close", which: "all" },
        { op: "answer", with: "discard" },
      ]),
    ).toBeNull();
    expect(state.closed.toSorted()).toEqual(["d2", "d3"]);
  });

  it("keeps a document open whose parts fail to save, although its content was saved", async () => {
    expect(
      await run([
        { op: "partsEdit", doc: "d1" },
        { op: "nextSaveFails", doc: "d1" },
        { op: "close", which: "front" },
        { op: "answer", with: "save" },
      ]),
    ).toBeNull();
    expect(state.closed).toEqual([]);
  });

  it("does not close over a conflict that opened while the question was open", async () => {
    expect(
      await run([
        { op: "edit", doc: "d2" },
        { op: "close", which: "all" },
        { op: "conflict", doc: "d2" },
        { op: "answer", with: "save" },
      ]),
    ).toBeNull();
    expect(state.closed.toSorted()).toEqual(["d1", "d3"]);
  });

  it("keeps a document whose save fails open, and closes the others", async () => {
    expect(
      await run([
        { op: "edit", doc: "d2" },
        { op: "nextSaveFails", doc: "d2" },
        { op: "edit", doc: "d3" },
        { op: "close", which: "all" },
        { op: "answer", with: "save" },
      ]),
    ).toBeNull();
  });

  it("answers itself only once nothing is left unsaved, and then saves before it closes", async () => {
    expect(
      await run([
        { op: "edit", doc: "d1" },
        { op: "close", which: "front" },
        { op: "saved", doc: "d1" },
        { op: "answer", with: "cancel" },
      ]),
    ).toBeNull();
  });
});

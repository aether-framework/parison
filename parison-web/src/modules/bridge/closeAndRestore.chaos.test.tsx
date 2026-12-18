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
 * Chaos tests of "Close and decide later": a document closed with conflicts open, opened again and restored from the
 * header's offer, holds every conflict it was closed with.
 *
 * @remarks
 * A real document store runs against the SDK's fake host, and the shell's own header parts (`SaveIndicator`,
 * `DocumentNotices`) are rendered over it. A seeded generator makes the person change fields, lets another person
 * save other values under them so conflicts open, lets the person retype their held values (their own text, the text
 * the field started with, the other person's text), then closes the document the way the question's "Close and
 * decide later" does (save, then close), opens it again as a page load does, and restores from the offer.
 *
 * What the person held when they closed must be what they hold after restoring: for every field with an open
 * conflict, the header offers the restore and counts the conflict, and after "Restore" either the conflict is open
 * again with the person's value, or the document holds that value. A held value that equals what the other person
 * saved needs no conflict. The server is never changed by closing or restoring alone.
 *
 * The store is reached through {@link heldValues}, {@link typeInto} and {@link closeLater} only, so a change of its
 * surface is one edit here.
 *
 * @packageDocumentation
 */

import { createDocumentStoreRegistry, type DocumentStore, type HostBridge } from "@parison/module-sdk/host";
import { createFakeHost, DOCUMENT_TIMING, type FakeHost, fakeHostBridge, patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { useSyncExternalStore, type ReactElement } from "react";
import { afterEach, beforeAll, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import { DocumentNotices, SaveIndicator } from "@/modules/view/DocumentStatus";

import { chaos } from "../../../test/chaos.test-support";
import type { ChaosFailure, Random } from "../../../test/chaos.test-support";

/** The fields of the test document. */
const FIELDS = ["title", "note", "author"] as const;

/** A field of the test document. */
type Field = (typeof FIELDS)[number];

/** The test document. */
type Content = Readonly<Record<Field, string>>;

/** What every field starts with. */
const START: Content = { title: "Start title", note: "Start note", author: "Start author" };

beforeAll(() => {
  // The shell's runtime asks the server for its description; there is no server here.
  vi.stubGlobal("fetch", async () => new Response(null, { status: 503 }));
});

afterEach(() => {
  cleanup();
});

/**
 * The header of a document, as the shell draws it over a store.
 *
 * @param props - the store
 * @returns the save indicator and the notices
 */
function Header({ store }: { readonly store: DocumentStore }): ReactElement {
  const snapshot = useSyncExternalStore(
    (listener) => store.subscribe(listener),
    () => store.getSnapshot(),
  );
  return (
    <>
      <SaveIndicator store={store} snapshot={snapshot} />
      <DocumentNotices store={store} snapshot={snapshot} />
    </>
  );
}

/**
 * A document open in a page.
 */
interface Page {
  /** The host. */
  readonly host: FakeHost;
  /** The page's stores. */
  readonly registry: ReturnType<typeof createDocumentStoreRegistry>;
  /** The document's store. */
  readonly store: DocumentStore;
}

/**
 * Opens the document as a page load does and draws its header.
 *
 * @param host - the host, whose storage and server outlive the page
 * @param bridge - the page's bridge
 * @returns the page
 */
async function openPage(host: FakeHost, bridge: HostBridge): Promise<Page> {
  const registry = createDocumentStoreRegistry(bridge);
  const read = host.server.get("d1");
  if (read === null) {
    throw new Error("the document is gone");
  }
  const store = registry.open("p1", read, null);
  render(<Header store={store} />);
  await act(async () => {
    await host.clock.advance(0);
  });
  return { host, registry, store };
}

/**
 * Returns the content the server holds.
 *
 * @param host - the host
 * @returns the content
 */
function serverContent(host: FakeHost): Content {
  return host.server.get("d1")?.content as Content;
}

/**
 * Returns what the person holds at each field where a conflict is open.
 *
 * @param store - the store
 * @returns the held values by field
 */
function heldValues(store: DocumentStore): Map<Field, string> {
  const held = new Map<Field, string>();
  for (const conflict of store.getSnapshot().handle.conflicts) {
    const field = conflict.path[0];
    if (conflict.path.length === 1 && typeof field === "string") {
      held.set(field as Field, String(conflict.mine));
    }
  }
  return held;
}

/**
 * Types a value into a field: an edit of the document, or of the person's held value where a conflict is open.
 *
 * @param store - the store
 * @param field - the field
 * @param value - the value
 */
function typeInto(store: DocumentStore, field: Field, value: string): void {
  const handle = store.getSnapshot().handle;
  const conflict = handle.conflicts.find((each) => each.path.length === 1 && each.path[0] === field) as
    | { setMine?: (value: unknown) => void }
    | undefined;
  act(() => {
    if (conflict?.setMine !== undefined) {
      conflict.setMine(value);
    } else {
      handle.change((content) => ({ ...(content as Content), [field]: value }));
    }
  });
}

/**
 * Closes the document as the question's "Close and decide later" (and "Save and close") does: saves, then closes.
 *
 * @param page - the page
 */
async function closeLater(page: Page): Promise<void> {
  await act(async () => {
    await page.store.getSnapshot().handle.flush();
    await page.registry.close("d1");
    await page.host.clock.advance(0);
  });
  cleanup();
}

/**
 * One step of a run.
 */
type Op =
  | { readonly op: "type"; readonly field: Field; readonly value: "new" | "start" | "theirs"; readonly serial: number }
  | { readonly op: "theirs"; readonly field: Field; readonly serial: number }
  | { readonly op: "save" }
  | { readonly op: "closeAndRestore" };

/**
 * Generates the steps of a seed: edits and other people's saves, then closing, opening again and restoring, twice.
 *
 * @param rng - the generator
 * @returns the steps
 */
function generate(rng: Random): Op[] {
  const ops: Op[] = [];
  let serial = 0;
  for (let round = 0; round < 2; round++) {
    const count = 3 + rng.below(8);
    for (let index = 0; index < count; index++) {
      const roll = rng.below(10);
      const field = rng.pick(FIELDS);
      serial++;
      if (roll < 5) {
        ops.push({ op: "type", field, value: rng.pick(["new", "new", "start", "theirs"] as const), serial });
      } else if (roll < 9) {
        ops.push({ op: "theirs", field, serial });
      } else {
        ops.push({ op: "save" });
      }
    }
    ops.push({ op: "closeAndRestore" });
  }
  return ops;
}

/**
 * Runs a sequence of steps and checks what the person holds after every close and restore.
 *
 * @param ops - the steps
 * @returns the first broken invariant, or `null`
 */
async function run(ops: readonly Op[]): Promise<ChaosFailure | null> {
  cleanup();
  const host = createFakeHost();
  host.server.add({ id: "d1", module: "acme.notes", type: "note", name: "Notes", content: START });
  const bridge = fakeHostBridge(host);
  let page = await openPage(host, bridge);
  try {
    for (let step = 0; step < ops.length; step++) {
      const op = ops[step] as Op;
      switch (op.op) {
        case "type": {
          const theirs = serverContent(host)[op.field];
          const value = op.value === "new" ? `mine ${String(op.serial)}` : op.value === "start" ? START[op.field] : theirs;
          typeInto(page.store, op.field, value);
          break;
        }
        case "theirs": {
          host.server.edit("d1", (content) => ({ ...(content as Content), [op.field]: `theirs ${String(op.serial)}` }));
          await act(async () => {
            await page.store.refresh();
          });
          break;
        }
        case "save": {
          await act(async () => {
            await host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
          });
          break;
        }
        case "closeAndRestore": {
          const held = heldValues(page.store);
          const server = JSON.stringify(serverContent(host));
          if (held.size === 0) {
            // Nothing waits for a decision: closing is an ordinary save and close, which the store's own tests cover.
            await closeLater(page);
            page = await openPage(host, bridge);
            break;
          }
          const serverBefore = serverContent(host);
          await closeLater(page);
          // Closing saves everything but the conflicts; the conflicted fields keep the other person's values.
          for (const field of held.keys()) {
            if (serverContent(host)[field] !== serverBefore[field]) {
              return { step, message: `closing wrote ${JSON.stringify(serverContent(host)[field])} over the other person's ${JSON.stringify(serverBefore[field])} at ${field}; server was ${server}` };
            }
          }
          const afterClose = serverContent(host);
          page = await openPage(host, bridge);
          // A held value that equals what the server holds needs no decision any more.
          const waiting = [...held].filter(([field, mine]) => mine !== afterClose[field]);
          if (waiting.length === 0) {
            break;
          }
          const restore = screen.queryByRole("button", { name: "Restore" });
          if (restore === null) {
            return {
              step,
              message:
                `closed with ${String(waiting.length)} conflicts to decide later (${waiting.map(([field, mine]) => `${field}: mine ${JSON.stringify(mine)}, saved ${JSON.stringify(afterClose[field])}, started as ${JSON.stringify(START[field])}`).join("; ")}), ` +
                "but the document opens without an offer to restore them",
            };
          }
          const offer = restore.closest("[role=status], [role=alert], div")?.parentElement?.textContent ?? "";
          await act(async () => {
            fireEvent.click(restore);
            await host.clock.advance(0);
          });
          const again = heldValues(page.store);
          const content = page.store.getSnapshot().handle.content as Content;
          for (const [field, mine] of waiting) {
            if (again.get(field) !== mine && content[field] !== mine) {
              return {
                step,
                message:
                  `closed holding ${JSON.stringify(mine)} at ${field} against the saved ${JSON.stringify(afterClose[field])} (the field started as ${JSON.stringify(START[field])}); ` +
                  `after Restore the conflict holds ${JSON.stringify(again.get(field) ?? null)} and the document ${JSON.stringify(content[field])}. The offer read: "${offer}"`,
              };
            }
          }
          if (JSON.stringify(serverContent(host)) !== JSON.stringify(afterClose)) {
            return { step, message: "restoring alone changed the server" };
          }
          break;
        }
        default:
          break;
      }
    }
    return null;
  } catch (error: unknown) {
    return { step: ops.length - 1, message: `threw: ${error instanceof Error ? (error.message.split("\n")[0] ?? "") : String(error)}` };
  } finally {
    cleanup();
  }
}

/** The seeds of the sequences: 1 to 120 in the long run, the first 15 of them in the gate. */
const SEEDS = seedRange(1, 120, 15);

describe("close and decide later, under chaos", () => {
  it(`restores every conflict a document was closed with: ${seedsTitle(SEEDS, 120)}`, { timeout: patience(90_000) }, async () => {
    await chaos(SEEDS, generate, run);
  });
});

describe("the failure classes, one by one", () => {
  it("restores a conflict whose held value is the text the field started with", async () => {
    expect(
      await run([
        { op: "type", field: "title", value: "new", serial: 1 },
        { op: "theirs", field: "title", serial: 2 },
        { op: "type", field: "title", value: "start", serial: 3 },
        { op: "closeAndRestore" },
      ]),
    ).toBeNull();
  });

  it("restores a conflict whose held value was retyped", async () => {
    expect(
      await run([
        { op: "type", field: "title", value: "new", serial: 1 },
        { op: "theirs", field: "title", serial: 2 },
        { op: "type", field: "title", value: "new", serial: 3 },
        { op: "closeAndRestore" },
      ]),
    ).toBeNull();
  });

  it("restores the conflicts of several fields beside saved changes of others", async () => {
    expect(
      await run([
        { op: "type", field: "title", value: "new", serial: 1 },
        { op: "type", field: "note", value: "new", serial: 2 },
        { op: "type", field: "author", value: "new", serial: 3 },
        { op: "theirs", field: "title", serial: 4 },
        { op: "theirs", field: "note", serial: 5 },
        { op: "closeAndRestore" },
      ]),
    ).toBeNull();
  });

  it("the header counts the conflicts while the document is open", async () => {
    const host = createFakeHost();
    host.server.add({ id: "d1", module: "acme.notes", type: "note", name: "Notes", content: START });
    const page = await openPage(host, fakeHostBridge(host));
    typeInto(page.store, "title", "mine");
    typeInto(page.store, "note", "mine too");
    host.server.edit("d1", (content) => ({ ...(content as Content), title: "theirs", note: "theirs too" }));
    await act(async () => {
      await page.store.refresh();
    });
    expect(heldValues(page.store).size).toBe(2);
    expect(screen.getByRole("button", { name: "2 conflicts" })).toBeTruthy();
  });
});

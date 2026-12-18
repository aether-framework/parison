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

import { defineModule, defineProvidedComponent, provideComponent } from "@parison/module-sdk";
import type { OwnedFieldProps, OwnedTextsProps, OwnedTextsSource } from "@parison-api/core.translation";
import { patience } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { useEffect, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";
import type { DialogContent, NodeJson } from "../script/document.ts";
import { openDialog } from "../testing/openDialog.tsx";

/** What Translation's keeper of typed texts was last given. */
const seen: { texts: OwnedTextsSource | null } = { texts: null };

/** Fields that mount while this is on take their time: they show up only once released. */
const late = { on: false, waiting: new Set<() => void>() };

/** Lets every waiting field show up. */
function release(): void {
  late.on = false;
  for (const each of [...late.waiting]) each();
}

/**
 * Stands in for Translation's keeper: remembers the source it is given.
 *
 * @param props - the source
 * @returns nothing to see
 */
function Keeper({ texts }: OwnedTextsProps): null {
  seen.texts = texts;
  return null;
}

/**
 * Stands in for Translation's field: a text area that names its text and place.
 *
 * @param props - the field's properties
 * @returns the text area
 */
function Field({ slot, place, label, placeholder, hideLabel }: OwnedFieldProps): ReactElement {
  const [text, setText] = useState("");
  const [waiting, setWaiting] = useState(late.on);
  useEffect(() => {
    if (!waiting) return undefined;
    const release = (): void => setWaiting(false);
    late.waiting.add(release);
    return () => void late.waiting.delete(release);
  }, [waiting]);
  if (waiting) return <span data-loading={slot} />;
  return (
    <textarea
      aria-label={label}
      placeholder={placeholder}
      data-slot={slot}
      data-place={JSON.stringify(place)}
      data-hide={String(hideLabel)}
      value={text}
      onChange={(event) => setText(event.target.value)}
    />
  );
}

/** A stand-in for Translation with both components. */
const TRANSLATION = defineModule({
  id: "core.translation",
  views: [],
  slots: [defineProvidedComponent("core.translation/owned-texts@1"), defineProvidedComponent("core.translation/owned-field@1")],
  contributions: [
    provideComponent("core.translation/owned-texts@1", async () => Keeper),
    provideComponent("core.translation/owned-field@1", async () => Field),
  ],
});

/** The action that stores typed texts. */
const WRITE = "core.dialog.write_texts";

const CAST: DialogContent["cast"] = [{ id: "mira", who: { extra: "Mira" } }];

const NODES: readonly NodeJson[] = [
  { id: "a", kind: "line", line: { speaker: "mira" } },
  { id: "q", kind: "choice", choice: { answers: [{ id: "yes" }, { id: "no" }] } },
  { id: "b", kind: "line", line: { speaker: "mira" } },
];

/**
 * Finds the field of a text.
 *
 * @param slot - the name of the text
 * @returns the field
 */
function field(slot: string): HTMLTextAreaElement {
  const found = document.querySelector<HTMLTextAreaElement>(`textarea[data-slot="${slot}"]`);
  if (found === null) throw new Error(`no field ${slot}`);
  return found;
}

/**
 * Opens a conversation with Translation and waits for its fields.
 *
 * @param nodes - the conversation's nodes
 * @returns the open conversation
 */
async function open(nodes: readonly NodeJson[] = NODES): Promise<Awaited<ReturnType<typeof openDialog>>> {
  seen.texts = null;
  const opened = await openDialog({ cast: CAST, nodes }, { modules: [TRANSLATION] });
  await waitFor(() => expect(document.querySelectorAll("textarea[data-slot]").length).toBeGreaterThan(0));
  return opened;
}

afterEach(() => {
  cleanup();
  late.on = false;
  late.waiting.clear();
});

describe("typed lines", () => {
  test("every line and answer has a field that names its text and the place it belongs to", async () => {
    await open();
    expect(field("n.a").dataset.place).toBe(JSON.stringify(["nodes", { id: "a" }]));
    expect(field("n.q.a.yes").dataset.place).toBe(JSON.stringify(["nodes", { id: "q" }, "choice", "answers", { id: "yes" }]));
    expect(field("n.q.a.no").placeholder).toBe("Write the answer");
    expect(field("n.b").placeholder).toBe("Write what is said");
    expect(field("n.b").dataset.hide).toBe("true");
    expect(seen.texts).not.toBeNull();
  });

  test("a typed text goes to this conversation's action, and its failure reaches the field instead of being swallowed", async () => {
    const { view } = await open();
    view.host.setAction(WRITE, (input) => ({ strings: (input as { texts: { name: string; text: string }[] }).texts.map((each) => ({ slot: each.name, text: each.text })) }));
    const typed = { document: view.documentId, texts: [{ name: "n.a", text: "Fresh bread!", shown: "" }] };
    await expect(seen.texts?.write(typed)).resolves.toEqual({ strings: [{ slot: "n.a", text: "Fresh bread!" }] });
    expect(view.host.actionRuns(WRITE)).toEqual([typed]);
    view.host.setAction(WRITE, () => {
      throw new Error("There is no such dialog outside the trash");
    });
    await expect(seen.texts?.write(typed)).rejects.toThrow();
  });

  test("a line that is put back lands in the conversation", async () => {
    const { dialog } = await open();
    await act(async () => {
      seen.texts?.document.change((current) => ({ ...(current as DialogContent), nodes: [...(current as DialogContent).nodes, { id: "back", kind: "line", line: {} }] }), { label: "Bring it back" });
    });
    expect(dialog().nodes.map((node) => node.id)).toContain("back");
  });

  test("Enter in a field adds the next line and moves the cursor into its field, Shift+Enter and Escape do not", async () => {
    const { view, dialog, at } = await open();
    act(() => field("n.b").focus());
    await view.user.keyboard("{Shift>}{Enter}{/Shift}");
    expect(dialog().nodes).toHaveLength(3);
    await view.user.keyboard("{Enter}");
    await waitFor(() => expect(dialog().nodes).toHaveLength(4));
    const added = dialog().nodes.find((node) => !NODES.some((each) => each.id === node.id))?.id ?? "";
    await waitFor(() => expect(document.activeElement).toBe(field(`n.${added}`)));
    await view.user.keyboard("{Escape}");
    expect(at()).toBe(added);
  });

  test("a field that comes late gets the cursor only while its row still holds it", async () => {
    const { view, dialog } = await open();
    act(() => field("n.b").focus());
    late.on = true;
    await view.user.keyboard("{Enter}");
    await waitFor(() => expect(dialog().nodes).toHaveLength(4));
    const first = dialog().nodes.find((node) => !NODES.some((each) => each.id === node.id))?.id ?? "";
    await waitFor(() => expect((document.activeElement as HTMLElement | null)?.dataset.row).toBe(first));
    act(() => release());
    await waitFor(() => expect(document.activeElement).toBe(field(`n.${first}`)));

    late.on = true;
    await view.user.keyboard("{Enter}");
    await waitFor(() => expect(dialog().nodes).toHaveLength(5));
    const second = dialog().nodes.find((node) => !NODES.some((each) => each.id === node.id) && node.id !== first)?.id ?? "";
    await waitFor(() => expect((document.activeElement as HTMLElement | null)?.dataset.row).toBe(second));
    act(() => field("n.a").focus());
    act(() => release());
    await waitFor(() => expect(document.querySelector(`textarea[data-slot="n.${second}"]`)).not.toBeNull());
    expect(document.activeElement).toBe(field("n.a"));
  });

  test("a conversation at its size limit of 2,000 parts opens with a field for every text", { timeout: patience(60_000) }, async () => {
    const many = Array.from({ length: 2000 }, (_each, index): NodeJson => (index % 10 === 9 ? { id: `c${index}`, kind: "choice", choice: { answers: [{ id: "x" }, { id: "y" }] } } : { id: `l${index}`, kind: "line", line: { speaker: "mira" } }));
    await open(many);
    await waitFor(() => expect(document.querySelectorAll("textarea[data-slot]")).toHaveLength(1800 + 400));
  });
});

describe("without Translation", () => {
  test("the words are only named, and the keyboard stays on the rows", async () => {
    const { view, focus, at, dialog } = await openDialog({ cast: CAST, nodes: NODES });
    expect(document.querySelector("textarea")).toBeNull();
    focus("a");
    await view.user.keyboard("{Enter}");
    expect(dialog().nodes).toHaveLength(4);
    expect(at()).toBe(dialog().nodes.find((node) => !NODES.some((each) => each.id === node.id))?.id);
  });
});

/** The words Translation keeps for the conversation above, as its keeper hands them out. */
const STORED: Readonly<Record<string, string>> = { "n.a": "Who goes there?", "n.q.a.yes": "A friend.", "n.b": "" };

/**
 * Translation's keeper of texts that hands out the stored words, as it does for somebody who may only read.
 *
 * @param props - what the conversation gives the keeper
 * @returns nothing to show
 */
function Reading({ onTexts }: OwnedTextsProps): null {
  useEffect(() => {
    onTexts?.({
      read: (slot) => (slot in STORED ? { text: STORED[slot] ?? "", stage: "stored", other: null, refusal: null } : null),
      rowOf: () => null,
      subscribe: () => () => undefined,
      begin: () => undefined,
      retry: () => undefined,
    });
  }, [onTexts]);
  return null;
}

const READING = defineModule({
  id: "core.translation",
  views: [],
  slots: [defineProvidedComponent("core.translation/owned-texts@1"), defineProvidedComponent("core.translation/owned-field@1")],
  contributions: [
    provideComponent("core.translation/owned-texts@1", async () => Reading),
    provideComponent("core.translation/owned-field@1", async () => Field),
  ],
});

describe("somebody who may only read", () => {
  test("reads the words of the conversation, and a line nobody has written yet keeps its name", async () => {
    const { view } = await openDialog({ cast: CAST, nodes: NODES }, { modules: [READING], role: "VIEWER" });

    await waitFor(() => expect(view.container.textContent).toContain("Who goes there?"));
    expect(view.container.textContent).toContain("A friend.");
    expect(view.container.textContent).toContain("Line 2");
    expect(view.container.textContent).not.toContain("Line 1");
    expect(document.querySelectorAll("textarea")).toHaveLength(0);
  });
});

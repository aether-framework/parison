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
 * A small module whose documents own texts, for the tests of the field: scenes with lines, and the action that writes
 * their texts into the project's table with the rule of the real one.
 *
 * @packageDocumentation
 */

import { actionRef, defineModule, documentType, ProvidedOutlet, useAction, useDocument } from "@parison/module-sdk";
import type { FakeHost, FakeHostOptions, RenderViewResult } from "@parison/module-sdk/testing";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { waitFor } from "@testing-library/react";
import { useMemo, useState } from "react";
import type { ReactElement } from "react";

import type { OwnedRowRef, OwnedTexts, OwnedTextsSource, OwnedTextsStored, OwnedTextsWrite } from "../api.ts";
import definition from "../index.ts";
import type { TranslationEntry, TranslationTable } from "../table.ts";

/** The table of the project. */
export const TABLE_ID = "019a0000-0000-7000-8000-0000000000e1";

/** A line of a scene. */
interface Line {
  /** Its id. */
  readonly id: string;
}

/** A scene. */
export interface Scene {
  /** Its name. */
  readonly title: string;
  /** Its lines. */
  readonly lines: readonly Line[];
}

/** The type of a scene. */
const SCENE = documentType<Scene>("acme.scenes", "scene");

/** The action that writes texts of a scene. */
const WRITE_TEXTS = actionRef<OwnedTextsWrite, OwnedTextsStored>("acme.scenes.write_texts", 1);

/**
 * The view of a scene: a title, and one field per line.
 *
 * @returns the view
 */
export function SceneView(): ReactElement {
  const document = useDocument(SCENE);
  const { run } = useAction(WRITE_TEXTS);
  const texts = useMemo<OwnedTextsSource>(() => ({ document, write: run }), [document, run]);
  const [handle, setHandle] = useState<OwnedTexts | null>(null);
  const onTexts = (next: OwnedTexts | null): void => {
    shared.texts = next;
    setHandle(next);
  };
  const paste = (): void => {
    document.change((scene) => ({ ...scene, lines: [...scene.lines, { id: "pasted" }] }), { label: "Paste" });
    const from = handle?.rowOf(slotOf("a")) ?? null;
    handle?.begin([{ slot: slotOf("pasted"), text: handle.read(slotOf("a"))?.text ?? "", place: ["lines", { id: "pasted" }], label: "Line pasted", copyOf: from }]);
  };
  return (
    <div>
      <ProvidedOutlet slot="core.translation/owned-texts@1" props={{ texts, onTexts }} />
      <button type="button" disabled={handle === null} onClick={paste}>
        Paste line a
      </button>
      <button type="button" onClick={() => document.change((scene) => ({ ...scene, title: `${scene.title}!` }), { label: "Title" })}>
        Change the title
      </button>
      <button type="button" onClick={() => document.change((scene) => ({ ...scene, lines: [...scene.lines, { id: "new" }] }), { label: "Add" })}>
        Add a line
      </button>
      <output aria-label="title">{document.content.title}</output>
      {document.content.lines.map((line) => (
        <div key={line.id}>
          <ProvidedOutlet slot="core.translation/owned-field@1" props={{ slot: slotOf(line.id), place: ["lines", { id: line.id }], label: `Line ${line.id}` }} />
          <button type="button" onClick={() => document.change((scene) => ({ ...scene, lines: scene.lines.filter(({ id }) => id !== line.id) }), { label: "Delete" })}>
            Delete {line.id}
          </button>
        </div>
      ))}
    </div>
  );
}

/** The scene the next view opens. */
let sceneId = "";

/** What the view was last handed by `owned-texts`, and the rows each write copied from, by slot. */
export const shared: { texts: OwnedTexts | null; readonly copies: Map<string, OwnedRowRef> } = { texts: null, copies: new Map() };

/** The module of the scenes. */
export const scenes = defineModule({ id: "acme.scenes", views: [{ id: "scene", documentType: SCENE, load: async () => SceneView }] });

/**
 * Names the slot of a line.
 *
 * @param line - the line's id
 * @returns the slot
 */
export function slotOf(line: string): string {
  return `line.${line}.text`;
}

/**
 * Names the row of a line.
 *
 * @param line - the line's id, letters and digits
 * @returns the row's id
 */
function rowId(line: string): string {
  const hex = [...line].map((char) => (char.codePointAt(0) ?? 0).toString(16)).join("");
  return `019a0000-0000-7000-8000-${hex.padStart(12, "0")}`;
}

/**
 * Makes the row of a line.
 *
 * @param scene - the scene's id
 * @param line - the line's id
 * @param text - the English text
 * @param more - other languages
 * @returns the row
 */
export function row(scene: string, line: string, text: string, more: TranslationEntry["texts"] = {}): TranslationEntry {
  return {
    id: rowId(line),
    key: `scene.${line}`,
    texts: { en: { text }, ...more },
    owner: { document: scene, slot: slotOf(line), module: "acme.scenes" },
  };
}

/**
 * Reads the stored text of a line.
 *
 * @param host - the fake host
 * @param line - the line's id
 * @returns the text, or `null` without a row
 */
export function storedText(host: FakeHost, line: string): string | null {
  const table = host.server.get(TABLE_ID)?.content as TranslationTable;
  return table.entries.find((entry) => entry.id === rowId(line))?.texts["en"]?.text ?? null;
}

/**
 * Answers the write action as the server does: a text is stored over the text its writer saw, or not at all.
 *
 * @param host - the fake host whose project holds the table
 */
export function answerWrites(host: FakeHost): void {
  host.setAction("acme.scenes.write_texts", (input) => {
    const { document: scene, texts } = input as OwnedTextsWrite;
    for (const { name, text, shown, copyOf } of texts) {
      if (copyOf !== undefined) {
        shared.copies.set(name, copyOf);
      }
      const line = name.split(".")[1] ?? "";
      const stored = storedText(host, line) ?? "";
      if (stored !== shown && stored !== text) {
        throw Object.assign(new Error("Someone changed this text."), { status: 409 });
      }
      host.server.edit(TABLE_ID, (content) => {
        const table = content as TranslationTable;
        const entries = storedText(host, line) === null
          ? [...table.entries, row(scene, line, text)]
          : table.entries.map((entry) => (entry.id === rowId(line) ? { ...entry, texts: { ...entry.texts, en: { text } } } : entry));
        return { ...table, entries };
      });
    }
    return { strings: texts.map(({ name, text }) => ({ slot: name, text })) };
  });
}

/**
 * Reloads the page: what the browser stored and the server has stays, everything else is gone.
 *
 * @param view - the page
 * @param change - what happened to the scene while the page was closed
 * @returns the page as it opens again
 */
export async function reloadScene(view: RenderViewResult<Scene>, change: (scene: Scene) => Scene = (scene) => scene): Promise<RenderViewResult<Scene>> {
  // A page that is gone hears no answer any more.
  view.host.setAction("acme.scenes.write_texts", () => new Promise(() => undefined));
  globalThis.dispatchEvent(new Event("pagehide"));
  view.unmount();
  view.host.person.close();
  const host = createFakeHost({ modules: [definition], now: view.host.clock.now() });
  const kept = view.host.storage;
  for (let index = 0; index < (kept?.length ?? 0); index++) {
    const key = kept?.key(index) ?? "";
    if (key.startsWith("parison.personal.")) {
      host.storage?.setItem(key, kept?.getItem(key) ?? "");
    }
  }
  const [scene, table] = [view.host.server.get(view.documentId), view.host.server.get(TABLE_ID)];
  host.server.add({ id: view.documentId, module: "acme.scenes", type: "scene", name: "Dawn", content: scene?.content });
  host.server.add({ id: TABLE_ID, module: "core.translation", type: "table", content: table?.content });
  host.server.edit(view.documentId, (content) => change(content as Scene), { username: "ben", displayName: "Ben" });
  answerWrites(host);
  return openScene({ host, reopen: view.documentId });
}

/**
 * Opens a scene with the lines `a`, `b` and `c`, of which `a` has the text "Hello" and is missing in German.
 *
 * @param options - the fake host's options, the id of a scene to open again, whether to wait until the texts are loaded,
 *   and what is done to the host before the view opens
 * @returns the rendered view
 */
export async function openScene({ reopen, host: given, loaded = true, prepare, ...options }: FakeHostOptions & { readonly reopen?: string; readonly host?: FakeHost; readonly loaded?: boolean; readonly prepare?: (host: FakeHost) => void } = {}): Promise<RenderViewResult<Scene>> {
  const host = given ?? createFakeHost({ ...options, modules: [definition] });
  const content: Scene = { title: "Dawn", lines: [{ id: "a" }, { id: "b" }, { id: "c" }] };
  if (reopen === undefined) {
    sceneId = host.server.add({ module: "acme.scenes", type: "scene", name: "Dawn", content }).summary.id;
    host.server.add({
      id: TABLE_ID,
      module: "core.translation",
      type: "table",
      content: { sourceLocale: "en", locales: ["en", "de", "ja"], entries: [row(sceneId, "a", "Hello", { ja: { text: "やあ" } })] },
    });
    answerWrites(host);
  }
  prepare?.(host);
  const view = await renderView<Scene>(SceneView, { documentType: SCENE, content, module: scenes, host, reopen: reopen ?? sceneId });
  await view.findByLabelText("title", {}, { timeout: patience(30_000) });
  if (!loaded) {
    return view;
  }
  await waitFor(async () => {
    await host.clock.advance(0);
    const lines = (host.server.get(view.documentId)?.content as Scene).lines.length;
    if (view.queryAllByRole("textbox").length < lines || view.queryAllByText("Loading the text").length > 0) {
      throw new Error("the texts are not there yet");
    }
  }, { timeout: patience(30_000) });
  return view;
}

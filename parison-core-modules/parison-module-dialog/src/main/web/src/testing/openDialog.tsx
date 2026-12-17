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
 * Opens a conversation the way the shell does, for the tests of the editor.
 *
 * @packageDocumentation
 */

import { defineModule, defineProvidedComponent, defineService, provideComponent } from "@parison/module-sdk";
import type { Loadable, ModuleUiDefinition } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost, RenderViewResult } from "@parison/module-sdk/testing";
import type { CharacterInfo } from "@parison-api/core.npc";
import { act } from "@testing-library/react";

import type { NodeKindJson } from "../api.ts";
import definition from "../index.ts";
import type { DialogContent, NodeJson } from "../script/document.ts";

/** The document of the one character everybody knows. */
export const MIRA = "01890000-0000-7000-8000-000000000001";

/** The project's characters, as their service tells them. */
export class Characters {
  /** Who is told of a change. */
  private readonly listeners = new Set<() => void>();

  /** What the service answers. */
  private now: Loadable<readonly CharacterInfo[]>;

  /**
   * Starts with an answer.
   *
   * @param now - what the service answers
   */
  constructor(now: Loadable<readonly CharacterInfo[]>) {
    this.now = now;
  }

  /**
   * Changes the answer.
   *
   * @param now - what the service answers from now on
   */
  set(now: Loadable<readonly CharacterInfo[]>): void {
    this.now = now;
    for (const listener of this.listeners) listener();
  }

  /**
   * Returns the module that provides them.
   *
   * @returns the Characters module
   */
  module(): ModuleUiDefinition {
    const service = {
      list: () => this.now,
      get: (id: string) => {
        if (this.now.state !== "ready") return this.now;
        const value = this.now.value.find((each) => each.id === id);
        return value === undefined ? { state: "missing" } : { state: "ready", value };
      },
      subscribe: (listener: () => void) => {
        this.listeners.add(listener);
        return () => this.listeners.delete(listener);
      },
    };
    return defineModule({ id: "core.npc", views: [], services: [defineService("core.npc/characters@1", { version: "1.0", create: () => service as never })] });
  }
}

/**
 * Makes a character.
 *
 * @param id - the id of the document
 * @param name - the name
 * @returns the character
 */
export function character(id: string, name: string): CharacterInfo {
  return { id, name, nameText: null, face: null, expressions: [], outfits: [] };
}

/** The World module with a field that stores one known condition. */
export const WORLD = defineModule({
  id: "core.world",
  views: [],
  slots: [defineProvidedComponent("core.world/condition-field@1"), defineProvidedComponent("core.world/effect-field@1")],
  contributions: [
    provideComponent("core.world/condition-field@1", async () => ({ onChange }) => (
      <button type="button" onClick={() => onChange({ all: [{ flag: "met" }] } as never)}>
        They met
      </button>
    )),
    provideComponent("core.world/effect-field@1", async () => ({ onChange }) => (
      <button type="button" onClick={() => onChange([{ set: "met" }] as never)}>
        Remember it
      </button>
    )),
  ],
});

/** How a conversation is opened. */
export interface OpenOptions {
  /** The characters; `null` turns their module off. */
  readonly characters?: Characters | null;
  /** What the person answers when they are asked. */
  readonly confirm?: boolean;
  /** The role of the person. */
  readonly role?: "VIEWER";
  /** The earlier view: the conversation is opened as that person finds it after a reload. */
  readonly again?: RenderViewResult<DialogContent>;
  /** The earlier view of another tab that still has the conversation open. */
  readonly beside?: RenderViewResult<DialogContent>;
  /** Draws nothing yet, but prepares the host. */
  readonly prepare?: (host: FakeHost) => void;
  /** Further modules the project has, such as a stand-in for Translation. */
  readonly modules?: readonly ModuleUiDefinition[];
  /** Further kinds of parts that modules add, beside the shop's opening. */
  readonly kinds?: readonly NodeKindJson[];
}

/** An open conversation, with shorthands for what stands in it. */
export interface OpenDialog {
  /** The rendered view. */
  readonly view: RenderViewResult<DialogContent>;
  /** Returns the conversation. */
  readonly dialog: () => DialogContent;
  /** Returns the ids of its parts, as they are stored. */
  readonly ids: () => readonly string[];
  /** Returns the row of a key. */
  readonly row: (key: string) => HTMLElement;
  /** Returns the keys of the rows, from the top. */
  readonly keys: () => readonly string[];
  /** Returns the key of the row the keyboard is on, or `null`. */
  readonly at: () => string | null;
  /** Puts the keyboard on a row. */
  readonly focus: (key: string) => void;
  /** Changes the parts as a colleague does who saves. */
  readonly colleague: (change: (nodes: readonly NodeJson[]) => readonly NodeJson[]) => Promise<void>;
}

/**
 * Opens a conversation.
 *
 * @param content - the conversation; what is left out is empty
 * @param options - the characters, the answers and the role
 * @returns the open conversation
 */
export async function openDialog(content: Partial<DialogContent> = {}, options: OpenOptions = {}): Promise<OpenDialog> {
  const entry = definition.views.find((each) => each.id === "dialog");
  if (entry === undefined) throw new Error("no dialog view");
  const { characters = new Characters({ state: "ready", value: [character(MIRA, "Mira")] }) } = options;
  const modules = [definition, WORLD, ...(characters === null ? [] : [characters.module()]), ...(options.modules ?? [])];
  const { again, beside } = options;
  const host = createFakeHost({
      modules,
      ...(beside === undefined ? {} : { peer: beside.host }),
      confirm: options.confirm ?? true,
      extensions: {
        "core.dialog/nodes@1": [
          { contributor: "acme.shop", data: { type: "acme.shop:open", title: { en: "Opens the shop" }, container: true, outcomes: [{ id: "bought", title: { en: "Something was bought" } }] } },
          ...(options.kinds ?? []).map((data) => ({ contributor: "acme.shop", data })),
        ],
      },
    });
  if (again !== undefined) {
    host.server.add({ id: again.documentId, module: "core.dialog", type: "dialog", name: "Document", content: again.host.server.get(again.documentId)?.content });
    host.setPreferences("document", "core.dialog", again.host.preferences("document", "core.dialog", again.documentId), again.documentId);
  }
  options.prepare?.(host);
  const reopen = (again ?? beside)?.documentId;
  const view = (await renderView(entry, {
    content: { key: "k", cast: [], nodes: [], ...content },
    module: definition,
    host,
    ...(options.role === undefined ? {} : { role: options.role }),
    ...(reopen === undefined ? {} : { reopen }),
  })) as RenderViewResult<DialogContent>;
  const row = (key: string): HTMLElement => {
    const found = view.container.querySelector<HTMLElement>(`[data-row="${key}"]`);
    if (found === null) throw new Error(`no row ${key}`);
    return found;
  };
  return {
    view,
    row,
    dialog: () => view.content(),
    ids: () => view.content().nodes.map((node) => node.id),
    keys: () => [...view.container.querySelectorAll<HTMLElement>("[data-row]")].map((each) => each.dataset.row ?? ""),
    at: () => (document.activeElement instanceof HTMLElement ? (document.activeElement.dataset.row ?? null) : null),
    focus: (key) => act(() => row(key).focus()),
    colleague: async (change) => {
      await act(async () => {
        view.host.server.edit(view.documentId, (now) => ({ ...(now as DialogContent), nodes: change((now as DialogContent).nodes) }));
      });
      await view.document.refresh();
    },
  };
}

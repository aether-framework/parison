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
 * A server for the words of a scene in tests: the translation table they are stored in, the action that writes them,
 * and a network that can fail in every way.
 *
 * @packageDocumentation
 */

import type { ModuleUiDefinition } from "@parison/module-sdk";
import type { FakeHost } from "@parison/module-sdk/testing";

/** The words the tests type: whose they are, and a number nobody used before. */
const WORD = /(?:mine|theirs)-\d+/g;

/** The id of the translation table of the project. */
export const TABLE = "019a0000-0000-7000-8000-0000000000e1";

/** The id of the scene the tests open. */
export const SCENE_ID = "scene-1";

/** Where the module that translates is, given as a variable so that its sources are not type-checked as this module's. */
const TRANSLATION: string = "@parison/translation-web/src/index.ts";

/**
 * Loads the real module that translates, which keeps and asks about the words.
 *
 * @returns its definition
 */
export async function loadTranslation(): Promise<ModuleUiDefinition> {
  const loaded = (await import(/* @vite-ignore */ TRANSLATION)) as { readonly default: ModuleUiDefinition };
  return loaded.default;
}

/**
 * Makes the module that translates load its texts' part only when let through, as a slow or failing bundle does.
 *
 * @param translation - the module as it is shipped
 * @param gate - settles when the part may load; a gate that never settles keeps it loading, one that rejects fails it
 * @returns the module with the held part
 */
export function heldTranslation(translation: ModuleUiDefinition, gate: Promise<void>): ModuleUiDefinition {
  const contributions = (translation.contributions ?? []).map((each) => {
    if (each.slot !== "core.translation/owned-texts@1") return each;
    const { load } = each.value as { readonly load: () => Promise<unknown> };
    return { ...each, value: { load: async () => gate.then(load) } };
  });
  return { ...translation, contributions } as ModuleUiDefinition;
}

/**
 * Finds the typed words in a text.
 *
 * @param text - the text
 * @returns the words, in order
 */
export function wordsIn(text: string): readonly string[] {
  return text.match(WORD) ?? [];
}

/** A refusal of the server, as it answers it. */
class Refused extends Error {
  /** What the server answers. */
  readonly status: number;

  /**
   * Makes the refusal.
   *
   * @param status - what the server answers
   * @param message - why
   */
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

/** A text as the action is asked to write it. */
interface Asked {
  /** The name of the text in the scene. */
  readonly name: string;
  /** The words. */
  readonly text: string;
  /** The words the person saw before they typed. */
  readonly shown: string;
}

/** The server: the stored words, and what the network does. */
export class Words {
  /** The stored words by the name of their text. */
  readonly rows = new Map<string, string>();

  /** Every word that was ever stored in a text, by its name. */
  readonly ever = new Map<string, Set<string>>();

  /** The network: up, down, losing the answers, or refusing every text. */
  net: "up" | "down" | "deaf" | "refuse" = "up";

  /** Whether requests wait until they are let through. */
  slow = false;

  /** Lets the waiting requests through, one each. */
  readonly held: (() => void)[] = [];

  /** Words that were replaced by others since this was last emptied. */
  readonly replaced: string[] = [];

  /** The page the words go to, or `null`. */
  private host: FakeHost | null = null;

  /** The ids of the rows by the name of their text. */
  private readonly ids = new Map<string, string>();

  /**
   * Gives the table to a page that opens the scene; the pages before it hear nothing any more.
   *
   * @param host - the host of the page
   */
  attach(host: FakeHost): void {
    this.host = host;
    host.server.add({ id: TABLE, module: "core.translation", type: "table", content: this.table() });
  }

  /**
   * Waits for the network.
   *
   * @throws Error when it is down
   */
  async pass(): Promise<void> {
    if (this.slow) await new Promise<void>((resolve) => this.held.push(resolve));
    else await Promise.resolve();
    if (this.net === "down") throw new Error("no connection");
  }

  /**
   * Stores words, as the action or a colleague does.
   *
   * @param name - the name of the text
   * @param text - the words
   * @param colleague - whether a colleague writes them, and not the person
   */
  put(name: string, text: string, colleague = false): void {
    const before = this.rows.get(name) ?? "";
    if (before !== text) for (const word of wordsIn(before)) if (!wordsIn(text).includes(word)) this.replaced.push(word);
    this.rows.set(name, text);
    const all = this.ever.get(name) ?? new Set();
    this.ever.set(name, all);
    for (const word of wordsIn(text)) all.add(word);
    const by = colleague ? undefined : { username: "person", displayName: "Person" };
    this.host?.server.edit(TABLE, () => this.table(), by);
  }

  /**
   * Answers the action that writes the texts of a scene.
   *
   * @param input - what the action is asked
   * @returns the stored texts
   * @throws Error when the network fails or the server refuses
   */
  async write(input: unknown): Promise<unknown> {
    const { texts } = input as { readonly texts: readonly Asked[] };
    await this.pass();
    if (this.net === "refuse") throw new Refused(422, "This text is not allowed here.");
    for (const { name, text, shown } of texts) {
      const now = this.rows.get(name) ?? "";
      if (now !== shown && now !== text) throw new Refused(409, "Somebody changed this text.");
    }
    for (const { name, text } of texts) this.put(name, text);
    if (this.net === "deaf") throw new Error("the answer got lost");
    return { texts: texts.map(({ name, text }) => ({ name, text, string: { table: { document: TABLE }, entry: this.idOf(name) } })) };
  }

  /**
   * Returns the id of the row of a text.
   *
   * @param name - the name of the text
   * @returns the id, the same for the same name
   */
  private idOf(name: string): string {
    let id = this.ids.get(name);
    if (id === undefined) {
      id = `019a0000-0000-7000-8000-${String(this.ids.size + 1).padStart(12, "0")}`;
      this.ids.set(name, id);
    }
    return id;
  }

  /**
   * Returns the table as the server stores it.
   *
   * @returns its content
   */
  private table(): unknown {
    const entries = [...this.rows].map(([name, text]) => ({
      id: this.idOf(name),
      key: `cutscene.${name}`,
      texts: { en: { text } },
      owner: { document: SCENE_ID, slot: name, module: "core.cutscene" },
    }));
    return { sourceLocale: "en", locales: ["en", "de"], entries };
  }
}

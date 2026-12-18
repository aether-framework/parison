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
 * Tests that no typed word is lost, doubled or put into another line while a person and a colleague work in one scene,
 * whatever the network does, with everything a person can do by the fields, the keys and the buttons.
 *
 * @packageDocumentation
 */

import type { ModuleUiDefinition } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent } from "@testing-library/react";
import { afterEach, beforeAll, beforeEach, expect, test, vi } from "vitest";

import type { SceneStepJson } from "../api.ts";
import { answersOf, CHOICE } from "../edit/answers.ts";
import { choicesOf } from "../edit/randomEdit.ts";
import definition from "../index.ts";
import { LINE } from "../list/Composer.tsx";
import type { SceneContent } from "../scene/document.ts";
import { answerTextOf, textOf } from "../texts/sceneTexts.ts";
import { heldTranslation, loadTranslation, SCENE_ID, Words, wordsIn } from "./wordsServer.ts";

/** How long the editor waits after a change in Translation before it reads again, in milliseconds. */
const NOTICE = 200;

/** How many seeds run, and from which on; both can be given by hand. */
const SEEDS = { first: Number(process.env.PARISON_WORDS_FIRST ?? 1), count: Number(process.env.PARISON_WORDS_SEEDS ?? 100) };

/** How many things happen in one run. */
const STEPS = 30;

/** What the buttons that decide about words are called. */
const DECISIONS = /^(Keep mine|Take the other one|Bring it back|Bring the line back|Let it go|Try again)$/;

/** The server of the run. */
let words = new Words();

/** The module that translates, as it is shipped. */
let translation: ModuleUiDefinition;

/** What the clipboard holds. */
let clipboard = "";

beforeAll(async () => {
  translation = await loadTranslation();
});
beforeEach(() => {
  vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "Date", "requestAnimationFrame", "cancelAnimationFrame"] });
  Object.defineProperty(navigator, "clipboard", {
    configurable: true,
    value: {
      writeText: async (text: string) => {
        clipboard = text;
        return Promise.resolve();
      },
      readText: async () => Promise.resolve(clipboard),
    },
  });
});
afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

/**
 * A line of the scene at the start.
 *
 * @param id - its id
 * @param place - the answer it stands under; absent for the scene itself
 * @returns the line
 */
function line(id: string, place?: { readonly step: string; readonly outcome: string }): SceneStepJson {
  return { id, ...(place === undefined ? {} : { in: place }), step: { $payload: LINE, version: 1, data: {} } };
}

/** Two lines around a choice with two answers, one of which holds a line. */
const START = {
  key: "k",
  cast: [],
  steps: [line("a"), { id: "q", step: { $payload: CHOICE, version: 1, data: { answers: [{ id: "yes" }, { id: "no" }] } } }, line("b", { step: "q", outcome: "yes" }), line("z")],
} as unknown as SceneContent;

/** One run: a person in front of the editor, a colleague and a server. */
class Run {
  /** The rendered editor. */
  private view!: Awaited<ReturnType<typeof renderView>>;

  /** When the colleague wrote the first words of a text. */
  private readonly fresh = new Map<string, number>();

  /** How many pages were opened. */
  private pages = 0;
  /** Lets Translation's part of the open page load when it is held back, `null` when it is not. */
  private release: (() => void) | null = null;

  /** The last number given to a word. */
  private last = 0;

  /** The words the person typed, with the name they were typed in; `null` for a line that had no name yet. */
  readonly typed = new Map<string, string | null>();

  /** Words the person let go themselves, or that lived only in the history of a page that is gone. */
  readonly letGo = new Set<string>();

  /** The names of answers the person deleted themselves. */
  private readonly dropped = new Set<string>();

  /** Words that were copied, so that they may stand more than once. */
  readonly copied = new Set<string>();

  /** Every word that stood in front of the person. */
  readonly seen = new Set<string>();

  /** What was done, for a failure. */
  readonly log: string[] = [];

  /** What the choices come from. It names the person too, as the words on a page are kept by person. */
  private readonly seed: number;

  /** The choices. */
  private readonly random: ReturnType<typeof choicesOf>;

  /**
   * Creates a run.
   *
   * @param seed - what its choices come from
   */
  constructor(seed: number) {
    this.seed = seed;
    this.random = choicesOf(seed);
  }

  /**
   * The scene as the person sees it.
   *
   * @returns the scene
   */
  get scene(): SceneContent {
    return this.view.content() as SceneContent;
  }

  /**
   * Opens the editor, at first or after a reload.
   *
   * @param content - the scene
   */
  async open(content: SceneContent): Promise<void> {
    const entry = definition.views.find((each) => each.id === "scene");
    if (entry === undefined) throw new Error("no scene view");
    const username = `person${String(this.seed)}`;
    this.pages += 1;
    // A new page knows nothing of the one before it but what the browser kept. Only the page that was left hands its
    // storage on: the ones before it still run here, and no browser lets a closed page write.
    const storage = new Map<string, string>();
    const left = this.pages > 1 ? this.view.host.storage : null;
    for (let index = 0; index < (left?.length ?? 0); index += 1) {
      const key = left?.key(index) ?? "";
      storage.set(key, left?.getItem(key) ?? "");
    }
    // Now and then Translation's part of the page loads late, as a slow bundle does; the words typed meanwhile wait.
    let release = (): void => undefined;
    const late = this.random.chance(0.25);
    const gate = new Promise<void>((done) => (release = done));
    this.release = late ? release : null;
    if (late) this.log.push("translation loads late");
    const host = createFakeHost({ modules: [definition, late ? heldTranslation(translation, gate) : translation], confirm: true, user: { username }, now: Date.now() });
    for (const [key, kept] of storage) host.storage?.setItem(key, kept);
    const page = this.pages;
    // The server of this run: pages of the runs before still wait here and must not write into the next one.
    const server = words;
    host.setAction("core.cutscene.write_texts", async (input) => (page === this.pages && server === words ? server.write(input) : new Promise(() => undefined)));
    host.server.add({ id: SCENE_ID, module: "core.cutscene", type: "scene", content });
    words.attach(host);
    this.view = await renderView(entry, { content, reopen: SCENE_ID, module: definition, host });
    await this.tick();
  }

  /**
   * Lets time pass.
   *
   * @param millis - how long
   */
  async tick(millis = 0): Promise<void> {
    await act(async () => {
      await this.view.host.clock.advance(millis);
      await vi.advanceTimersByTimeAsync(millis);
      for (let turn = 0; turn < 30; turn += 1) await Promise.resolve();
    });
    this.look();
  }

  /**
   * Remembers what stands in front of the person.
   *
   * @returns the words that stand there
   */
  look(): readonly string[] {
    const { container } = this.view;
    const parts: string[] = [...container.querySelectorAll("textarea")].map((each) => each.value);
    const walker = document.createTreeWalker(container, NodeFilter.SHOW_TEXT);
    while (walker.nextNode() !== null) parts.push(walker.currentNode.nodeValue ?? "");
    const shown = wordsIn(parts.join(" "));
    for (const word of shown) this.seen.add(word);
    return shown;
  }

  /**
   * Returns a word nobody used yet.
   *
   * @param who - who writes it
   * @returns the word
   */
  word(who: "mine" | "theirs"): string {
    this.last += 1;
    return `${who}-${String(this.last)}`;
  }

  /**
   * Finds things in the editor.
   *
   * @param selector - which
   * @returns them
   */
  private all<E extends HTMLElement = HTMLElement>(selector: string): readonly E[] {
    return [...this.view.container.querySelectorAll<E>(selector)];
  }

  /**
   * Finds buttons that decide about words.
   *
   * @returns them
   */
  private decisions(): readonly HTMLButtonElement[] {
    return this.all<HTMLButtonElement>("button").filter((each) => DECISIONS.test(each.textContent.trim()));
  }

  /**
   * Presses a key.
   *
   * @param at - where
   * @param key - the key
   * @param more - the keys held with it
   */
  private press(at: HTMLElement, key: string, more: Readonly<Record<string, boolean>> = {}): void {
    if (document.activeElement !== at) act(() => at.focus());
    fireEvent.keyDown(at, { key, ...more });
  }

  /**
   * The names of all texts of the scene.
   *
   * @returns the names
   */
  names(): readonly string[] {
    return this.scene.steps.flatMap((step) => [...(step.step?.$payload === LINE ? [textOf(step.id)] : []), ...answersOf(step).map((answer) => answerTextOf(step.id, answer.id))]);
  }

  /** Notes what only an undo brings back from now on: it goes with the page. */
  private shelve(): void {
    const stored = new Set([...words.rows.values()].flatMap(wordsIn));
    const shown = new Set(this.look());
    for (const word of this.typed.keys()) if (!stored.has(word) && !shown.has(word)) this.shelved.add(word);
  }

  /** Words that only the history may hold. */
  private readonly shelved = new Set<string>();

  /** Words of the colleague the person was asked about and typed on without an answer. */
  private readonly undecided = new Set<string>();

  /** Words the person gave up for somebody else's: an undo brings them back only as long as their place is there. */
  private readonly givenUp = new Set<string>();

  /** The texts the person began from nothing, so that an undo leads back to nothing. */
  private readonly begun = new Set<string>();

  /** Steps whose second copy waits until their words are read, and then has what was written in them up to that moment. */
  private readonly awaited = new Set<string>();

  /**
   * Tells whether a second copy of a step is still to come.
   *
   * @param id - the step
   * @returns whether it, or one it lies in, waits to be copied
   */
  private waits(id: string): boolean {
    if (this.awaited.has(id)) return true;
    const holder = this.scene.steps.find((each) => each.id === id)?.in?.step;
    return holder !== undefined && this.waits(holder);
  }

  /**
   * Returns the typed words the page has not stored yet, also those in a folded part, as the browser keeps them.
   *
   * @returns the words by the name of their text
   */
  private unsaved(): ReadonlyMap<string, string> {
    const texts = new Map<string, string>();
    const { storage } = this.view.host;
    for (let index = 0; index < (storage?.length ?? 0); index += 1) {
      const key = storage?.key(index) ?? "";
      if (!key.includes("parison.translation.typed/")) continue;
      const { text } = JSON.parse(storage?.getItem(key) ?? "{}") as { readonly text?: string };
      texts.set(key.slice(key.lastIndexOf("/") + 1), text ?? "");
    }
    return texts;
  }

  /** Types into the words of a line or an answer. */
  private async write(): Promise<void> {
    const rows = this.all("[data-words]");
    if (this.all("[data-writing] textarea").length === 0 && rows.length > 0) {
      fireEvent.click(this.random.pick(rows));
      await this.tick();
    }
    const [field] = this.all<HTMLTextAreaElement>("[data-writing] textarea");
    if (field === undefined) return;
    const key = field.closest("[data-row]")?.getAttribute("data-row") ?? "";
    const [step = "", answer] = key.split("/");
    const name = answer === undefined ? textOf(step) : answerTextOf(step, answer);
    if (field.value === "") this.begun.add(name);
    let slowly = false;
    for (let times = 1 + this.random.int(2); times > 0; times -= 1) {
      const word = this.word("mine");
      this.shelve();
      // Who writes over their own words has seen them.
      for (const each of wordsIn(field.value)) if (this.typed.has(each)) this.letGo.add(each);
      const asked = field.closest("[data-writing]");
      if ([...(asked?.querySelectorAll("button") ?? [])].some((each) => each.textContent.trim() === "Keep mine")) {
        for (const each of wordsIn(asked?.textContent ?? "")) if (each === words.rows.get(name)) this.undecided.add(each);
      }
      this.typed.set(word, name);
      if (this.waits(name.split(".")[1] ?? "")) this.copied.add(word);
      this.log.push(`type ${word} in ${name}`);
      act(() => field.focus());
      fireEvent.change(field, { target: { value: word } });
      this.look();
      if (times > 1) {
        // Every other time the first words are still on their way while the next ones are typed and handed over.
        slowly = this.last % 2 === 0 && !words.slow;
        if (slowly) words.slow = true;
        const pause = this.random.pick([0, 600]);
        await this.tick(slowly ? 600 : pause);
      }
    }
    if (this.random.chance(0.5)) this.press(field, this.random.pick(["Enter", "Escape"]));
    if (!slowly) return;
    await this.tick(600);
    words.slow = false;
    for (const go of words.held.splice(0)) go();
  }

  /** Writes a new line, at the end or in a way. */
  private async compose(): Promise<void> {
    const ends = this.all("[data-row]").filter((each) => /^(Write here|What happens here)/.test(each.textContent));
    if (ends.length > 0 && this.random.chance(0.6)) {
      fireEvent.click(this.random.pick(ends));
      await this.tick();
    }
    const inside = this.all<HTMLTextAreaElement>("[role=tree] textarea").filter((each) => each.closest("[data-writing]") === null && each.closest("[data-details]") === null);
    const [field] = inside.length > 0 ? inside : this.all<HTMLTextAreaElement>("[data-end] textarea");
    if (field === undefined) return;
    const before = wordsIn(field.value);
    const word = this.word("mine");
    for (const each of before) if (this.typed.has(each)) this.letGo.add(each);
    this.typed.set(word, null);
    this.log.push(`compose ${word}${inside.length > 0 ? " inside" : ""}`);
    act(() => field.focus());
    fireEvent.change(field, { target: { value: word } });
    this.look();
    if (this.random.chance(0.5)) this.press(field, "Enter");
    // Words without a name ask who says them; the person answers, or goes back to the words.
    const asked = this.all("[role=group]").find((each) => each.textContent.startsWith("Who says this?"));
    if (asked === undefined) return;
    const answers = [...asked.querySelectorAll<HTMLButtonElement>("button")];
    this.log.push(`asked who says ${word}`);
    if (this.random.chance(0.8)) fireEvent.click(this.random.pick(answers));
    else this.press(answers[0] ?? asked, "Escape");
    await this.tick();
  }

  /** Inserts a choice, an "if" or a memory above or below a step or at the end, while words may stand typed elsewhere. */
  private async insert(): Promise<void> {
    const rows = this.all("[data-step]");
    if (rows.length > 0 && this.random.chance(0.6)) {
      const row = this.random.pick(rows);
      act(() => row.focus());
      fireEvent.click(row);
      this.press(row, "Enter", this.random.chance(0.5) ? { ctrlKey: true } : { shiftKey: true });
      await this.tick();
    }
    // The field between the steps comes first; the one at the end offers more only while nothing is typed in it.
    const [trigger] = this.all<HTMLButtonElement>('button[aria-label="Add another step"]');
    if (trigger === undefined) return;
    const kind = this.random.pick(["Choice", "Only if …", "A memory"]);
    this.log.push(`insert ${kind}`);
    fireEvent.keyDown(trigger, { key: "Enter" });
    await this.tick();
    const item = [...document.querySelectorAll<HTMLElement>("[role=menuitem]")].find((each) => each.textContent.trim() === kind);
    if (item === undefined) return;
    const before = this.scene.steps.length;
    fireEvent.click(item);
    await this.tick();
    this.hold(this.scene.steps.length === before + 1, `the ${kind} was not inserted`);
  }

  /** Copies, cuts or doubles steps and pastes them. */
  private async copy(): Promise<void> {
    const rows = this.all("[data-step]");
    if (rows.length === 0) return;
    const row = this.random.pick(rows);
    act(() => row.focus());
    fireEvent.click(row);
    const how = this.random.pick(["double", "copy", "cut"] as const);
    const before = new Set(this.names());
    const { steps } = this.scene;
    const id = row.getAttribute("data-step") ?? "";
    const within = (step: SceneStepJson): boolean => step.id === id || (step.in !== undefined && steps.some((each) => each.id === step.in?.step && within(each)));
    const taken = steps.filter(within).flatMap((step) => [textOf(step.id), ...answersOf(step).map((answer) => answerTextOf(step.id, answer.id))]);
    const held = taken.flatMap((name) => [...wordsIn(words.rows.get(name) ?? ""), ...[...this.typed].filter((each) => each[1] === name).map(([word]) => word), ...(words.ever.get(name) ?? [])]);
    for (const word of [...held, ...this.look()]) this.copied.add(word);
    // A line the person saw without words is copied as they saw it, also when a colleague's words are on their way.
    const bare = new Set(
      this.all("[data-row]")
        .filter((each) => /Nobody wrote this line yet|What the player can answer/.test(each.textContent) || each.querySelector<HTMLTextAreaElement>("[data-writing] textarea")?.value === "")
        .map((each) => (each.getAttribute("data-row") ?? "").split("/"))
        .map(([step = "", answer]) => (answer === undefined ? textOf(step) : answerTextOf(step, answer))),
    );
    // Nor can a folded answer be copied with words that were written so recently that this page has not been told of them.
    for (const [name, at] of this.fresh) if (Date.now() - at < NOTICE) bare.add(name);
    // Where the person took their own words back to the nothing they began with, a folded answer is copied without any.
    for (const [name, text] of this.unsaved()) if (text === "" && this.begun.has(name)) bare.add(name);
    const full = taken.filter((name) => (words.rows.get(name) ?? "") !== "" && !bare.has(name)).length;
    this.log.push(`${how} ${id} (${String(full)} with words)`);
    clipboard = "";
    if (how === "double") this.press(row, "d", { ctrlKey: true });
    else {
      const data = { data: "", setData: (_: string, text: string) => void (data.data = text), getData: () => data.data };
      fireEvent(row, Object.assign(new Event(how, { bubbles: true, cancelable: true }), { clipboardData: data }));
      await this.tick();
      const text = data.data === "" ? clipboard : data.data;
      const target = this.all("[data-step]").at(-1);
      if (text === "" || target === undefined) return;
      act(() => target.focus());
      fireEvent.click(target);
      fireEvent(target, Object.assign(new Event("paste", { bubbles: true, cancelable: true }), { clipboardData: { getData: () => text } }));
    }
    const fresh = this.names().filter((name) => !before.has(name));
    if (fresh.length > 0) this.copies.push({ names: fresh, full });
    else if (how === "double") this.awaited.add(id);
  }

  /** The texts that came from copying, with how many of them must have words. */
  private readonly copies: { readonly names: readonly string[]; readonly full: number }[] = [];

  /** Deletes, moves or folds a step, or removes an answer. */
  private arrange(): void {
    const rows = this.all("[data-step]");
    if (rows.length === 0) return;
    const row = this.random.pick(rows);
    act(() => row.focus());
    fireEvent.click(row);
    const key = this.random.pick(["Delete", "ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight", "answer"]);
    this.log.push(`${key} ${row.getAttribute("data-step") ?? ""}`);
    if (key === "answer") {
      const answers = this.all<HTMLButtonElement>('button[aria-label="Delete an answer"]');
      const before = this.names();
      if (answers.length > 0) fireEvent.click(this.random.pick(answers));
      for (const name of before) if (name.includes(".answer.") && !this.names().includes(name)) this.dropped.add(name);
    } else this.press(row, key, key === "ArrowUp" || key === "ArrowDown" ? { altKey: true } : {});
    this.shelve();
  }

  /** Lets the colleague do something. */
  private async colleague(): Promise<void> {
    const stored = this.view.host.server.get(SCENE_ID)?.content as SceneContent;
    const { steps } = stored;
    const kind = this.random.int(5);
    if (kind < 2 || steps.length === 0) {
      const names = this.names();
      if (names.length === 0) return;
      const name = this.random.pick(names);
      const word = this.word("theirs");
      this.log.push(`colleague writes ${word} in ${name}`);
      // They see what stands there, so their words may take its place.
      for (const each of wordsIn(words.rows.get(name) ?? "")) {
        this.seen.add(each);
        this.undecided.delete(each);
      }
      if ((words.rows.get(name) ?? "") === "") this.fresh.set(name, Date.now());
      act(() => words.put(name, word, true));
      return;
    }
    const step = this.random.pick(steps);
    const answers = answersOf(step);
    const without = kind === 2 && answers.length > 0 ? this.random.pick(answers).id : null;
    this.log.push(`colleague deletes ${step.id}${without === null ? "" : `/${without}`}`);
    act(() => {
      this.view.host.server.edit(SCENE_ID, (content) => {
        const scene = content as SceneContent;
        if (without !== null) {
          return { ...scene, steps: scene.steps.map((each) => (each.id === step.id ? { ...each, step: { ...each.step, data: { answers: answers.filter((answer) => answer.id !== without) } } } : each)) };
        }
        return { ...scene, steps: scene.steps.filter((each) => each.id !== step.id && each.in?.step !== step.id) };
      });
    });
    if (without === null) {
      // The answer the person deleted has no question to come back to: undo brings back its lines, and not the answer.
      const gone = steps.filter((each) => each.id === step.id || each.in?.step === step.id).map((each) => `step.${each.id}.answer.`);
      for (const [word, name] of this.typed) if (name !== null && this.dropped.has(name) && gone.some((start) => name.startsWith(start))) this.letGo.add(word);
    }
    const left = new Set(this.names());
    const open = this.all<HTMLTextAreaElement>("[data-writing] textarea").flatMap((field) => (field === document.activeElement ? wordsIn(field.value) : []));
    await this.view.document.refresh();
    await this.tick();
    const now = this.look();
    const names = this.names();
    for (const word of this.givenUp) {
      const name = this.typed.get(word) ?? "";
      if (left.has(name) && !names.includes(name) && !now.includes(word)) this.letGo.add(word);
    }
    // Stored in a line nobody sees any more is as good as lost for who is writing it.
    for (const word of open) this.hold(now.includes(word), `${word} went away with the line somebody deleted under the writing`);
  }

  /** Lets the network do something. */
  private network(): void {
    const next = this.random.int(6);
    this.log.push(`network ${String(next)}`);
    if (next < 2) words.net = "up";
    else if (next === 2) words.net = "down";
    else if (next === 3) words.net = "deaf";
    else if (next === 4) words.net = "refuse";
    else words.slow = !words.slow;
    if (!words.slow) for (const go of words.held.splice(0)) go();
    else if (words.held.length > 0) words.held.splice(this.random.int(words.held.length), 1)[0]?.();
  }

  /** Answers a question about words, or leaves it. */
  private async decide(): Promise<void> {
    const buttons = this.decisions();
    if (buttons.length === 0) return;
    const button = this.random.pick(buttons);
    const what = button.textContent.trim();
    this.log.push(what);
    const before = this.look();
    this.undecided.clear();
    fireEvent.click(button);
    await this.tick();
    if (what === "Take the other one") for (const word of before) if (this.typed.has(word) && !this.look().includes(word)) this.givenUp.add(word);
    if (what === "Let it go") for (const word of before) if (!this.look().includes(word)) this.letGo.add(word);
    this.shelve();
  }

  /** Takes back or does again. */
  private async turnBack(): Promise<void> {
    const back = this.random.chance(0.6);
    this.log.push(back ? "undo" : "redo");
    // The key reaches the history with the keyboard outside of a field, so what was typed there is handed over first.
    act(() => (document.activeElement as HTMLElement | null)?.blur());
    const before = this.look();
    const held = this.unsaved();
    this.undecided.clear();
    await this.history(back ? "undo" : "redo");
    const now = this.look();
    for (const word of before) if (!now.includes(word)) this.letGo.add(word);
    // The same step may take words back in a folded part. It is about one text, so more than one is no step of the person.
    const kept = this.unsaved();
    const names = this.names();
    const hidden = [...held].filter(([name, text]) => names.includes(name) && (kept.get(name) ?? text) !== text);
    if (hidden.length === 1) for (const word of hidden.flatMap(([, text]) => wordsIn(text))) if (!now.includes(word)) this.letGo.add(word);
    this.shelve();
  }

  /**
   * Takes a step back or forward in the history, while time goes on: a step may wait for the server, as the words it
   * brings back are sent.
   *
   * @param way - back or forward
   */
  private async history(way: "undo" | "redo"): Promise<void> {
    let done = false;
    act(() => void Promise.resolve(this.view.document.handle.history[way]()).finally(() => (done = true)));
    for (let turn = 0; turn < 40 && !done; turn += 1) await this.tick(250);
    this.hold(done, `the ${way} never ended`);
  }

  /** Closes the page and opens it again. */
  private async reload(): Promise<void> {
    this.log.push("reload");
    this.awaited.clear();
    for (const field of this.all<HTMLTextAreaElement>("textarea")) {
      if (field.closest("[data-writing]") === null) for (const word of wordsIn(field.value)) this.letGo.add(word);
    }
    this.shelve();
    for (const word of this.shelved) this.letGo.add(word);
    globalThis.dispatchEvent(new Event("pagehide"));
    await this.view.document.handle.flush();
    const content = this.view.host.server.get(SCENE_ID)?.content as SceneContent;
    this.view.unmount();
    this.view.host.person.close();
    await this.open(content);
  }

  /** Does one thing. */
  async step(): Promise<void> {
    if (this.release !== null && this.random.chance(0.3)) {
      this.log.push("translation loaded");
      this.release();
      this.release = null;
    }
    const what = this.random.int(21);
    if (what < 5) await this.write();
    else if (what < 8) await this.compose();
    else if (what < 10) await this.copy();
    else if (what < 12) this.arrange();
    else if (what < 15) await this.colleague();
    else if (what < 16) this.network();
    else if (what < 18) await this.turnBack();
    else if (what < 19) await this.decide();
    else if (what < 20) await this.insert();
    else await (this.random.chance(0.4) ? this.reload() : this.tick(2_500));
    await this.tick(this.random.pick([0, 0, 250, 700]));
    this.check();
  }

  /** Checks what must hold at any time. */
  private check(): void {
    for (const word of words.replaced.splice(0)) {
      this.hold(this.seen.has(word), `${word} was replaced by somebody who never saw it`);
      this.hold(!this.undecided.has(word), `${word} was replaced by typing on, before the person answered`);
    }
    // A new line is known by its step as soon as it stands there.
    for (const row of this.all("[data-step]")) {
      const id = row.getAttribute("data-step") ?? "";
      for (const word of wordsIn(row.textContent)) if (this.typed.get(word) === null && !this.waits(id)) this.typed.set(word, textOf(id));
    }
    // A new line in a block whose second copy was still to come is copied with it.
    for (const [name, text] of words.rows) for (const word of wordsIn(text)) if (this.typed.get(word) === null && this.waits(name.split(".")[1] ?? "")) this.copied.add(word);
    for (const row of this.all("[data-step]")) if (this.waits(row.getAttribute("data-step") ?? "")) for (const word of wordsIn(row.textContent)) this.copied.add(word);
    // Once no request waits any more and Translation's part is loaded, the copies are there or were refused.
    if (words.held.length === 0 && this.release === null) this.awaited.clear();
    const holders = new Map<string, string>();
    const names = new Set(this.names());
    // An answer an undo brought back can lose its words again like any other.
    for (const name of names) this.dropped.delete(name);
    for (const [name, text] of words.rows) {
      for (const word of wordsIn(text)) {
        const first = this.typed.get(word);
        if (first === null) this.typed.set(word, name);
        if (this.copied.has(word)) continue;
        if (first !== null && first !== undefined) this.hold(first === name, `${word} was typed in ${first} and stands in ${name}`);
        if (!names.has(name)) continue;
        this.hold(!holders.has(word), `${word} stands in ${name} and in ${holders.get(word) ?? ""}`);
        holders.set(word, name);
      }
    }
    for (const field of this.all<HTMLTextAreaElement>("textarea")) {
      // A read-only one shows words that are not stored yet, and is no field for the next line.
      if (field.closest("[data-writing]") !== null || field.readOnly) continue;
      for (const word of wordsIn(field.value)) this.hold(!holders.has(word), `${word} is a line already and stands in the field for the next one`);
    }
  }

  /**
   * Fails the run unless something holds.
   *
   * @param good - whether it does
   * @param what - what does not
   */
  private hold(good: boolean, what: string): void {
    if (!good) throw new Error(`${what}\n${this.log.slice(-25).join("\n")}`);
  }

  /** Decides for their own steps where a colleague deleted what the person changed; undo waits until they do. */
  private async keepScene(): Promise<void> {
    for (let turn = 0; turn < 20; turn += 1) {
      const [conflict] = this.view.document.handle.conflicts;
      if (conflict === undefined) return;
      act(() => conflict.keepMine());
      await this.tick();
    }
  }

  /** Lets everything calm down and checks that nothing is missing. */
  async rest(): Promise<void> {
    this.release?.();
    this.release = null;
    words.net = "up";
    words.slow = false;
    for (const go of words.held.splice(0)) go();
    await this.tick(3_000);
    for (const button of this.all('button[aria-label="Show what happens in it"]')) fireEvent.click(button);
    await this.tick();
    for (const button of this.decisions()) if (button.textContent.trim() === "Try again") fireEvent.click(button);
    await this.tick(3_000);
    const stuck = this.decisions().filter((button) => button.textContent.trim() === "Try again").length;
    this.hold(stuck === 0, `${String(stuck)} texts stay unsaved although the network is back and they were tried again`);
    this.check();
    const kept = new Set([...this.look(), ...[...words.ever.values()].flatMap((all) => [...all])]);
    const missing = (): string[] => [...this.typed.keys()].filter((word) => !kept.has(word) && !this.letGo.has(word));
    act(() => (document.activeElement as HTMLElement | null)?.blur());
    for (const way of ["undo", "redo"] as const) {
      for (let turn = 0; turn < 80 && missing().length > 0; turn += 1) {
        await this.keepScene();
        const { history } = this.view.document.handle;
        if (!(way === "undo" ? history.canUndo : history.canRedo)) break;
        await this.history(way);
        for (const word of this.look()) kept.add(word);
      }
    }
    this.hold(missing().length === 0, `lost: ${missing().join(", ")}`);
    // A copy that came back with an undo may say that its words are not stored yet, and stores them when asked to.
    for (const button of this.decisions()) if (button.textContent.trim() === "Try again") fireEvent.click(button);
    await this.tick(3_000);
    for (const { names, full } of this.copies) {
      const there = names.filter((name) => (words.ever.get(name)?.size ?? 0) > 0).length;
      this.hold(there >= full || names.some((name) => !this.names().includes(name)), `${String(full)} texts were copied, and only ${String(there)} of ${names.join(", ")} have words`);
    }
  }
}

test("no typed word is lost, doubled or misplaced between two people and a bad network", async () => {
  const failures: string[] = [];
  for (let seed = SEEDS.first; seed < SEEDS.first + SEEDS.count; seed += 1) {
    localStorage.clear();
    words = new Words();
    for (const name of ["step.a.text", "step.b.text", "step.q.answer.yes"]) words.put(name, `theirs-${String(1_000 + name.length * 10 + name.charCodeAt(5))}`);
    const run = new Run(seed);
    try {
      await run.open(START);
      for (let step = 0; step < STEPS; step += 1) await run.step();
      await run.rest();
    } catch (failure) {
      failures.push(`seed ${String(seed)}: ${failure instanceof Error ? failure.message : String(failure)}`);
    }
    if (process.env.PARISON_WORDS_LOG !== undefined) (await import("node:fs")).appendFileSync(process.env.PARISON_WORDS_LOG, "\n" + run.log.join("\n") + "\n" + [...words.ever].map(([name, all]) => `${name}: ${[...all].join(" ")}`).join("\n"));
    cleanup();
  }
  const firstLines = failures.map((failure) => failure.split("\n", 1)[0]);
  expect(firstLines, failures[0]).toEqual([]);
}, patience(2_400_000));

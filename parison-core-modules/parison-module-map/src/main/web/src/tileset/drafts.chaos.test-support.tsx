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
 * The seeded scenarios, steps and runner of the tileset editor's draft tests, shared by the files that run them.
 *
 * @remarks
 * Seeded tests of the tileset editor's number fields where what a person types meets what the document does meanwhile:
 * another person's save of the same value, of another one, the removal of the element, a conflict that opens or is
 * decided elsewhere, and the keys, in random order.
 *
 * @remarks
 * Each scenario follows one field of one element (a collision shape, a frame of an animation, a tile's probability, a
 * property of a tile)
 * and checks after every step:
 *
 * - **typed text is never lost**: what the person typed is still in the element's field, or is the element's value in
 *   their version, or is their side of an open conflict, or ended with a notice that quotes it (a toast, or a line of
 *   the panel's list of texts that were not stored);
 * - **a field shows its own element**: never a value typed for, or stored in, another element;
 * - **a value lands where it was typed**: no element ever holds a value that was typed or saved for another one;
 * - **only a decision ends a conflict**: typing, the arrow keys, leaving the field and choosing another tile never do;
 * - **Enter and Escape do what the note says**: Enter stores the typed value or keeps the person's side, Escape puts
 *   the stored value back or takes the other side;
 * - **a removed element stays removed** unless the person decided to keep theirs;
 * - **a conflict locks its own element only**: a value typed and confirmed in the field of another element is stored,
 *   or kept out with a word, and where no conflict is about that element it is stored.
 *
 * An edit the editor refuses with a notice is allowed everywhere; an edit dropped without one is not. A failure prints
 * the seed, the step and the shortest sequence found that still fails.
 *
 * @packageDocumentation
 */

import type { DocumentConflict } from "@parison/module-sdk";
import { createFakeHost, DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, within } from "@testing-library/react";
import { expect } from "vitest";

import { report, seeded, sequenceOf, shrink } from "../chaos.test-support.ts";
import type { Failure } from "../chaos.test-support.ts";
import { TILESET } from "../documents.ts";
import { tidy } from "../edit/objects/shapes.ts";
import definition from "../index.ts";
import { NOTE_READ_MS } from "../view/inspector/fieldConflicts.ts";
import { SHEET } from "../view/fixture.test-support.ts";
import { setAnimation, setCollision, setProbability, setTileProperties, storedTile } from "./edits.ts";
import type { Raw } from "./edits.ts";
import { TilesetView } from "./TilesetView.tsx";

/** A tileset document: a sheet of 16 tiles, one with a class. */
export const CONTENT = {
  name: "Meadow",
  tileWidth: 16,
  tileHeight: 16,
  tileCount: 16,
  columns: 4,
  className: "",
  image: { source: "meadow.png", file: { asset: SHEET }, width: 64, height: 64, variants: [] },
  properties: [],
  wangSets: [],
  tiles: [{ id: 1, type: "Grass", probability: 1, properties: [], animation: [] }],
};

/** The rendered editor. */
export type View = Awaited<ReturnType<typeof renderView>>;

/** One step of a sequence: something the person does, something another person saves, or time passing. */
export type Step =
  | "type"
  | "enter"
  | "escape"
  | "up"
  | "down"
  | "tab"
  | "blur"
  | "editOther"
  | "remount"
  | "theySame"
  | "theyOther"
  | "theyRemove"
  | "theyRemoveEarlier"
  | "read"
  | "save"
  | "keepElsewhere"
  | "takeElsewhere";

/** The steps with how often each is drawn. */
export const WEIGHTS: readonly (readonly [Step, number])[] = [
  ["type", 5],
  ["enter", 3],
  ["escape", 2],
  ["up", 2],
  ["down", 1],
  ["tab", 1],
  ["blur", 2],
  ["editOther", 2],
  ["remount", 1],
  ["theySame", 3],
  ["theyOther", 2],
  ["theyRemove", 1],
  ["theyRemoveEarlier", 1],
  ["read", 3],
  ["save", 3],
  ["keepElsewhere", 1],
  ["takeElsewhere", 1],
];

/**
 * One kind of field under test: where its elements live in the document and in the editor.
 */
export interface Scenario {
  /** The scenario's name, for failures. */
  readonly name: string;
  /** How many tiles right of the first the tile under test is in the sheet. */
  readonly tile: number;
  /** The element whose field the person types in. */
  readonly target: number;
  /** How much an arrow key changes the field. */
  readonly arrow: number;
  /**
   * Gives the document its elements.
   *
   * @param content - the document
   * @returns the document with the elements
   */
  readonly seed: (content: Raw) => Raw;
  /**
   * Lists the elements of a document in the order the editor shows them, each with its value.
   *
   * @param content - the document
   * @returns the elements
   */
  readonly elements: (content: unknown) => readonly { readonly element: number; readonly value: number }[];
  /**
   * Finds the field of the element at a position.
   *
   * @param details - the tile's details
   * @param index - the position
   * @param element - the element at the position
   * @returns the field, or `null` when the editor shows none there
   */
  readonly field: (details: HTMLElement, index: number, element: number) => HTMLInputElement | null;
  /**
   * Tells at which position a field stands.
   *
   * @param field - the field
   * @param details - the tile's details
   * @param elements - the elements in the order the editor shows them
   * @returns the position
   */
  readonly indexOf: (field: HTMLInputElement, details: HTMLElement, elements: readonly { readonly element: number }[]) => number;
  /**
   * Sets an element's value, as another person's save does.
   *
   * @param content - the stored document
   * @param element - the element
   * @param value - the value
   * @returns the changed document
   */
  readonly set: (content: unknown, element: number, value: number) => Raw;
  /**
   * Removes an element, as another person's save does; `null` where the element cannot be removed.
   *
   * @param content - the stored document
   * @param element - the element
   * @returns the changed document
   */
  readonly remove: ((content: unknown, element: number) => Raw) | null;
  /**
   * Tells how a conflict relates to an element's field.
   *
   * @param conflict - the conflict
   * @param element - the element
   * @returns `exact` when the conflict is about the field's value alone, `covers` when the field lies in its place,
   *   `null` when it is elsewhere
   */
  readonly conflictAt: (conflict: DocumentConflict, element: number) => "exact" | "covers" | null;
}

/** The id of the collision group of tile 3. */
export const GROUP = "00000000-0000-4000-8000-000000000003";

/**
 * Lists the collision shapes of tile 3.
 *
 * @param content - the document
 * @returns the shapes as stored
 */
export function shapes(content: unknown): readonly Raw[] {
  return ((storedTile(content as Raw, 3)?.collision as Raw | undefined)?.objects ?? []) as readonly Raw[];
}

/** The X of a collision rectangle, three rectangles on tile 3, keyed by their number in the file. */
export const COLLISION: Scenario = {
  name: "collision shape X",
  tile: 3,
  target: 2,
  arrow: 1,
  seed: (content) => setCollision(content, 3, [1, 2, 3].map((tmxId) => ({ tmxId, x: tmxId * 10, y: 0, width: 8, height: 8, order: "abc".charAt(tmxId - 1) })), () => GROUP),
  elements: (content) => shapes(content).map((shape) => ({ element: shape.tmxId as number, value: shape.x as number })),
  field: (details, index) => details.querySelector<HTMLInputElement>(`#shape-3-${String(index)}-x`),
  indexOf: (field) => Number(field.id.split("-")[2]),
  set: (content, element, value) => setCollision(content, 3, shapes(content).map((shape) => (shape.tmxId === element ? { ...shape, x: value } : shape)), () => GROUP),
  remove: (content, element) => setCollision(content, 3, shapes(content).filter((shape) => shape.tmxId !== element), () => GROUP),
  conflictAt: (conflict, element) => {
    const at = conflict.path.findIndex((segment) => typeof segment === "object" && segment.key === "tmxId");
    if (conflict.path[0] !== "tiles" || (conflict.path[1] as { id?: unknown } | undefined)?.id !== 3) {
      return null;
    }
    if (at < 0) {
      return "covers";
    }
    if ((conflict.path[at] as { id: unknown }).id !== element) {
      return null;
    }
    return conflict.path.length === at + 2 && conflict.path[at + 1] === "x" ? "exact" : conflict.path.length === at + 1 ? "covers" : null;
  },
};

/**
 * Lists the frames of tile 0's animation.
 *
 * @param content - the document
 * @returns the frames as stored
 */
export function frames(content: unknown): readonly { readonly tileId: number; readonly duration: number }[] {
  return (storedTile(content as Raw, 0)?.animation ?? []) as readonly { readonly tileId: number; readonly duration: number }[];
}

/** The duration of a frame, three frames on tile 0 that each show another tile; an animation is one value. */
export const ANIMATION: Scenario = {
  name: "animation frame duration",
  tile: 0,
  target: 6,
  arrow: 10,
  seed: (content) => setAnimation(content, 0, [5, 6, 7].map((tileId) => ({ tileId, duration: tileId * 20 }))),
  elements: (content) => frames(content).map((frame) => ({ element: frame.tileId, value: frame.duration })),
  field: (details, index) => details.querySelector<HTMLInputElement>(`#frame-0-${String(index)}-duration`),
  indexOf: (field) => Number(field.id.split("-")[2]),
  set: (content, element, value) => setAnimation(content, 0, frames(content).map((frame) => (frame.tileId === element ? { ...frame, duration: value } : frame))),
  remove: (content, element) => setAnimation(content, 0, frames(content).filter((frame) => frame.tileId !== element)),
  conflictAt: (conflict) => (conflict.path[0] === "tiles" && (conflict.path[1] as { id?: unknown } | undefined)?.id === 0 ? "covers" : null),
};

/** The probability of tile 1, a single value with a place of its own. */
export const PROBABILITY: Scenario = {
  name: "tile probability",
  tile: 1,
  target: 1,
  arrow: 0.1,
  seed: (content) => content,
  elements: (content) => {
    const tile = storedTile(content as Raw, 1);
    return tile === undefined ? [] : [{ element: 1, value: (tile.probability as number | undefined) ?? 1 }];
  },
  field: (details) => within(details).queryByLabelText("Probability"),
  indexOf: () => 0,
  set: (content, _element, value) => setProbability(content, 1, value),
  remove: null,
  conflictAt: (conflict) =>
    conflict.path[0] === "tiles" && (conflict.path[1] as { id?: unknown } | undefined)?.id === 1
      ? conflict.path.length === 3 && conflict.path[2] === "probability"
        ? "exact"
        : conflict.path.length <= 2
          ? "covers"
          : null
      : null,
};

/** The names of the properties of tile 1, by the number the test knows each as. */
export const NAMES: Readonly<Record<number, string>> = { 1: "armor", 2: "speed", 3: "weight" };

/**
 * Lists the properties of tile 1.
 *
 * @param content - the document
 * @returns the properties as stored
 */
export function properties(content: unknown): readonly { readonly name: string; readonly type: string; readonly value: string }[] {
  return (storedTile(content as Raw, 1)?.properties ?? []) as readonly { readonly name: string; readonly type: string; readonly value: string }[];
}

/**
 * Returns the number the test knows a property as.
 *
 * @param name - the property's name
 * @returns the number, 0 for a name the test did not give
 */
export function numberOf(name: string): number {
  return Number(Object.entries(NAMES).find(([, known]) => known === name)?.[0] ?? 0);
}

/** A whole-number property of tile 1, three of them, keyed by name. */
export const PROPERTY: Scenario = {
  name: "tile property",
  tile: 1,
  target: 2,
  arrow: 1,
  seed: (content) => setTileProperties(content, 1, [1, 2, 3].map((number) => ({ name: NAMES[number], type: "int", value: String(number * 10) }))),
  elements: (content) => properties(content).map((property) => ({ element: numberOf(property.name), value: Number(property.value) })),
  field: (details, _index, element) => within(details).queryByLabelText(NAMES[element] ?? ""),
  indexOf: (field, details, elements) => elements.findIndex((entry) => within(details).queryByLabelText(NAMES[entry.element] ?? "") === field),
  set: (content, element, value) => setTileProperties(content, 1, properties(content).map((property) => (property.name === NAMES[element] ? { ...property, value: String(value) } : property))),
  remove: (content, element) => setTileProperties(content, 1, properties(content).filter((property) => property.name !== NAMES[element])),
  conflictAt: (conflict, element) => {
    if (conflict.path[0] !== "tiles" || (conflict.path[1] as { id?: unknown } | undefined)?.id !== 1) {
      return null;
    }
    if (conflict.path.length <= 3 && (conflict.path.length < 3 || conflict.path[2] === "properties")) {
      return "covers";
    }
    if (conflict.path[2] !== "properties" || (conflict.path[3] as { id?: unknown } | undefined)?.id !== NAMES[element]) {
      return null;
    }
    return conflict.path.length === 5 && conflict.path[4] === "value" ? "exact" : conflict.path.length === 4 ? "covers" : null;
  },
};

/**
 * Lists the items of the list property `drops` of tile 1.
 *
 * @param content - the document
 * @returns the items as stored
 */
export function drops(content: unknown): readonly Raw[] {
  return ((properties(content).find((property) => property.name === "drops") as Raw | undefined)?.items ?? []) as readonly Raw[];
}

/**
 * Returns the properties of tile 1 with other items in the list `drops`.
 *
 * @param content - the document
 * @param items - computes the items
 * @returns the changed document
 */
export function withDrops(content: unknown, items: (now: readonly Raw[]) => readonly Raw[]): Raw {
  return setTileProperties(content, 1, properties(content).map((property) => (property.name === "drops" ? { ...property, items: items(drops(content)) } : property)));
}

/**
 * An item of a list value of tile 1, three of them. Items have no name or id; each carries a field of its own that the
 * editor does not know and passes through, so the test can tell them apart.
 */
export const ITEM: Scenario = {
  name: "list item",
  tile: 1,
  target: 2,
  arrow: 1,
  seed: (content) => setTileProperties(content, 1, [{ name: "drops", type: "list", value: "", items: [1, 2, 3].map((mark) => ({ name: "", type: "int", value: String(mark * 10), mark })) }]),
  elements: (content) => drops(content).map((item) => ({ element: item.mark as number, value: Number(item.value) })),
  field: (details, index) => within(details).queryByLabelText(`Item ${String(index + 1)}`),
  indexOf: (field, details, elements) => elements.findIndex((_, index) => within(details).queryByLabelText(`Item ${String(index + 1)}`) === field),
  set: (content, element, value) => withDrops(content, (items) => items.map((item) => (item.mark === element ? { ...item, value: String(value) } : item))),
  remove: (content, element) => withDrops(content, (items) => items.filter((item) => item.mark !== element)),
  conflictAt: (conflict) => {
    if (conflict.path[0] !== "tiles" || (conflict.path[1] as { id?: unknown } | undefined)?.id !== 1) {
      return null;
    }
    return conflict.path.length <= 3 || (conflict.path[2] === "properties" && (conflict.path[3] as { id?: unknown } | undefined)?.id === "drops") ? "covers" : null;
  },
};

/**
 * Chooses a tile with the keys, from the first.
 *
 * @param view - the view
 * @param steps - how many tiles to the right of the first
 */
export function choose(view: View, steps: number): void {
  const palette = view.getByRole("group", { name: "Tiles of Meadow" });
  fireEvent.keyDown(palette, { key: "Home" });
  for (let step = 0; step < steps; step++) {
    fireEvent.keyDown(palette, { key: "ArrowRight" });
  }
}

/**
 * Runs a sequence of steps in a fresh editor and checks the rules after each.
 *
 * @param scenario - the field under test
 * @param steps - the sequence
 * @returns the first rule broken, or `null` when none was
 */
export async function run(scenario: Scenario, steps: readonly Step[]): Promise<Failure | null> {
  const host = createFakeHost({ assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  const view = await renderView(TilesetView, { documentType: TILESET, content: CONTENT, module: definition, host });
  try {
    await view.host.clock.advance(0);
    act(() => void view.document.handle.change((content) => scenario.seed(content as Raw)));
    await act(() => view.document.handle.flush());
    choose(view, scenario.tile);
    const details = view.getByRole("complementary", { name: "Tile details" });
    const handle = (): View["document"]["handle"] => view.document.handle;
    const mine = (): readonly { readonly element: number; readonly value: number }[] => scenario.elements(handle().held);
    const saved = (): readonly { readonly element: number; readonly value: number }[] => scenario.elements(view.host.server.get(view.documentId)?.content);

    // What the test knows of the run.
    const typed = new Map<number, Set<number>>();
    const theirs = new Map<number, Set<number>>();
    const removed = new Set<number>();
    let keptMine = false;
    let draft: { readonly element: number; readonly text: string; readonly toasts: number } | null = null;
    let focused: HTMLInputElement | null = null;
    let fresh = 1000;
    for (const { element, value } of mine()) {
      theirs.set(element, new Set([value]));
      typed.set(element, new Set());
    }
    // Every notice in the order it appeared: the toasts, and the lines the panel keeps for texts that were not stored.
    const said: string[] = [];
    let toasted = 0;
    let listed = 0;
    const notices = (): readonly string[] => {
      for (const toast of view.host.toasts.slice(toasted)) {
        said.push(toast.message);
      }
      toasted = view.host.toasts.length;
      const lines = [...details.querySelectorAll("[data-kept-draft]")];
      for (const line of lines.slice(listed)) {
        said.push(line.textContent ?? "");
      }
      listed = lines.length;
      return said;
    };
    const noticesSince = (count: number, text: string): boolean => notices().slice(count).some((message) => message.includes(text));
    const conflictOf = (element: number, kind: "exact" | "covers"): DocumentConflict | undefined =>
      handle().conflicts.find((conflict) => scenario.conflictAt(conflict, element) === kind);
    const ownerOf = (field: HTMLInputElement): number | undefined => mine()[scenario.indexOf(field, details, mine())]?.element;
    const fieldOf = (element: number): HTMLInputElement | null => {
      const index = mine().findIndex((entry) => entry.element === element);
      return index < 0 ? null : scenario.field(details, index, element);
    };

    for (const [index, step] of steps.entries()) {
      // A person who decides with a key has read the note under the field first; what they decide on is what they
      // see after reading.
      if ((step === "enter" || step === "escape" || step === "up" || step === "down") && focused !== null && focused.isConnected) {
        await readNote(view, focused);
      }
      const fail = (rule: string, message: string): Failure => ({ rule, step: index, message: `${step}: ${message}` });
      const before = { conflicts: handle().conflicts.map((conflict) => conflict.id), toasts: notices().length };
      const target = focused !== null && focused.isConnected ? focused : null;
      const owner = target === null ? undefined : ownerOf(target);
      const exact = owner === undefined ? undefined : conflictOf(owner, "exact");
      const shownBefore = target?.value ?? "";
      const told = (): boolean => notices().length > before.toasts || details.querySelector("[data-problem]") !== null;
      switch (step) {
        case "type": {
          const field = fieldOf(scenario.target);
          if (field === null) {
            break;
          }
          const text = String(fresh++);
          fireEvent.focus(field);
          fireEvent.change(field, { target: { value: text } });
          focused = field;
          draft = { element: scenario.target, text, toasts: notices().length };
          typed.get(scenario.target)?.add(Number(text));
          break;
        }
        case "enter": {
          if (target === null || owner === undefined) {
            break;
          }
          fireEvent.keyDown(target, { key: "Enter" });
          if (exact !== undefined) {
            keptMine = true;
            typed.get(owner)?.add(Number(shownBefore));
            if (handle().conflicts.some((conflict) => conflict.id === exact.id) && !told()) {
              return fail("Enter keeps mine", `the conflict of element ${String(owner)} is still open after Enter in its field, and nothing says why`);
            }
          } else if (draft !== null && draft.element === owner && shownBefore === draft.text) {
            const value = mine().find((entry) => entry.element === owner)?.value;
            if (value !== Number(draft.text) && conflictOf(owner, "covers") === undefined && !told()) {
              return fail("Enter stores the typed value", `typed “${draft.text}” for element ${String(owner)} and pressed Enter; its value is ${String(value)}, and nothing says why`);
            }
          }
          if (draft !== null && draft.element === owner) {
            draft = null;
          }
          break;
        }
        case "escape": {
          if (target === null || owner === undefined) {
            break;
          }
          fireEvent.keyDown(target, { key: "Escape" });
          if (exact !== undefined) {
            if (handle().conflicts.some((conflict) => conflict.id === exact.id) && !told()) {
              return fail("Escape takes theirs", `the conflict of element ${String(owner)} is still open after Escape in its field, and nothing says why`);
            }
          } else if (conflictOf(owner, "covers") === undefined) {
            const value = mine().find((entry) => entry.element === owner)?.value;
            if (target.isConnected && target.value !== String(value)) {
              return fail("Escape puts the stored value back", `after Escape the field of element ${String(owner)} shows “${target.value}”, its value is ${String(value)}`);
            }
          }
          draft = null;
          break;
        }
        case "up":
        case "down": {
          if (target === null || owner === undefined) {
            break;
          }
          const number = Number(shownBefore.replace(",", "."));
          if (Number.isFinite(number) && shownBefore.trim() !== "") {
            const nudged = tidy(number + (step === "up" ? scenario.arrow : -scenario.arrow));
            typed.get(owner)?.add(nudged);
            if (draft !== null && draft.element === owner && draft.text === shownBefore) {
              draft = { element: owner, text: String(nudged), toasts: notices().length };
            }
          }
          fireEvent.keyDown(target, { key: step === "up" ? "ArrowUp" : "ArrowDown" });
          break;
        }
        case "tab": {
          if (target !== null) {
            act(() => target.focus());
            await view.user.tab();
          }
          break;
        }
        case "blur": {
          if (target !== null) {
            fireEvent.blur(target);
          }
          break;
        }
        case "editOther": {
          // The person types a value into the field of another element and confirms it.
          const other = mine().find((entry) => entry.element !== scenario.target)?.element;
          const field = other === undefined ? null : fieldOf(other);
          if (other === undefined || field === null) {
            break;
          }
          const about = handle().conflicts.filter((conflict) => scenario.conflictAt(conflict, other) !== null);
          const text = String(fresh++);
          typed.get(other)?.add(Number(text));
          fireEvent.focus(field);
          fireEvent.change(field, { target: { value: text } });
          await readNote(view, field);
          fireEvent.keyDown(field, { key: "Enter" });
          fireEvent.blur(field);
          if (about.some((conflict) => scenario.conflictAt(conflict, other) === "exact")) {
            // Enter in a field at a conflict is the person's decision for their own value.
            keptMine = true;
            break;
          }
          const value = mine().find((entry) => entry.element === other)?.value;
          if (value !== Number(text)) {
            if (about.length === 0 && mine().some((entry) => entry.element === other)) {
              return fail("a conflict locks its own element only", `typed “${text}” for element ${String(other)} and pressed Enter while no conflict was about it (open: ${handle().conflicts.map((conflict) => conflict.place).join("; ") || "none"}); its value is ${String(value)}`);
            }
            if (!told() && !(field.isConnected && field.value === text)) {
              return fail("a conflict locks its own element only", `typed “${text}” for element ${String(other)} and pressed Enter; its value is ${String(value)}, the text left the field, and nothing says why`);
            }
          }
          break;
        }
        case "remount": {
          choose(view, scenario.tile === 2 ? 4 : 2);
          choose(view, scenario.tile);
          focused = null;
          break;
        }
        case "theySame":
        case "theyOther": {
          const stored = saved();
          const element = step === "theySame" ? scenario.target : stored.find((entry) => entry.element !== scenario.target)?.element;
          if (element === undefined || !stored.some((entry) => entry.element === element)) {
            break;
          }
          const value = 5000 + fresh++;
          theirs.get(element)?.add(value);
          view.host.server.edit(view.documentId, (content) => scenario.set(content, element, value));
          break;
        }
        case "theyRemove":
        case "theyRemoveEarlier": {
          const stored = saved();
          const element = step === "theyRemove" ? scenario.target : stored[0]?.element;
          const remove = scenario.remove;
          if (remove === null || element === undefined || (step === "theyRemoveEarlier" && element === scenario.target) || !stored.some((entry) => entry.element === element)) {
            break;
          }
          removed.add(element);
          view.host.server.edit(view.documentId, (content) => remove(content, element));
          break;
        }
        case "read": {
          await view.host.clock.advance(DOCUMENT_TIMING.refreshMs);
          break;
        }
        case "save": {
          await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
          break;
        }
        case "keepElsewhere":
        case "takeElsewhere": {
          const conflict = handle().conflicts[0];
          if (conflict === undefined) {
            break;
          }
          if (step === "keepElsewhere") {
            keptMine = true;
            act(() => conflict.keepMine());
          } else {
            act(() => conflict.takeTheirs());
            if (draft !== null && scenario.conflictAt(conflict, draft.element) !== null) {
              draft = null;
            }
          }
          break;
        }
      }
      await view.host.clock.advance(0);

      // Only a decision ends a conflict.
      if (step === "type" || step === "up" || step === "down" || step === "blur" || step === "tab" || step === "remount" || (step === "editOther" && !keptMine)) {
        const open = new Set(handle().conflicts.map((conflict) => conflict.id));
        const ended = before.conflicts.filter((id) => !open.has(id));
        if (ended.length > 0) {
          return fail("only a decision ends a conflict", `${String(ended.length)} conflict(s) ended without Keep mine or Take theirs; the field showed “${shownBefore}”`);
        }
      }

      const now = mine();
      // Typed text is never lost.
      if (draft !== null) {
        const open = draft;
        const entry = now.find((candidate) => candidate.element === open.element);
        const field = fieldOf(open.element);
        const held = handle().conflicts.some((conflict) => scenario.conflictAt(conflict, open.element) !== null);
        if (entry?.value === Number(open.text) || noticesSince(open.toasts, open.text)) {
          draft = null;
        } else if (!(field !== null && field.value === open.text) && !(held && entry === undefined)) {
          return fail(
            "typed text is never lost",
            `“${open.text}” typed for element ${String(open.element)} is neither in its field (${field === null ? "no field" : `“${field.value}”`}) nor its value (${String(entry?.value)}) nor named in a notice`,
          );
        }
      }
      // A field shows its own element, and a value lands where it was typed.
      for (const [position, entry] of now.entries()) {
        const allowed = new Set<string>([String(entry.value), ...[...(typed.get(entry.element) ?? [])].map(String)]);
        const field = scenario.field(details, position, entry.element);
        if (field !== null && !allowed.has(field.value)) {
          return fail("a field shows its own element", `the field of element ${String(entry.element)} (position ${String(position)}) shows “${field.value}”; its value is ${String(entry.value)} and nothing else was typed for it`);
        }
      }
      for (const [where, list] of [["the person's version", now], ["the server", saved()]] as const) {
        for (const entry of list) {
          if (theirs.get(entry.element)?.has(entry.value) !== true && typed.get(entry.element)?.has(entry.value) !== true) {
            return fail("a value lands where it was typed", `in ${where}, element ${String(entry.element)} holds ${String(entry.value)}, which nobody typed or saved for it`);
          }
        }
      }
      // A removed element stays removed.
      if (!keptMine) {
        const back = saved().find((entry) => removed.has(entry.element));
        if (back !== undefined) {
          return fail("a removed element stays removed", `element ${String(back.element)}, which the other person removed, is stored again though the person never chose to keep theirs`);
        }
      }
    }
    return null;
  } finally {
    cleanup();
  }
}

/**
 * Runs the sequences of a range of seeds and fails with the shortest failing sequence of the first seed that breaks a
 * rule.
 *
 * @param scenario - the field under test
 * @param seeds - the seeds
 * @param length - the steps of each sequence
 * @param without - the steps left out of the sequences
 */
export async function hunt(scenario: Scenario, seeds: readonly number[], length: number, without: readonly Step[] = []): Promise<void> {
  const failures: string[] = [];
  const kinds = new Set<string>();
  const weights = WEIGHTS.filter(([step]) => !without.includes(step));
  for (const seed of seeds) {
    const steps = sequenceOf(seeded(seed), length, weights);
    const failure = await run(scenario, steps);
    if (failure !== null && !kinds.has(failure.rule)) {
      kinds.add(failure.rule);
      failures.push(report(scenario.name, seed, failure, await shrink(steps, failure, (candidate) => run(scenario, candidate), 20)));
    }
  }
  expect(failures.join("\n\n"), failures.join("\n\n")).toBe("");
}

/**
 * Lets the person read the note under a field before a key decides: the fake clock moves past the time a note must
 * have been on screen, as for a person who reads it, and again while the note changes as they read (another save came
 * in), at most a few times. A field without a note is left alone, so its timing is unchanged.
 *
 * @param view - the rendered view
 * @param field - the field the key goes to
 * @returns a promise that settles once the time passed
 */
export async function readNote(view: { readonly host: { readonly clock: { advance(ms: number): Promise<void> } } }, field: HTMLElement): Promise<void> {
  const note = async (): Promise<string | null> => {
    // What the person sees is what has been drawn: pending renders first.
    await act(async () => {
      await Promise.resolve();
    });
    const notes = (field.getAttribute("aria-describedby") ?? "").split(" ").filter((id) => id !== "").map((id) => field.ownerDocument.getElementById(id));
    return notes.find((each) => each?.getAttribute("role") === "status")?.textContent ?? null;
  };
  let read = await note();
  for (let round = 0; round < 5 && read !== null; round++) {
    await view.host.clock.advance(NOTE_READ_MS);
    const now = await note();
    if (now === read || now === null) {
      return;
    }
    read = now;
  }
}

/**
 * Runs one fixed sequence and expects that it breaks no rule.
 *
 * @param scenario - the field under test
 * @param steps - the sequence
 */
export async function sound(scenario: Scenario, steps: readonly Step[]): Promise<void> {
  const failure = await run(scenario, steps);
  expect(failure === null ? "" : `${scenario.name}, ${JSON.stringify(steps)}: broke "${failure.rule}" after step ${String(failure.step)}: ${failure.message}`).toBe("");
}

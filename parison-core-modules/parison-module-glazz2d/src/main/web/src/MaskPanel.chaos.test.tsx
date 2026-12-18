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
 * Chaos tests of the collision mask panel: the kind being typed and a drag under way meet another person's changes.
 *
 * @remarks
 * The panel is held as the tileset editor holds it, with a payload that the panel's own stores and another person's
 * saves both change. A seeded generator interleaves what the person does (type a kind, Enter, Escape, arrow keys,
 * Tab, leave the field, press, drag, let go or lose the pointer, Space at the pixel cursor) with what another person
 * saves meanwhile (another kind, a pixel, the mask removed and added again). After every step a model is compared
 * with the field and the stored mask:
 *
 * - a kind being typed is still in the field, or was stored, or was ended where the person can see it;
 * - Enter and leaving the field store a valid kind and nothing else of the mask;
 * - a drag writes its own pixels and no others, so pixels another person painted meanwhile stay;
 * - nothing another person saved is written over by a store the person never asked for.
 *
 * A failure names its seed, the step and the shortest sequence that still fails.
 *
 * @packageDocumentation
 */

import type { TilesetPanelContribution, TilesetPanelProps } from "@parison-api/core.map";
import { ContributionOutlet } from "@parison/module-sdk";
import type { ResolvedContribution } from "@parison/module-sdk";
import { patience, renderContribution, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent } from "@testing-library/react";
import { useEffect, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { chaos } from "./chaos.test-support.ts";
import type { ChaosFailure, Random } from "./chaos.test-support.ts";
import definition from "./index.ts";
import { pixelLine } from "./mask.ts";

afterEach(cleanup);

/** The width of the test tile, in pixels. */
const WIDTH = 4;

/** The height of the test tile, in pixels. */
const HEIGHT = 2;

/** How many screen pixels the panel draws to the pixel of a tile this small. */
const ZOOM = 16;

/** How many steps one seed runs. */
const STEPS = 30;

/** A mask as the panel stores it. */
interface Mask {
  /** The kind of ground. */
  readonly kind: string;
  /** The rows, `#` for a solid pixel and `.` for a free one. */
  readonly rows: readonly string[];
}

/**
 * The payload both sides change, and the way another person's save reaches the panel.
 */
interface World {
  /** The mask as stored now, or `null` when the tile has none. */
  data: Mask | null;
  /** How often the panel stored. */
  stores: number;
  /** Sets the payload the panel sees. */
  set: ((data: Mask | null) => void) | null;
  /**
   * Connects the holder's state, or disconnects it.
   *
   * @param set - sets the payload the panel sees, or `null`
   */
  connect(set: ((data: Mask | null) => void) | null): void;
  /**
   * Takes a mask the panel stored.
   *
   * @param next - the mask, or `null` when the panel removed it
   */
  store(next: Mask | null): void;
}

/**
 * Creates the world of a run.
 *
 * @param first - the mask the tile starts with
 * @returns the world
 */
function createWorld(first: Mask | null): World {
  const world: World = {
    data: first,
    stores: 0,
    set: null,
    connect: (set) => {
      world.set = set;
    },
    store: (next) => {
      world.data = next;
      world.stores++;
    },
  };
  return world;
}

/**
 * Holds the payload as the tileset editor does.
 *
 * @param props - the panel and the world it stores into
 * @returns the panel
 */
function Holder(props: { readonly panel: ResolvedContribution<TilesetPanelContribution>; readonly world: World }): ReactElement {
  const { world } = props;
  const [data, setData] = useState<Mask | null>(world.data);
  useEffect(() => {
    world.connect(setData);
    return () => {
      world.connect(null);
    };
  }, [world]);
  const panelProps: TilesetPanelProps = {
    tileset: { documentId: "t1", name: "Docks", tileWidth: WIDTH, tileHeight: HEIGHT },
    tile: { id: 7, className: "", properties: {}, width: WIDTH, height: HEIGHT },
    payload: data === null ? null : { version: 1, data },
    canEdit: true,
    collisionColor: "#ff3048",
    drawTile: () => true,
    setPayload: (next) => {
      world.store(next as Mask | null);
      setData(next as Mask | null);
      return "applied";
    },
    // The change is computed from what the world holds at that moment, as the tileset editor computes it from the
    // document, which may be newer than what the panel was last rendered with.
    changePayload: (update) => {
      const next = update(world.data === null ? null : { version: 1, data: world.data });
      if (next === undefined) {
        return "unchanged";
      }
      world.store(next as Mask | null);
      setData(next as Mask | null);
      return "applied";
    },
    keepDraft: () => undefined,
  };
  return <ContributionOutlet contribution={props.panel} load={props.panel.value.load} props={panelProps} fallback="failed" />;
}

/**
 * One step of a run.
 */
type Op =
  | { readonly op: "typeKind"; readonly text: string }
  | { readonly op: "enter" }
  | { readonly op: "escape" }
  | { readonly op: "key"; readonly key: "ArrowUp" | "ArrowDown" | "ArrowLeft" | "ArrowRight" | "Tab" }
  | { readonly op: "leave" }
  | { readonly op: "press"; readonly x: number; readonly y: number }
  | { readonly op: "drag"; readonly x: number; readonly y: number }
  | { readonly op: "release" }
  | { readonly op: "pointerLost" }
  | { readonly op: "space" }
  | { readonly op: "theirsKind"; readonly kind: string }
  | { readonly op: "theirsPixel"; readonly x: number; readonly y: number }
  | { readonly op: "theirsRemove" }
  | { readonly op: "theirsAdd" };

/**
 * Generates the steps of a seed.
 *
 * @param rng - the generator
 * @param without - the kinds of steps to leave out, to look past a failure class that is already known
 * @returns the steps
 */
function generate(rng: Random, without: readonly Op["op"][] = []): Op[] {
  const ops: Op[] = [];
  let serial = 0;
  while (ops.length < STEPS) {
    const roll = rng.below(30);
    const x = rng.below(WIDTH);
    const y = rng.below(HEIGHT);
    serial++;
    let op: Op;
    if (roll < 5) {
      op = { op: "typeKind", text: rng.below(5) === 0 ? "Not A Kind" : `kind${String(serial)}` };
    } else if (roll < 7) {
      op = { op: "enter" };
    } else if (roll < 8) {
      op = { op: "escape" };
    } else if (roll < 10) {
      op = { op: "key", key: rng.pick(["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight", "Tab"] as const) };
    } else if (roll < 12) {
      op = { op: "leave" };
    } else if (roll < 15) {
      op = { op: "press", x, y };
    } else if (roll < 18) {
      op = { op: "drag", x, y };
    } else if (roll < 20) {
      op = { op: "release" };
    } else if (roll < 21) {
      op = { op: "pointerLost" };
    } else if (roll < 22) {
      op = { op: "space" };
    } else if (roll < 25) {
      op = { op: "theirsKind", kind: `theirs${String(serial)}` };
    } else if (roll < 28) {
      op = { op: "theirsPixel", x, y };
    } else if (roll < 29) {
      op = { op: "theirsRemove" };
    } else {
      op = { op: "theirsAdd" };
    }
    if (!without.includes(op.op)) {
      ops.push(op);
    }
  }
  return ops;
}

/**
 * Tells whether a text is a kind the panel stores.
 *
 * @param text - the text
 * @returns `true` for 1 to 64 lower-case letters, digits, `_` and `-`
 */
function validKind(text: string): boolean {
  return /^[a-z0-9_-]{1,64}$/u.test(text);
}

/**
 * Returns rows with one pixel set.
 *
 * @param rows - the rows
 * @param x - the pixel's column
 * @param y - the pixel's row
 * @param solid - whether the pixel is solid
 * @returns the new rows
 */
function withPixel(rows: readonly string[], x: number, y: number, solid: boolean): string[] {
  return rows.map((row, index) => (index === y ? `${row.slice(0, x)}${solid ? "#" : "."}${row.slice(x + 1)}` : row));
}

/**
 * Runs a sequence of steps against a fresh panel and checks the model after every step.
 *
 * @param ops - the steps
 * @returns the first broken invariant, or `null`
 */
async function run(ops: readonly Op[]): Promise<ChaosFailure | null> {
  cleanup();
  const world = createWorld({ kind: "deck", rows: ["#...", "...."] });
  const view = await renderContribution(definition, "core.map/tileset-panels@1", "mask", {
    render: (panel) => <Holder panel={panel} world={world} />,
  });
  await view.findByText(/Kind of ground|Add a mask/);
  /** The kind the person is typing, or `null`. */
  let draft: string | null = null;
  /** The mask's kind when the person started typing; a kind stored by another person since then is "newer". */
  let typedOver: string | null = null;
  // Leaving the field stores the typed kind, except over a kind another person stored meanwhile: then the typed kind
  // stays in the field and only Enter (keep mine) stores it.
  const leavingStores = (): boolean => expected !== null && typedOver === expected.kind;
  /** The drag under way: whether it paints, and its pixels. */
  let stroke: { solid: boolean; pixels: [number, number][]; last: [number, number] } | null = null;
  /** The mask as it must be stored, from every change both sides made. */
  let expected: Mask | null = world.data;
  /** Whether another person removed the mask while the drag was under way. */
  let removedUnderStroke = false;
  const theySave = (next: Mask | null): void => {
    world.data = next;
    expected = next;
    act(() => world.set?.(next));
  };
  const kindField = (): HTMLInputElement | null => view.queryByRole("combobox") as HTMLInputElement | null;
  const canvas = (): HTMLElement | null => view.queryByRole("img");
  const status = (): string => [...view.container.querySelectorAll('[role="status"]')].map((each) => each.textContent).join(" ");
  try {
    for (let step = 0; step < ops.length; step++) {
      const op = ops[step] as Op;
      const storesBefore = world.stores;
      let personStores = false;
      const input = kindField();
      const area = canvas();
      switch (op.op) {
        case "typeKind": {
          // While a drag is under way the pointer holds the focus in the mask, so nothing is typed.
          if (input !== null && stroke === null) {
            fireEvent.change(input, { target: { value: op.text } });
            if (draft === null) {
              typedOver = expected?.kind ?? null;
            }
            draft = op.text;
          }
          break;
        }
        case "enter":
        case "leave": {
          if (input === null || stroke !== null) {
            break;
          }
          if (op.op === "enter") {
            fireEvent.keyDown(input, { key: "Enter" });
          } else {
            fireEvent.blur(input);
          }
          if (draft !== null && validKind(draft) && expected !== null && (op.op === "enter" || leavingStores() || draft === expected.kind)) {
            if (draft !== expected.kind) {
              expected = { kind: draft, rows: expected.rows };
              personStores = true;
            }
            draft = null;
          }
          break;
        }
        case "escape": {
          if (input !== null) {
            fireEvent.keyDown(input, { key: "Escape" });
            if (draft !== null && kindField()?.value !== draft) {
              // Escape may give the typed kind up; that is the person's own doing.
              draft = null;
            }
          }
          break;
        }
        case "key": {
          if (input !== null) {
            fireEvent.keyDown(input, { key: op.key });
          }
          break;
        }
        case "press": {
          if (area === null || stroke !== null || expected === null) {
            break;
          }
          if (input !== null && draft !== null) {
            // Pressing in the mask moves the focus there, so the kind field is left first, which stores a valid kind.
            fireEvent.blur(input);
            if (validKind(draft) && (leavingStores() || draft === expected.kind)) {
              if (draft !== expected.kind) {
                expected = { kind: draft, rows: expected.rows };
                personStores = true;
              }
              draft = null;
            }
          }
          const solid = expected.rows[op.y]?.[op.x] !== "#";
          fireEvent.pointerDown(area, { clientX: op.x * ZOOM + 4, clientY: op.y * ZOOM + 4, button: 0, pointerId: 1 });
          stroke = { solid, pixels: [[op.x, op.y]], last: [op.x, op.y] };
          removedUnderStroke = false;
          break;
        }
        case "drag": {
          if (area === null || stroke === null) {
            break;
          }
          fireEvent.pointerMove(area, { clientX: op.x * ZOOM + 4, clientY: op.y * ZOOM + 4, pointerId: 1 });
          stroke = { solid: stroke.solid, pixels: [...stroke.pixels, ...pixelLine(stroke.last, [op.x, op.y]).map(([x, y]): [number, number] => [x, y])], last: [op.x, op.y] };
          break;
        }
        case "release": {
          if (area === null || stroke === null) {
            break;
          }
          fireEvent.pointerUp(area, { clientX: stroke.last[0] * ZOOM + 4, clientY: stroke.last[1] * ZOOM + 4, pointerId: 1 });
          const done = stroke;
          stroke = null;
          if (expected === null) {
            // The mask was removed under the drag: the drag has nothing to paint on, and must not bring it back unasked.
            break;
          }
          let rows = [...expected.rows];
          for (const [x, y] of done.pixels) {
            rows = withPixel(rows, x, y, done.solid);
          }
          if (rows.join("\n") !== expected.rows.join("\n")) {
            expected = { kind: expected.kind, rows };
            personStores = true;
          }
          break;
        }
        case "pointerLost": {
          if (area !== null && stroke !== null) {
            fireEvent.pointerCancel(area, { pointerId: 1 });
            stroke = null;
          }
          break;
        }
        case "space": {
          if (area === null || stroke !== null || expected === null) {
            break;
          }
          const label = area.getAttribute("aria-label") ?? "";
          const at = /Pixel (\d+), (\d+)/u.exec(label);
          const x = at === null ? 0 : Number(at[1]);
          const y = at === null ? 0 : Number(at[2]);
          fireEvent.keyDown(area, { key: " " });
          expected = { kind: expected.kind, rows: withPixel(expected.rows, x, y, expected.rows[y]?.[x] !== "#") };
          personStores = true;
          break;
        }
        case "theirsKind": {
          if (world.data !== null) {
            theySave({ kind: op.kind, rows: world.data.rows });
          }
          break;
        }
        case "theirsPixel": {
          if (world.data !== null) {
            theySave({ kind: world.data.kind, rows: withPixel(world.data.rows, op.x, op.y, world.data.rows[op.y]?.[op.x] !== "#") });
          }
          break;
        }
        case "theirsRemove": {
          if (world.data !== null) {
            theySave(null);
            removedUnderStroke = stroke !== null;
          }
          break;
        }
        case "theirsAdd": {
          if (world.data === null) {
            theySave({ kind: "solid", rows: ["....", "...."] });
          }
          break;
        }
        default:
          break;
      }

      // The stored mask is what both sides made of it, and the panel stored only when the person asked.
      if (JSON.stringify(world.data) !== JSON.stringify(expected)) {
        return {
          step,
          message:
            `after ${op.op} the stored mask is ${JSON.stringify(world.data)}, expected ${JSON.stringify(expected)}` +
            `${removedUnderStroke ? " (another person removed the mask while the drag was under way)" : ""}`,
        };
      }
      if (world.stores !== storesBefore && !personStores) {
        return { step, message: `after ${op.op} the panel stored although the person changed nothing` };
      }

      // The kind being typed is in the field, or was stored, or its end is said.
      const shown = kindField();
      if (draft !== null) {
        if (shown === null || shown.value !== draft) {
          const typed = draft;
          draft = null;
          const stored = (world.data as Mask | null)?.kind === typed;
          if (!stored && !status().includes(typed)) {
            return {
              step,
              message: `the kind "${typed}" being typed is gone after ${op.op}: the field ${shown === null ? "is gone" : `shows "${shown.value}"`}, the mask's kind is ${JSON.stringify((world.data as Mask | null)?.kind ?? null)}, and no notice quotes it`,
            };
          }
        } else if (!validKind(draft) && shown.getAttribute("aria-invalid") !== "true") {
          return { step, message: `the field holds "${draft}", which is no kind, and does not say so` };
        }
      } else if (shown !== null && world.data !== null && stroke === null && shown.value !== (world.data as Mask).kind) {
        return { step, message: `the field shows "${shown.value}" after ${op.op}, the mask's kind is "${(world.data as Mask).kind}" and the person typed nothing` };
      }
    }
    return null;
  } catch (error: unknown) {
    return { step: ops.length - 1, message: `threw: ${error instanceof Error ? (error.message.split("\n")[0] ?? "") : String(error)}` };
  } finally {
    cleanup();
  }
}

/** The seeds of the sequences with everything: 1 to 150 in the long run, the first 30 of them in the gate. */
const SEEDS = seedRange(1, 150, 30);

/** The seeds of the sequences while the kind stays: 4001 to 4150 in the long run, the first 30 of them in the gate. */
const KEPT_SEEDS = seedRange(4001, 150, 30);

describe("the collision mask panel under chaos", () => {
  test(`survives random interleavings of typing a kind, dragging, keys and another person's changes: ${seedsTitle(SEEDS, 150)}`, { timeout: patience(60_000) }, async () => {
    await chaos(SEEDS, (rng) => generate(rng), run);
  });

  test(`survives the same interleavings while nobody else changes the kind or removes the mask: ${seedsTitle(KEPT_SEEDS, 150)}`, { timeout: patience(60_000) }, async () => {
    await chaos(KEPT_SEEDS, (rng) => generate(rng, ["theirsKind", "theirsRemove", "theirsAdd"]), run);
  });
});

describe("the failure classes, one by one", () => {
  test("a kind being typed is not replaced without a word when another person changes the kind", async () => {
    expect(
      await run([
        { op: "typeKind", text: "water" },
        { op: "theirsKind", kind: "lava" },
      ]),
    ).toBeNull();
  });

  test("a kind being typed is not dropped without a word when another person removes the mask", async () => {
    expect(
      await run([
        { op: "typeKind", text: "water" },
        { op: "theirsRemove" },
      ]),
    ).toBeNull();
  });

  test("a drag does not bring back a mask another person removed while it was under way", async () => {
    expect(
      await run([
        { op: "press", x: 1, y: 0 },
        { op: "theirsRemove" },
        { op: "drag", x: 2, y: 0 },
        { op: "release" },
      ]),
    ).toBeNull();
  });

  test("pressing in the mask with a kind typed stores the kind first and then the drag, each once", async () => {
    expect(
      await run([
        { op: "typeKind", text: "water" },
        { op: "press", x: 1, y: 0 },
        { op: "drag", x: 3, y: 0 },
        { op: "release" },
      ]),
    ).toBeNull();
  });

  test("another person's pixel and kind saved during a drag stay when the drag ends", async () => {
    expect(
      await run([
        { op: "press", x: 1, y: 0 },
        { op: "theirsPixel", x: 3, y: 1 },
        { op: "theirsKind", kind: "lava" },
        { op: "drag", x: 2, y: 0 },
        { op: "release" },
      ]),
    ).toBeNull();
  });

  test("arrow keys, Tab and Escape in the kind field store nothing", async () => {
    expect(
      await run([
        { op: "typeKind", text: "water" },
        { op: "key", key: "ArrowUp" },
        { op: "key", key: "ArrowDown" },
        { op: "key", key: "Tab" },
        { op: "escape" },
      ]),
    ).toBeNull();
  });
});

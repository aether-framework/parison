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
 * Checks the map's character tools against what the person means: Escape leaves the tool and puts a dragged stop
 * back, Shift adds to the selection, a drag places nothing, and only the primary gestures ever change anything.
 * Walks through placing a character and dragging a stop, and drives both tools with seeded random input against a
 * model of the stored map and schedules: no tool sequence loses or duplicates a stored object, placement or stop.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { MapActionResult, MapInputEvent, MapInputKind, MapToolActions, ObjectRef, ObjectView, WorldPoint } from "@parison-api/core.map";
import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { CharacterJson } from "../../editor/inherit/model/inheritance.ts";
import type { ScheduleJson, StopJson } from "../../schedule/model/schedule.ts";
import { asSchedule } from "../../schedule/model/targets.ts";
import { applyMove, locateStop } from "../model/stops.ts";
import type { StopMarker } from "../model/stops.ts";
import { createStore } from "../model/store.ts";
import type { MapCharactersStore } from "../model/store.ts";
import { PLACEMENT_KIND, SPOT_KIND } from "../model/whereabouts.ts";

import { PLACE_START, placeTool } from "./place.ts";
import type { PlaceState } from "./place.ts";
import { STOP_START, stopToolOver } from "./stops.ts";
import type { StopToolState } from "./stops.ts";

/** The seeds of the long run. */
const SEEDS = 300;

/** The seeds of this run. */
const RUN = seedRange(1, SEEDS, 30);

/** Steps per sequence. */
const STEPS = 150;

/** The map. */
const MAP = "019a0000-0000-7000-8000-0000000000aa";

/** A stored object of the fake map. */
interface Stored {
  readonly id: string;
  readonly kind: string;
  readonly at: WorldPoint;
  readonly name: string;
}

/** A fake of the map's tool actions over a list of stored objects. */
class FakeMap implements MapToolActions {
  /** The stored objects, in creation order. */
  readonly objects: Stored[] = [];
  /** The last selection. */
  selection: readonly ObjectRef[] = [];
  /** How often the tool asked to be left. */
  finished = 0;
  /** The last status. */
  status: string | null = null;
  /** Whether creating objects is refused, as on a locked layer. */
  refuse = false;
  /** The next object id. */
  private next = 1;

  /**
   * Adds an object.
   *
   * @param kind - its kind
   * @param at - where
   * @param name - its name
   * @returns its id
   */
  add(kind: string, at: WorldPoint, name = ""): string {
    const id = `o${String(this.next++)}`;
    this.objects.push({ id, kind, at, name });
    return id;
  }

  createObject(kind: string, shape: Parameters<MapToolActions["createObject"]>[1], options?: { readonly name?: string }): MapActionResult<ObjectRef> {
    if (this.refuse) return { ok: false, refusal: "The layer is locked" };
    if (shape.shape !== "point") return { ok: false, refusal: "Only points" };
    return { ok: true, value: { layerId: "l1", id: this.add(kind, shape.at, options?.name ?? "") } };
  }

  setProperty(ref: ObjectRef): MapActionResult<ObjectRef> {
    return { ok: true, value: ref };
  }

  updateObject(ref: ObjectRef): MapActionResult<ObjectRef> {
    return { ok: true, value: ref };
  }

  select(refs: readonly ObjectRef[]): void {
    this.selection = refs;
  }

  setStatus(text: string | null): void {
    this.status = text;
  }

  finish(): void {
    this.finished++;
  }

  objectsAt(point: WorldPoint): readonly ObjectView[] {
    return this.objects
      .filter((each) => Math.abs(each.at.x - point.x) <= 6 && Math.abs(each.at.y - point.y) <= 6)
      .reverse()
      .map((each) => this.view(each));
  }

  object(ref: ObjectRef): ObjectView | null {
    const found = this.objects.find((each) => each.id === ref.id);
    return found === undefined ? null : this.view(found);
  }

  /**
   * Shows a stored object as the map shows it to tools.
   *
   * @param stored - the object
   * @returns its view
   */
  private view(stored: Stored): ObjectView {
    const { at } = stored;
    return {
      ref: { layerId: "l1", id: stored.id },
      kind: stored.kind,
      className: "",
      name: stored.name,
      shape: "point",
      x: at.x,
      y: at.y,
      width: 0,
      height: 0,
      rotation: 0,
      points: [],
      properties: {},
    };
  }
}

/**
 * Makes an input event.
 *
 * @param kind - what happened
 * @param point - where, or `null`
 * @param over - what else differs
 * @returns the event
 */
function input(kind: MapInputKind, point: WorldPoint | null, over: { readonly moved?: boolean; readonly shift?: boolean } = {}): MapInputEvent {
  return {
    kind,
    point,
    raw: point,
    cell: point === null ? null : { x: Math.floor(point.x / 16), y: Math.floor(point.y / 16) },
    moved: over.moved ?? false,
    source: "pointer",
    modifiers: { shift: over.shift ?? false, ctrl: false, alt: false },
  };
}

/**
 * Makes a stop.
 *
 * @param id - its id
 * @param object - the object it stands at
 * @param minute - when the character leaves
 * @returns the stop
 */
function stop(id: string, object: string, minute: number): StopJson {
  return { id, at: { map: { document: MAP }, object }, time: { leaveAt: minute } };
}

/**
 * Makes a character's content with one plan of stops.
 *
 * @param stops - the stops
 * @returns the content
 */
function character(stops: readonly StopJson[]): CharacterJson {
  const schedule: ScheduleJson = {
    planSets: [{ id: "set", name: "Every day", when: { kind: "always" }, onNoPlan: "STAY_HOME", plans: [{ id: "plan", name: "Usual", when: { kind: "always" }, body: { stops } }] }],
  } as unknown as ScheduleJson;
  return { key: "c", values: { schedule: schedule as never } } as unknown as CharacterJson;
}

/**
 * Lists the stops of a character's content.
 *
 * @param content - the content
 * @returns its stops
 */
function stopsIn(content: CharacterJson): readonly StopJson[] {
  const schedule = asSchedule(content.values?.schedule);
  const plan = schedule?.planSets[0]?.plans[0];
  return plan !== undefined && "stops" in plan.body ? plan.body.stops : [];
}

/**
 * Publishes the markers the overlay would draw for the stored characters.
 *
 * @param shared - the shared state
 * @param map - the fake map
 * @param characters - the stored characters by id
 * @param borrowed - a stop drawn on the map that another document defines
 */
function publish(shared: MapCharactersStore, map: FakeMap, characters: ReadonlyMap<string, CharacterJson>, borrowed: StopMarker | null): void {
  const markers: StopMarker[] = [];
  for (const [id, content] of characters) {
    for (const each of stopsIn(content)) {
      const object = map.objects.find((stored) => stored.id === each.at.object);
      if (object === undefined) continue;
      const located = locateStop(asSchedule(content.values?.schedule), each.id);
      markers.push({
        character: id,
        name: `Name ${id}`,
        stop: each.id,
        place: `${MAP}#${object.id}`,
        point: object.at,
        home: located === null ? null : { kind: "own", plan: located.plan, stop: located.stop },
      });
    }
  }
  if (borrowed !== null) markers.push(borrowed);
  shared.update((state) => ({ ...state, map: MAP, markers }));
}

test("Escape leaves the place tool and clears its words", () => {
  const map = new FakeMap();
  const state = placeTool.onInput(input("hover", { x: 5, y: 5 }), PLACE_START, map);
  assert.equal(placeTool.onInput(input("cancel", null), state, map), PLACE_START);
  assert.equal(map.finished, 1);
  assert.equal(map.status, null);
  assert.equal(map.objects.length, 0);
});

test("a click places a character marker and selects it; Shift adds the next one to the selection", () => {
  const map = new FakeMap();
  let state: PlaceState = placeTool.onInput(input("release", { x: 10, y: 10 }), PLACE_START, map);
  assert.deepEqual(map.objects.map((each) => each.kind), [PLACEMENT_KIND]);
  assert.deepEqual(map.selection.map((ref) => ref.id), ["o1"]);
  state = placeTool.onInput(input("release", { x: 40, y: 10 }, { shift: true }), state, map);
  assert.deepEqual(map.selection.map((ref) => ref.id), ["o1", "o2"], "Shift adds");
  state = placeTool.onInput(input("apply", { x: 70, y: 10 }), state, map);
  assert.deepEqual(map.selection.map((ref) => ref.id), ["o3"], "without Shift the new one is the selection");
  assert.equal(map.finished, 0, "the tool stays chosen after placing");
  assert.deepEqual(state.placed.map((ref) => ref.id), ["o3"]);
});

test("a press that became a drag places nothing, and a refused placement says why", () => {
  const map = new FakeMap();
  placeTool.onInput(input("release", { x: 10, y: 10 }, { moved: true }), PLACE_START, map);
  assert.equal(map.objects.length, 0);
  map.refuse = true;
  placeTool.onInput(input("release", { x: 10, y: 10 }), PLACE_START, map);
  assert.equal(map.objects.length, 0);
  assert.equal(map.status, "The layer is locked");
});

test("walkthrough: drag a stop onto the well, then Escape mid-drag puts the next one back and writes nothing", () => {
  const map = new FakeMap();
  const bakery = map.add("core.world:passage", { x: 20, y: 20 }, "Bakery");
  const well = map.add("acme:well", { x: 100, y: 20 }, "Well");
  const characters = new Map([["baker", character([stop("s1", bakery, 480)])]]);
  const shared = createStore();
  publish(shared, map, characters, null);
  const tool = stopToolOver(shared);

  let state: StopToolState = tool.onInput(input("press", { x: 21, y: 19 }), tool.init(), map);
  assert.ok(state.drag !== null, "the press grabs the stop");
  state = tool.onInput(input("drag", { x: 60, y: 20 }), state, map);
  state = tool.onInput(input("release", { x: 100, y: 21 }, { moved: true }), state, map);
  assert.equal(state.drag, null);
  assert.equal(shared.get().moves.length, 1);
  const move = shared.get().moves[0];
  assert.ok(move !== undefined);
  const moved = applyMove(characters.get("baker") ?? character([]), move);
  assert.deepEqual(stopsIn(moved), [stop("s1", well, 480)]);
  characters.set("baker", moved);
  shared.update((now) => ({ ...now, moves: [] }));
  publish(shared, map, characters, null);

  state = tool.onInput(input("press", { x: 100, y: 20 }), state, map);
  state = tool.onInput(input("drag", { x: 200, y: 200 }), state, map);
  state = tool.onInput(input("cancel", null), state, map);
  assert.equal(state.drag, null, "Escape drops the drag");
  assert.equal(map.finished, 0, "Escape during a drag does not leave the tool");
  state = tool.onInput(input("release", { x: 200, y: 200 }, { moved: true }), state, map);
  assert.equal(shared.get().moves.length, 0, "nothing is written");
  assert.equal(map.objects.length, 2, "no spot is made");
  tool.onInput(input("cancel", null), state, map);
  assert.equal(map.finished, 1, "the next Escape leaves the tool");
});

test("a stop dropped on open ground stands on a new spot named after the character", () => {
  const map = new FakeMap();
  const bakery = map.add("core.world:passage", { x: 20, y: 20 });
  const shared = createStore();
  publish(shared, map, new Map([["baker", character([stop("s1", bakery, 480)])]]), null);
  const tool = stopToolOver(shared);
  const held = tool.onInput(input("press", { x: 20, y: 20 }), STOP_START, map);
  const dropped = tool.onInput(input("release", { x: 300, y: 300 }, { moved: true }), held, map);
  assert.equal(dropped.drag, null);
  assert.deepEqual(map.objects.at(-1), { id: "o2", kind: SPOT_KIND, at: { x: 300, y: 300 }, name: "Stop of Name baker" });
  assert.equal(shared.get().moves[0]?.object, "o2");
});

test("a stop from an archetype or another character is refused with the owner's name, and a click moves nothing", () => {
  const map = new FakeMap();
  const shared = createStore();
  const borrowed: StopMarker = { character: "baker", name: "Baker", stop: "x", place: `${MAP}#o9`, point: { x: 50, y: 50 }, home: { kind: "elsewhere", owner: "Townsfolk" } };
  publish(shared, map, new Map(), borrowed);
  const tool = stopToolOver(shared);
  const state = tool.onInput(input("press", { x: 50, y: 50 }), STOP_START, map);
  assert.equal(state.drag, null);
  assert.equal(map.status, "This stop comes from Townsfolk. Change it there.");
  const bakery = map.add("p", { x: 20, y: 20 });
  publish(shared, map, new Map([["baker", character([stop("s1", bakery, 480)])]]), null);
  const pressed = tool.onInput(input("press", { x: 20, y: 20 }), STOP_START, map);
  const clicked = tool.onInput(input("release", { x: 20, y: 20 }), pressed, map);
  assert.equal(clicked.drag, null);
  assert.equal(shared.get().moves.length, 0);
});

test("only the primary gestures change anything: hover, leave and finish never write", () => {
  const map = new FakeMap();
  const shared = createStore();
  const tool = stopToolOver(shared);
  for (const kind of ["hover", "leave", "finish"] as const) {
    placeTool.onInput(input(kind, { x: 1, y: 1 }), PLACE_START, map);
    tool.onInput(input(kind, { x: 1, y: 1 }), STOP_START, map);
  }
  assert.equal(map.objects.length, 0);
  assert.equal(shared.get().moves.length, 0);
  assert.equal(map.finished, 0);
});

/**
 * Makes a seeded source of numbers in [0, 1) (mulberry32).
 *
 * @param seed - the seed
 * @returns the source
 */
function prng(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

test(`no tool sequence loses or duplicates a stored object, placement or stop (${seedsTitle(RUN, SEEDS)})`, () => {
  const KINDS: readonly MapInputKind[] = ["hover", "leave", "press", "drag", "release", "apply", "cancel", "finish"];
  let applied = 0;
  let dropped = 0;
  for (const seed of RUN) {
    const random = prng(seed);
    const pick = <T>(list: readonly T[]): T => list[Math.floor(random() * list.length)] as T;
    const point = (): WorldPoint => ({ x: Math.floor(random() * 12) * 16, y: Math.floor(random() * 12) * 16 });
    const map = new FakeMap();
    const places = Array.from({ length: 4 }, () => map.add("acme:place", point()));
    const characters = new Map<string, CharacterJson>();
    for (const id of ["a", "b", "c"]) {
      characters.set(id, character(Array.from({ length: 1 + Math.floor(random() * 3) }, (_unused, index) => stop(`${id}${String(index)}`, pick(places), 60 * (index + 1)))));
    }
    const ids = [...characters].flatMap(([, content]) => stopsIn(content).map((each) => each.id)).sort();
    const shared = createStore();
    const borrowed: StopMarker = { character: "a", name: "A", stop: "z", place: `${MAP}#x`, point: point(), home: { kind: "elsewhere", owner: "Folk" } };
    publish(shared, map, characters, borrowed);
    const stops = stopToolOver(shared);
    let tool: "place" | "stops" = "place";
    let placeState: PlaceState = PLACE_START;
    let stopState: StopToolState = STOP_START;
    const written = new Map<string, string>();

    for (let step = 0; step < STEPS; step++) {
      const where = `seed ${String(seed)}, step ${String(step)}`;
      const objectsBefore = map.objects.map((each) => ({ ...each }));
      const movesBefore = shared.get().moves.length;
      const roll = random();
      if (roll < 0.05) {
        tool = tool === "place" ? "stops" : "place";
        placeState = PLACE_START;
        stopState = STOP_START;
      } else if (roll < 0.15) {
        // The writer saves the waiting moves, and the overlay shows the result.
        for (const move of shared.get().moves) {
          const before = characters.get(move.character);
          if (before === undefined) continue;
          const after = applyMove(before, move);
          if (after !== before) {
            written.set(`${move.character}/${move.stop}`, move.object);
            applied++;
          } else dropped++;
          characters.set(move.character, after);
        }
        shared.update((state) => ({ ...state, moves: [] }));
        publish(shared, map, characters, borrowed);
      } else if (roll < 0.18) {
        // Someone else changes a stop's time meanwhile; a move grabbed before it must not write over it.
        const id = pick([...characters.keys()]);
        const content = characters.get(id) ?? character([]);
        const list = stopsIn(content);
        const changed = list.map((each, index) => (index === 0 ? { ...each, time: { leaveAt: Math.floor(random() * 600) } } : each));
        const replaced = character(changed);
        characters.set(id, replaced);
        for (const each of changed) if (written.has(`${id}/${each.id}`)) written.set(`${id}/${each.id}`, each.at.object);
      } else {
        const kind = tool === "stops" && stopState.drag !== null && random() < 0.4 ? "release" : pick(KINDS);
        // Presses favor the stops on the map, releases the stored objects, so drags and drops happen often.
        const markers = shared.get().markers;
        const at =
          kind === "cancel" || kind === "finish"
            ? null
            : kind === "press" && markers.length > 0 && random() < 0.7
              ? pick(markers).point
              : kind === "release" && random() < 0.5
                ? pick(map.objects).at
                : point();
        const event = input(kind, at, { moved: random() < 0.7, shift: random() < 0.3 });
        map.refuse = random() < 0.1;
        const dragging = stopState.drag !== null;
        if (tool === "place") placeState = placeTool.onInput(event, placeState, map);
        else stopState = stops.onInput(event, stopState, map);
        if (tool === "stops" && kind === "cancel" && dragging) {
          assert.equal(shared.get().moves.length, movesBefore, `${where}: Escape mid-drag writes nothing`);
        }
      }

      // Stored objects are only ever added, never changed or removed.
      assert.deepEqual(map.objects.slice(0, objectsBefore.length), objectsBefore, `${where}: objects kept`);
      for (const added of map.objects.slice(objectsBefore.length)) {
        assert.ok([PLACEMENT_KIND, SPOT_KIND].includes(added.kind), `${where}: only placements and spots are made`);
      }
      assert.equal(new Set(map.objects.map((each) => each.id)).size, map.objects.length, `${where}: object ids unique`);
      // Every stop is still there exactly once, at an existing place.
      const now = [...characters].flatMap(([, content]) => stopsIn(content).map((each) => each.id)).sort();
      assert.deepEqual(now, ids, `${where}: stops kept`);
      for (const [id, content] of characters) {
        for (const each of stopsIn(content)) {
          assert.ok(map.objects.some((stored) => stored.id === each.at.object), `${where}: ${id}/${each.id} stands at an object`);
          const moved = written.get(`${id}/${each.id}`);
          if (moved !== undefined) assert.equal(each.at.object, moved, `${where}: ${id}/${each.id} where it was put`);
        }
      }
      // The selection names stored objects only, and the moves name stored targets.
      for (const ref of map.selection) assert.ok(map.objects.some((each) => each.id === ref.id), `${where}: selection exists`);
      for (const move of shared.get().moves) {
        assert.ok(map.objects.some((each) => each.id === move.object), `${where}: move target exists`);
        assert.notEqual(move.stop, "z", `${where}: a borrowed stop is never moved`);
      }
    }
  }
  // The sequences reach the cases that matter: moves written, and moves dropped because the stop changed meanwhile.
  assert.ok(applied > 0, `some moves were written (${String(applied)}, ${String(dropped)})`);
  assert.ok(dropped > 0, `some moves were dropped (${String(applied)}, ${String(dropped)})`);
});

test("a stop dropped where it stood goes back while a move of it waits, and not twice to the same place", () => {
  const map = new FakeMap();
  const bakery = map.add("core.world:passage", { x: 20, y: 20 }, "Bakery");
  const well = map.add("acme:well", { x: 100, y: 20 }, "Well");
  const shared = createStore();
  publish(shared, map, new Map([["baker", character([stop("s1", bakery, 480)])]]), null);
  const tool = stopToolOver(shared);
  let state: StopToolState = tool.init();
  const drag = (x: number): void => {
    state = tool.onInput(input("press", { x: 21, y: 19 }), state, map);
    state = tool.onInput(input("drag", { x: 60, y: 20 }), state, map);
    state = tool.onInput(input("release", { x, y: 20 }, { moved: true }), state, map);
  };
  for (const x of [20, 100, 100, 20]) drag(x);
  assert.deepEqual(shared.get().moves.map((move) => move.object), [well, bakery]);
});

test("a moved stop names the project of the map it was dragged on", () => {
  const map = new FakeMap();
  const bakery = map.add("core.world:passage", { x: 20, y: 20 }, "Bakery");
  map.add("acme:well", { x: 100, y: 20 }, "Well");
  const shared = createStore();
  publish(shared, map, new Map([["baker", character([stop("s1", bakery, 480)])]]), null);
  shared.update((now) => ({ ...now, project: "starling" }));
  const tool = stopToolOver(shared);
  let state: StopToolState = tool.onInput(input("press", { x: 21, y: 19 }), tool.init(), map);
  state = tool.onInput(input("drag", { x: 60, y: 20 }), state, map);
  tool.onInput(input("release", { x: 100, y: 21 }, { moved: true }), state, map);
  assert.equal(shared.get().moves[0]?.project, "starling");
  assert.equal(shared.get().moves[0]?.name, shared.get().markers[0]?.name);
  assert.ok(shared.get().moves[0]?.name);
});

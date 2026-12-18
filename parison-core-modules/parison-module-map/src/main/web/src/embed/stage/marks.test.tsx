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
 * Tests of the marks on an embedded stage: pointer and keyboard do the same, the right button still pans, Escape takes
 * a drag back whole, and every move that started ends once, also when the mark, the stage or the map goes away.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { StrictMode, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, beforeAll, describe, expect, test, vi } from "vitest";

import type { MapStageHandle, MapStageProps, StageMark, StageMarkEvent } from "../../api.ts";
import definition from "../../index.ts";
import { StageEnvironmentContext } from "../../view/context.ts";
import { chunk, fakeStage, MAP_CONTENT, SHEET } from "../../view/fixture.test-support.ts";

/** The map of the tests, 640 by 640 world pixels in cells of 16, on a stage of 320 by 240 that shows its top left. */
const MAP_ID = "019a0000-0000-7000-8000-0000000000a1";

/** The map's door, at 32, 32. */
const DOOR = { map: { document: MAP_ID }, object: "019a0000-0000-7000-8000-0000000000d1" };

/** The kind of the map's door, which makes it a place. */
const DOOR_KIND = {
  contributor: "acme.scene",
  data: { name: "door", displayName: { en: "Door" }, icon: "map-pin", shapes: ["point"], defaultShape: "point", tmxType: "door", location: true, schema: { name: "door", label: { en: "Door" }, fields: [] } },
};

/** The embedding module. */
const sceneModule = defineModule({ id: "acme.scene", views: [], contributions: [] });

/** Where Mira goes: the foot of cell 5, 5. */
const MIRA: StageMark = { id: "mira", at: { x: 88, y: 96 }, label: "Mira walks here", movable: true };

/** Another mark, far from the first. */
const JON: StageMark = { id: "jon", at: { x: 200, y: 160 }, label: "Jon waits here", kind: "via", movable: true };

/** A rendered stage with marks. */
interface Rendered {
  /** The view. */
  readonly view: Awaited<ReturnType<typeof renderView>>;
  /** What the embedder heard. */
  readonly heard: StageMarkEvent[];
  /** The keys of the object buckets read. */
  readonly reads: readonly string[];
  /**
   * Returns the stage's handle.
   *
   * @returns the handle
   */
  readonly stage: () => MapStageHandle;
  /**
   * Returns a mark's button.
   *
   * @param name - the mark's label
   * @returns the button
   */
  readonly mark: (name?: string) => HTMLElement;
  /**
   * Changes the stage's properties.
   *
   * @param props - the properties that change
   */
  readonly change: (props: Partial<MapStageProps>) => void;
  /** Takes the stage away. */
  readonly hide: () => void;
}

/**
 * Renders a stage with marks in another module's view.
 *
 * @param props - the stage's properties beside its map and label
 * @param strict - whether React mounts everything twice
 * @returns the stage
 */
async function renderMarks(props: Partial<MapStageProps> = {}, strict = false): Promise<Rendered> {
  const env = fakeStage();
  const heard: StageMarkEvent[] = [];
  let handle: MapStageHandle | null = null;
  let update: (props: Partial<MapStageProps>) => void = () => undefined;
  let close: () => void = () => undefined;
  const given: Partial<MapStageProps> = {
    marks: [MIRA, JON],
    camera: { center: { x: 160, y: 120 }, zoom: 1 },
    onMark: (event) => heard.push(event),
    onStage: (stage) => (handle = stage ?? handle),
    ...props,
  };
  /**
   * The embedder's view.
   *
   * @returns the view
   */
  function SceneView(): ReactElement | null {
    const [extra, setExtra] = useState(given);
    const [shown, setShown] = useState(true);
    update = (next) => setExtra((current) => ({ ...current, ...next }));
    close = () => setShown(false);
    const outlet = shown ? (
      <StageEnvironmentContext value={env}>
        <ProvidedOutlet slot="core.map/stage@1" props={{ map: MAP_ID, label: "Stage", ...extra }} fallback={<p>The stage failed</p>} />
      </StageEnvironmentContext>
    ) : null;
    return strict ? <StrictMode>{outlet}</StrictMode> : outlet;
  }
  const host = createFakeHost({ modules: [definition], assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }], extensions: { "core.map/object-kinds@1": [DOOR_KIND] } });
  const reads: string[] = [];
  const server = host.server as unknown as { readParts(documentId: string, request: { readonly keys: readonly string[] }, signal?: AbortSignal): Promise<unknown> };
  const readParts = server.readParts.bind(server);
  server.readParts = (documentId, request, signal) => {
    reads.push(...request.keys.filter((key) => key.startsWith("objects/")));
    return readParts(documentId, request, signal);
  };
  const view = await renderView(SceneView, {
    documentType: documentType<unknown>("acme.scene", "scene"),
    content: {},
    module: sceneModule,
    host,
    projectWork: [{ id: MAP_ID, module: "core.map", type: "map", name: "Village", parted: true, content: MAP_CONTENT }],
  });
  await view.host.clock.advance(0);
  await waitFor(() => expect(handle?.toScreen({ x: 10, y: 20 })).toEqual({ x: 10, y: 20 }), { timeout: patience(5000) });
  return {
    view,
    heard,
    reads,
    stage: () => {
      if (handle === null) {
        throw new Error("no stage");
      }
      return handle;
    },
    mark: (name = MIRA.label) => view.getByRole("button", { name }),
    change: (next) => act(() => update(next)),
    hide: () => act(() => close()),
  };
}

/**
 * Waits a moment.
 *
 * @param ms - how long, in milliseconds
 */
async function wait(ms = 80): Promise<void> {
  await act(() => new Promise((resolve) => setTimeout(resolve, ms)));
}

/**
 * Presses a mouse button on an element and moves it.
 *
 * @param element - the element
 * @param from - where it is pressed
 * @param to - the points it moves over
 * @param button - the button
 */
function press(element: HTMLElement, from: readonly [number, number], to: readonly (readonly [number, number])[], button = 0): void {
  const buttons = button === 0 ? 1 : button === 2 ? 2 : 4;
  fireEvent.pointerDown(element, { pointerId: 1, pointerType: "mouse", isPrimary: true, button, buttons, clientX: from[0], clientY: from[1] });
  for (const [clientX, clientY] of to) {
    fireEvent.pointerMove(element, { pointerId: 1, pointerType: "mouse", isPrimary: true, buttons, clientX, clientY });
  }
}

/**
 * Lets go of the mouse button.
 *
 * @param at - where
 */
function letGo(at: readonly [number, number]): void {
  fireEvent.pointerUp(document.body, { pointerId: 1, pointerType: "mouse", isPrimary: true, button: 0, buttons: 0, clientX: at[0], clientY: at[1] });
}

/**
 * Returns the types of events, with the cell of a move or drop.
 *
 * @param events - the events
 * @returns one text per event
 */
function told(events: readonly StageMarkEvent[]): readonly string[] {
  return events.map((event) => ("to" in event ? `${event.type} ${event.id} ${String(event.to.cell?.x)},${String(event.to.cell?.y)}` : `${event.type} ${event.id}`));
}

// The stage's code is loaded when a stage is first shown, which takes long on a busy machine.
beforeAll(() => import("../MapStageEmbed.tsx"), patience(60_000));

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("the pointer", () => {
  test.each([false, true])("selects with a click, and moves by cells with a drag that goes on outside the mark (strict mode: %s)", async (strict) => {
    const { heard, mark } = await renderMarks({}, strict);
    press(mark(), [88, 96], []);
    letGo([88, 96]);
    expect(heard).toEqual([{ type: "select", id: "mira" }]);
    expect(document.activeElement).toBe(mark());
    heard.length = 0;
    press(mark(), [90, 93], [[91, 93], [106, 93], [107, 94]]);
    fireEvent.pointerMove(document.body, { pointerId: 1, pointerType: "mouse", buttons: 1, clientX: 122, clientY: 109 });
    expect(mark().style.translate).toBe("120px 112px");
    letGo([122, 109]);
    expect(told(heard)).toEqual(["move mira 6,5", "move mira 7,6", "drop mira 7,6"]);
    expect(heard.at(-1)).toEqual({ type: "drop", id: "mira", to: { at: { x: 120, y: 112 }, cell: { x: 7, y: 6 }, place: null } });
    // Without an answer to the drop, `marks` counts again.
    expect(mark().style.translate).toBe("88px 96px");
  });

  test.each([1, 2])("button %i on a mark pans the map and does nothing to the mark", async (button) => {
    const { heard, mark, stage } = await renderMarks({ marks: [{ ...MIRA, selected: true }] });
    const before = stage().toScreen({ x: 88, y: 96 });
    press(mark(), [88, 96], [[68, 86], [48, 76]], button);
    fireEvent.pointerUp(mark(), { pointerId: 1, button, clientX: 48, clientY: 76 });
    expect(stage().toScreen({ x: 88, y: 96 })).toEqual({ x: (before?.x ?? 0) - 40, y: (before?.y ?? 0) - 20 });
    expect(mark().style.translate).toBe("48px 76px");
    expect(heard).toEqual([]);
  });

  test("Escape in the middle of a drag takes it back whole: one cancel, and the rest of the drag does nothing", async () => {
    const { heard, mark, view } = await renderMarks();
    const outer = vi.fn();
    document.addEventListener("keydown", outer);
    press(mark(), [88, 96], [[104, 96], [120, 96]]);
    fireEvent.keyDown(document.body, { key: "Escape" });
    document.removeEventListener("keydown", outer);
    expect(outer).not.toHaveBeenCalled();
    expect(mark().style.translate).toBe("88px 96px");
    fireEvent.pointerMove(mark(), { pointerId: 1, pointerType: "mouse", buttons: 1, clientX: 160, clientY: 96 });
    letGo([160, 96]);
    fireEvent.click(mark(), { detail: 1 });
    expect(told(heard)).toEqual(["move mira 6,5", "move mira 7,5", "cancel mira"]);
    expect(view.getByText("Mira walks here is back where it was")).toBeTruthy();
  });

  test("Escape before the first move ends the press without a word", async () => {
    const { heard, mark } = await renderMarks();
    press(mark(), [88, 96], []);
    fireEvent.keyDown(document.body, { key: "Escape" });
    letGo([88, 96]);
    expect(heard).toEqual([]);
  });

  test("a mark that may not be moved is only selected, and a drag over it does nothing", async () => {
    const { heard, mark } = await renderMarks({ marks: [{ ...MIRA, movable: false }] });
    press(mark(), [88, 96], [[150, 96]]);
    letGo([150, 96]);
    fireEvent.keyDown(mark(), { key: "Enter" });
    expect(told(heard)).toEqual(["select mira"]);
  });

  test("a press the browser ends takes the move back; one whose release was missed sets it down", async () => {
    const { heard, mark } = await renderMarks();
    press(mark(), [88, 96], [[104, 96]]);
    fireEvent.pointerCancel(mark(), { pointerId: 1 });
    press(mark(), [88, 96], [[104, 96]]);
    fireEvent.pointerMove(document.body, { pointerId: 1, pointerType: "mouse", buttons: 0, clientX: 200, clientY: 96 });
    expect(told(heard)).toEqual(["move mira 6,5", "cancel mira", "move mira 6,5", "drop mira 6,5"]);
  });

  test("Ctrl moves freely by the pixel, as long as it is held", async () => {
    const { heard, mark } = await renderMarks();
    press(mark(), [88, 96], [[93, 97]]);
    expect(heard).toEqual([]);
    fireEvent.keyDown(document.body, { key: "Control", ctrlKey: true });
    expect(heard.at(-1)).toEqual({ type: "move", id: "mira", to: { at: { x: 93, y: 97 }, cell: { x: 5, y: 6 }, place: null } });
    fireEvent.keyUp(document.body, { key: "Control" });
    letGo([93, 97]);
    expect(heard.at(-1)).toMatchObject({ type: "drop", to: { at: { x: 88, y: 96 } } });
  });

  test("a drag that leaves the stage keeps the mark at its edge", async () => {
    const { heard, mark, stage } = await renderMarks();
    press(mark(), [88, 96], [[104, 96], [104, -5000]]);
    const drop = heard.at(-1);
    expect(drop?.type === "move" ? Math.abs(stage().toScreen(drop.to.at)?.y ?? Infinity) : Infinity).toBeLessThanOrEqual(16);
    letGo([104, -5000]);
  });

  test("the view follows a mark held at the edge, and the mark stays under the hand", async () => {
    const { heard, mark, stage } = await renderMarks();
    press(mark(), [88, 96], [[200, 100], [318, 100]]);
    await wait(400);
    const moved = stage().toWorld({ x: 0, y: 0 })?.x ?? 0;
    expect(moved).toBeGreaterThan(0);
    letGo([318, 100]);
    const drop = heard.at(-1);
    const { x } = stage().toWorld({ x: 318, y: 0 }) ?? { x: 0 };
    expect(drop?.type === "drop" ? Math.abs(drop.to.at.x - x) : Infinity).toBeLessThanOrEqual(8);
    const still = stage().toWorld({ x: 0, y: 0 });
    await wait(100);
    expect(stage().toWorld({ x: 0, y: 0 })).toEqual(still);
  });
});

describe("places", () => {
  test("a mark settles on a named place by pointer and by key, and says its name", async () => {
    const { heard, mark, view } = await renderMarks({ marks: [{ ...MIRA, snap: "place" }] });
    await wait();
    press(mark(), [88, 96], [[38, 36]]);
    expect(mark().textContent).toContain("Bakery door");
    letGo([38, 36]);
    expect(heard.at(-1)).toEqual({ type: "drop", id: "mira", to: { at: { x: 32, y: 32 }, cell: { x: 2, y: 2 }, place: DOOR } });
    expect(view.getByText("Mira walks here set down: Bakery door")).toBeTruthy();
    for (const key of ["ArrowLeft", "ArrowLeft", "ArrowLeft", "ArrowUp", "ArrowUp", "ArrowUp"]) {
      fireEvent.keyDown(mark(), { key });
    }
    expect(heard.at(-1)).toMatchObject({ type: "move", to: { place: DOOR } });
    fireEvent.keyDown(mark(), { key: "ArrowRight" });
    expect(heard.at(-1)).toMatchObject({ type: "move", to: { cell: { x: 3, y: 2 }, place: null } });
  });

  test("the kinds to settle on can be narrowed, down to none", async () => {
    const { heard, mark, change } = await renderMarks({ marks: [{ ...MIRA, snap: "place" }], places: [] });
    await wait();
    press(mark(), [88, 96], [[38, 36]]);
    letGo([38, 36]);
    expect(heard.at(-1)).toMatchObject({ type: "drop", to: { place: null } });
    change({ places: ["acme.scene:door"] });
    press(mark(), [88, 96], [[38, 36]]);
    letGo([38, 36]);
    expect(heard.at(-1)).toMatchObject({ type: "drop", to: { place: DOOR } });
  });

  test("places are read only when a mark settles on them, only around the view and only once", async () => {
    const { reads, change, stage } = await renderMarks({ layers: ["ground"] });
    await wait();
    const before = stage().toWorld({ x: 0, y: 0 });
    expect(reads).toEqual([]);
    change({ marks: [{ ...MIRA, snap: "place" }, JON] });
    await wait();
    expect(reads).toEqual(["objects/places/0,0"]);
    fireEvent.wheel(document.querySelector("[data-stage-marks]") as HTMLElement, { deltaY: -200, clientX: 0, clientY: 0 });
    await wait();
    expect(stage().toWorld({ x: 100, y: 0 })).not.toEqual({ x: (before?.x ?? 0) + 100, y: 0 });
    expect(reads).toHaveLength(1);
  });

  test("a place moved by somebody else is found at its new spot", async () => {
    const { heard, mark, view } = await renderMarks({ marks: [{ ...MIRA, snap: "place" }] });
    await wait();
    act(() => view.host.server.editPart(MAP_ID, "objects/places/0,0", (content) => ({ ...(content as object), [DOOR.object]: { x: 150, y: 40, tmxId: 1, order: "00000", name: "Bakery door", type: "door" } })));
    await wait(200);
    press(mark(), [88, 96], [[150, 44]]);
    letGo([150, 44]);
    expect(heard.at(-1)).toEqual({ type: "drop", id: "mira", to: { at: { x: 150, y: 40 }, cell: { x: 9, y: 2 }, place: DOOR } });
  });
});

describe("the keyboard", () => {
  test("arrows move, Enter sets down, Escape takes back, and each is said", async () => {
    const { heard, mark, view } = await renderMarks();
    act(() => mark().focus());
    fireEvent.keyDown(mark(), { key: "ArrowRight" });
    fireEvent.keyDown(mark(), { key: "ArrowDown", shiftKey: true });
    expect(view.getByText("Mira walks here: Cell 6, 10")).toBeTruthy();
    fireEvent.keyDown(mark(), { key: "Enter" });
    expect(view.getByText("Mira walks here set down: Cell 6, 10")).toBeTruthy();
    expect(told(heard)).toEqual(["move mira 6,5", "move mira 6,10", "drop mira 6,10"]);
    heard.length = 0;
    fireEvent.keyDown(mark(), { key: "ArrowLeft", altKey: true });
    expect(heard.at(-1)).toMatchObject({ to: { at: { x: 87, y: 96 } } });
    fireEvent.keyDown(mark(), { key: "Escape" });
    expect(told(heard)).toEqual(["move mira 5,5", "cancel mira"]);
    expect(document.activeElement).toBe(mark());
    fireEvent.keyDown(mark(), { key: "Enter" });
    expect(heard.at(-1)).toEqual({ type: "select", id: "mira" });
    fireEvent.keyDown(mark(), { key: "Escape" });
    expect(document.activeElement).toBe(view.getByRole("application", { name: "Stage" }));
  });

  test("a mark the keys moved is set down when the focus leaves it", async () => {
    const { heard, mark } = await renderMarks();
    act(() => mark().focus());
    fireEvent.keyDown(mark(), { key: "ArrowRight" });
    act(() => mark(JON.label).focus());
    expect(told(heard)).toEqual(["move mira 6,5", "drop mira 6,5"]);
    fireEvent.keyDown(mark(JON.label), { key: "ArrowRight" });
    press(mark(), [88, 96], []);
    letGo([88, 96]);
    expect(told(heard).slice(2)).toEqual(["move jon 13,9", "drop jon 13,9", "select mira"]);
  });

  test("the marks are buttons in their order, with their state and their keys, and zoom keys still reach the stage", async () => {
    const { view, mark, stage } = await renderMarks({ marks: [JON, { ...MIRA, selected: true }, { ...MIRA, id: "fix", label: "Fixed", movable: false }, { ...MIRA, label: "Twice" }, { ...JON, id: "nan", label: "Nowhere", at: { x: Number.NaN, y: 0 } }] });
    const buttons = [...view.getByRole("application", { name: "Points on the map" }).querySelectorAll("button")];
    expect(buttons.map((button) => [button.getAttribute("aria-label"), button.getAttribute("aria-pressed")])).toEqual([[JON.label, "false"], [MIRA.label, "true"], ["Fixed", "false"]]);
    expect(document.getElementById(mark().getAttribute("aria-describedby") ?? "")?.textContent).toContain("Escape takes the move back");
    expect(buttons[2]?.hasAttribute("aria-describedby")).toBe(false);
    fireEvent.keyDown(mark(), { key: "+" });
    const a = stage().toScreen({ x: 0, y: 0 });
    const b = stage().toScreen({ x: 100, y: 0 });
    expect((b?.x ?? 0) - (a?.x ?? 0)).toBeGreaterThan(100);
  });

  test("a mark out of view is reached with Tab and brought into view, and the view follows the keys", async () => {
    const { mark, stage } = await renderMarks({ marks: [{ ...MIRA, at: { x: 600, y: 480 } }] });
    expect(mark().dataset.away).toBe("true");
    act(() => mark().focus());
    expect(mark().dataset.away).toBe("false");
    expect(stage().toScreen({ x: 600, y: 480 })?.x).toBeLessThanOrEqual(320);
    for (let step = 0; step < 4; step++) {
      fireEvent.keyDown(mark(), { key: "ArrowLeft", shiftKey: true });
    }
    expect(stage().toScreen({ x: 280, y: 480 })?.x).toBeGreaterThanOrEqual(0);
  });

  test("a stage one only looks at still has its marks, and is no picture to a screen reader", async () => {
    const { view, heard, mark, change } = await renderMarks({ interactive: "none" });
    expect(view.getByRole("group", { name: "Stage" })).toBeTruthy();
    fireEvent.keyDown(mark(), { key: "ArrowRight" });
    fireEvent.keyDown(mark(), { key: "Enter" });
    expect(told(heard)).toEqual(["move mira 6,5", "drop mira 6,5"]);
    change({ marks: [] });
    expect(view.getByRole("img", { name: "Stage" })).toBeTruthy();
  });

  test("picking a cell and taking a mark do not mix", async () => {
    const onPick = vi.fn();
    const { heard, mark } = await renderMarks({ interactive: "pick", onPick });
    press(mark(), [88, 96], []);
    letGo([88, 96]);
    fireEvent.keyDown(mark(), { key: "Enter" });
    expect(onPick).not.toHaveBeenCalled();
    expect(told(heard)).toEqual(["select mira", "select mira"]);
  });
});

describe("what happens meanwhile", () => {
  test("other marks, an edited map and a new position under the hand leave a drag alone", async () => {
    const { heard, mark, change, view } = await renderMarks();
    press(mark(), [88, 96], [[104, 96]]);
    change({ marks: [JON, { ...MIRA, at: { x: 8, y: 16 } }] });
    act(() => view.host.server.editPart(MAP_ID, "tiles/ground/0,0", () => chunk({ 5: 7 })));
    await wait();
    expect(mark().style.translate).toBe("104px 96px");
    fireEvent.pointerMove(document.body, { pointerId: 1, pointerType: "mouse", buttons: 1, clientX: 120, clientY: 96 });
    letGo([120, 96]);
    expect(told(heard)).toEqual(["move mira 6,5", "move mira 7,5", "drop mira 7,5"]);
  });

  test.each(["pointer", "keys"])("a mark that goes away under the %s takes its move back, once", async (by) => {
    for (const end of ["gone", "fixed", "all gone", "stage"] as const) {
      const { heard, mark, change, hide } = await renderMarks();
      if (by === "pointer") {
        press(mark(), [88, 96], [[104, 96]]);
      } else {
        act(() => mark().focus());
        fireEvent.keyDown(mark(), { key: "ArrowRight" });
      }
      if (end === "stage") {
        hide();
      } else {
        change({ marks: end === "gone" ? [JON] : end === "fixed" ? [{ ...MIRA, movable: false }] : [] });
      }
      letGo([200, 96]);
      expect(told(heard), end).toEqual(["move mira 6,5", "cancel mira"]);
      cleanup();
    }
  });

  test("a map deleted under a drag takes the move back", async () => {
    const { heard, mark, view } = await renderMarks();
    press(mark(), [88, 96], [[104, 96]]);
    act(() => view.host.server.remove(MAP_ID));
    await waitFor(() => expect(told(heard)).toEqual(["move mira 6,5", "cancel mira"]));
    letGo([200, 96]);
    expect(heard).toHaveLength(2);
  });

  test("without anybody who hears, nothing moves", async () => {
    const { mark } = await renderMarks({ onMark: undefined } as unknown as Partial<MapStageProps>);
    press(mark(), [88, 96], [[104, 96]]);
    expect(mark().style.translate).toBe("88px 96px");
    letGo([104, 96]);
  });
});

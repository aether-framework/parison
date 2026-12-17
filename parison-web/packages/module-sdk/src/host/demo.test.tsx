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
 * Tests of the live demo contract: the shell's rules for a demo, finding targets by role and name or marker, and
 * playing a script with real events in a sealed frame. The fixtures are a map editor's, not Translation's.
 *
 * @packageDocumentation
 */

import { act, cleanup, render } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { defineModule } from "../define/define.ts";
import { demo, DEMO_LIMITS, type DemoStep } from "../define/demo.ts";
import { createFakeHost, fakeHostBridge } from "../testing/fakeHost.ts";
import { renderDemo } from "../testing/renderDemo.ts";
import { activeBridge } from "./bridge-helpers.ts";
import { checkDemo, DemoError, demoMillis, demoName, findDemoTarget, guardDemoScrolling, playDemo, type DemoPointer } from "./demo.ts";
import { createDemoHost } from "./demoStage.ts";
import { HostProvider } from "./provider.ts";

afterEach(cleanup);

/**
 * Loads nothing; the rules only look at the shape.
 *
 * @returns a component that renders nothing
 */
const load = async (): Promise<() => null> => () => null;

/**
 * Reads a key as itself, and a function in English.
 *
 * @param text - the demo text
 * @returns the words
 */
const read = (text: string | ((language: string) => string)): string => (typeof text === "function" ? text("en") : text);

/**
 * Waits without the wall clock: a turn of the event loop.
 *
 * @returns a promise that settles on the next turn
 */
const wait = (): Promise<void> => new Promise((resolve) => setTimeout(resolve, 0));

/**
 * Runs a script against a rendered element.
 *
 * @param root - the frame
 * @param steps - the script
 * @param mode - play or still
 * @returns the outcome and every pointer drawn
 */
async function run(root: HTMLElement, steps: readonly DemoStep[], mode: "play" | "still" = "play"): Promise<{ status: string; pointer: DemoPointer[] }> {
  const pointer: DemoPointer[] = [];
  let status = "";
  await act(async () => {
    status = (await playDemo({ root, steps, read, mode, onPointer: (at) => pointer.push(at), signal: new AbortController().signal, wait })).status;
  });
  return { status, pointer };
}

describe("checkDemo", () => {
  it("accepts a script within the bounds", () => {
    expect(checkDemo({ load, steps: [demo.pointTo(demo.role("button", "map.fill")), demo.click(), demo.still(), demo.hold(1500)], zoom: 2, size: { width: 640, height: 400 } })).toEqual([]);
  });

  it("names every broken rule", () => {
    const problems = checkDemo({
      load: "nope",
      steps: [
        demo.click(),
        demo.hold(99),
        demo.hold(4001),
        { kind: "wiggle" },
        demo.pointTo(demo.marker("not a marker!")),
        demo.press("Space" as "Enter"),
        demo.still(),
        demo.still(),
      ],
      size: { width: 100, height: 4000 },
      zoom: 4,
      documents: Array.from({ length: 17 }, () => ({ type: "map", content: {} })),
    });
    expect(problems).toEqual([
      "load is not a function",
      "step 1: click comes before any pointTo",
      "step 2: a hold lasts 100 to 4000 milliseconds",
      "step 3: a hold lasts 100 to 4000 milliseconds",
      'step 4: the kind "wiggle" is not a step of this shell',
      "step 5: the marker is not a short word",
      'step 6: the key "Space" is not Enter, Escape or Tab',
      "it marks 2 still frames; one at most",
      "the width is not between 240 and 1440 pixels",
      "the height is not between 240 and 1440 pixels",
      "the zoom is not between 1 and 3",
      "documents is not a list of at most 16 documents",
    ]);
  });

  it("takes only small images of a kind a browser shows", () => {
    const png = { id: "sheet", name: "sheet.png", width: 4, height: 4, bytes: Uint8Array.of(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 13) };
    const steps = [demo.still()];
    expect(checkDemo({ load, steps, assets: [png] })).toEqual([]);
    expect(
      checkDemo({
        load,
        steps,
        assets: [
          { ...png, id: "" },
          { ...png, id: "big", bytes: new Uint8Array(DEMO_LIMITS.assetBytes + 1) },
          { ...png, id: "vector", mediaType: "image/svg+xml" },
        ],
      }),
    ).toEqual([
      "asset 0 has no id",
      `asset 1 is not an image of at most ${String(DEMO_LIMITS.assetBytes)} bytes`,
      "asset 2 is not a PNG, JPEG, GIF or WebP image",
    ]);
    expect(
      checkDemo({
        load,
        steps,
        assets: [
          { ...png, id: "fake", bytes: new TextEncoder().encode("<svg onload=alert(1)>") },
          { ...png, id: "other", mediaType: "image/jpeg" },
          png,
          png,
        ],
      }),
    ).toEqual(["asset 0 holds no image/png bytes", "asset 1 holds no image/jpeg bytes", "asset 3 has the id of an earlier asset"]);
  });

  it("bounds the length of a pass and the number of steps", () => {
    const holds = Array.from({ length: 4 }, () => demo.hold(4000));
    expect(demoMillis([demo.pointTo(demo.marker("a")), demo.click(), demo.type("x"), demo.press("Enter"), demo.still(), demo.hold(500)])).toBe(600 + 300 + 1200 + 300 + 500);
    expect(checkDemo({ load, steps: holds })).toEqual([`a pass lasts 16000 milliseconds, more than ${DEMO_LIMITS.passMillis}`]);
    expect(checkDemo({ load, steps: Array.from({ length: 25 }, () => demo.still()) })[0]).toBe("it has 25 steps, more than 24");
    expect(checkDemo(null)).toEqual(["a demo is an object with load and steps"]);
  });
});

describe("finding targets", () => {
  it("finds by role and the exact name first, then the first name that goes on", () => {
    const { container } = render(
      <div>
        <button type="button">
          Fill area <span>Ctrl+F</span>
        </button>
        <button type="button">Fill area with tiles</button>
        <button type="button" aria-hidden="true">Erase</button>
        <label>
          Tile name <input />
        </label>
        <div role="gridcell" data-demo="harbor@de" />
      </div>,
    );
    const root = container.firstElementChild as HTMLElement;

    expect(findDemoTarget(root, demo.role("button", "Fill area"), read)?.textContent).toBe("Fill area Ctrl+F");
    expect(findDemoTarget(root, demo.role("button", "Fill area with tiles"), read)?.textContent).toBe("Fill area with tiles");
    expect(findDemoTarget(root, demo.role("button", "Erase"), read)).toBeNull();
    expect(findDemoTarget(root, demo.role("textbox", () => "Tile name"), read)?.tagName).toBe("INPUT");
    expect(findDemoTarget(root, demo.marker((language) => `harbor@${language === "en" ? "de" : "ja"}`), read)?.getAttribute("role")).toBe("gridcell");
    expect(demoName(root.querySelector("input") as Element)).toBe("Tile name");
  });
});

/**
 * A small map editor's palette: a button that opens a name field, and the field.
 *
 * @returns the palette
 */
function Palette(): ReactElement {
  const [open, setOpen] = useState(false);
  const [name, setName] = useState("");
  const [saved, setSaved] = useState<string | null>(null);
  return (
    <div>
      <button onClick={() => setOpen(true)}>New tile</button>
      {open ? (
        <input
          aria-label="Tile name"
          value={name}
          onChange={(event) => setName(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === "Enter") {
              setSaved(name);
            }
          }}
        />
      ) : null}
      {saved === null ? null : <p>Saved {saved}</p>}
      <a href="/elsewhere">Help</a>
    </div>
  );
}

describe("playDemo", () => {
  const steps = [
    demo.pointTo(demo.role("button", "New tile")),
    demo.click(),
    demo.pointTo(demo.role("textbox", "Tile name")),
    demo.type(() => "Sand"),
    demo.press("Enter"),
    demo.still(),
    demo.hold(1000),
  ];

  it("clicks, types and presses the real elements, so the real result appears", async () => {
    const { container, getByText } = render(<Palette />);

    const { status, pointer } = await run(container, steps);

    expect(status).toBe("done");
    expect(getByText("Saved Sand")).toBeTruthy();
    expect(pointer.filter((at) => at.pressed)).toHaveLength(1);
    expect(pointer.some((at) => at.visible)).toBe(true);
  });

  it("runs to the still frame without a pointer in still mode", async () => {
    const { container, getByText } = render(<Palette />);

    const { status, pointer } = await run(container, steps, "still");

    expect(status).toBe("done");
    expect(getByText("Saved Sand")).toBeTruthy();
    expect(pointer).toEqual([]);
  });

  it("fails with the step that found nothing", async () => {
    const { container } = render(<Palette />);
    let failure: unknown = null;
    await act(async () => {
      await playDemo({ root: container, steps: [demo.pointTo(demo.role("button", "Bucket"))], read, mode: "play", signal: new AbortController().signal, wait }).catch((error: unknown) => {
        failure = error;
      });
    });

    expect(failure).toBeInstanceOf(DemoError);
    expect((failure as Error).message).toBe('step 1 (pointTo): nothing in the frame matches a button named "Bucket"');
  });

  it("stops when the signal stops it", async () => {
    const { container } = render(<Palette />);
    const controller = new AbortController();
    controller.abort();

    const outcome = await playDemo({ root: container, steps, read, mode: "play", signal: controller.signal, wait });

    expect(outcome.status).toBe("stopped");
  });

  it("seals the frame: no surrounding form is submitted, no box around it toggled, no link followed", async () => {
    const submitted = vi.fn((event: Event) => event.preventDefault());
    const toggled = vi.fn();
    const focused = vi.fn();
    let followed: boolean | null = null;
    const { container } = render(
      <form onSubmit={(event) => submitted(event.nativeEvent)}>
        <label>
          <input type="checkbox" onChange={toggled} onFocus={focused} />
          <span data-frame="">
            <Palette />
            <span role="gridcell" data-demo="cell" />
          </span>
        </label>
      </form>,
    );
    const frame = container.querySelector("[data-frame]") as HTMLElement;
    frame.addEventListener("click", (event) => {
      if ((event.target as Element).tagName === "A") {
        followed = !event.defaultPrevented;
      }
    });

    await run(frame, [
      demo.pointTo(demo.role("button", "New tile")),
      demo.click(),
      demo.pointTo(demo.marker("cell")),
      demo.click(2),
      demo.pointTo(demo.role("link", "Help")),
      demo.click(),
    ]);

    expect(submitted).not.toHaveBeenCalled();
    expect(toggled).not.toHaveBeenCalled();
    expect((container.querySelector("input[type=checkbox]") as HTMLInputElement).checked).toBe(false);
    expect(followed).toBe(false);
    expect(focused).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(document.body);
  });
});

describe("renderDemo", () => {
  /** A map editor's palette as a module contributes it. */
  const maps = defineModule({
    id: "acme.maps",
    views: [],
    contributions: [
      // Written as the data contribute() returns, since this package's own tests do not see the slot's type.
      { slot: "shell/demo@1", id: "new-tile", value: { load: async () => Palette, steps: [demo.pointTo(demo.role("button", "New tile")), demo.click(), demo.still(), demo.hold(500)] } },
      { slot: "shell/demo@1", id: "broken", value: { load: async () => Palette, steps: [demo.click()] } },
    ],
  });

  it("plays a module's demo on the demo host as the shell does", async () => {
    const run = await renderDemo(maps, "new-tile");

    expect((await run.play()).status).toBe("done");
    expect(run.getByRole("textbox", { name: "Tile name" })).toBeTruthy();
    expect(run.content()).toBeUndefined();
  });

  it("never becomes the host that code outside React reaches while it plays", () => {
    const shell = fakeHostBridge(createFakeHost({ language: "de" }));
    const run = createDemoHost({ module: maps, id: "new-tile", demo: { load: async () => Palette, steps: [] }, language: "en" });
    const { unmount } = render(<HostProvider bridge={shell}>{run.stage(<Palette />)}</HostProvider>);

    expect(activeBridge()).toBe(shell);
    unmount();
    expect(activeBridge()).toBeNull();
  });

  it("refuses a demo that is not contributed or breaks a rule", async () => {
    await expect(renderDemo(maps, "missing")).rejects.toThrow('renderDemo: acme.maps contributes no demo "missing" to shell/demo@1.');
    await expect(renderDemo(maps, "broken")).rejects.toThrow("renderDemo: the demo acme.maps:broken breaks the shell's rules: step 1: click comes before any pointTo");
  });
});

describe("labels around the frame", () => {
  it("keeps a click on a plain element from activating a label around the frame, which would focus and scroll to its box", async () => {
    const outcomes: Record<string, boolean> = {};
    const { container } = render(
      <label>
        <input type="checkbox" />
        <span data-frame="">
          <Palette />
          <span role="gridcell" data-demo="cell" />
        </span>
      </label>,
    );
    const frame = container.querySelector("[data-frame]") as HTMLElement;
    document.addEventListener("click", (event) => {
      const target = event.target as Element;
      if (frame.contains(target)) {
        outcomes[target.getAttribute("role") ?? target.tagName.toLowerCase()] = event.defaultPrevented;
      }
    });

    await run(frame, [
      demo.pointTo(demo.marker("cell")),
      demo.click(),
      demo.pointTo(demo.role("button", "New tile")),
      demo.click(),
    ]);

    expect(outcomes.gridcell).toBe(true);
    expect(outcomes.button).toBe(false);
    expect((container.querySelector("input[type=checkbox]") as HTMLInputElement).checked).toBe(false);
  });
});

describe("scrolling", () => {
  it("keeps a real view in a demo frame from scrolling the page, and leaves every other element alone", () => {
    const scrolled: Element[] = [];
    const focused: (FocusOptions | undefined)[] = [];
    const scrollIntoView = Element.prototype.scrollIntoView;
    const focus = HTMLElement.prototype.focus;
    Element.prototype.scrollIntoView = function (this: Element): void {
      scrolled.push(this);
    };
    HTMLElement.prototype.focus = function (this: HTMLElement, options?: FocusOptions): void {
      focused.push(options);
    };
    try {
      guardDemoScrolling();
      guardDemoScrolling();
      const frame = document.createElement("div");
      frame.setAttribute("data-demo-frame", "");
      const cell = document.createElement("button");
      frame.append(cell);
      const outside = document.createElement("button");
      document.body.append(frame, outside);

      cell.scrollIntoView({ block: "nearest" });
      outside.scrollIntoView({ block: "nearest" });
      cell.focus();
      outside.focus();

      expect(scrolled).toEqual([outside]);
      expect(focused).toEqual([{ preventScroll: true }, undefined]);
      frame.remove();
      outside.remove();
    } finally {
      Element.prototype.scrollIntoView = scrollIntoView;
      HTMLElement.prototype.focus = focus;
    }
  });
});

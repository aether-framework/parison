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
 * Tests of a module's illustration in the page: built from the checked tree only, colored by layer, prefixed per
 * copy, decorative unless named, and still while it should not move.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import type { Illustration as IllustrationData, IllustrationNode, ModuleInfo } from "@/api/types";
import { Illustration } from "@/components/illustration/Illustration";
import { MotionProvider } from "@/components/illustration/motion";
import { buildPicture } from "@/components/illustration/picture";
import { clearResources } from "@/data/resource";

/**
 * Builds an element of a picture.
 *
 * @param name - the element name
 * @param attributes - its attributes
 * @param children - its children
 * @returns the element
 */
function node(name: string, attributes: Record<string, string> = {}, children: IllustrationNode[] = []): IllustrationNode {
  return { name, attributes, children };
}

/** A map editor's picture: a wash, a tile in ink, a spawn point in accent with a gradient reference into the file. */
const PICTURE = node("svg", { viewBox: "0 0 160 100" }, [
  node("defs", {}, [node("clipPath", { id: "frame" }, [node("rect", { width: "160", height: "100", fill: "#fff" })])]),
  node("g", { "data-layer": "wash", "clip-path": "url(#frame)" }, [node("rect", { x: "8", y: "8", width: "144", height: "84", fill: "#000", opacity: "0.35" })]),
  node("g", { "data-layer": "ink", "data-scene": "tile" }, [node("rect", { x: "80", y: "37", width: "32", height: "26", fill: "none", stroke: "#123", onclick: "alert(1)" })]),
  node("g", { "data-layer": "accent", "data-scene": "spawn" }, [node("circle", { cx: "96", cy: "49", r: "6" })]),
  node("foreignObject", {}, [node("rect")]),
  node("image", { href: "https://example.com/x.png" }),
]);

/** The map editor as the server lists it. */
const MODULE: Pick<ModuleInfo, "illustrations"> = {
  illustrations: [{ name: "place-objects", url: "/api/v1/modules/acme.tilemap/illustrations/place-objects", scene: true }],
};

/** The checked illustration the server serves. */
const SERVED: IllustrationData = {
  module: "acme.tilemap",
  name: "place-objects",
  picture: PICTURE,
  scene: {
    steps: [
      { kind: "pointTo", layer: "tile", millis: 600 },
      { kind: "click", millis: 300 },
      { kind: "layerIn", layer: "spawn", millis: 400 },
      { kind: "still", millis: 0 },
      { kind: "hold", millis: 1000 },
    ],
    millis: 2300,
    stillAfter: 3,
    hiddenAtStart: ["spawn"],
  },
};

vi.mock("@/api/illustrations", async (original) => ({
  ...(await original<typeof import("@/api/illustrations")>()),
  getIllustration: () => Promise.resolve(SERVED),
}));

afterEach(() => {
  cleanup();
  clearResources();
});

describe("buildPicture", () => {
  const svg = buildPicture(document, PICTURE, "copy1");

  it("makes only allowed elements and attributes", () => {
    expect(svg).not.toBeNull();
    expect(svg?.querySelector("foreignObject")).toBeNull();
    expect(svg?.querySelector("image")).toBeNull();
    expect(svg?.querySelector("[onclick]")).toBeNull();
  });

  it("prefixes ids and the references to them", () => {
    expect(svg?.querySelector("clipPath")?.getAttribute("id")).toBe("copy1-frame");
    expect(svg?.querySelector("[data-layer=wash]")?.getAttribute("clip-path")).toBe("url(#copy1-frame)");
  });

  it("keeps quoted references into the picture, and drops values a CSS escape could hide a reference in", () => {
    const quoted = buildPicture(
      document,
      {
        name: "svg",
        attributes: { viewBox: "0 0 10 10" },
        children: [
          { name: "clipPath", attributes: { id: "c" }, children: [{ name: "rect", attributes: { width: "5", height: "5" }, children: [] }] },
          { name: "g", attributes: { "data-layer": "ink", "clip-path": "url('#c')" }, children: [] },
          { name: "g", attributes: { "data-layer": "wash", mask: 'url( "#c" )' }, children: [] },
          { name: "mask", attributes: { id: "m" }, children: [{ name: "rect", attributes: { width: "5", height: "5", fill: "\\75rl(/api/v1/me)" }, children: [] }] },
          { name: "g", attributes: { "data-layer": "accent", mask: "\\75 rl(https://example.org/x.png)" }, children: [] },
        ],
      },
      "p",
    );
    expect(quoted?.querySelector("[data-layer=ink]")?.getAttribute("clip-path")).toBe("url(#p-c)");
    expect(quoted?.querySelector("[data-layer=wash]")?.getAttribute("mask")).toBe("url(#p-c)");
    expect(quoted?.querySelector("mask rect")?.getAttribute("fill")).toBeNull();
    expect(quoted?.querySelector("[data-layer=accent]")?.getAttribute("mask")).toBeNull();
  });

  it("colors every shape by its layer and leaves none and masks alone", () => {
    const [wash, tile, spawn] = [...(svg?.querySelectorAll("[data-layer] > *") ?? [])] as SVGElement[];
    expect(wash?.style.getPropertyValue("fill")).toBe("var(--illustration-wash)");
    expect(wash?.getAttribute("opacity")).toBe("0.35");
    expect(tile?.getAttribute("fill")).toBe("none");
    expect(tile?.style.getPropertyValue("stroke")).toBe("var(--illustration-ink)");
    expect((svg?.querySelector("[data-layer=accent]") as SVGElement | null)?.style.getPropertyValue("fill")).toBe("var(--illustration-accent)");
    expect(spawn?.style.getPropertyValue("fill")).toBe("");
    expect(svg?.querySelector("clipPath rect")?.getAttribute("fill")).toBe("#fff");
  });

  it("refuses a root that is not an svg", () => {
    expect(buildPicture(document, node("g"), "x")).toBeNull();
  });
});

describe("Illustration", () => {
  it("is decoration unless it is named, and two copies keep apart", async () => {
    render(
      <MotionProvider>
        <Illustration module={MODULE} name="place-objects" color="var(--identity-1)" />
        <Illustration module={MODULE} name="place-objects" color="var(--identity-1)" label="A spawn point placed on a tile" />
      </MotionProvider>,
    );
    await waitFor(() => expect(document.querySelectorAll("svg").length).toBe(2));
    const [first, second] = [...document.querySelectorAll("clipPath")].map((clip) => clip.getAttribute("id"));
    expect(first).not.toBe(second);
    expect(screen.getByRole("img", { name: "A spawn point placed on a tile" })).toBeTruthy();
    expect(document.querySelector("[data-illustration][aria-hidden=true]")).not.toBeNull();
  });

  it("shows the still frame while it does not play", async () => {
    render(
      <MotionProvider>
        <Illustration module={MODULE} name="place-objects" color="var(--identity-1)" />
      </MotionProvider>,
    );
    await waitFor(() => expect(document.querySelector("svg")).not.toBeNull());
    const host = document.querySelector("[data-illustration]");
    expect(host?.getAttribute("data-playing")).toBe("false");
    const spawn = document.querySelector("[data-scene=spawn]")?.parentElement as SVGElement | null;
    expect(spawn?.style.opacity).toBe("1");
  });

  it("keeps the pointer and its presses within the picture's ground", async () => {
    const view = render(
      <MotionProvider>
        <Illustration module={MODULE} name="place-objects" color="var(--identity-1)" />
      </MotionProvider>,
    );
    await waitFor(() => expect(document.querySelector("svg")).not.toBeNull());
    // Without a way to measure the ground, the stage is the picture's viewBox.
    const stage = document.querySelector("svg > g[data-stage]");
    expect(stage).not.toBeNull();
    const id = /^url\(#(.+)\)$/.exec(stage?.getAttribute("clip-path") ?? "")?.[1] ?? "";
    const frame = [...document.querySelectorAll("svg > clipPath")].find((clip) => clip.getAttribute("id") === id)?.querySelector("rect");
    expect([frame?.getAttribute("x"), frame?.getAttribute("y"), frame?.getAttribute("width"), frame?.getAttribute("height")]).toEqual(["0", "0", "160", "100"]);
    view.unmount();

    // Measured, the stage is the wash's ground with its rounded corners.
    const measure = function (this: Element): { x: number; y: number; width: number; height: number } {
      return this.getAttribute("data-layer") === "wash" ? { x: 8, y: 8, width: 144, height: 84 } : { x: 80, y: 37, width: 32, height: 26 };
    };
    const original = Object.getOwnPropertyDescriptor(SVGGraphicsElement.prototype, "getBBox") ?? { value: undefined, configurable: true, writable: true };
    Object.defineProperty(SVGGraphicsElement.prototype, "getBBox", { value: measure, configurable: true });
    try {
      render(
        <MotionProvider>
          <Illustration module={MODULE} name="place-objects" color="var(--identity-1)" />
        </MotionProvider>,
      );
      await waitFor(() => expect(document.querySelector("svg > g[data-stage]")).not.toBeNull());
      // The pointer and the ring of its press play on the stage, not on the picture itself.
      const measuredStage = document.querySelector("svg > g[data-stage]");
      expect(measuredStage?.querySelector("path")).not.toBeNull();
      expect(measuredStage?.querySelector("circle")).not.toBeNull();
      expect(document.querySelectorAll("svg > path, svg > circle")).toHaveLength(0);
      const measured = document.querySelector("svg > clipPath:last-of-type rect");
      expect([measured?.getAttribute("x"), measured?.getAttribute("y"), measured?.getAttribute("width"), measured?.getAttribute("rx")]).toEqual(["8", "8", "144", "8"]);
    } finally {
      Object.defineProperty(SVGGraphicsElement.prototype, "getBBox", original);
    }
  });

  it("plays only while asked to, and never while the motion is paused", async () => {
    window.localStorage.setItem("parison.motionPaused", "true");
    try {
      const view = render(
        <MotionProvider>
          <Illustration module={MODULE} name="place-objects" color="var(--identity-1)" playing />
        </MotionProvider>,
      );
      await waitFor(() => expect(document.querySelector("svg")).not.toBeNull());
      expect(document.querySelector("[data-illustration]")?.getAttribute("data-playing")).toBe("false");
      view.unmount();
    } finally {
      window.localStorage.removeItem("parison.motionPaused");
    }
    render(
      <MotionProvider>
        <Illustration module={MODULE} name="place-objects" color="var(--identity-1)" playing />
      </MotionProvider>,
    );
    await waitFor(() => expect(document.querySelector("[data-illustration]")?.getAttribute("data-playing")).toBe("true"));
  });

  it("draws nothing for a name the module does not declare", () => {
    render(<Illustration module={MODULE} name="unknown" color="var(--identity-1)" />);
    expect(document.querySelector("svg")).toBeNull();
  });
});

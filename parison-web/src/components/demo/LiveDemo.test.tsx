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
 * Tests of the live demo player and Parison's own demos: the sealed, scaled frame, the still frame while it does not
 * play, pause and reduced motion, the fallback on every kind of failure, no request to the server, and each of
 * Parison's demos reaching its result on its real screen.
 *
 * @packageDocumentation
 */

import { contribute, defineModule, demo, type DemoContribution } from "@parison/module-sdk";
import { playDemo } from "@parison/module-sdk/host";
import { act, cleanup, render, screen, waitFor } from "@testing-library/react";
import i18n from "i18next";
import { useState, type ReactElement } from "react";
import { MemoryRouter } from "react-router";
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";

import { DemoPicture, forgetDemoFailures } from "@/components/demo/DemoPicture";
import { LiveDemo, type DemoSource } from "@/components/demo/LiveDemo";
import { useInLiveDemo } from "@/components/demo/liveDemoScope";
import { SHELL_DEMOS } from "@/components/demo/shellDemos";
import { MotionProvider } from "@/components/illustration/motion";
import "@/i18n/i18n";
import { patience } from "@parison/module-sdk/testing";

vi.mock("@/session/session", () => ({
  useUser: () => ({ username: "lina", displayName: "Lina", administrator: false }),
}));

/** Whether the system asks for less motion, as the tests set it. */
let reduced = false;

/** The page's fetch, which no demo may call. */
const fetches = vi.fn(() => Promise.reject(new Error("no request may leave a demo")));

beforeAll(() => {
  Object.defineProperty(HTMLElement.prototype, "clientWidth", { configurable: true, get: () => 300 });
  vi.stubGlobal("fetch", fetches);
  vi.stubGlobal("matchMedia", (query: string) => ({
    matches: query.includes("reduce") ? reduced : false,
    media: query,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }));
  // A browser that can make passkeys, as the account's section asks before it offers one.
  vi.stubGlobal("PublicKeyCredential", function PublicKeyCredential() {});
});

afterAll(() => {
  delete (HTMLElement.prototype as { clientWidth?: number }).clientWidth;
  vi.unstubAllGlobals();
});

beforeEach(async () => {
  reduced = false;
  fetches.mockClear();
  forgetDemoFailures();
  window.localStorage.clear();
  await i18n.changeLanguage("en");
});

afterEach(cleanup);

/**
 * A map editor's palette: a button that opens a name field.
 *
 * @returns the palette
 */
function Palette(): ReactElement {
  const [open, setOpen] = useState(false);
  return (
    <div>
      <button onClick={() => setOpen(true)}>New tile</button>
      {open ? <input aria-label="Tile name" /> : null}
    </div>
  );
}

/** The map editor's demo. */
const PALETTE: DemoContribution = {
  load: async () => Palette,
  size: { width: 600, height: 375 },
  steps: [demo.pointTo(demo.role("button", "New tile")), demo.click(), demo.still(), demo.hold(800)],
};

/**
 * Makes a module's demo source for the map editor.
 *
 * @param value - the demo
 * @returns the source
 */
function source(value: DemoContribution): DemoSource {
  const module = defineModule({ id: "acme.maps", views: [], contributions: [contribute("shell/demo@1", "palette", value)] });
  return { key: "acme.maps:palette", demo: value, module };
}

/**
 * Renders a demo in a card with the page's motion.
 *
 * @param demoSource - the demo
 * @param playing - whether it should play
 * @returns the render result
 */
function card(demoSource: DemoSource | null, playing = false): ReturnType<typeof render> {
  return render(
    <MemoryRouter>
      <MotionProvider>
        <DemoPicture source={demoSource} playing={playing} fallback={<span data-testid="illustration" />} />
      </MotionProvider>
    </MemoryRouter>,
  );
}

describe("the player", () => {
  it("renders the real view in a sealed frame scaled to the card, and shows its result as a still", async () => {
    const { container } = card(source(PALETTE));

    const field = await screen.findByRole("textbox", { name: "Tile name", hidden: true });
    const player = container.querySelector("[data-demo-player]") as HTMLElement;
    const frame = container.querySelector("[data-demo-frame]") as HTMLElement;
    expect(player.getAttribute("aria-hidden")).toBe("true");
    expect(player.dataset["playing"]).toBe("false");
    expect(frame.hasAttribute("inert")).toBe(true);
    expect(frame.className).toContain("pointer-events-none");
    expect(frame.style.transform).toBe("scale(0.5)");
    expect(frame.contains(document.activeElement)).toBe(false);
    expect(field).toBeTruthy();
    expect(fetches).not.toHaveBeenCalled();
  });

  it("plays only while it is the playing card, and not while paused or with less motion", async () => {
    const playing = card(source(PALETTE), true);
    await waitFor(() => expect(playing.container.querySelector("[data-demo-player]")?.getAttribute("data-playing")).toBe("true"));
    cleanup();

    window.localStorage.setItem("parison.motionPaused", "true");
    const paused = card(source(PALETTE), true);
    await waitFor(() => expect(paused.container.querySelector("[data-demo-player]")).not.toBeNull());
    expect(paused.container.querySelector("[data-demo-player]")?.getAttribute("data-playing")).toBe("false");
    cleanup();

    window.localStorage.clear();
    reduced = true;
    const calm = card(source(PALETTE), true);
    await screen.findByRole("textbox", { name: "Tile name", hidden: true });
    expect(calm.container.querySelector("[data-demo-player]")?.getAttribute("data-playing")).toBe("false");
  });

  it("plays only while the card is on the screen, and shows its still frame out of sight", async () => {
    /** The observers the player made, to tell them where the card is. */
    const observers: ((entries: { readonly isIntersecting: boolean }[]) => void)[] = [];
    const original = globalThis.IntersectionObserver;
    vi.stubGlobal(
      "IntersectionObserver",
      class {
        /**
         * Keeps the callback.
         *
         * @param callback - what to tell
         */
        constructor(callback: (entries: { readonly isIntersecting: boolean }[]) => void) {
          observers.push(callback);
        }
        /** Watches nothing. */
        observe(): void {}
        /** Stops nothing. */
        disconnect(): void {}
      },
    );
    try {
      const { container } = card(source(PALETTE), true);
      const player = (): string | null | undefined => container.querySelector("[data-demo-player]")?.getAttribute("data-playing");
      await waitFor(() => expect(player()).toBe("true"));

      act(() => observers.forEach((tell) => tell([{ isIntersecting: false }])));
      expect(player()).toBe("false");
      expect(await screen.findByRole("textbox", { name: "Tile name", hidden: true })).toBeTruthy();

      act(() => observers.forEach((tell) => tell([{ isIntersecting: true }])));
      expect(player()).toBe("true");
    } finally {
      vi.stubGlobal("IntersectionObserver", original);
    }
  });

  it("tells the view it plays in a demo, and nothing outside the frame", async () => {
    /**
     * A view that says whether it renders in a demo.
     *
     * @returns a button that says it
     */
    function Scoped(): ReactElement {
      return <button>{useInLiveDemo() ? "In a demo" : "On the page"}</button>;
    }
    render(
      <MemoryRouter>
        <MotionProvider>
          <Scoped />
          <DemoPicture source={source({ ...PALETTE, load: async () => Scoped, steps: [demo.still()] })} playing={false} fallback={null} />
        </MotionProvider>
      </MemoryRouter>,
    );
    expect(await screen.findByRole("button", { name: "In a demo", hidden: true })).toBeTruthy();
    expect(screen.getByRole("button", { name: "On the page" })).toBeTruthy();
  });

  it("silences what the view would announce, at first and whatever it adds or changes later", async () => {
    /**
     * A view that announces what the script does, like a map that tells how many tiles it painted.
     *
     * @returns a button that announces, its regions and one that appears later
     */
    function Announcing(): ReactElement {
      const [painted, setPainted] = useState(false);
      return (
        <div>
          <button onClick={() => setPainted(true)}>Paint</button>
          <p aria-live={painted ? "assertive" : "polite"}>{painted ? "19 tiles painted" : "Ready"}</p>
          <p role="status">Saved</p>
          <output>3</output>
          {painted ? <p role="alert">Undo it with Ctrl+Z</p> : null}
        </div>
      );
    }
    const { container } = card(source({ ...PALETTE, load: async () => Announcing, steps: [demo.pointTo(demo.role("button", "Paint")), demo.click(), demo.still()] }));

    expect(await screen.findByText("19 tiles painted")).toBeTruthy();
    await waitFor(() => {
      const regions = [...container.querySelectorAll("[data-demo-frame] :is([aria-live], [role=status], [role=alert], output)")];
      expect(regions).toHaveLength(4);
      expect(regions.map((region) => region.getAttribute("aria-live"))).toEqual(["off", "off", "off", "off"]);
    });
  });

  it("zooms into the place the script points at", async () => {
    const { container } = card(source({ ...PALETTE, zoom: 2 }));

    await screen.findByRole("textbox", { name: "Tile name", hidden: true });
    expect((container.querySelector("[data-demo-frame]") as HTMLElement).style.transform).toMatch(/^translate\(.*\) scale\(1\)$/);
  });

  it("shows the illustration when the demo breaks a rule, cannot load, throws, or finds no target", async () => {
    const broken: readonly DemoContribution[] = [
      { ...PALETTE, steps: [demo.click()] },
      { ...PALETTE, load: () => Promise.reject(new Error("bundle gone")) },
      {
        ...PALETTE,
        load: async () =>
          function Throws(): ReactElement {
            throw new Error("view broke");
          },
      },
      { ...PALETTE, steps: [demo.pointTo(demo.role("button", "Bucket")), demo.click()] },
    ];
    const silence = vi.spyOn(console, "error").mockImplementation(() => undefined);
    const warn = vi.spyOn(console, "warn").mockImplementation(() => undefined);
    for (const value of broken) {
      forgetDemoFailures();
      card(source(value));
      expect(await screen.findByTestId("illustration", undefined, { timeout: patience(4_000) })).toBeTruthy();
      cleanup();
    }
    silence.mockRestore();
    warn.mockRestore();
  });

  it("shows the illustration when the component does not load in time", async () => {
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    const warn = vi.spyOn(console, "warn").mockImplementation(() => undefined);
    try {
      render(
        <MemoryRouter>
          <LiveDemo source={source({ ...PALETTE, load: () => new Promise(() => undefined) })} playing={false} fallback={<span data-testid="late" />} />
        </MemoryRouter>,
      );
      await act(async () => {
        await vi.advanceTimersByTimeAsync(5_001);
      });
      expect(screen.getByTestId("late")).toBeTruthy();
    } finally {
      warn.mockRestore();
      vi.useRealTimers();
    }
  });

  it("shows the illustration without a demo", () => {
    card(null);

    expect(screen.getByTestId("illustration")).toBeTruthy();
  });
});

describe("Parison's own demos", () => {
  for (const language of ["en", "de", "ja"]) {
    it(`each reaches its result on its real screen (${language})`, async () => {
      await i18n.changeLanguage(language);
      for (const [name, value] of Object.entries(SHELL_DEMOS)) {
        const View = await value.load();
        const { container } = render(
          <MemoryRouter>
            <View />
          </MemoryRouter>,
        );
        let status = "";
        await act(async () => {
          status = (
            await playDemo({
              root: container,
              steps: value.steps,
              read: (text) => (typeof text === "function" ? text(language) : i18n.t(text)),
              mode: "play",
              signal: new AbortController().signal,
              wait: () => new Promise((resolve) => setTimeout(resolve, 0)),
            })
          ).status;
        });
        expect(status, name).toBe("done");
        if (name === "add-passkey") {
          expect(screen.getByRole("textbox", { name: i18n.t("factors.passkeyName") })).toBeTruthy();
        } else {
          expect(container.querySelectorAll("input[type=checkbox]:checked"), name).toHaveLength(2);
        }
        cleanup();
      }
      expect(fetches).not.toHaveBeenCalled();
    });
  }
});

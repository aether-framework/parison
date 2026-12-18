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
 * Tests what another module's view gets from the Characters module's real definition in the fake host: the service,
 * the figure and the field, with a character that is there, gone, damaged and out of reach.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet, useService } from "@parison/module-sdk";
import type { DocumentViewDefinition } from "@parison/module-sdk";
import { createFakeHost, fakeService, patience, renderView } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, waitFor } from "@testing-library/react";
import { useState, useSyncExternalStore } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { RigJson } from "../appearance/compose/compose.ts";
import npc from "../index.ts";

import { CharacterFigure } from "./CharacterFigure.tsx";
import { figureOf } from "./model/figure.ts";
import type { CharacterInfo, CharactersService } from "./types.ts";

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

/** A character that is there. */
const MIRA = "019a0000-0000-7000-8000-00000000a001";

/** A character whose content is none. */
const DAMAGED = "019a0000-0000-7000-8000-00000000a002";

/** No character. */
const GONE = "019a0000-0000-7000-8000-00000000a003";

/** The character the scene starts with. */
let start: string | null = MIRA;

/**
 * A scene of another module: the field, the figure of its choice and what the service says of it.
 *
 * @returns the scene
 */
function SceneView(): ReactElement {
  const [actor, setActor] = useState(start);
  const characters = useService("core.npc/characters@1", "^1.0");
  const figure = useSyncExternalStore(characters?.subscribe ?? (() => () => undefined), () => (actor === null ? null : (characters?.figure(actor) ?? null)));
  return (
    <div>
      <ProvidedOutlet slot="core.npc/character-field@1" props={{ value: actor, onChange: setActor, label: "Actor" }} absent={<p>No characters</p>} />
      {actor === null ? null : <ProvidedOutlet slot="core.npc/figure@1" props={{ character: actor }} absent={<p>No figure</p>} />}
      <output aria-label="actor">{actor ?? "none"}</output>
      <output aria-label="state">{figure === null ? "nothing" : figure.state === "ready" ? `ready ${String(figure.value.gap)}` : figure.state}</output>
    </div>
  );
}

/** The scene's document type. */
const SCENE = documentType<object>("acme.scene", "scene");

/** The scene's view. */
const sceneView: DocumentViewDefinition<object> = { id: "scene", documentType: SCENE, load: async () => SceneView };

/** The other module. */
const scenes = defineModule({ id: "acme.scene", views: [sceneView as DocumentViewDefinition<unknown>] });

/**
 * Renders the scene over a project with a character and a damaged one.
 *
 * @param actor - the character it starts with
 * @param prepare - sets the server up before the scene opens
 * @returns the host and the view
 */
async function scene(actor: string | null, prepare: (host: ReturnType<typeof createFakeHost>) => void = () => undefined): Promise<{ readonly host: ReturnType<typeof createFakeHost>; readonly view: Awaited<ReturnType<typeof renderView>> }> {
  start = actor;
  const strings = fakeService("core.translation/strings@1", { find: () => Promise.resolve([]), string: () => Promise.resolve(null), subscribe: () => () => undefined } as never);
  const host = createFakeHost({ modules: [npc, strings] });
  prepare(host);
  const view = await renderView(sceneView, {
    content: {},
    host,
    module: scenes,
    projectWork: [
      { id: MIRA, module: "core.npc", type: "character", name: "Mira", content: { key: "mira" } },
      { id: DAMAGED, module: "core.npc", type: "character", name: "Broken", content: 7 },
    ],
  });
  return { host, view };
}

describe("the characters in another module's view", () => {
  test("shows a character without a look by its initials and says why there is no figure", async () => {
    const { view } = await scene(MIRA);
    await waitFor(() => expect(view.getByLabelText("state").textContent).toBe("ready look"));
    await waitFor(() => expect(view.getAllByRole("img", { name: "Mira" })).toHaveLength(2));
    await waitFor(() => expect((view.getByLabelText("Actor") as HTMLInputElement).value).toBe("Mira"));
  });

  test("tells a character that is gone from one that is damaged, and keeps the choice", async () => {
    for (const [actor, state, words] of [[GONE, "missing", /gone or hidden/u], [DAMAGED, "unreadable", /could not be read/u]] as const) {
      const { view } = await scene(actor);
      await waitFor(() => expect(view.getByLabelText("state").textContent).toBe(state));
      await waitFor(() => expect(view.getByText(words)).toBeTruthy());
      expect(view.getAllByRole("img", { name: words })).toHaveLength(2);
      expect(view.getByLabelText("actor").textContent).toBe(actor);
      expect((view.getByLabelText("Actor") as HTMLInputElement).value).not.toContain("019a");
      cleanup();
    }
  });

  test("tells a character of a newer version from one the connection lost, and reads the lost one again on request", async () => {
    // Every read of a document is refused; what the server says of its parts then tells the two apart.
    const refuse = (problem: "data-version" | "network", parts: boolean) => (host: ReturnType<typeof createFakeHost>): void => {
      for (let turn = 0; turn < 12; turn++) {
        host.server.failNext("read", { problem, status: problem === "network" ? 0 : 409 });
        if (parts) host.server.failNext("parts", { problem, status: 0 });
      }
    };
    const newer = await scene(MIRA, refuse("data-version", false));
    await waitFor(() => expect(newer.view.getByLabelText("state").textContent).toBe("unreadable"));
    cleanup();
    const lost = await scene(MIRA, refuse("network", true));
    await waitFor(() => expect(lost.view.getByLabelText("state").textContent).toBe("failed"));
    for (let turn = 0; turn < 12 && lost.view.getByLabelText("state").textContent !== "ready look"; turn++) {
      const again = lost.view.queryByRole("button", { name: "Try again" });
      if (again !== null) fireEvent.click(again);
      await new Promise((resolve) => setTimeout(resolve, 50));
    }
    expect(lost.view.getByLabelText("state").textContent).toBe("ready look");
  });

  test("clears the choice and puts the focus into the field", async () => {
    const { view } = await scene(MIRA);
    fireEvent.click(await view.findByRole("button", { name: "Clear Actor" }));
    await waitFor(() => expect(view.getByLabelText("actor").textContent).toBe("none"));
    expect(document.activeElement).toBe(view.getByLabelText("Actor"));
  });

  test("follows a change of the project, a character deleted while it is shown included", async () => {
    const { host, view } = await scene(MIRA);
    await waitFor(() => expect(view.getByLabelText("state").textContent).toBe("ready look"));
    host.server.remove(MIRA);
    await waitFor(() => expect(view.getByLabelText("state").textContent).toBe("missing"), { timeout: patience(5000) });
  });
});

describe("the moving figure", () => {
  /** A rig whose walk has two frames of 20 milliseconds. */
  const RIG = {
    frameWidth: 8, frameHeight: 8, columns: 2, foot: { x: 0, y: 6, width: 8, height: 2 },
    directions: [{ key: "south", name: "South" }],
    animations: [{ key: "walk", name: "Walk", first: 0, frames: 2, durations: [20], directions: ["south"], loop: true }],
  } as unknown as RigJson;

  /**
   * Plays a walk for a while.
   *
   * @param reducedMotion - whether the person wants less motion
   * @returns where in the sheet each drawing was cut
   */
  async function walk(reducedMotion: boolean): Promise<number[]> {
    const cuts: number[] = [];
    const context = { clearRect: () => undefined, drawImage: (...values: unknown[]) => cuts.push(values[1] as number) };
    vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockReturnValue(context as never);
    const info = { state: "ready", value: { id: MIRA, name: "Mira", nameText: null, face: null, expressions: [], outfits: [] } satisfies CharacterInfo } as const;
    const figure = { state: "ready", value: figureOf({ image: document.createElement("canvas"), rig: RIG }, null) } as const;
    const service: CharactersService = { list: () => ({ state: "ready", value: [info.value] }), get: () => info, figure: () => figure, subscribe: () => () => undefined };
    const host = createFakeHost({ modules: [fakeService("core.npc/characters@1", service)], theme: { reducedMotion } });
    const view = await renderView({ id: "scene", documentType: SCENE, load: async () => () => <CharacterFigure character={MIRA} animation="walk" /> }, { content: {}, host, module: scenes });
    await waitFor(() => expect(view.getByRole("img", { name: "Mira" })).toBeTruthy());
    await waitFor(() => expect(cuts.length).toBeGreaterThan(0));
    await new Promise((resolve) => setTimeout(resolve, 150));
    return cuts;
  }

  test("plays its animation", async () => {
    expect(new Set(await walk(false))).toEqual(new Set([0, 8]));
  });

  test("stands still for people who want less motion", async () => {
    expect(new Set(await walk(true))).toEqual(new Set([0]));
  });
});

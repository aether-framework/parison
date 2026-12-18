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
 * Tests of contribution slots end to end, with a map editor sketch that opens slots and two modules that contribute to
 * them, rendered against the fake host.
 *
 * @packageDocumentation
 */

import { act, cleanup } from "@testing-library/react";
import type { ComponentType, ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { DocumentViewDefinition } from "../contracts/module.ts";
import { defineModule, documentType } from "../define/define.ts";
import { defineMessages } from "../context/i18n.ts";
import { contribute, ContributionOutlet, defineSlot, useModule, useSlot } from "./slots.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { patience } from "../testing/patience.ts";
import { renderContribution } from "../testing/renderContribution.ts";
import { renderView } from "../testing/renderView.ts";

/** What a map's object type gives the map editor. */
interface ObjectType {
  /** The name people read. */
  readonly title: string;
  /**
   * Loads the marker component.
   *
   * @returns the component
   */
  readonly load: () => Promise<ComponentType<{ readonly tile: string }>>;
}

/** What a map's brush gives the map editor. */
interface Brush {
  /** The brush's name. */
  readonly name: string;
}

declare module "../contracts/slots.ts" {
  interface SlotTypes {
    "acme.tilemap/object-types@1": ObjectType;
    "acme.tilemap/object-types@2": ObjectType;
    "acme.tilemap/brush@1": Brush;
    "acme.tilemap/layer@1": Brush;
  }
}

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

/** The map document type. */
const MAP = documentType<{ readonly tiles: readonly string[] }>("acme.tilemap", "map");

/**
 * The map editor: one marker per contributed object type, on the first tile, and the brush in use.
 *
 * @returns the view
 */
function MapView(): ReactElement {
  const types = useSlot("acme.tilemap/object-types@1");
  const brushes = useSlot("acme.tilemap/brush@1");
  const npc = useModule("acme.npc");
  return (
    <div>
      <output aria-label="types">{types.map((type) => type.key).join(",")}</output>
      <output aria-label="brushes">{brushes.map((brush) => brush.value.name).join(",")}</output>
      <output aria-label="npc">{npc === null ? "absent" : `${npc.displayName} ${npc.version}`}</output>
      <ul>
        {types.map((type) => (
          <li key={type.key}>
            <ContributionOutlet contribution={type} load={type.value.load} props={{ tile: "A1" }} fallback="—" />
          </li>
        ))}
      </ul>
    </div>
  );
}

/** The map editor's view definition. */
const mapEditor: DocumentViewDefinition<{ readonly tiles: readonly string[] }> = {
  id: "map-editor",
  documentType: MAP,
  load: async () => MapView,
};

/** The map editor's module: it opens the object types slot in two majors and an internal brush slot. */
const tilemap = defineModule({
  id: "acme.tilemap",
  views: [mapEditor],
  slots: [
    defineSlot("acme.tilemap/object-types@1"),
    defineSlot("acme.tilemap/brush@1", { cardinality: "one", internal: true }),
  ],
  contributions: [contribute("acme.tilemap/brush@1", "pencil", { name: "Pencil" })],
});

/** The cast module's strings. */
const npcMessages = defineMessages({ en: { spawn: "Spawn point at {{tile}}" }, de: { spawn: "Startpunkt bei {{tile}}" } });

/**
 * The cast module's marker, which reads the cast module's own strings.
 *
 * @param props - the tile
 * @returns the marker
 */
function SpawnPoint({ tile }: { readonly tile: string }): ReactElement {
  const t = npcMessages.useT();
  return <span>{t("spawn", { tile })}</span>;
}

/**
 * Builds the cast module, which contributes a spawn point to the map editor and tries to change its brush.
 *
 * @param load - how the marker loads
 * @returns the module
 */
function npcModule(load: ObjectType["load"] = async () => SpawnPoint): ReturnType<typeof defineModule> {
  return defineModule({
    id: "acme.npc",
    messages: npcMessages,
    views: [],
    contributions: [
      contribute("acme.tilemap/object-types@1", "spawn-point", { title: "Spawn point", load }),
      contribute("acme.tilemap/brush@1", "stamp", { name: "Stamp" }, { order: -1 }),
    ],
  });
}

/** A quest module written for the next major of the object types slot. */
const quests = defineModule({
  id: "acme.quests",
  views: [],
  contributions: [
    contribute("acme.tilemap/object-types@2", "quest-giver", {
      title: "Quest giver",
      load: async () => () => <span>Quest giver</span>,
    }),
  ],
});

describe("slots in a module view", () => {
  test("the owner renders the contribution, whichever module loads first", async () => {
    for (const order of ["owner first", "contributor first"] as const) {
      const host = createFakeHost();
      const npc = npcModule();
      if (order === "owner first") {
        host.addModule(tilemap);
        host.addModule({ definition: npc, state: "loading", displayName: "Cast", version: "0.3.0" });
      } else {
        host.addModule({ definition: npc, displayName: "Cast", version: "0.3.0" });
        host.addModule({ definition: tilemap, state: "loading" });
      }
      const view = await renderView(mapEditor, { content: { tiles: [] }, host, module: tilemap });
      await act(async () => {
        host.setModuleState(order === "owner first" ? "acme.npc" : "acme.tilemap", "loaded");
      });
      expect(await view.findByText("Spawn point at A1")).toBeTruthy();
      expect(view.getByLabelText("npc").textContent).toBe("Cast 0.3.0");
      view.unmount();
    }
  });

  test("a contributor still loading or failed contributes nothing and is not present", async () => {
    const host = createFakeHost({ modules: [{ definition: npcModule(), state: "loading" }] });
    const view = await renderView(mapEditor, { content: { tiles: [] }, host, module: tilemap });
    expect(view.getByLabelText("types").textContent).toBe("");
    expect(view.getByLabelText("npc").textContent).toBe("absent");
    await act(async () => host.setModuleState("acme.npc", "failed"));
    expect(view.getByLabelText("types").textContent).toBe("");
    expect(host.refusedContributions).toEqual([]);
  });

  test("a contribution to a major the owner does not offer is refused with the reason", async () => {
    const host = createFakeHost({ modules: [{ definition: quests, displayName: "Quests" }] });
    const view = await renderView(mapEditor, {
      content: { tiles: [] },
      host,
      modules: [{ definition: tilemap, displayName: "Maps", version: "2.0.0" }],
    });
    expect(view.getByLabelText("types").textContent).toBe("");
    const refusal = host.refusedContributions.find((candidate) => candidate.key === "acme.quests:quest-giver");
    expect(refusal?.reason).toBe("unsupportedMajor");
    expect(refusal?.offered).toEqual([1]);
    expect(refusal?.owner?.id).toBe("acme.tilemap");
    expect(refusal?.detail).toBe(
      'Quests (acme.quests) contributes "quest-giver" to acme.tilemap/object-types@2, but Maps (acme.tilemap) 2.0.0 offers object-types@1.',
    );
  });

  test("an internal slot ignores foreign contributions and keeps its owner's", async () => {
    const host = createFakeHost({ modules: [npcModule()] });
    const view = await renderView(mapEditor, { content: { tiles: [] }, host, module: tilemap });
    expect(view.getByLabelText("brushes").textContent).toBe("Pencil");
    expect(host.refusedContributions.map((refusal) => [refusal.key, refusal.reason])).toEqual([["acme.npc:stamp", "internal"]]);
  });

  test("a module turned off in the project contributes nothing, and appears again when turned on", async () => {
    const host = createFakeHost({ modules: [npcModule()] });
    const view = await renderView(mapEditor, { content: { tiles: [] }, host, module: tilemap });
    expect(await view.findByText("Spawn point at A1")).toBeTruthy();
    await act(async () => host.setModuleEnabled("acme.npc", false));
    expect(view.queryByText("Spawn point at A1")).toBeNull();
    expect(view.getByLabelText("npc").textContent).toBe("absent");
    await act(async () => host.setModuleEnabled("acme.npc", true));
    expect(await view.findByText("Spawn point at A1")).toBeTruthy();
  });

  test("a throwing contribution shows its fallback, is reported against its module and leaves the owner working", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    /**
     * A marker that always fails.
     *
     * @throws Error always
     */
    function Broken(): ReactElement {
      throw new Error("no portrait");
    }
    const host = createFakeHost({ modules: [npcModule(async () => Broken)] });
    const view = await renderView(mapEditor, { content: { tiles: [] }, host, module: tilemap });
    expect(await view.findByText("—")).toBeTruthy();
    expect(view.getByLabelText("brushes").textContent).toBe("Pencil");
    expect(host.contributionFailures.map((failure) => [failure.module, failure.key, failure.slot])).toEqual([
      ["acme.npc", "acme.npc:spawn-point", "acme.tilemap/object-types@1"],
    ]);
    expect((host.contributionFailures[0]?.error as Error).message).toBe("no portrait");
  });

  test("a contribution whose component cannot be loaded shows its fallback and is reported", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    const host = createFakeHost({ modules: [npcModule(() => Promise.reject(new Error("chunk gone")))] });
    const view = await renderView(mapEditor, { content: { tiles: [] }, host, module: tilemap });
    expect(await view.findByText("—")).toBeTruthy();
    expect(host.contributionFailures.map((failure) => failure.module)).toEqual(["acme.npc"]);
  });

  test("the circuit breaker switches a contribution off after five failures within a minute", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    /**
     * A marker that always fails.
     *
     * @throws Error always
     */
    function Broken(): ReactElement {
      throw new Error("no portrait");
    }
    const host = createFakeHost({ modules: [npcModule(async () => Broken)] });
    for (let attempt = 1; attempt <= 5; attempt++) {
      const view = await renderView(mapEditor, { content: { tiles: [] }, host, module: tilemap });
      if (attempt < 5) {
        expect(await view.findByText("—")).toBeTruthy();
        expect(host.switchedOffContributions).toEqual([]);
      } else {
        await vi.waitFor(() => expect(host.switchedOffContributions).toEqual(["acme.npc:spawn-point acme.tilemap/object-types@1"]), patience(1_000));
        expect(view.getByLabelText("types").textContent).toBe("");
        expect(view.queryByText("—")).toBeNull();
      }
      view.unmount();
      await host.clock.advance(1_000);
    }
    expect(host.contributionFailures).toHaveLength(5);
  });

  test("failures spread over more than a minute do not switch a contribution off", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    /**
     * A marker that always fails.
     *
     * @throws Error always
     */
    function Broken(): ReactElement {
      throw new Error("no portrait");
    }
    const host = createFakeHost({ modules: [npcModule(async () => Broken)] });
    for (let attempt = 1; attempt <= 6; attempt++) {
      const view = await renderView(mapEditor, { content: { tiles: [] }, host, module: tilemap });
      expect(await view.findByText("—")).toBeTruthy();
      view.unmount();
      await host.clock.advance(20_000);
    }
    expect(host.switchedOffContributions).toEqual([]);
  });

  test("without a registry every slot is empty and no module is present", async () => {
    const { render } = await import("@testing-library/react");
    /**
     * A component that reads a slot and a module outside any provider.
     *
     * @returns the readings
     */
    function Bare(): ReactElement {
      const types = useSlot("acme.tilemap/object-types@1");
      const npc = useModule("acme.npc");
      return <output aria-label="bare">{`${types.length}:${npc === null ? "absent" : "present"}`}</output>;
    }
    const view = render(<Bare />);
    expect(view.getByLabelText("bare").textContent).toBe("0:absent");
  });
});

describe("renderContribution", () => {
  test("renders a contribution without the owner's bundle, in the contributor's language", async () => {
    const view = await renderContribution(npcModule(), "acme.tilemap/object-types@1", "spawn-point", {
      language: "de",
      render: (type) => <ContributionOutlet contribution={type} load={type.value.load} props={{ tile: "B2" }} />,
    });
    expect(await view.findByText("Startpunkt bei B2")).toBeTruthy();
    expect(view.contribution.key).toBe("acme.npc:spawn-point");
    expect(view.container.querySelector("[data-parison-contribution]")?.className).toBe("pm-acme--npc");
  });

  test("names the reason when the contribution is refused by the owner's real slots", async () => {
    await expect(
      renderContribution(quests, "acme.tilemap/object-types@2", "quest-giver", { modules: [tilemap], render: () => null }),
    ).rejects.toThrow(/refused \(unsupportedMajor\).*offers object-types@1/);
  });

  test("translates a contributor's own strings by the contributor, not by the view it is rendered in", async () => {
    const own = defineMessages({ en: { label: "Ambush at {{tile}}" }, de: { label: "Hinterhalt bei {{tile}}" } });
    /**
     * A contributed object type that uses strings its module does not list.
     *
     * @param props - the tile
     * @returns the label
     */
    function Ambush({ tile }: { tile: string }): ReactElement {
      const t = own.useT();
      return <span>{t("label", { tile })}</span>;
    }
    const raiders = defineModule({
      id: "acme.raiders",
      views: [],
      contributions: [contribute("acme.tilemap/object-types@1", "ambush", { title: "Ambush", load: async () => Ambush })],
    });
    const view = await renderContribution(raiders, "acme.tilemap/object-types@1", "ambush", {
      language: "de",
      render: (type) => <ContributionOutlet contribution={type} load={type.value.load} props={{ tile: "D4" }} />,
    });
    expect(await view.findByText("Hinterhalt bei D4")).toBeTruthy();
  });

  test("renders nothing once the contributor is turned off", async () => {
    const view = await renderContribution(npcModule(), "acme.tilemap/object-types@1", "spawn-point", {
      render: (type) => <ContributionOutlet contribution={type} load={type.value.load} props={{ tile: "C3" }} />,
    });
    expect(await view.findByText("Spawn point at C3")).toBeTruthy();
    await act(async () => view.host.setModuleEnabled("acme.npc", false));
    expect(view.queryByText("Spawn point at C3")).toBeNull();
  });
});

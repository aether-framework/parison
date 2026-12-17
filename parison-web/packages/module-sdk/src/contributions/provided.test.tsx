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
 * Tests of provided components: a module offers a component through its own one-contribution slot, and another
 * module's view embeds it, with the embedder's callbacks kept the embedder's.
 *
 * @packageDocumentation
 */

import { act, cleanup } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { DocumentViewDefinition } from "../contracts/module.ts";
import { defineModule, documentType } from "../define/define.ts";
import { defineMessages } from "../context/i18n.ts";
import { actionRef } from "../contracts/actions.ts";
import { useAction } from "./actions.ts";
import { defineProvidedComponent, provideComponent, type ProvidedComponent, ProvidedOutlet } from "./provided.ts";
import { contribute } from "./slots.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";

/** The properties of the map's location field. */
interface LocationFieldProps {
  /** The picked location, or `null`. */
  readonly value: string | null;
  /**
   * Called with the location the person picked.
   *
   * @param value - the location
   */
  readonly onChange: (value: string) => void;
  /** A marker the embedder draws beside the field, a component of its own. */
  readonly Marker?: () => ReactElement;
}

declare module "../contracts/slots.ts" {
  interface SlotTypes {
    "acme.map/location-field@1": ProvidedComponent<LocationFieldProps>;
  }
}

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

/** The map module's strings. */
const mapMessages = defineMessages({ en: { pick: "Pick the bakery door" } });

/**
 * The map module's location field: a button in the map module's own words.
 *
 * @param props - the value and the change callback
 * @returns the field
 */
function LocationField({ value, onChange, Marker }: LocationFieldProps): ReactElement {
  const t = mapMessages.useT();
  return (
    <span>
      <output aria-label="location">{value ?? "none"}</output>
      {Marker === undefined ? null : <Marker />}
      <button type="button" onClick={() => onChange("bakery-door")}>
        {t("pick")}
      </button>
    </span>
  );
}

/** The map module, which provides its location field. */
const map = defineModule({
  id: "acme.map",
  messages: mapMessages,
  views: [],
  slots: [defineProvidedComponent("acme.map/location-field@1")],
  contributions: [provideComponent("acme.map/location-field@1", async () => LocationField)],
});

/** The NPC type. */
const NPC = documentType<{ readonly spot: string | null }>("acme.npc", "npc");

/**
 * Makes the NPC view, which embeds the map's location field.
 *
 * @param onChange - what the view does with a pick
 * @returns the view
 */
function npcView(onChange: (value: string) => void): DocumentViewDefinition<{ readonly spot: string | null }> {
  /**
   * The view.
   *
   * @returns the field, or a note without the map module
   */
  function NpcView(): ReactElement {
    return <ProvidedOutlet slot="acme.map/location-field@1" props={{ value: null, onChange }} absent={<p>no map</p>} fallback="map broken" />;
  }
  return { id: "npc", documentType: NPC, load: async () => NpcView };
}

/** An action of the map module. */
const PING = actionRef<{ readonly at: string }, { readonly ok: boolean }>("acme.map.ping", 1);

/**
 * A component the map module provides that runs one of the map module's own actions.
 *
 * @returns the button
 */
function PingButton(): ReactElement {
  const ping = useAction(PING);
  return (
    <button type="button" onClick={() => void ping.run({ at: "door" }).catch(() => undefined)}>
      ping
      {ping.error === null ? null : <output aria-label="ping-error">{ping.error.message}</output>}
    </button>
  );
}

describe("provided components", () => {
  test("a provided component runs its own module's actions inside another module's view", async () => {
    const pinger = defineModule({
      id: "acme.map",
      views: [],
      slots: [defineProvidedComponent("acme.map/location-field@1")],
      contributions: [provideComponent("acme.map/location-field@1", async () => PingButton as never)],
    });
    const npc = defineModule({ id: "acme.npc", views: [npcView(() => undefined)] });
    const host = createFakeHost({ modules: [pinger] });
    host.setAction("acme.map.ping", () => ({ ok: true }));
    const view = await renderView(npcView(() => undefined), { content: { spot: null }, host, module: npc });
    await view.user.click(await view.findByRole("button", { name: "ping" }));
    expect(host.actionRuns("acme.map.ping")).toEqual([{ at: "door" }]);
    expect(view.queryByLabelText("ping-error")).toBeNull();
  });

  test("another module embeds the component, which runs in its owner's scope and words", async () => {
    const picks: string[] = [];
    const npc = defineModule({ id: "acme.npc", views: [npcView((value) => picks.push(value))] });
    const host = createFakeHost({ modules: [map] });
    const view = await renderView(npcView((value) => picks.push(value)), { content: { spot: null }, host, module: npc });

    const button = await view.findByRole("button", { name: "Pick the bakery door" });
    expect(button.closest("[data-parison-contribution]")?.getAttribute("data-parison-contribution")).toBe("acme.map:provided");
    await view.user.click(button);
    expect(picks).toEqual(["bakery-door"]);
  });

  test("without the owner the outlet shows what it was given for that, and a foreign module cannot fill the slot", async () => {
    const intruder = defineModule({
      id: "acme.intruder",
      views: [],
      contributions: [contribute("acme.map/location-field@1", "provided", { load: async () => () => <p>intruder</p> })],
    });
    const npc = defineModule({ id: "acme.npc", views: [npcView(() => undefined)] });
    const alone = await renderView(npcView(() => undefined), { content: { spot: null }, host: createFakeHost({ modules: [intruder] }), module: npc });
    expect(alone.getByText("no map")).toBeTruthy();
    alone.unmount();

    const host = createFakeHost({ modules: [map, intruder] });
    const view = await renderView(npcView(() => undefined), { content: { spot: null }, host, module: npc });
    expect(await view.findByRole("button", { name: "Pick the bakery door" })).toBeTruthy();
    expect(host.refusedContributions.map((refusal) => [refusal.key, refusal.reason])).toEqual([["acme.intruder:provided", "internal"]]);
  });

  test("an embedder's callback that throws is reported against the embedder and leaves the owner's component working", async () => {
    const errors = vi.spyOn(console, "error").mockImplementation(() => undefined);
    const npc = defineModule({ id: "acme.npc", views: [] });
    const host = createFakeHost({ modules: [map] });
    const view = await renderView(
      npcView(() => {
        throw new Error("the NPC module broke");
      }),
      { content: { spot: null }, host, module: npc },
    );
    const button = await view.findByRole("button", { name: "Pick the bakery door" });
    await act(async () => view.user.click(button));

    expect(view.getByRole("button", { name: "Pick the bakery door" })).toBeTruthy();
    expect(view.queryByText("map broken")).toBeNull();
    expect(host.contributionFailures).toEqual([]);
    expect(String(errors.mock.calls[0]?.[0])).toBe("[module acme.npc] a callback it passed to acme.map/location-field@1 failed");

    // The same function failing again is not told again, so a drawing that fails on every frame is told once.
    await act(async () => view.user.click(view.getByRole("button", { name: "Pick the bakery door" })));
    expect(errors.mock.calls.filter((call) => String(call[0]).startsWith("[module acme.npc] a callback")).length).toBe(1);
  });

  test("an async callback that rejects is reported against the embedder, and a component it passes is left to React", async () => {
    const errors = vi.spyOn(console, "error").mockImplementation(() => undefined);
    const npc = defineModule({ id: "acme.npc", views: [] });
    /**
     * The embedder's marker.
     *
     * @returns the marker
     */
    function Marker(): ReactElement {
      return <span>npc marker</span>;
    }
    /**
     * A view that passes an async callback and a component.
     *
     * @returns the field
     */
    function AsyncView(): ReactElement {
      return <ProvidedOutlet slot="acme.map/location-field@1" props={{ value: null, onChange: async () => Promise.reject(new Error("late failure")), Marker }} />;
    }
    const host = createFakeHost({ modules: [map] });
    const view = await renderView({ id: "npc", documentType: NPC, load: async () => AsyncView }, { content: { spot: null }, host, module: npc });
    expect(await view.findByText("npc marker")).toBeTruthy();
    await act(async () => view.user.click(view.getByRole("button", { name: "Pick the bakery door" })));
    expect(String(errors.mock.calls[0]?.[0])).toBe("[module acme.npc] a callback it passed to acme.map/location-field@1 failed");
    expect(host.contributionFailures).toEqual([]);
  });
});

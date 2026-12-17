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
 * Tests of module services end to end: a map editor sketch that provides a service, and a notes module whose view uses
 * it, rendered against the fake host.
 *
 * @packageDocumentation
 */

import { act, cleanup } from "@testing-library/react";
import { type ReactElement, useEffect, useState } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { DocumentViewDefinition } from "../contracts/module.ts";
import { ServiceError } from "../contracts/services.ts";
import { defineModule, documentType } from "../define/define.ts";
import { defineService, parseRange, useService } from "./services.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { fakeService } from "../testing/fakeService.ts";
import { renderView } from "../testing/renderView.ts";

/** The test service: the spots of the maps the person may see. */
interface Locations {
  /**
   * Lists the spots of one kind.
   *
   * @param kind - the kind
   * @returns `<map>:<spot>` per spot, map by map
   */
  readonly ofKind: (kind: string) => Promise<readonly string[]>;
  /**
   * Counts the notes the service can read, which belong to another module.
   *
   * @returns the count
   */
  readonly foreign: () => Promise<number>;
  /**
   * Counts synchronously.
   *
   * @returns the count
   */
  readonly count: () => number;
}

/** A second test service, with a property and a function that returns a function. */
interface Stats {
  /** A label the host computes when read. */
  readonly label: string;
  /**
   * Listens for changes.
   *
   * @param listener - called on a change
   * @returns a function that stops listening
   */
  readonly watch: (listener: () => void) => () => void;
  /**
   * Counts.
   *
   * @returns the count
   */
  readonly total: () => number;
}

declare module "../contracts/services.ts" {
  interface ServiceTypes {
    "acme.tilemap/locations@1": Locations;
    "acme.tilemap/stats@1": Stats;
  }
}

/**
 * Makes a view that hands the stats service it got to the test.
 *
 * @param seen - receives the service
 * @returns the view definition
 */
function statsView(seen: { service: Stats | null }): DocumentViewDefinition<{ readonly text: string }> {
  /**
   * The view.
   *
   * @returns whether the service is there
   */
  function StatsView(): ReactElement {
    const stats = useService("acme.tilemap/stats@1");
    seen.service = stats;
    return <output aria-label="stats">{stats === null ? "absent" : "present"}</output>;
  }
  return { id: "notes", documentType: NOTE, load: async () => StatsView };
}

afterEach(() => {
  cleanup();
});

/** The map editor's document type. */
const MAP = documentType<{ readonly spots: readonly { readonly kind: string; readonly name: string }[] }>("acme.tilemap", "map");

/** The notes module's document type. */
const NOTE = documentType<{ readonly text: string }>("acme.npc", "note");

/** The map editor, which provides the locations service in version 1.2. */
const tilemap = defineModule({
  id: "acme.tilemap",
  views: [],
  services: [
    defineService("acme.tilemap/locations@1", {
      version: "1.2",
      create: (context) => ({
        ofKind: async (kind) =>
          (await context.documents(MAP)).flatMap((map) =>
            map.content.spots.filter((spot) => spot.kind === kind).map((spot) => `${map.name}:${spot.name}`)),
        foreign: async () => (await context.documents(NOTE)).length,
        count: () => 2,
      }),
    }),
  ],
});

/**
 * Makes a notes view that shows the NPC spots it finds through the map editor's service.
 *
 * @param range - the versions the view accepts
 * @param seen - receives the service the view got
 * @returns the view definition
 */
function notesView(range: string, seen: { service: Locations | null } = { service: null }): DocumentViewDefinition<{ readonly text: string }> {
  /**
   * The view.
   *
   * @returns what it found
   */
  function NoteView(): ReactElement {
    const locations = useService("acme.tilemap/locations@1", range);
    const [found, setFound] = useState<string | null>(null);
    seen.service = locations;
    useEffect(() => {
      if (locations === null) {
        return undefined;
      }
      let live = true;
      void Promise.all([locations.ofKind("npc"), locations.foreign()]).then(
        ([spots, foreign]) => live && setFound(`${spots.join(",")} (${foreign} foreign)`),
        (error: unknown) => live && setFound(error instanceof ServiceError ? `failed: ${error.provider} ${error.service}` : "?"),
      );
      return () => {
        live = false;
      };
    }, [locations]);
    return <output aria-label="found">{locations === null ? "absent" : (found ?? "…")}</output>;
  }
  return { id: "notes", documentType: NOTE, load: async () => NoteView };
}

/** The notes module. */
const notes = defineModule({ id: "acme.npc", views: [notesView("^1.0")] });

/** The maps of the project. */
const MAPS = [
  { module: "acme.tilemap", type: "map", name: "Harbor", content: { spots: [{ kind: "npc", name: "Bram" }, { kind: "lamp", name: "Lamp" }] } },
  { module: "acme.tilemap", type: "map", name: "Attic", content: { spots: [{ kind: "npc", name: "Mira" }] } },
];

describe("services in a module view", () => {
  test("a view finds another module's service, which reads its own documents by name and never another module's", async () => {
    const host = createFakeHost({ modules: [tilemap] });
    const view = await renderView(notesView("^1.0"), { content: { text: "" }, host, module: notes, projectWork: MAPS });

    expect(await view.findByText("Attic:Mira,Harbor:Bram (0 foreign)")).toBeTruthy();
  });

  test("calls made at once parse each document once", async () => {
    let parsed = 0;
    const type = documentType("acme.tilemap", "map", {
      parse: (content) => {
        parsed += 1;
        return content as { readonly spots: readonly { readonly name: string }[] };
      },
    });
    const module = defineModule({
      id: "acme.tilemap",
      views: [],
      services: [
        defineService("acme.tilemap/locations@1", {
          version: "1.2",
          create: (context) => ({
            ofKind: async (name) => (await context.documents(type)).flatMap((map) => map.content.spots.filter((spot) => spot.name === name).map((spot) => `${map.name}:${spot.name}`)),
            foreign: async () => 0,
            count: () => 0,
          }),
        }),
      ],
    });
    const seen: { service: Locations | null } = { service: null };
    const view = await renderView(notesView("^1.0", seen), { content: { text: "" }, host: createFakeHost({ modules: [module] }), module: notes, projectWork: MAPS });
    await view.findByText(/foreign/);
    parsed = 0;

    const found = await Promise.all(Array.from({ length: 500 }, async (_, at) => seen.service?.ofKind(at % 2 === 0 ? "Bram" : "Mira")));

    expect(found.slice(0, 2)).toEqual([["Harbor:Bram"], ["Attic:Mira"]]);
    expect(parsed).toBeLessThanOrEqual(MAPS.length);
  });

  test("a missing, turned off or too old host gives no service, and a host turned on again gives it", async () => {
    const alone = await renderView(notesView("^1.0"), { content: { text: "" }, module: notes });
    expect(alone.getByLabelText("found").textContent).toBe("absent");
    alone.unmount();

    const tooOld = await renderView(notesView("^1.3"), { content: { text: "" }, host: createFakeHost({ modules: [tilemap] }), module: notes });
    expect(tooOld.getByLabelText("found").textContent).toBe("absent");
    tooOld.unmount();

    const host = createFakeHost({ modules: [{ definition: tilemap, enabled: false }] });
    const view = await renderView(notesView(">=1.2.0 <2.0.0"), { content: { text: "" }, host, module: notes, projectWork: MAPS });
    expect(view.getByLabelText("found").textContent).toBe("absent");
    await act(async () => host.setModuleEnabled("acme.tilemap", true));
    expect(await view.findByText("Attic:Mira,Harbor:Bram (0 foreign)")).toBeTruthy();
    await act(async () => host.setModuleEnabled("acme.tilemap", false));
    expect(view.getByLabelText("found").textContent).toBe("absent");
  });

  test("a failing host is blamed: the caller gets a service error, and five failures switch the service off", async () => {
    let calls = 0;
    const seen: { service: Locations | null } = { service: null };
    const host = createFakeHost({
      modules: [
        fakeService("acme.tilemap/locations@1", {
          ofKind: () => Promise.reject(new Error("no maps")),
          foreign: async () => 0,
          count: () => {
            calls += 1;
            throw new Error("broken");
          },
        }),
      ],
    });
    const view = await renderView(notesView("^1.0", seen), { content: { text: "" }, host, module: notes });

    expect(await view.findByText("failed: acme.tilemap acme.tilemap/locations@1")).toBeTruthy();
    const service = seen.service;
    expect(service).not.toBeNull();
    for (let attempt = 0; attempt < 3; attempt++) {
      expect(() => service?.count()).toThrow(ServiceError);
    }
    await act(async () => {
      expect(() => service?.count()).toThrow("The service acme.tilemap/locations@1 of acme.tilemap failed in count: broken");
    });
    expect(calls).toBe(4);
    expect(host.contributionFailures.map((failure) => [failure.key, failure.slot, failure.module])).toEqual(
      Array.from({ length: 5 }, () => ["acme.tilemap:service", "acme.tilemap/locations@1", "acme.tilemap"]),
    );
    expect(host.switchedOffContributions).toEqual(["acme.tilemap:service acme.tilemap/locations@1"]);
    expect(view.getByLabelText("found").textContent).toBe("absent");
  });

  test("a service whose creation fails is not there, and the failure is the host's", async () => {
    const broken = defineModule({
      id: "acme.tilemap",
      views: [],
      services: [
        defineService("acme.tilemap/locations@1", {
          version: "1.0",
          create: () => {
            throw new Error("no index");
          },
        }),
      ],
    });
    const host = createFakeHost({ modules: [broken] });
    const view = await renderView(notesView("^1.0"), { content: { text: "" }, host, module: notes });

    expect(view.getByLabelText("found").textContent).toBe("absent");
    expect(host.contributionFailures.map((failure) => failure.key)).toEqual(["acme.tilemap:service"]);
  });

  test("the guard calls the host's functions on the host's object and cannot be changed", async () => {
    const seen: { service: Locations | null } = { service: null };
    const host = createFakeHost({ modules: [tilemap] });
    await renderView(notesView("^1.2", seen), { content: { text: "" }, host, module: notes, projectWork: MAPS });

    const service = seen.service;
    expect(service?.count()).toBe(2);
    expect(service?.count).toBe(service?.count);
    expect(service === null ? true : Reflect.set(service, "count", () => 3)).toBe(false);
    expect(service === null ? true : Reflect.deleteProperty(service, "count")).toBe(false);
    expect(service?.count()).toBe(2);
  });
});

describe("the facade over a host's service", () => {
  test("a frozen host object works, and its throwing getter and returned function are the host's failures", async () => {
    const seen: { service: Stats | null } = { service: null };
    const host = createFakeHost({
      modules: [
        fakeService("acme.tilemap/stats@1", Object.freeze({
          get label(): string {
            throw new Error("no label");
          },
          watch: () => () => {
            throw new Error("cannot stop");
          },
          total: () => 3,
        })),
      ],
    });
    await renderView(statsView(seen), { content: { text: "" }, host, module: notes });
    const stats = seen.service;
    if (stats === null) {
      throw new Error("no service");
    }

    expect(stats.total()).toBe(3);
    expect(Object.isFrozen(stats)).toBe(true);
    expect(() => stats.label).toThrow(ServiceError);
    const stop = stats.watch(() => undefined);
    expect(() => stop()).toThrow("The service acme.tilemap/stats@1 of acme.tilemap failed in watch(): cannot stop");
    expect(host.contributionFailures.map((failure) => failure.key)).toEqual(["acme.tilemap:service", "acme.tilemap:service"]);
  });

  test("a class instance's methods on its prototype are reached through the facade", async () => {
    /** A host service written as a class. */
    class Counter implements Stats {
      /** The count. */
      private count = 4;
      /**
       * Describes the count.
       *
       * @returns the label
       */
      get label(): string {
        return `count ${this.count}`;
      }
      /**
       * Listens for nothing.
       *
       * @returns a function that stops listening
       */
      watch(): () => void {
        return () => undefined;
      }
      /**
       * Returns the count.
       *
       * @returns the count
       */
      total(): number {
        return this.count;
      }
    }
    const seen: { service: Stats | null } = { service: null };
    await renderView(statsView(seen), {
      content: { text: "" },
      host: createFakeHost({ modules: [fakeService("acme.tilemap/stats@1", new Counter())] }),
      module: notes,
    });

    expect(seen.service?.total()).toBe(4);
    expect(seen.service?.label).toBe("count 4");
  });

  test("a creation that failed is tried again the next time the service is asked for", async () => {
    let attempts = 0;
    const flaky = defineModule({
      id: "acme.tilemap",
      views: [],
      services: [
        defineService("acme.tilemap/stats@1", {
          version: "1.0",
          create: () => {
            attempts += 1;
            if (attempts === 1) {
              throw new Error("not yet");
            }
            return { label: "ready", watch: () => () => undefined, total: () => 1 };
          },
        }),
      ],
    });
    const host = createFakeHost({ modules: [flaky] });
    const first = await renderView(statsView({ service: null }), { content: { text: "" }, host, module: notes });
    expect(first.getByLabelText("stats").textContent).toBe("absent");
    first.unmount();

    const second = await renderView(statsView({ service: null }), { content: { text: "" }, host, module: notes });

    expect(second.getByLabelText("stats").textContent).toBe("present");
    expect(attempts).toBe(2);
  });
});

describe("declaring services", () => {
  test("defineService checks the id and that the version is one of its major", () => {
    expect(() => defineService("acme.tilemap/locations@1", { version: "2.0", create: () => ({}) as Locations })).toThrow(
      'defineService: the version "2.0" of "acme.tilemap/locations@1" is not 1.MINOR or 1.MINOR.PATCH',
    );
    expect(() => defineService("acme.tilemap/locations@1", { version: "1", create: () => ({}) as Locations })).toThrow(
      "is not 1.MINOR or 1.MINOR.PATCH",
    );
    expect(() => defineService("locations" as "acme.tilemap/locations@1", { version: "1.0", create: () => ({}) as Locations }))
      .toThrow("does not match");
    expect(defineService("acme.tilemap/locations@1", { version: "1.2.3", create: () => ({}) as Locations }).version).toBe("1.2.3");
  });

  test("defineModule refuses services of another module and an id provided twice", () => {
    const service = defineService("acme.tilemap/locations@1", { version: "1.0", create: () => ({}) as Locations });
    expect(() => defineModule({ id: "acme.npc", views: [], services: [service] })).toThrow(
      'services[0].id "acme.tilemap/locations@1" belongs to "acme.tilemap"; a module provides services only under its own id "acme.npc"',
    );
    expect(() => defineModule({ id: "acme.tilemap", views: [], services: [service, service] })).toThrow(
      'services[1].id "acme.tilemap/locations@1" is provided by services[0] already',
    );
    expect(() => defineModule({ id: "acme.tilemap", views: [], services: [{ id: "acme.tilemap/locations@1" }] as never })).toThrow(
      "services[0] is not a service; create it with defineService(id, { version, create })",
    );
    expect(defineModule({ id: "acme.tilemap", views: [], services: [service] }).services).toEqual([service]);
  });

  test("ranges follow the comparators of module dependencies", () => {
    expect(parseRange("^1.2")("1.2")).toBe(true);
    expect(parseRange("^1.2")("1.9.4")).toBe(true);
    expect(parseRange("^1.2")("1.1")).toBe(false);
    expect(parseRange("^1.2")("2.0")).toBe(false);
    expect(parseRange("^0.2")("0.2.5")).toBe(true);
    expect(parseRange("^0.2")("0.3.0")).toBe(false);
    expect(parseRange("~1.2")("1.2.9")).toBe(true);
    expect(parseRange("~1.2")("1.3.0")).toBe(false);
    expect(parseRange(">=1.1.0 <1.3.0")("1.2")).toBe(true);
    expect(parseRange(">=1.1.0 <1.3.0")("1.3")).toBe(false);
    expect(parseRange("1.2.0")("1.2")).toBe(true);
    expect(() => parseRange(">=1.2")).toThrow('useService: ">=1.2" is not a version range such as ^1.2');
    expect(() => parseRange("^1.x")).toThrow("is not a version range");
    expect(() => parseRange(" ^1.2")).toThrow("is not a version range");
  });
});

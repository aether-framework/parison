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
 * Tests of the service `core.translation/strings@1` as another module's view uses it: Translation's real bundle
 * definition in the fake host, and a cast module whose view shows the line of each character.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, useService } from "@parison/module-sdk";
import type { DocumentViewDefinition } from "@parison/module-sdk";
import { createFakeHost, fakeHostBridge, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { type ReactElement, useEffect, useState } from "react";
import { afterEach, describe, expect, test } from "vitest";

import translation from "./index.ts";
import { stringsOfDocument } from "./strings.ts";

afterEach(() => {
  cleanup();
});

/** The cast module's document type: the characters of a game. */
const CAST = documentType<{ readonly speakers: readonly string[] }>("test.contributor", "cast");

/**
 * The cast view: for each speaker, the source text and the German state of the key `cast.<speaker>`, through
 * Translation's service.
 *
 * @returns the lines
 */
function CastView(): ReactElement {
  const strings = useService("core.translation/strings@1", "^1.0");
  const [lines, setLines] = useState<string | null>(null);
  useEffect(() => {
    if (strings === null) {
      return undefined;
    }
    let live = true;
    const read = (): void => {
      void strings.find("cast.bram").then((found) => {
        if (live) {
          setLines(found.map((info) => `${info.tableName}: ${info.source ?? "-"} (${info.status["de"] ?? "?"})`).join("; "));
        }
      });
    };
    read();
    const stop = strings.subscribe(read);
    return () => {
      live = false;
      stop();
    };
  }, [strings]);
  return <output aria-label="lines">{strings === null ? "no strings" : (lines ?? "…")}</output>;
}

/** The cast view's definition. */
const castView: DocumentViewDefinition<{ readonly speakers: readonly string[] }> = {
  id: "cast",
  documentType: CAST,
  load: async () => CastView,
};

/** The cast module. */
const cast = defineModule({ id: "test.contributor", views: [castView as DocumentViewDefinition<unknown>] });

/**
 * Returns a table with the key `cast.bram`.
 *
 * @param id - the entry id
 * @param source - the English source text
 * @param german - the German text, or `null` for none
 * @returns the table's content
 */
function table(id: string, source: string, german: string | null): unknown {
  return {
    sourceLocale: "en",
    locales: ["en", "de"],
    entries: [
      {
        id,
        key: "cast.bram",
        texts: german === null ? { en: { text: source } } : { en: { text: source }, de: { text: german } },
      },
    ],
  };
}

describe("Translation's strings service in another module's view", () => {
  test("finds a key in every table the person sees, by table name, with the source and each language's state", async () => {
    const host = createFakeHost({ modules: [translation] });
    const view = await renderView(castView, {
      content: { speakers: ["Bram"] },
      host,
      module: cast,
      projectWork: [
        { module: "core.translation", type: "table", name: "Village", content: table("019a0000-0000-7000-8000-000000000002", "Morning!", "Morgen!") },
        { module: "core.translation", type: "table", name: "Harbor", content: table("019a0000-0000-7000-8000-000000000001", "Ahoy!", null) },
      ],
    });

    expect(await view.findByText("Harbor: Ahoy! (missing); Village: Morning! (done)")).toBeTruthy();
  });

  test("a table the project's listing does not hold, as one in a hidden folder, is never found", async () => {
    const host = createFakeHost({ modules: [translation] });
    const view = await renderView(castView, { content: { speakers: ["Bram"] }, host, module: cast });

    await waitFor(() => expect(view.getByLabelText("lines").textContent).toBe(""));
  });

  test("the view learns of a changed table and asks again", async () => {
    const host = createFakeHost({ modules: [translation] });
    const view = await renderView(castView, {
      content: { speakers: ["Bram"] },
      host,
      module: cast,
      projectWork: [
        { module: "core.translation", type: "table", name: "Harbor", content: table("019a0000-0000-7000-8000-000000000001", "Ahoy!", null) },
      ],
    });
    expect(await view.findByText("Harbor: Ahoy! (missing)")).toBeTruthy();

    await act(async () => {
      host.server.add({ module: "core.translation", type: "table", name: "Attic", content: table("019a0000-0000-7000-8000-000000000003", "Hello?", "Hallo?") });
    });

    expect(await view.findByText("Attic: Hello? (done); Harbor: Ahoy! (missing)")).toBeTruthy();
  });

  test("finds the texts of one document by their slots, in whatever table they are", () => {
    const owned = (slot: string, document: string): unknown => ({
      ...(table("019a0000-0000-7000-8000-000000000004", `${slot} of ${document}`, null) as { readonly entries: readonly object[] }).entries[0],
      owner: { document, slot, module: "test.contributor" },
    });
    const tables = [
      { id: "t1", name: "Lines", content: { sourceLocale: "en", locales: ["en", "de"], entries: [owned("line.a", "d1"), owned("line.a", "d2")] } },
      { id: "t2", name: "Old lines", content: { sourceLocale: "en", locales: ["en"], entries: [owned("line.b", "d1")] } },
    ] as unknown as Parameters<typeof stringsOfDocument>[0];

    const found = stringsOfDocument(tables, "d1");

    expect(Object.entries(found).map(([slot, info]) => [slot, info.table, info.source, info.status])).toEqual([
      ["line.a", "t1", "line.a of d1", { de: "missing" }],
      ["line.b", "t2", "line.b of d1", {}],
    ]);
    expect(stringsOfDocument(tables, "d3")).toEqual({});
  });

  test("without Translation in the project the view has no strings", async () => {
    const host = createFakeHost({ modules: [{ definition: translation, enabled: false }] });
    const view = await renderView(castView, { content: { speakers: ["Bram"] }, host, module: cast });

    expect(view.getByLabelText("lines").textContent).toBe("no strings");
  });

  test("twenty reads lost with the project's listing leave the service on, and the next read works", async () => {
    const host = createFakeHost({ modules: [translation] });
    const seen: { strings: ReturnType<typeof useService<"core.translation/strings@1">> } = { strings: null };
    /**
     * A view that hands the service out.
     *
     * @returns nothing to see
     */
    function TakeView(): ReactElement {
      const strings = useService("core.translation/strings@1", "^1.0");
      useEffect(() => {
        seen.strings = strings;
      }, [strings]);
      return <output aria-label="taken">{strings === null ? "no" : "yes"}</output>;
    }
    await renderView({ id: "take", documentType: CAST, load: async () => TakeView }, {
      content: { speakers: [] },
      host,
      module: cast,
      projectWork: [{ module: "core.translation", type: "table", name: "Harbor", content: table("019a0000-0000-7000-8000-000000000001", "Ahoy!", null) }],
    });
    const strings = seen.strings;
    expect(strings).not.toBeNull();
    const bridge = fakeHostBridge(host) as { projectWork: (projectId: string) => unknown };
    const working = bridge.projectWork;
    bridge.projectWork = () => ({ status: "error" });
    for (let index = 0; index < 20; index++) {
      await act(async () => {
        await strings?.find("cast.bram").catch(() => undefined);
      });
    }
    expect(host.switchedOffContributions).toEqual([]);
    bridge.projectWork = working;
    expect((await strings?.find("cast.bram"))?.map((info) => info.tableName)).toEqual(["Harbor"]);
  });

  test("one of two tables that cannot be read makes the read fail instead of showing the other alone", async () => {
    const host = createFakeHost({ modules: [translation] });
    const seen: { strings: ReturnType<typeof useService<"core.translation/strings@1">> } = { strings: null };
    /**
     * A view that hands the service out.
     *
     * @returns nothing to see
     */
    function TakeView(): ReactElement {
      const strings = useService("core.translation/strings@1", "^1.0");
      useEffect(() => {
        seen.strings = strings;
      }, [strings]);
      return <output aria-label="taken">{strings === null ? "no" : "yes"}</output>;
    }
    await renderView({ id: "take", documentType: CAST, load: async () => TakeView }, {
      content: { speakers: [] },
      host,
      module: cast,
      projectWork: [
        { module: "core.translation", type: "table", name: "Village", content: table("019a0000-0000-7000-8000-000000000002", "Morning!", "Morgen!") },
        { module: "core.translation", type: "table", name: "Harbor", content: table("019a0000-0000-7000-8000-000000000001", "Ahoy!", null) },
      ],
    });
    const strings = seen.strings;
    expect(strings).not.toBeNull();
    host.server.failNext("read", { problem: "network" });
    await expect(strings?.find("cast.bram")).rejects.toThrow();
    expect((await strings?.find("cast.bram"))?.map((info) => info.tableName)).toEqual(["Harbor", "Village"]);
  });
});

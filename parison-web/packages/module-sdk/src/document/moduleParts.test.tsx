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
 * Tests of reading parts of the module's own documents outside a view of them (`useModuleParts`), and of searching
 * the objects of such a document (`useObjectSearch` with `document`).
 *
 * @packageDocumentation
 */

import { cleanup, waitFor } from "@testing-library/react";
import { Component, useEffect, useState, type ReactElement, type ReactNode } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { documentType } from "../define/define.ts";
import { useObjectSearch } from "../grid/useObjectSearch.ts";
import { useModuleParts } from "./moduleParts.ts";
import { renderView } from "../testing/renderView.ts";

afterEach(() => {
  cleanup();
});

/** The type of the view's own document, whose module reads its maps. */
const BOARD = documentType<unknown>("acme.maps", "board");

/** The module's type stored in parts. */
const MAP = documentType<unknown>("acme.maps", "map");

/** Another module's type stored in parts. */
const FOREIGN = documentType<unknown>("acme.other", "map");

/** A map in parts, as the fake server keeps it. */
const SEEDED_MAP = {
  id: "map-1",
  module: "acme.maps",
  type: "map",
  name: "Harbor",
  parted: true,
  content: {
    head: { title: "Harbor" },
    parts: {
      "objects/places/0,0": {
        "obj-a": { x: 1, y: 2, name: "Bakery door", type: "door" },
        "obj-b": { x: 5, y: 6, name: "Well" },
      },
    },
  },
};

/**
 * Catches a render error and shows its message.
 */
class Boundary extends Component<{ readonly children: ReactNode }, { readonly error: string | null }> {
  override state = { error: null as string | null };

  static getDerivedStateFromError(error: unknown): { error: string } {
    return { error: error instanceof Error ? error.message : String(error) };
  }

  override render(): ReactNode {
    return this.state.error === null ? this.props.children : <output aria-label="error">{this.state.error}</output>;
  }
}

describe("useModuleParts", () => {
  test("reads the head and parts of one of the module's own documents, outside a view of it", async () => {
    function Reader(): ReactElement {
      const { read } = useModuleParts(MAP);
      const [text, setText] = useState("loading");
      useEffect(() => {
        void read("map-1", { keys: ["objects/places/0,0"], head: true }).then((answer) =>
          setText(answer === null ? "none" : `${JSON.stringify(answer.head?.content)} ${Object.keys(answer.parts.find((part) => part.key === "objects/places/0,0")?.content ?? {}).join("+")}`),
        );
      }, [read]);
      return <output aria-label="read">{text}</output>;
    }
    const view = await renderView(Reader, { documentType: BOARD, content: {}, projectWork: [SEEDED_MAP] });
    await waitFor(() => expect(view.getByLabelText("read").textContent).toBe('{"title":"Harbor"} obj-a+obj-b'));
  });

  test("answers null for a document that is not there", async () => {
    function Reader(): ReactElement {
      const { read } = useModuleParts(MAP);
      const [text, setText] = useState("loading");
      useEffect(() => {
        void read("missing", { keys: [], head: true }).then((answer) => setText(answer === null ? "none" : "read"));
      }, [read]);
      return <output aria-label="read">{text}</output>;
    }
    const view = await renderView(Reader, { documentType: BOARD, content: {}, projectWork: [SEEDED_MAP] });
    await waitFor(() => expect(view.getByLabelText("read").textContent).toBe("none"));
  });

  test("refuses another module's type", async () => {
    function Reader(): ReactElement {
      useModuleParts(FOREIGN);
      return <p>read</p>;
    }
    const view = await renderView(
      () => (
        <Boundary>
          <Reader />
        </Boundary>
      ),
      { documentType: BOARD, content: {}, projectWork: [SEEDED_MAP] },
    );
    expect(view.getByLabelText("error").textContent).toContain("acme.other/map");
  });
});

describe("useModuleParts keys", () => {
  test("lists the keys of a document's parts, filtered by a prefix", async () => {
    function Lister(): ReactElement {
      const { keys } = useModuleParts(MAP);
      const [text, setText] = useState("loading");
      useEffect(() => {
        void Promise.all([keys("map-1", "objects/"), keys("map-1", "tiles/"), keys("missing")]).then(([objects, tiles, missing]) =>
          setText(`${objects?.join("+") ?? "null"} | ${tiles?.join("+") ?? "null"} | ${missing === null ? "null" : "listed"}`),
        );
      }, [keys]);
      return <output aria-label="keys">{text}</output>;
    }
    const view = await renderView(Lister, { documentType: BOARD, content: {}, projectWork: [SEEDED_MAP] });
    await waitFor(() => expect(view.getByLabelText("keys").textContent).toBe("objects/places/0,0 |  | null"));
  });
});

describe("useObjectSearch with a document", () => {
  test("searches one of the module's own documents instead of the view's", async () => {
    function Finder(): ReactElement {
      const search = useObjectSearch({ part: "objects", query: "door", document: { type: MAP, id: "map-1" } });
      return (
        <output aria-label="found">
          {search.status}:{search.results.map((hit) => `${hit.layer}/${hit.id}`).join(" ")}
        </output>
      );
    }
    const view = await renderView(Finder, { documentType: BOARD, content: {}, projectWork: [SEEDED_MAP] });
    await view.host.clock.advance(1_000);
    await waitFor(() => expect(view.getByLabelText("found").textContent).toBe("ready:places/obj-a"));
    expect(view.host.server.searches.at(-1)?.documentId).toBe("map-1");
  });

  test("refuses another module's document", async () => {
    function Finder(): ReactElement {
      useObjectSearch({ part: "objects", query: "door", document: { type: FOREIGN, id: "map-1" } });
      return <p>found</p>;
    }
    const view = await renderView(
      () => (
        <Boundary>
          <Finder />
        </Boundary>
      ),
      { documentType: BOARD, content: {}, projectWork: [SEEDED_MAP] },
    );
    expect(view.getByLabelText("error").textContent).toContain("acme.other/map");
  });
});

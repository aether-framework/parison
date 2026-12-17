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
 * Tests of `useModuleDocuments` through `renderView` and the fake host.
 *
 * @packageDocumentation
 */

import { act, cleanup, waitFor } from "@testing-library/react";
import { Component, type ReactElement, type ReactNode } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { defineModule, documentType } from "../define/define.ts";
import { useModuleDocuments } from "./moduleDocuments.ts";
import { ContributionOutlet, contribute, defineSlot, useSlot } from "../contributions/slots.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";

afterEach(() => {
  cleanup();
});

/** A cast as the tests store it. */
interface Cast {
  readonly names: readonly string[];
}

/** The type the module reads. */
const CAST = documentType<Cast>("acme.casts", "cast", {
  parse: (content) => {
    const value = content as { readonly names?: unknown };
    if (!Array.isArray(value.names)) {
      throw new Error("a cast needs names");
    }
    return { names: value.names.map(String) };
  },
});

/** The type of the view's own document. */
const BOARD = documentType<{ readonly title: string }>("acme.casts", "board");

/** What the test host's legend slot takes: a component to show. */
interface LegendEntry {
  /** Loads the component. */
  readonly load: () => Promise<() => ReactElement>;
}

declare module "../contracts/slots.ts" {
  interface SlotTypes {
    "acme.maps/legend@1": LegendEntry;
  }
}

/** Another module's type. */
const OTHER = documentType<unknown>("acme.maps", "map");

/**
 * Prints the casts it reads.
 *
 * @returns the view
 */
function Casts(): ReactElement {
  const casts = useModuleDocuments(CAST);
  return (
    <div>
      <output aria-label="status">{casts.status}</output>
      <output aria-label="casts">{casts.documents.map((each) => `${each.id}:${each.name}:${each.content.names.join("+")}`).join(" ")}</output>
      <output aria-label="failed">{casts.failed.join(" ")}</output>
      <button type="button" onClick={casts.retry}>
        Try again
      </button>
    </div>
  );
}

/**
 * An error boundary that shows the message of what its children threw.
 */
class Boundary extends Component<{ readonly children: ReactNode }, { readonly error: string | null }> {
  state = { error: null };

  static getDerivedStateFromError(error: unknown): { readonly error: string } {
    return { error: error instanceof Error ? error.message : String(error) };
  }

  render(): ReactNode {
    return this.state.error === null ? this.props.children : <p role="alert">{this.state.error}</p>;
  }
}

describe("useModuleDocuments", () => {
  test("reads every document of the type in the project, ordered by id, and nothing else", async () => {
    const view = await renderView(Casts, {
      documentType: BOARD,
      content: { title: "Board" },
      projectWork: [
        { id: "cast-b", module: "acme.casts", type: "cast", name: "Harbor", content: { names: ["Wen"] } },
        { id: "cast-a", module: "acme.casts", type: "cast", name: "Village", content: { names: ["Bram", "Mira"] } },
        { id: "map-a", module: "acme.maps", type: "map", name: "Map", content: { names: ["Nobody"] } },
      ],
    });

    await waitFor(() => expect(view.getByLabelText("status").textContent).toBe("ready"));
    expect(view.getByLabelText("casts").textContent).toBe("cast-a:Village:Bram+Mira cast-b:Harbor:Wen");
    expect(view.getByLabelText("failed").textContent).toBe("");
  });

  test("hands each document its location for people, empty at the top of the project", async () => {
    function Places(): ReactElement {
      const casts = useModuleDocuments(CAST);
      return <output aria-label="places">{casts.documents.map((each) => `${each.name}@${each.location}`).join(" ")}</output>;
    }
    const view = await renderView(Places, {
      documentType: BOARD,
      content: { title: "Board" },
      projectWork: [
        { id: "cast-a", module: "acme.casts", type: "cast", name: "Harbor", content: { names: [] }, location: "Sonnenbach \u203A Harbor" },
        { id: "cast-b", module: "acme.casts", type: "cast", name: "Harbor", content: { names: [] } },
      ],
    });

    await waitFor(() => expect(view.getByLabelText("places").textContent).toBe("Harbor@Sonnenbach \u203A Harbor Harbor@"));
  });

  test("reads a document again when it changes, and drops one that is removed", async () => {
    const view = await renderView(Casts, {
      documentType: BOARD,
      content: { title: "Board" },
      projectWork: [{ id: "cast-a", module: "acme.casts", type: "cast", name: "Village", content: { names: ["Bram"] } }],
    });
    await waitFor(() => expect(view.getByLabelText("casts").textContent).toBe("cast-a:Village:Bram"));

    await act(async () => {
      view.host.server.edit("cast-a", () => ({ names: ["Bram", "Wen"] }));
      await Promise.resolve();
    });
    await waitFor(() => expect(view.getByLabelText("casts").textContent).toBe("cast-a:Village:Bram+Wen"));

    await act(async () => {
      view.host.server.remove("cast-a");
      await Promise.resolve();
    });
    await waitFor(() => expect(view.getByLabelText("casts").textContent).toBe(""));
  });

  test("leaves out and lists a document that cannot be read or parsed", async () => {
    const view = await renderView(Casts, {
      documentType: BOARD,
      content: { title: "Board" },
      projectWork: [
        { id: "cast-a", module: "acme.casts", type: "cast", name: "Broken", content: { names: "Bram" } },
        { id: "cast-b", module: "acme.casts", type: "cast", name: "Harbor", content: { names: ["Wen"] } },
      ],
    });

    await waitFor(() => expect(view.getByLabelText("status").textContent).toBe("ready"));
    expect(view.getByLabelText("casts").textContent).toBe("cast-b:Harbor:Wen");
    expect(view.getByLabelText("failed").textContent).toBe("cast-a");
  });

  test("reads a document that failed again for every component that shows it, when asked", async () => {
    const host = createFakeHost({});
    host.server.add({ id: "cast-a", module: "acme.casts", type: "cast", name: "Village", content: { names: ["Bram"] } });
    host.server.failNext("read", { problem: "network" });
    const view = await renderView(
      () => (
        <>
          <Casts />
          <Casts />
        </>
      ),
      { documentType: BOARD, content: { title: "Board" }, host },
    );

    const texts = (label: string): (string | null)[] => view.getAllByLabelText(label).map((each) => each.textContent);
    await waitFor(() => expect(texts("failed")).toEqual(["cast-a", "cast-a"]));
    await view.user.click(view.getAllByRole("button", { name: "Try again" })[0] as HTMLElement);
    await waitFor(() => expect(texts("casts")).toEqual(["cast-a:Village:Bram", "cast-a:Village:Bram"]));
    expect(texts("failed")).toEqual(["", ""]);
    expect(texts("status")).toEqual(["ready", "ready"]);
  });

  test("refuses another module's document type", async () => {
    /**
     * Asks for a map of another module.
     *
     * @returns never
     */
    function Foreign(): ReactElement {
      useModuleDocuments(OTHER);
      return <p />;
    }
    /**
     * The view around it, with a boundary.
     *
     * @returns the view
     */
    function Guarded(): ReactElement {
      return (
        <Boundary>
          <Foreign />
        </Boundary>
      );
    }
    const quiet = console.error;
    console.error = () => undefined;
    try {
      const view = await renderView(Guarded, { documentType: BOARD, content: { title: "Board" } });
      expect(view.getByRole("alert").textContent).toBe(
        "useModuleDocuments reads only the calling module's own documents: acme.casts asked for acme.maps/map. Another module's data reaches you through what its slot passes.",
      );
    } finally {
      console.error = quiet;
    }
  });

  test("inside a contribution, reads the contributor's documents in the host's view", async () => {
    const host = defineModule({ id: "acme.maps", views: [], slots: [defineSlot("acme.maps/legend@1")] });
    const contributor = defineModule({
      id: "acme.casts",
      views: [],
      contributions: [contribute("acme.maps/legend@1", "casts", { load: async () => Casts })],
    });

    /**
     * The host's view: renders every legend entry.
     *
     * @returns the view
     */
    function Legend(): ReactElement {
      const entries = useSlot("acme.maps/legend@1");
      return (
        <div>
          {entries.map((entry) => (
            <ContributionOutlet key={entry.key} contribution={entry} load={entry.value.load} props={{}} />
          ))}
        </div>
      );
    }

    const view = await renderView(Legend, {
      documentType: OTHER,
      content: {},
      module: host,
      modules: [contributor],
      projectWork: [{ id: "cast-a", module: "acme.casts", type: "cast", name: "Village", content: { names: ["Bram"] } }],
    });

    await waitFor(() => expect(view.getByLabelText("casts").textContent).toBe("cast-a:Village:Bram"));
  });
});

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
 * Tests of `useModuleDocument`: one of the calling module's own documents, read and changed from a contribution, a
 * place or a view of another document, through the fake host.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, waitFor } from "@testing-library/react";
import { Component, type ReactElement, type ReactNode } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { useEditorContext } from "../context/context.ts";
import type { DocumentTypeRef } from "../contracts/module.ts";
import { defineModule, documentType } from "../define/define.ts";
import { useDocument } from "./useDocument.ts";
import { ContributionScopeContext } from "../host/bridge-helpers.ts";
import { createDocumentStoreRegistry } from "../host/documents.ts";
import { HostProvider } from "../host/provider.ts";
import { useModuleDocument } from "./moduleDocuments.ts";
import { PlaceScope } from "../define/places.ts";
import { ContributionOutlet, contribute, defineSlot, useSlot } from "../contributions/slots.ts";
import { createFakeHost, fakeHostBridge } from "../testing/fakeHost.ts";
import { renderContribution } from "../testing/renderContribution.ts";
import { renderView } from "../testing/renderView.ts";

afterEach(() => {
  cleanup();
});

/** A cast as the tests store it. */
interface Cast {
  readonly names: readonly string[];
}

/** The contributor's type. */
const CAST = documentType<Cast>("acme.casts", "cast", {
  parse: (content) => {
    const value = content as { readonly names?: unknown };
    if (!Array.isArray(value.names)) {
      throw new Error("a cast needs names");
    }
    return { names: value.names.map(String) };
  },
});

/** Another type of the contributor, to ask for the wrong one. */
const NOTES = documentType<unknown>("acme.casts", "notes");

/** The host module's map, which the contributor must not change. */
const MAP = documentType<{ readonly title: string }>("acme.maps", "map");

/** What the map's legend slot takes: a component to show beside the map. */
interface LegendEntry {
  /** Loads the component. */
  readonly load: () => Promise<() => ReactElement>;
}

declare module "../contracts/slots.ts" {
  interface SlotTypes {
    "acme.maps/legend@2": LegendEntry;
  }
}

/** The id of the cast every test edits. */
const CAST_ID = "cast-village";

/** The project's documents: the cast, and the host's map. */
const DOCUMENTS = [
  { id: CAST_ID, module: "acme.casts", type: "cast", name: "Village", content: { names: ["Bram"] } },
  { id: "notes-1", module: "acme.casts", type: "notes", name: "Notes", content: {} },
] as const;

/**
 * Shows the cast and adds a name to it, as a contribution would.
 *
 * @param props - the cast's id
 * @returns the editor
 */
function CastEditor({ id = CAST_ID }: { readonly id?: string }): ReactElement {
  const cast = useModuleDocument(CAST, id);
  if (cast.status === "failed") {
    return (
      <button type="button" onClick={cast.retry}>
        {`failed: ${cast.message}`}
      </button>
    );
  }
  if (cast.status !== "ready") {
    return <output aria-label="status">{cast.status}</output>;
  }
  const { document } = cast;
  return (
    <div>
      <output aria-label="status">{cast.status}</output>
      <output aria-label="name">{cast.name}</output>
      <output aria-label="names">{document.content.names.join("+")}</output>
      <output aria-label="save">{document.saveState.status === "readOnly" ? `readOnly:${document.saveState.reason}` : document.saveState.status}</output>
      <button
        type="button"
        disabled={!document.canEdit}
        onClick={() => document.change((current) => ({ names: [...current.names, "Mira"] }), { label: "Add Mira" })}
      >
        Add Mira
      </button>
    </div>
  );
}

/**
 * The cast editor of the village cast, as the contribution shows it.
 *
 * @returns the editor
 */
function VillageCast(): ReactElement {
  return <CastEditor />;
}

/** The contributor, which adds the cast editor to the map's legend. */
const CONTRIBUTOR = defineModule({
  id: "acme.casts",
  views: [],
  contributions: [contribute("acme.maps/legend@2", "cast", { load: async () => VillageCast })],
});

/** The host, which owns the legend slot. */
const HOST = defineModule({ id: "acme.maps", views: [], slots: [defineSlot("acme.maps/legend@2")] });

/**
 * The host's view: its own map title, and every legend entry.
 *
 * @returns the view
 */
function MapWithLegend(): ReactElement {
  const map = useDocument(MAP);
  const entries = useSlot("acme.maps/legend@2");
  return (
    <div>
      <h1>{map.content.title}</h1>
      {entries.map((entry) => (
        <ContributionOutlet key={entry.key} contribution={entry} load={entry.value.load} props={{}} fallback={<p role="alert">legend failed</p>} />
      ))}
    </div>
  );
}

/**
 * Renders the contributor's editor alone, in a project with the cast.
 *
 * @param options - the host, if a test scripts one
 * @returns the rendered contribution
 */
function renderAlone(options: { readonly host?: ReturnType<typeof createFakeHost> } = {}): ReturnType<typeof renderContribution> {
  return renderContribution(CONTRIBUTOR, "acme.maps/legend@2", "cast", {
    project: { documents: DOCUMENTS },
    ...(options.host === undefined ? {} : { host: options.host }),
    render: (entry) => <ContributionOutlet contribution={entry} load={entry.value.load} props={{}} />,
  });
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

describe("useModuleDocument", () => {
  test("opens the contributor's own document inside another module's view, and saves its changes there", async () => {
    const view = await renderView(MapWithLegend, {
      documentType: MAP,
      content: { title: "Sonnenbach" },
      module: HOST,
      modules: [CONTRIBUTOR],
      projectWork: [...DOCUMENTS],
    });
    await waitFor(() => expect(view.getByLabelText("names").textContent).toBe("Bram"));
    expect(view.getByLabelText("name").textContent).toBe("Village");

    await view.user.click(view.getByRole("button", { name: "Add Mira" }));
    expect(view.getByLabelText("names").textContent).toBe("Bram+Mira");
    await act(async () => {
      await view.host.clock.advance(1_000);
    });

    await waitFor(() => expect(view.getByLabelText("save").textContent).toBe("saved"));
    expect(view.host.server.get(CAST_ID)?.content).toEqual({ names: ["Bram", "Mira"] });
    // The host's own document is untouched.
    expect(view.content()).toEqual({ title: "Sonnenbach" });
    expect(view.host.server.saves.every((save) => save.documentId === CAST_ID)).toBe(true);
  });

  test("works in a contribution rendered alone, finding the project itself", async () => {
    const view = await renderAlone();
    await waitFor(() => expect(view.getByLabelText("names").textContent).toBe("Bram"));

    await view.user.click(view.getByRole("button", { name: "Add Mira" }));
    await act(async () => {
      await view.host.clock.advance(1_000);
    });

    await waitFor(() => expect(view.host.server.get(CAST_ID)?.content).toEqual({ names: ["Bram", "Mira"] }));
  });

  test("shares the store of a view of the same document, so both show a change at once", async () => {
    /**
     * The cast's own view, with a second part that works on the same document through the hook.
     *
     * @returns the view
     */
    function CastView(): ReactElement {
      const cast = useDocument(CAST);
      const { document } = useEditorContext();
      return (
        <div>
          <output aria-label="view">{cast.content.names.join("+")}</output>
          <CastEditor id={document.id} />
        </div>
      );
    }
    const view = await renderView(CastView, { documentType: CAST, content: { names: ["Wen"] }, module: CONTRIBUTOR });
    await waitFor(() => expect(view.getByLabelText("names").textContent).toBe("Wen"));
    const reads = view.host.server.readCount;

    await view.user.click(view.getByRole("button", { name: "Add Mira" }));

    expect(view.getByLabelText("view").textContent).toBe("Wen+Mira");
    expect(view.getByLabelText("names").textContent).toBe("Wen+Mira");
    expect(view.document.handle.history.canUndo).toBe(true);
    expect(view.host.server.readCount).toBe(reads);
  });

  test("refuses another module's type, even inside a contribution", async () => {
    /**
     * A contribution that reaches for the host's map.
     *
     * @returns never
     */
    function Grabby(): ReactElement {
      useModuleDocument(MAP, "map-1");
      return <p />;
    }
    const grabby = defineModule({
      id: "acme.casts",
      views: [],
      contributions: [contribute("acme.maps/legend@2", "grabby", { load: async () => Grabby })],
    });
    const quiet = console.error;
    console.error = () => undefined;
    try {
      const view = await renderContribution(grabby, "acme.maps/legend@2", "grabby", {
        render: (entry) => (
          <Boundary>
            <ContributionOutlet contribution={entry} load={entry.value.load} props={{}} fallback={<p role="alert">contained</p>} />
          </Boundary>
        ),
      });
      expect((await view.findByRole("alert")).textContent).toBe("contained");
      const failure = view.host.contributionFailures.find((each) => each.key === "acme.casts:grabby");
      expect(failure?.error instanceof Error ? failure.error.message : null).toBe(
        "useModuleDocument reads and changes only the calling module's own documents: acme.casts asked for acme.maps/map. Another module's data reaches you through what its slot passes.",
      );
    } finally {
      console.error = quiet;
    }
  });

  test("reports a document that is not there, or of another type, as missing", async () => {
    /**
     * Asks for the notes document as a cast, and for an id nobody has.
     *
     * @returns the states
     */
    function Lookups(): ReactElement {
      const wrongType = useModuleDocument(CAST, "notes-1");
      const absent = useModuleDocument(CAST, "nobody");
      const notes = useModuleDocument(NOTES, "notes-1");
      return <output aria-label="states">{`${wrongType.status} ${absent.status} ${notes.status}`}</output>;
    }
    const lookups = defineModule({
      id: "acme.casts",
      views: [],
      contributions: [contribute("acme.maps/legend@2", "lookups", { load: async () => Lookups })],
    });
    const view = await renderContribution(lookups, "acme.maps/legend@2", "lookups", {
      project: { documents: DOCUMENTS },
      render: (entry) => <ContributionOutlet contribution={entry} load={entry.value.load} props={{}} />,
    });

    await waitFor(() => expect(view.getByLabelText("states").textContent).toBe("missing missing ready"));
  });

  test("a viewer sees the document but cannot change it", async () => {
    const view = await renderContribution(CONTRIBUTOR, "acme.maps/legend@2", "cast", {
      project: { documents: DOCUMENTS },
      role: "VIEWER",
      render: (entry) => <ContributionOutlet contribution={entry} load={entry.value.load} props={{}} />,
    });

    await waitFor(() => expect(view.getByLabelText("names").textContent).toBe("Bram"));
    expect(view.getByLabelText("save").textContent).toBe("readOnly:role");
    expect((view.getByRole("button", { name: "Add Mira" }) as HTMLButtonElement).disabled).toBe(true);
  });

  test("a document whose module is off in the project turns read only when the save is refused, keeping the change", async () => {
    const view = await renderAlone();
    await waitFor(() => expect(view.getByLabelText("names").textContent).toBe("Bram"));
    view.host.server.failNext("save", { problem: "module-missing", status: 409, message: "The module acme.casts is turned off in this project." });

    await view.user.click(view.getByRole("button", { name: "Add Mira" }));
    await act(async () => {
      await view.host.clock.advance(1_000);
    });

    await waitFor(() => expect(view.getByLabelText("save").textContent).toBe("readOnly:moduleUnavailable"));
    expect(view.getByLabelText("names").textContent).toBe("Bram+Mira");
    expect(view.host.server.get(CAST_ID)?.content).toEqual({ names: ["Bram"] });
  });

  test("offline, the read fails with a retry that reads again", async () => {
    const host = createFakeHost();
    host.server.failNext("read", { problem: "network", message: "The server could not be reached." });
    const view = await renderAlone({ host });

    const retry = await view.findByRole("button", { name: "failed: The server could not be reached." });
    await view.user.click(retry);

    await waitFor(() => expect(view.getByLabelText("names").textContent).toBe("Bram"));
  });

  test("saves what is left and closes the store when the last user unmounts", async () => {
    const view = await renderAlone();
    await waitFor(() => expect(view.getByLabelText("names").textContent).toBe("Bram"));
    await view.user.click(view.getByRole("button", { name: "Add Mira" }));

    view.unmount();
    await act(async () => {
      await view.host.clock.runAll();
    });

    expect(view.host.server.get(CAST_ID)?.content).toEqual({ names: ["Bram", "Mira"] });
  });

  test("a tab of the document opened and closed meanwhile shares the store and leaves it open for the hook", async () => {
    const host = createFakeHost();
    host.server.add(DOCUMENTS[0]);
    const bridge = fakeHostBridge(host);
    const registry = createDocumentStoreRegistry(bridge);
    /**
     * Module code outside any view, naming its project.
     *
     * @returns the editor in the contributor's scope
     */
    function Outside(): ReactElement {
      return (
        <ContributionScopeContext.Provider value={{ moduleId: "acme.casts", key: "acme.casts:cast", slot: "acme.maps/legend@2" }}>
          <ProjectEditor />
        </ContributionScopeContext.Provider>
      );
    }
    /**
     * The editor with an explicit project.
     *
     * @returns the editor
     */
    function ProjectEditor(): ReactElement {
      const cast = useModuleDocument(CAST, CAST_ID, "project-1");
      return <output aria-label="names">{cast.status === "ready" ? cast.document.content.names.join("+") : cast.status}</output>;
    }
    const view = render(
      <HostProvider bridge={bridge}>
        <Outside />
      </HostProvider>,
    );
    await waitFor(() => expect(view.getByLabelText("names").textContent).toBe("Bram"));
    const held = registry.find(CAST_ID);
    expect(held).not.toBeNull();

    const read = host.server.get(CAST_ID);
    if (read === null) {
      throw new Error("the fake server lost the cast");
    }
    expect(registry.open("project-1", read, CAST as DocumentTypeRef<unknown>)).toBe(held);
    await act(async () => {
      await registry.close(CAST_ID);
    });
    expect(registry.find(CAST_ID)).toBe(held);

    act(() => held?.getSnapshot().handle.change((current) => ({ names: [...(current as Cast).names, "Wen"] })));
    expect(view.getByLabelText("names").textContent).toBe("Bram+Wen");

    view.unmount();
    await act(async () => {
      await host.clock.runAll();
    });
    expect(registry.find(CAST_ID)).toBeNull();
    expect(host.server.get(CAST_ID)?.content).toEqual({ names: ["Bram", "Wen"] });
  });

  test("in a place, finds the place's project", async () => {
    const host = createFakeHost();
    const view = await renderContribution(CONTRIBUTOR, "acme.maps/legend@2", "cast", {
      host,
      project: { documents: DOCUMENTS },
      render: (entry) => (
        <PlaceScope value={{ project: { id: "project-1", name: "Starely" }, permissions: { role: "EDITOR", canEdit: true } }}>
          <ContributionOutlet contribution={entry} load={entry.value.load} props={{}} />
        </PlaceScope>
      ),
    });

    await waitFor(() => expect(view.getByLabelText("names").textContent).toBe("Bram"));
  });
});

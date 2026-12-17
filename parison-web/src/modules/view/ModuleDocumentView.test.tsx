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

import { documentType, useConfirm, useDocument, type DocumentViewDefinition, type ViewComponent } from "@parison/module-sdk";
import type { DocumentRead } from "@parison/module-sdk/host";
import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { StrictMode, useEffect, type ReactElement } from "react";
import { afterEach, beforeAll, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import type { Project, User } from "@/api/types";
import { ModuleHost, useOpenStore } from "@/modules/bridge/host";
import { ModuleDocumentView } from "@/modules/view/ModuleDocumentView";
import { ModuleLoadError, type LoadedModule, type ModuleSource } from "@/modules/runtime/loader";
import { moduleRuntime } from "@/modules/runtime/runtime";

/** The document type of the test module. */
const MAP = documentType<{ title: string }>("acme.maps", "map");

/** The signed-in user. */
const USER: User = { username: "ada", displayName: "Ada", administrator: true, disabled: false, state: "ACTIVE",
  createdAt: "2026-11-01T00:00:00Z", lastSignInAt: null, version: 0 };

/** The project. */
const PROJECT: Project = {
  id: "p1", name: "Starely", description: null, role: "EDITOR", organization: null, createdAt: "2026-11-01T00:00:00Z",
  updatedAt: "2026-11-01T00:00:00Z", updatedBy: null, version: 0, modules: ["acme.maps"],
};

/** The source of the test module. */
const SOURCE: ModuleSource = {
  id: "acme.maps", entry: "/modules/acme.maps/1.0.0-00000000/entry.js", styles: [], sdk: "0.1.0", documents: { map: 1 }, development: false,
};

/**
 * Builds a read of a document of the test module.
 *
 * @param id - the document id
 * @param dataVersion - its data version
 * @returns the read
 */
function seedOf(id: string, dataVersion = 1): DocumentRead {
  return {
    summary: {
      id, module: "acme.maps", type: "map", name: "Overworld", version: 1, dataVersion,
      updatedAt: "2026-11-26T09:00:00Z", updatedBy: null, progress: [], work: [],
    },
    content: { title: "Overworld map" },
  };
}

/**
 * Makes the loader return a module with one view.
 *
 * @param component - the view's component
 * @param load - loads the view's chunk; by default it resolves to the component
 * @returns the loaded module
 */
function loadedWith(component: ViewComponent, load: () => Promise<ViewComponent> = async () => component): LoadedModule {
  const view: DocumentViewDefinition<unknown> = { id: "map-editor", documentType: MAP, load };
  const loaded: LoadedModule = { source: SOURCE, definition: { id: "acme.maps", views: [view] }, documentView: 1 };
  vi.spyOn(moduleRuntime().loader, "load").mockReturnValue(Promise.resolve(loaded));
  return loaded;
}

/**
 * Renders the document area inside the host.
 *
 * @param id - the document id
 * @param source - the module's source
 * @param dataVersion - the document's data version
 * @returns the render result
 */
function show(id: string, source: ModuleSource | null = SOURCE, dataVersion = 1) {
  return render(
    <ModuleHost user={USER}>
      <h1 id="title">Overworld</h1>
      <ModuleDocumentView project={PROJECT} seed={seedOf(id, dataVersion)} source={source} moduleName="Maps" labeledBy="title" />
    </ModuleHost>,
  );
}

/**
 * A view that reads its document.
 *
 * @returns the view
 */
function TitleView(): ReactElement {
  const document = useDocument(MAP);
  return <p>Title: {document.content.title}</p>;
}

beforeAll(() => {
  // The runtime asks the server for its boot id; there is no server here.
  vi.stubGlobal("fetch", async () => new Response(null, { status: 503 }));
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("ModuleDocumentView", () => {
  it("mounts the view in the module's scope with its store and a scoped overlay container", async () => {
    loadedWith(TitleView);
    const { container } = show("d-mount");
    expect(await screen.findByText("Title: Overworld map")).toBeTruthy();
    expect(container.querySelector(".pm-acme--maps")).not.toBeNull();
    expect(document.body.querySelector("body > .pm-acme--maps[data-parison-overlays='acme.maps']")).not.toBeNull();
    expect(moduleRuntime().registry.find("d-mount")?.documentType).toBe(MAP);
  });

  it("contains a view that throws and offers to retry or to show the data", async () => {
    let fail = true;
    const Failing = (): ReactElement => {
      if (fail) {
        throw new Error("kaputt");
      }
      return <p>Recovered</p>;
    };
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    loadedWith(Failing);
    show("d-throw");
    expect(await screen.findByText("The editor of Maps stopped working")).toBeTruthy();
    const alert = screen.getByRole("alert");
    expect(within(alert).getByText("Technical detail")).toBeTruthy();
    expect(console.error).toHaveBeenCalled();

    await userEvent.click(screen.getByRole("button", { name: "Show data" }));
    expect(screen.getByRole("heading", { name: "Showing the data instead of the editor" })).toBeTruthy();
    expect(within(screen.getByRole("region", { name: "Overworld" })).getByText("Overworld map")).toBeTruthy();

    fail = false;
    await userEvent.click(screen.getByRole("button", { name: "Back to the editor" }));
    expect(await screen.findByText("Recovered")).toBeTruthy();
  });

  it("explains a module built for a newer Parison", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    vi.spyOn(moduleRuntime().loader, "load").mockReturnValue(
      Promise.reject(new ModuleLoadError("acme.maps", "newerParison", "The UI imports Sparkle.")),
    );
    show("d-newer");
    expect(await screen.findByText("The editor of Maps could not be loaded")).toBeTruthy();
    expect(screen.getByText(/built for a newer Parison/)).toBeTruthy();
  });

  it("shows the data of a module without a UI", () => {
    show("d-none", null);
    expect(screen.getByRole("heading", { name: "No editor for this content yet" })).toBeTruthy();
    expect(within(screen.getByRole("region", { name: "Overworld" })).getByText("Overworld map")).toBeTruthy();
  });

  it("tells the screen while the data is shown in place of a view, and not while the view is", async () => {
    const signal = vi.fn();
    const viewFor = (id: string, source: ModuleSource | null) => (
      <ModuleHost user={USER}>
        <h1 id="title">Overworld</h1>
        <ModuleDocumentView project={PROJECT} seed={seedOf(id)} source={source} moduleName="Maps" labeledBy="title" onDataView={signal} />
      </ModuleHost>
    );
    const data = render(viewFor("d-signal-data", null));
    expect(signal.mock.calls).toEqual([[true]]);
    data.unmount();
    expect(signal.mock.calls).toEqual([[true], [false]]);

    signal.mockClear();
    loadedWith(TitleView);
    render(viewFor("d-signal-view", SOURCE));
    expect(await screen.findByText("Title: Overworld map")).toBeTruthy();
    expect(signal).not.toHaveBeenCalled();
  });

  it("shows a document of a module the project turned off as read-only data, without loading the module", () => {
    const load = vi.spyOn(moduleRuntime().loader, "load");
    const signal = vi.fn();
    render(
      <ModuleHost user={USER}>
        <h1 id="title">Overworld</h1>
        <ModuleDocumentView
          project={PROJECT}
          seed={seedOf("d-off")}
          source={SOURCE}
          moduleName="Maps"
          labeledBy="title"
          onDataView={signal}
          turnedOff="Maps is turned off in this project."
          offAction={<a href="/projects/p1/modules">Open the project's modules</a>}
        />
      </ModuleHost>,
    );
    expect(screen.getByRole("heading", { name: "Read only while its module is off" })).toBeTruthy();
    expect(screen.getByText("Maps is turned off in this project.")).toBeTruthy();
    expect(screen.getByRole("link", { name: "Open the project's modules" })).toBeTruthy();
    expect(within(screen.getByRole("region", { name: "Overworld" })).getByText("Overworld map")).toBeTruthy();
    expect(signal.mock.calls).toEqual([[true]]);
    expect(load).not.toHaveBeenCalled();
  });

  it("shows the data of a document in another data version than the view's", async () => {
    loadedWith(TitleView);
    show("d-version", SOURCE, 2);
    expect(await screen.findByText(/built for another data version/)).toBeTruthy();
    expect(screen.queryByText("Title: Overworld map")).toBeNull();
  });

  it("opens a store in StrictMode without updating other components during render", async () => {
    const errors = vi.spyOn(console, "error").mockImplementation(() => undefined);
    loadedWith(TitleView);
    const Watcher = (): ReactElement => <p>{useOpenStore("d-strict") === null ? "closed" : "open"}</p>;
    render(
      <StrictMode>
        <ModuleHost user={USER}>
          <Watcher />
          <h1 id="title">Overworld</h1>
          <ModuleDocumentView project={PROJECT} seed={seedOf("d-strict")} source={SOURCE} moduleName="Maps" labeledBy="title" />
        </ModuleHost>
      </StrictMode>,
    );
    expect(await screen.findByText("Title: Overworld map")).toBeTruthy();
    expect(await screen.findByText("open")).toBeTruthy();
    const messages = errors.mock.calls.map((call) => String(call[0]));
    expect(messages.filter((message) => /while rendering a different component|Cannot update a component/.test(message))).toEqual([]);
  });

  it("explains a view chunk that could not be fetched as unreachable and checks for an update", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    const check = vi.spyOn(moduleRuntime().updates, "check").mockResolvedValue(undefined);
    loadedWith(TitleView, () => Promise.reject(new TypeError("Failed to fetch dynamically imported module: /modules/acme.maps/1.0.0/view.js")));
    show("d-chunk");
    expect(await screen.findByText("The editor of Maps could not be loaded")).toBeTruthy();
    expect(screen.getByText(/Its files could not be fetched/)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Reload" })).toBeTruthy();
    expect(check).toHaveBeenCalled();
  });

  it("clears the store's fault before the boundary's retry mounts the view again", async () => {
    let fail = true;
    const Failing = (): ReactElement => {
      if (fail) {
        throw new Error("kaputt");
      }
      return <p>Recovered</p>;
    };
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    loadedWith(Failing);
    show("d-fault");
    expect(await screen.findByText("The editor of Maps stopped working")).toBeTruthy();
    const store = moduleRuntime().registry.find("d-fault");
    if (store === null) {
      throw new Error("the store is not open");
    }
    const clear = vi.spyOn(store, "clearFault");
    fail = false;
    await userEvent.click(screen.getByRole("button", { name: "Try again" }));
    expect(await screen.findByText("Recovered")).toBeTruthy();
    expect(clear).toHaveBeenCalledTimes(1);
  });

  it("withdraws a view's question when the view unmounts", async () => {
    let answer: Promise<boolean> | null = null;
    const Asking = (): ReactElement => {
      const confirm = useConfirm();
      useEffect(() => {
        answer ??= confirm({ title: "Remove the layer?", confirmLabel: "Remove" });
      }, [confirm]);
      return <p>Asking</p>;
    };
    loadedWith(Asking);
    const { rerender } = show("d-confirm");
    expect(await screen.findByText("Asking")).toBeTruthy();
    expect(moduleRuntime().bridge.pendingConfirm()?.request.title).toBe("Remove the layer?");
    // The host stays; only the view goes, as when its tab closes.
    rerender(<ModuleHost user={USER}><p>No document</p></ModuleHost>);
    expect(screen.queryByText("Asking")).toBeNull();
    expect(moduleRuntime().bridge.pendingConfirm()).toBeNull();
    expect(await (answer as Promise<boolean> | null)).toBe(false);
  });
});

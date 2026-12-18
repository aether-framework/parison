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
 * Tests of the content history hooks with a module that is not a translation module: a tile set whose tiles have
 * names. A view shows one tile's history, restores a change, pages, and shows who changed each tile last.
 *
 * @packageDocumentation
 */

import { cleanup } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { DocumentViewDefinition } from "../contracts/module.ts";
import { DOCUMENT_TIMING } from "../contracts/protocol.ts";
import { documentType } from "../define/define.ts";
import { useDocument } from "../document/useDocument.ts";
import { patience } from "../testing/patience.ts";
import { renderView } from "../testing/renderView.ts";
import { historyPath } from "./paths.ts";
import { restoreRevision } from "./restore.ts";
import { useDocumentHistory, useLastChanges } from "./useDocumentHistory.ts";

/** A tile of the tile set. */
interface Tile {
  readonly id: string;
  readonly name: string;
}

/** The tile set document. */
interface TileSet {
  readonly tiles: readonly Tile[];
}

/** The document type of the fake module. */
const TILES = documentType<TileSet>("acme.tilemap", "tileset");

/**
 * Shows the history of the first tile, with a restore button per change and a "who last" line per tile.
 *
 * @returns the view
 */
function TileHistory(): ReactElement {
  const document = useDocument(TILES);
  const [pageSize] = useState(2);
  const tile = document.content.tiles[0] as Tile;
  const history = useDocumentHistory(["tiles", { id: tile.id }], { pageSize });
  const last = useLastChanges(["tiles"]);
  return (
    <div>
      <input
        aria-label="Name"
        value={tile.name}
        onChange={(event) =>
          document.change((current) => ({ tiles: current.tiles.map((each) => (each.id === tile.id ? { ...each, name: event.target.value } : each)) }), {
            coalesce: "name",
          })
        }
      />
      <output aria-label="status">{history.status}</output>
      <ol aria-label="changes">
        {history.revisions.map((revision) => (
          <li key={revision.id}>
            {`${revision.user?.displayName ?? "former member"} ${revision.kind} ${revision.after.state === "present" ? String(revision.after.value) : "-"}`}
            {revision.restorable ? (
              <button type="button" onClick={() => document.change((current) => restoreRevision(current, revision, "before"), { kind: "restore", label: "Restore" })}>
                {`Restore ${revision.id}`}
              </button>
            ) : null}
          </li>
        ))}
      </ol>
      {history.hasMore ? (
        <button type="button" onClick={history.loadMore}>
          Older
        </button>
      ) : null}
      {history.status === "failed" ? (
        <button type="button" onClick={history.retry}>
          Retry
        </button>
      ) : null}
      <output aria-label="last">{last.changes.get(historyPath(["tiles", { id: tile.id }, "name"]))?.user?.displayName ?? "nobody"}</output>
      <button type="button" onClick={() => document.history.undo()}>
        Undo
      </button>
    </div>
  );
}

/** The view definition. */
const view: DocumentViewDefinition<TileSet> = { id: "tile-history", documentType: TILES, load: async () => TileHistory };

/** One member of the project. */
const MARA = { username: "mara", displayName: "Mara" } as const;

/** Another member of the project. */
const AIKO = { username: "aiko", displayName: "Aiko" } as const;

/**
 * Shows the whole document's changes by one person between two instants, with buttons that switch the person.
 *
 * @returns the view
 */
function FilteredHistory(): ReactElement {
  const [by, setBy] = useState("mara");
  const history = useDocumentHistory([], { by, since: "2026-11-26T18:00:00Z", until: "2026-11-26T18:05:00Z" });
  return (
    <div>
      <output aria-label="filtered">
        {history.revisions.map((revision) => `${revision.after.state === "present" ? String(revision.after.value) : "-"};`).join("")}
      </output>
      <button type="button" onClick={() => setBy("aiko")}>
        Aiko
      </button>
    </div>
  );
}

/** The filtered view's definition. */
const filteredView: DocumentViewDefinition<TileSet> = { id: "tile-filtered", documentType: TILES, load: async () => FilteredHistory };

/** The fake module. */
const module = { id: "acme.tilemap", views: [view as DocumentViewDefinition<unknown>, filteredView as DocumentViewDefinition<unknown>] };

/** The content every test starts from. */
const CONTENT: TileSet = { tiles: [{ id: "grass", name: "Grass" }, { id: "rock", name: "Rock" }] };

afterEach(() => {
  cleanup();
});

describe("useDocumentHistory", () => {
  test("shows a saved change with the person who made it", async () => {
    const shown = await renderView(view, { content: CONTENT, module });
    expect(await shown.findByText("ready")).toBeTruthy();
    expect(shown.getByLabelText("changes").textContent).toBe("");
    await shown.user.type(shown.getByLabelText("Name"), "!");
    await shown.host.clock.advance(DOCUMENT_TIMING.quietMs);
    const name = shown.host.server.history(shown.documentId)[0]?.user?.displayName;
    expect(await shown.findByText(`${name} edit Grass!`, { exact: false })).toBeTruthy();
    expect(shown.host.server.saves.at(-1)?.kind).toBe("edit");
    expect(await shown.findByText(name ?? "", { selector: "output" })).toBeTruthy();
  });

  test("joins one person's edits of a property within ten minutes, as the server does", async () => {
    const shown = await renderView(view, { content: CONTENT, module });
    await shown.user.type(shown.getByLabelText("Name"), "a");
    await shown.host.clock.advance(DOCUMENT_TIMING.quietMs);
    await shown.user.type(shown.getByLabelText("Name"), "b");
    await shown.host.clock.advance(DOCUMENT_TIMING.quietMs);
    const changes = shown.host.server.history(shown.documentId);
    expect(changes).toHaveLength(1);
    expect(changes[0]?.before).toEqual({ state: "present", value: "Grass" });
    expect(changes[0]?.after).toEqual({ state: "present", value: "Grassab" });
  });

  test("saves a restore at once, labeled restore, as a new change that can be undone", async () => {
    const shown = await renderView(view, { content: CONTENT, module });
    await shown.user.type(shown.getByLabelText("Name"), "!");
    await shown.host.clock.advance(DOCUMENT_TIMING.quietMs);
    const edit = shown.host.server.history(shown.documentId)[0];
    await shown.user.click(await shown.findByRole("button", { name: `Restore ${edit?.id}` }));
    await shown.host.clock.advance(0);
    expect(shown.host.server.saves.at(-1)?.kind).toBe("restore");
    expect(shown.content().tiles[0]?.name).toBe("Grass");
    expect(await shown.findByText("restore Grass", { exact: false })).toBeTruthy();
    expect(shown.host.server.history(shown.documentId).map((change) => change.kind)).toEqual(["restore", "edit"]);

    await shown.user.click(shown.getByRole("button", { name: "Undo" }));
    await shown.host.clock.advance(DOCUMENT_TIMING.quietMs);
    expect(shown.content().tiles[0]?.name).toBe("Grass!");
    expect(shown.host.server.saves.at(-1)?.kind).toBe("edit");
  });

  test("pages through older changes and shows a former member", async () => {
    const shown = await renderView(view, { content: CONTENT, module });
    for (const [index, name] of ["G1", "G2", "G3"].entries()) {
      shown.host.server.addHistory(shown.documentId, {
        path: ["tiles", { id: "grass" }, "name"],
        before: "Grass",
        after: name,
        at: index * 1000,
        by: index === 0 ? null : { username: "mara", displayName: "Mara" },
      });
    }
    shown.host.server.addHistory(shown.documentId, { path: ["tiles", { id: "rock" }, "name"], before: "Rock", after: "Stone", at: 5000 });
    // A save by someone else that changes nothing still raises the version, so the history is read again.
    shown.host.server.edit(shown.documentId, (content) => content);
    await shown.document.refresh();
    expect(await shown.findByText("Mara edit G3", { exact: false })).toBeTruthy();
    expect(shown.getByLabelText("changes").children).toHaveLength(2);
    await shown.user.click(shown.getByRole("button", { name: "Older" }));
    expect(await shown.findByText("former member edit G1", { exact: false })).toBeTruthy();
    expect(shown.getByLabelText("changes").children).toHaveLength(3);
    expect(shown.queryByRole("button", { name: "Older" })).toBeNull();
    expect(shown.getByLabelText("changes").textContent).not.toContain("Stone");
  });

  test("does not offer a change from an earlier data version for restore", async () => {
    const shown = await renderView(view, { content: CONTENT, module, dataVersion: 2 });
    shown.host.server.addHistory(shown.documentId, { path: "/tiles/{grass}/name", before: "Gras", after: "Grass", dataVersion: 1 });
    shown.host.server.edit(shown.documentId, (content) => content);
    await shown.document.refresh();
    expect(await shown.findByText("edit Grass", { exact: false })).toBeTruthy();
    expect(shown.queryByRole("button", { name: /^Restore/ })).toBeNull();
  });

  test("says when the history cannot be read, and reads again on retry", async () => {
    const host = (await renderView(view, { content: CONTENT, module })).host;
    cleanup();
    host.server.failNext("history", { problem: "server", status: 500 });
    const shown = await renderView(view, { content: CONTENT, module, host });
    expect(await shown.findByText("failed")).toBeTruthy();
    await shown.user.click(shown.getByRole("button", { name: "Retry" }));
    expect(await shown.findByText("ready")).toBeTruthy();
  });

  test("reads only one person's changes in a time span, and starts again when the filter changes", async () => {
    const shown = await renderView(filteredView, { content: CONTENT, module });
    const at = (seconds: number): number => Date.parse("2026-11-26T18:00:00Z") + seconds * 1000;
    shown.host.server.addHistory(shown.documentId, { path: ["tiles", { id: "grass" }, "name"], before: "Grass", after: "Early", at: at(-60), by: MARA });
    shown.host.server.addHistory(shown.documentId, { path: ["tiles", { id: "grass" }, "name"], before: "Early", after: "Late", at: at(60), by: MARA });
    shown.host.server.addHistory(shown.documentId, { path: ["tiles", { id: "rock" }, "name"], before: "Rock", after: "Stone", at: at(120), by: AIKO });
    shown.host.server.addHistory(shown.documentId, { path: ["tiles", { id: "rock" }, "name"], before: "Stone", after: "Pebble", at: at(600), by: MARA });
    shown.host.server.edit(shown.documentId, (content) => content);
    await shown.document.refresh();
    const list = shown.getByLabelText("filtered");
    await expect.poll(() => list.textContent, { timeout: patience(2000) }).toBe("Late;");
    await shown.user.click(shown.getByRole("button", { name: "Aiko" }));
    await expect.poll(() => list.textContent, { timeout: patience(2000) }).toBe("Stone;");
  });
});

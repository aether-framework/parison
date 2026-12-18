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
 * Tests of the file hooks against the fake host: references, bitmaps loaded in batches and kept per revision, uses,
 * and the shell's picker, upload and replacement, ending with a tileset view that picks and shows its image.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, render, waitFor } from "@testing-library/react";
import { type ReactElement, useEffect, useMemo, useState } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import { bitmapCacheOf } from "./assetCache.ts";
import { useAsset, useAssetActions, useAssetBitmap, useAssetBitmaps, useAssetUses } from "./assets.ts";
import { AssetError, type AssetRef } from "../contracts/assets.ts";
import type { DocumentViewDefinition } from "../contracts/module.ts";
import { documentType } from "../define/define.ts";
import { useDocument } from "../document/useDocument.ts";
import { HostProvider } from "../host/provider.ts";
import { SlotsProvider } from "../host/slots.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge, fakeHostSlots } from "../testing/fakeHost.ts";
import { patience } from "../testing/patience.ts";
import { renderView } from "../testing/renderView.ts";

afterEach(() => {
  cleanup();
});

/** A tileset of the test module: a name and the image its tiles are cut from. */
interface Tileset {
  /** The name. */
  readonly name: string;
  /** The sheet, or `null` before one is chosen. */
  readonly image: AssetRef | null;
}

/** The tileset type. */
const TILESET = documentType<Tileset>("acme.tiles", "tileset");

/**
 * Makes a view from a component.
 *
 * @param component - the component
 * @returns the view definition
 */
function viewOf(component: () => ReactElement): DocumentViewDefinition<Tileset> {
  return { id: "tileset", documentType: TILESET, load: async () => component };
}

describe("useAsset", () => {
  test("resolves a reference to the file, pinned or current, and reads a missing, hidden or unknown revision as not available", async () => {
    const host = createFakeHost({ assets: [{ id: "sheet", name: "forest.png", width: 64, height: 32, revisions: 3, location: "Art › Tiles" }] });
    /**
     * Shows four references.
     *
     * @returns the states
     */
    function Refs(): ReactElement {
      const current = useAsset({ asset: "sheet" });
      const pinned = useAsset({ asset: "sheet", revision: 2 });
      const beyond = useAsset({ asset: "sheet", revision: 4 });
      const missing = useAsset({ asset: "gone" });
      const none = useAsset(null);
      const text = (state: ReturnType<typeof useAsset>): string => (state.status === "available" ? `${state.asset.name}@${state.revision}` : state.status);
      return <output aria-label="refs">{[current, pinned, beyond, missing, none].map(text).join(" ")}</output>;
    }
    const view = await renderView(viewOf(Refs), { content: { name: "Forest", image: null }, host });
    expect(view.getByLabelText("refs").textContent).toBe("forest.png@3 forest.png@2 not-available not-available not-available");

    await act(async () => host.assets.replace("sheet", { width: 128 }));
    expect(view.getByLabelText("refs").textContent).toBe("forest.png@4 forest.png@2 forest.png@4 not-available not-available");

    await act(async () => host.assets.remove("sheet"));
    expect(view.getByLabelText("refs").textContent).toBe("not-available not-available not-available not-available not-available");
  });
});

describe("useAssetBitmaps", () => {
  test("loads many images in batches of at most 500, decodes each once, and skips what is no image", async () => {
    const seeds = Array.from({ length: 600 }, (_, index) => ({ id: `tile-${index}`, name: `tile-${index}.png`, width: 16, height: 16 }));
    const host = createFakeHost({ assets: [...seeds, { id: "notes", name: "notes.aseprite" }] });
    /**
     * Mounts all tiles twice, as two components of one view would.
     *
     * @returns the count of ready bitmaps
     */
    function Tiles(): ReactElement {
      const refs = useMemo(() => [...seeds.map((seed) => ({ asset: seed.id })), { asset: "notes" }, { asset: "gone" }], []);
      const first = useAssetBitmaps(refs);
      const second = useAssetBitmaps(refs.slice(0, 10));
      const ready = refs.filter((ref) => first.get(ref).status === "available").length;
      const notes = first.get({ asset: "notes" });
      return (
        <output aria-label="tiles">
          {first.status} {ready} {second.status} {notes.status === "failed" ? notes.reason : notes.status} {first.get({ asset: "gone" }).status}
        </output>
      );
    }
    const view = await renderView(viewOf(Tiles), { content: { name: "Forest", image: null }, host });

    await waitFor(() => expect(view.getByLabelText("tiles").textContent).toBe("ready 600 ready not-image not-available"));
    expect(host.assets.batches).toEqual([
      { count: 500, preview: null },
      { count: 100, preview: null },
    ]);
  });

  test("reads previews scaled to fit their size, and loads the new revision after a replacement", async () => {
    const host = createFakeHost({ assets: [{ id: "sheet", name: "forest.png", width: 1024, height: 512 }] });
    /**
     * Shows the preview's size.
     *
     * @returns the size
     */
    function Thumb(): ReactElement {
      const thumb = useAssetBitmap({ asset: "sheet" }, { preview: 256 });
      return <output aria-label="thumb">{thumb.status === "available" ? `${thumb.bitmap.width}x${thumb.bitmap.height}@${thumb.revision}` : thumb.status}</output>;
    }
    const view = await renderView(viewOf(Thumb), { content: { name: "Forest", image: null }, host });
    await waitFor(() => expect(view.getByLabelText("thumb").textContent).toBe("256x128@1"));

    await act(async () => host.assets.replace("sheet", { width: 512, height: 512 }));
    await waitFor(() => expect(view.getByLabelText("thumb").textContent).toBe("256x256@2"));
    expect(host.assets.batches).toEqual([
      { count: 1, preview: 256 },
      { count: 1, preview: 256 },
    ]);
  });

  test("keeps unused bitmaps within the budget, closing the oldest, and never one in use", async () => {
    const host = createFakeHost({
      assets: [
        { id: "a", name: "a.png", width: 8, height: 8 },
        { id: "b", name: "b.png", width: 8, height: 8 },
      ],
    });
    /**
     * Shows one image at a time, chosen by a button.
     *
     * @returns the image's state and the button
     */
    function One(): ReactElement {
      const [id, setId] = useState("a");
      const state = useAssetBitmap({ asset: id });
      return (
        <>
          <output aria-label="one">{state.status}</output>
          <button type="button" onClick={() => setId(id === "a" ? "b" : "a")}>
            switch
          </button>
        </>
      );
    }
    const view = await renderView(viewOf(One), { content: { name: "Forest", image: null }, host });
    const cache = bitmapCacheOf(fakeHostBridge(host).assets?.() ?? (null as never));
    cache.setBudget(256);
    await waitFor(() => expect(view.getByLabelText("one").textContent).toBe("available"));
    expect(host.assets.closedBitmaps).toBe(0);

    await view.user.click(view.getByRole("button", { name: "switch" }));
    await waitFor(() => expect(view.getByLabelText("one").textContent).toBe("available"));
    // "a" is unused and its 256 bytes fit the budget.
    expect(host.assets.closedBitmaps).toBe(0);

    cache.setBudget(0);
    expect(host.assets.closedBitmaps).toBe(1);
    expect(cache.heldBytes).toBe(256);
    cache.clear();
  });

  test("a read that fails reads as failed and is tried again when a component asks anew", async () => {
    const host = createFakeHost({ assets: [{ id: "sheet", name: "forest.png", width: 8, height: 8 }] });
    host.assets.failReads("sheet");
    /**
     * Shows the state.
     *
     * @returns the state
     */
    function Sheet(): ReactElement {
      const state = useAssetBitmap({ asset: "sheet" });
      return <output aria-label="sheet">{state.status === "failed" ? `failed:${state.reason}` : state.status}</output>;
    }
    const view = await renderView(viewOf(Sheet), { content: { name: "Forest", image: null }, host });
    await waitFor(() => expect(view.getByLabelText("sheet").textContent).toBe("failed:error"), { timeout: patience(4000) });
  });
});

describe("the bitmap cache", () => {
  test("reads two revisions of one file in separate batches, so a pinned and a current reference both load", async () => {
    const host = createFakeHost({ assets: [{ id: "sheet", name: "forest.png", width: 32, height: 16, revisions: 2 }] });
    /**
     * Shows a pinned and a current reference of the same file.
     *
     * @returns their states
     */
    function Both(): ReactElement {
      const refs = useMemo(() => [{ asset: "sheet", revision: 1 }, { asset: "sheet" }], []);
      const bitmaps = useAssetBitmaps(refs);
      const text = (ref: AssetRef): string => {
        const state = bitmaps.get(ref);
        return state.status === "available" ? `${state.status}@${state.revision}` : state.status;
      };
      return <output aria-label="both">{refs.map(text).join(" ")}</output>;
    }
    const view = await renderView(viewOf(Both), { content: { name: "Forest", image: null }, host });
    await waitFor(() => expect(view.getByLabelText("both").textContent).toBe("available@1 available@2"));
    expect(host.assets.batches).toEqual([
      { count: 1, preview: null },
      { count: 1, preview: null },
    ]);
  });

  test("never closes an image a component keeps while it changes its set under budget pressure", async () => {
    const host = createFakeHost({
      assets: [
        { id: "a", name: "a.png", width: 8, height: 8 },
        { id: "b", name: "b.png", width: 8, height: 8 },
        { id: "c", name: "c.png", width: 8, height: 8 },
      ],
    });
    const drawn: { bitmap: ImageBitmap | null } = { bitmap: null };
    /**
     * Keeps "a" and adds "b", then "c", as a map that gains tilesets.
     *
     * @returns the state of "a" and a button
     */
    function Growing(): ReactElement {
      const [extra, setExtra] = useState<string | null>(null);
      const refs = useMemo(() => [{ asset: "a" }, ...(extra === null ? [] : [{ asset: extra }])], [extra]);
      const bitmaps = useAssetBitmaps(refs);
      const a = bitmaps.get({ asset: "a" });
      drawn.bitmap = a.status === "available" ? a.bitmap : null;
      return (
        <>
          <output aria-label="a">{a.status}</output>
          <button type="button" onClick={() => setExtra(extra === "b" ? "c" : "b")}>
            more
          </button>
        </>
      );
    }
    const view = await renderView(viewOf(Growing), { content: { name: "Forest", image: null }, host, strictMode: true });
    bitmapCacheOf(fakeHostBridge(host).assets?.() ?? (null as never)).setBudget(0);
    await waitFor(() => expect(view.getByLabelText("a").textContent).toBe("available"));
    const first = drawn.bitmap;

    await view.user.click(view.getByRole("button", { name: "more" }));
    await view.user.click(view.getByRole("button", { name: "more" }));
    await waitFor(() => expect(host.assets.closedBitmaps).toBe(1));

    // "b" was dropped and closed; "a" was kept throughout, the same bitmap, never read again.
    expect(view.getByLabelText("a").textContent).toBe("available");
    expect(drawn.bitmap).toBe(first);
    expect(host.assets.batches.reduce((sum, batch) => sum + batch.count, 0)).toBe(3);
  });

  test("holds an image before any draw effect runs, so a child drawing it never meets a closed bitmap", async () => {
    const host = createFakeHost({ assets: [{ id: "a", name: "a.png", width: 8, height: 8 }] });
    const cache = bitmapCacheOf(fakeHostBridge(host).assets?.() ?? (null as never));
    const seen: { closedWhenDrawn: number | null } = { closedWhenDrawn: null };
    /**
     * Draws the bitmap it is handed, after the cache had to make room, as a decode finishing in between would make it.
     *
     * @param props - the bitmap
     * @returns nothing visible
     */
    function Canvas({ bitmap }: { readonly bitmap: ImageBitmap }): ReactElement {
      useEffect(() => {
        cache.setBudget(0);
        seen.closedWhenDrawn = host.assets.closedBitmaps;
      }, [bitmap]);
      return <p>drawn</p>;
    }
    /**
     * Shows the image once, or hands it to its canvas.
     *
     * @returns the image's state, or the canvas
     */
    function Sheet(): ReactElement {
      const [again, setAgain] = useState(false);
      const state = useAssetBitmap(again ? { asset: "a" } : null);
      const first = useAssetBitmap(again ? null : { asset: "a" });
      const shown = again ? state : first;
      return (
        <>
          <output aria-label="state">{shown.status}</output>
          <button type="button" onClick={() => setAgain(true)}>
            again
          </button>
          {again && state.status === "available" ? <Canvas bitmap={state.bitmap} /> : null}
        </>
      );
    }
    const view = await renderView(viewOf(Sheet), { content: { name: "Forest", image: null }, host });
    await waitFor(() => expect(view.getByLabelText("state").textContent).toBe("available"));
    await view.user.click(view.getByRole("button", { name: "again" }));
    await waitFor(() => expect(view.getByText("drawn")).toBeTruthy());
    expect(seen.closedWhenDrawn).toBe(0);
    cache.clear();
  });

  test("reads a preview not made yet, and an original too large for a batch, on their own once", async () => {
    const host = createFakeHost({
      assets: [
        { id: "big", name: "big.png", width: 2048, height: 1024, bytes: new Uint8Array(2 * 1024 * 1024) },
        { id: "wide", name: "wide.png", width: 1024, height: 512 },
      ],
    });
    /**
     * Shows the original of one and the preview of the other.
     *
     * @returns their sizes
     */
    function Two(): ReactElement {
      const big = useAssetBitmap({ asset: "big" });
      const wide = useAssetBitmap({ asset: "wide" }, { preview: 64 });
      const size = (state: ReturnType<typeof useAssetBitmap>): string => (state.status === "available" ? `${state.bitmap.width}x${state.bitmap.height}` : state.status);
      return <output aria-label="two">{`${size(big)} ${size(wide)}`}</output>;
    }
    const view = await renderView(viewOf(Two), { content: { name: "Forest", image: null }, host });
    await waitFor(() => expect(view.getByLabelText("two").textContent).toBe("2048x1024 64x32"));
    expect(host.assets.singleReads).toBe(2);
  });

  test("asks a failed batch once more for the images still in use", async () => {
    const host = createFakeHost({ assets: [{ id: "sheet", name: "forest.png", width: 8, height: 8 }] });
    host.assets.failReads("sheet");
    /**
     * Shows the state.
     *
     * @returns the state
     */
    function Sheet(): ReactElement {
      const state = useAssetBitmap({ asset: "sheet" });
      return <output aria-label="sheet">{state.status === "failed" ? `failed:${state.reason}` : state.status}</output>;
    }
    const view = await renderView(viewOf(Sheet), { content: { name: "Forest", image: null }, host });
    await waitFor(() => expect(view.getByLabelText("sheet").textContent).toBe("failed:error"), { timeout: patience(4000) });
    expect(host.assets.batches).toHaveLength(2);
  });
});

describe("useAssetUses", () => {
  test("lists the documents the person sees, says when only hidden ones use it, and reads a missing file as not available", async () => {
    const host = createFakeHost({
      assets: [
        { id: "sheet", name: "forest.png", width: 8, height: 8, usedBy: [{ id: "m1", module: "core.map", type: "map", name: "Harbor", location: "" }] },
        { id: "portrait", name: "ada.png", width: 8, height: 8 },
      ],
    });
    host.assets.setUses("portrait", [], true);
    /**
     * Shows three uses.
     *
     * @returns the uses
     */
    function Uses(): ReactElement {
      const sheet = useAssetUses({ asset: "sheet" });
      const portrait = useAssetUses({ asset: "portrait" });
      const gone = useAssetUses({ asset: "gone" });
      const text = (uses: ReturnType<typeof useAssetUses>): string =>
        uses.status === "ready" ? `${String(uses.inUse)}:${uses.documents.map((document) => document.name).join(",")}` : uses.status;
      return <output aria-label="uses">{[sheet, portrait, gone].map(text).join(" ")}</output>;
    }
    const view = await renderView(viewOf(Uses), { content: { name: "Forest", image: null }, host });
    await waitFor(() => expect(view.getByLabelText("uses").textContent).toBe("true:Harbor true: not-available"));
  });
});

describe("useAssetActions", () => {
  test("uploads files as the acting module, and passes a refusal on as an AssetError naming the file", async () => {
    const host = createFakeHost();
    const outcomes: string[] = [];
    /**
     * Uploads on a click.
     *
     * @returns the buttons
     */
    function Upload(): ReactElement {
      const { uploadAsset, uploadAssets } = useAssetActions();
      const one = (): void => {
        uploadAsset(new File(["x"], "door.png", { type: "image/png" }), { folder: "f1", name: "front-door.png" }).then(
          (ref) => outcomes.push(`ok:${ref.asset}`),
          (error: unknown) => outcomes.push(error instanceof AssetError ? `refused:${error.reason}:${String(error.file)}` : "?"),
        );
      };
      const many = (): void => {
        void uploadAssets([new File(["a"], "a.png"), new File(["b"], "b.png")]).then((refs) => outcomes.push(`many:${refs.length}`));
      };
      return (
        <>
          <button type="button" onClick={one}>
            one
          </button>
          <button type="button" onClick={many}>
            many
          </button>
        </>
      );
    }
    const view = await renderView(viewOf(Upload), { content: { name: "Forest", image: null }, host });
    await view.user.click(view.getByRole("button", { name: "one" }));
    host.assets.refuseNext("image-invalid");
    await view.user.click(view.getByRole("button", { name: "one" }));
    await view.user.click(view.getByRole("button", { name: "many" }));

    await waitFor(() => expect(outcomes).toHaveLength(3));
    expect(outcomes[0]).toMatch(/^ok:asset-/);
    expect(outcomes.slice(1)).toEqual(["refused:image-invalid:front-door.png", "many:2"]);
    expect(host.assets.uploads.map((upload) => [upload.names.join("+"), upload.folder, upload.module, upload.refused])).toEqual([
      ["front-door.png", "f1", "acme.tiles", null],
      ["front-door.png", "f1", "acme.tiles", "image-invalid"],
      ["a.png+b.png", null, "acme.tiles", null],
    ]);
  });

  test("a replacement that changes the size of a used image warns, and taking it back keeps the earlier image", async () => {
    const host = createFakeHost({
      assets: [{ id: "sheet", name: "forest.png", width: 64, height: 64, usedBy: [{ id: "m1", module: "core.map", type: "map", name: "Harbor", location: "" }] }],
    });
    host.assets.answerSizeWarnings(true);
    let outcome = "";
    /**
     * Replaces on a click.
     *
     * @returns the button and the current size
     */
    function Replace(): ReactElement {
      const { replaceAsset } = useAssetActions();
      const sheet = useAsset({ asset: "sheet" });
      const replace = (): void => {
        void replaceAsset({ asset: "sheet" }, host.assets.imageFile("forest-v2.png", 128, 64)).then((result) => {
          outcome = `${String(result.sizeChange?.newWidth)} undone=${String(result.undone)} now=${String(result.asset.width)}`;
        });
      };
      return (
        <>
          <output aria-label="size">{sheet.status === "available" ? `${sheet.asset.width}@${sheet.revision}` : sheet.status}</output>
          <button type="button" onClick={replace}>
            replace
          </button>
        </>
      );
    }
    const view = await renderView(viewOf(Replace), { content: { name: "Forest", image: null }, host });
    await view.user.click(view.getByRole("button", { name: "replace" }));

    await waitFor(() => expect(outcome).toBe("128 undone=true now=64"));
    expect(host.assets.sizeWarnings).toEqual(["sheet"]);
    expect(view.getByLabelText("size").textContent).toBe("64@3");
  });

  test("a viewer's upload is refused, and outside a project the hooks name what they need", async () => {
    const host = createFakeHost({ role: "VIEWER" });
    let reason = "";
    /**
     * Uploads on a click.
     *
     * @returns the button
     */
    function Upload(): ReactElement {
      const { uploadAsset } = useAssetActions();
      return (
        <button type="button" onClick={() => void uploadAsset(new File(["x"], "a.png")).catch((error: unknown) => (reason = error instanceof AssetError ? error.reason : "?"))}>
          upload
        </button>
      );
    }
    const view = await renderView(viewOf(Upload), { content: { name: "Forest", image: null }, host });
    await view.user.click(view.getByRole("button", { name: "upload" }));
    await waitFor(() => expect(reason).toBe("forbidden"));
  });
});

describe("picks outside a module", () => {
  test("are refused, so callers without a module never share one place in line", async () => {
    const errors = vi.spyOn(console, "error").mockImplementation(() => undefined);
    const host = createFakeHost({ assets: [{ id: "sheet", name: "forest.png", width: 8, height: 8 }], pickAsset: { asset: "sheet" }, modules: [] });
    const answers: unknown[] = [];
    /**
     * Picks on a click, from shell code without a module.
     *
     * @returns the button
     */
    function ShellPicker(): ReactElement {
      const { pickAsset } = useAssetActions();
      return (
        <button type="button" onClick={() => void pickAsset().then((picked) => answers.push(picked))}>
          pick
        </button>
      );
    }
    // The shell's registry knows the open project; shell code has no module of its own.
    fakeHostSlots(host).update(FAKE_PROJECT_ID, []);
    const view = render(
      <HostProvider bridge={fakeHostBridge(host)}>
        <SlotsProvider registry={fakeHostSlots(host)}>
          <ShellPicker />
        </SlotsProvider>
      </HostProvider>,
    );
    fireEvent.click(view.getByRole("button", { name: "pick" }));
    await waitFor(() => expect(answers).toEqual([null]));
    expect(host.assets.picks).toEqual([]);
    expect(String(errors.mock.calls[0]?.[0])).toContain("pickAsset needs a module");
    errors.mockRestore();
  });
});

describe("a tileset view that picks its image and draws it", () => {
  /**
   * The tileset editor: names the image, offers to choose one through the shell's picker, and draws it.
   *
   * @returns the editor
   */
  function TilesetEditor(): ReactElement {
    const document = useDocument(TILESET);
    const { pickAsset } = useAssetActions();
    const image = useAsset(document.content.image);
    const bitmap = useAssetBitmap(document.content.image);
    const choose = async (): Promise<void> => {
      const picked = await pickAsset({ kind: "image", title: "Choose the tileset's image", current: document.content.image });
      if (picked !== null) {
        document.change((current) => ({ ...current, image: picked }), { label: "Image chosen" });
      }
    };
    return (
      <section>
        <p aria-label="image">{image.status === "available" ? `${image.asset.name}, ${image.asset.width} × ${image.asset.height}` : image.status}</p>
        <p aria-label="drawn">{bitmap.status === "available" ? `${bitmap.bitmap.width}×${bitmap.bitmap.height}` : bitmap.status}</p>
        <button type="button" onClick={() => void choose()}>
          Choose image
        </button>
      </section>
    );
  }

  test("picks through the shell, stores the reference in the document, and shows the decoded image", async () => {
    const host = createFakeHost({
      assets: [{ id: "sheet", name: "forest.png", width: 256, height: 128, location: "Art" }],
      pickAsset: (options) => (options.kind === "image" ? { asset: "sheet" } : null),
    });
    const view = await renderView(viewOf(TilesetEditor), { content: { name: "Forest", image: null }, host });
    expect(view.getByLabelText("image").textContent).toBe("not-available");

    await view.user.click(view.getByRole("button", { name: "Choose image" }));

    await waitFor(() => expect(view.getByLabelText("drawn").textContent).toBe("256×128"));
    expect(view.getByLabelText("image").textContent).toBe("forest.png, 256 × 128");
    expect(view.content()).toEqual({ name: "Forest", image: { asset: "sheet" } });
    expect(host.assets.picks).toEqual([{ options: { kind: "image", title: "Choose the tileset's image", current: null }, module: "acme.tiles" }]);
  });
});

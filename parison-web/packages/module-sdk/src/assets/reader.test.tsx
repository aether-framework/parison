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
 * Tests of the project's images and sounds as a service reads them, and of the sound hook: what is there, missing, of
 * another kind, replaced or out of reach.
 *
 * @packageDocumentation
 */

import { act, cleanup, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import { useAssetSound } from "./assets.ts";
import { createAssetReader } from "./reader.ts";
import type { AssetBitmap, AssetReader } from "../contracts/assets.ts";
import type { Loadable } from "../contracts/loadable.ts";
import type { FakeHost } from "../contracts/testing.ts";
import { documentType } from "../define/define.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";

afterEach(() => {
  cleanup();
});

/**
 * Makes the reader a service of the fake project would get.
 *
 * @param host - the host
 * @returns the reader
 */
function readerOf(host: FakeHost): AssetReader {
  return createAssetReader(fakeHostBridge(host).assets?.() ?? null, FAKE_PROJECT_ID);
}

/**
 * Returns a ready value, or fails.
 *
 * @typeParam T - the value
 * @param loadable - where it stands
 * @returns the value
 */
function ready<T>(loadable: Loadable<T>): T {
  expect(loadable.state).toBe("ready");
  return (loadable as { readonly value: T }).value;
}

describe("the asset reader", () => {
  test("gives a sound's address and length, follows a replacement, and tells missing from another kind", () => {
    const host = createFakeHost({ assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 92_000 }, { id: "notes", name: "notes.txt" }] });
    const reader = readerOf(host);
    const first = ready(reader.sound({ asset: "waltz" }));
    expect(first.durationMs).toBe(92_000);
    expect(reader.sound({ asset: "waltz" })).toBe(reader.sound({ asset: "waltz" }));
    expect(reader.sound({ asset: "notes" }).state).toBe("unreadable");
    expect(reader.sound({ asset: "nobody" }).state).toBe("missing");
    expect(reader.sound(null).state).toBe("missing");

    host.assets.replace("waltz", { durationMs: 8_000 });
    const second = ready(reader.sound({ asset: "waltz" }));
    expect([second.durationMs, second.revision]).toEqual([8_000, 2]);
    expect(second.url).not.toBe(first.url);
    // A pinned revision keeps its address; its length is not claimed to be the current one's.
    const pinned = ready(reader.sound({ asset: "waltz", revision: 1 }));
    expect([pinned.url, pinned.durationMs]).toEqual([first.url, null]);

    host.assets.remove("waltz");
    expect(reader.sound({ asset: "waltz" }).state).toBe("missing");
  });

  test("loads an image, says when it is there, and keeps it open while someone listens", async () => {
    const host = createFakeHost({ assets: [{ id: "sheet", name: "sheet.png", width: 8, height: 4 }, { id: "waltz", name: "waltz.ogg", durationMs: 10 }] });
    const reader = readerOf(host);
    const heard = vi.fn();
    const stop = reader.subscribe(heard);
    expect(reader.bitmap({ asset: "sheet" }).state).toBe("loading");
    await waitFor(() => expect(heard).toHaveBeenCalled());
    const read: AssetBitmap = ready(reader.bitmap({ asset: "sheet" }));
    expect([read.bitmap.width, read.bitmap.height]).toEqual([8, 4]);
    expect(reader.bitmap({ asset: "sheet" })).toBe(reader.bitmap({ asset: "sheet" }));
    expect(reader.bitmap({ asset: "waltz" }).state).toBe("unreadable");
    expect(reader.bitmap({ asset: "nobody" }).state).toBe("missing");

    heard.mockClear();
    host.assets.remove("sheet");
    expect(heard).toHaveBeenCalled();
    expect(reader.bitmap({ asset: "sheet" }).state).toBe("missing");
    stop();
    heard.mockClear();
    host.assets.add({ id: "sheet", name: "sheet.png", width: 8, height: 4 });
    expect(heard).not.toHaveBeenCalled();
  });

  test("without a listener an image still arrives for the next read", async () => {
    const host = createFakeHost({ assets: [{ id: "sheet", name: "sheet.png", width: 8, height: 4 }] });
    const reader = readerOf(host);
    expect(reader.bitmap({ asset: "sheet" }).state).toBe("loading");
    await waitFor(() => expect(reader.bitmap({ asset: "sheet" }).state).toBe("ready"));
    expect(host.assets.batches).toHaveLength(1);
  });

  test("a lost connection reads as failed, never as missing, and can be asked again", () => {
    const host = createFakeHost({ assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 10 }] });
    host.assets.failList(true);
    const reader = readerOf(host);
    reader.subscribe(() => undefined);
    const lost = reader.sound({ asset: "waltz" });
    expect(lost.state).toBe("failed");
    expect(reader.bitmap({ asset: "waltz" })).toBe(reader.bitmap({ asset: "waltz" }));
    if (lost.state === "failed") lost.retry();
    expect(host.assets.refreshes).toBe(1);
    host.assets.failList(false);
    expect(reader.sound({ asset: "waltz" }).state).toBe("ready");
  });

  test("a host without files has none", () => {
    const reader = createAssetReader(null, FAKE_PROJECT_ID);
    expect([reader.bitmap({ asset: "a" }).state, reader.sound({ asset: "a" }).state]).toEqual(["missing", "missing"]);
  });
});

test("useAssetSound follows the file, and a file becomes a sound by its content", async () => {
  const host = createFakeHost({ assets: [{ id: "step", name: "step.wav", durationMs: 300 }] });
  const view = await renderView(
    {
      id: "steps",
      documentType: documentType<object>("acme.steps", "steps"),
      load: async () =>
        function Steps() {
          const sound = useAssetSound({ asset: "step" });
          return <p>{sound.state === "ready" ? `${sound.value.url} ${String(sound.value.durationMs)}` : sound.state}</p>;
        },
    },
    { content: {}, host },
  );
  expect(view.getByText(/\/step\/1 300$/)).toBeTruthy();
  act(() => void host.assets.replace("step", { durationMs: 450 }));
  expect(view.getByText(/\/step\/2 450$/)).toBeTruthy();
  act(() => host.assets.remove("step"));
  expect(view.getByText("missing")).toBeTruthy();
});

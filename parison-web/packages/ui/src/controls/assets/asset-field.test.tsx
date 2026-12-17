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


import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { useState, type ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";
import { addField, documentType, emptyFieldSchema, newField, type AssetRef } from "@parison/module-sdk";
import { createFakeHost, renderView, type FakeHost } from "@parison/module-sdk/testing";

import { FieldForm } from "../fields/field-form.tsx";
import { AssetField, type AssetFieldProps } from "./asset-field.tsx";
import { soundLength, SoundPlayer } from "./sound-player.tsx";

/** What the media element was told; jsdom plays nothing. */
const media = { play: vi.fn<() => Promise<void>>(), pause: vi.fn<() => void>(), load: vi.fn<() => void>() };

beforeEach(() => {
  media.play.mockReset().mockResolvedValue();
  media.pause.mockReset();
  media.load.mockReset();
  vi.spyOn(HTMLMediaElement.prototype, "play").mockImplementation(media.play);
  vi.spyOn(HTMLMediaElement.prototype, "pause").mockImplementation(media.pause);
  vi.spyOn(HTMLMediaElement.prototype, "load").mockImplementation(media.load);
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

/**
 * Finds the media element, which has no role.
 *
 * @returns the element, or `null` when nothing can be played
 */
function audio(): HTMLAudioElement | null {
  return document.querySelector("audio");
}

/**
 * Renders a field that keeps its value in a view of the fake project.
 *
 * @param host - the fake project
 * @param initial - the first value
 * @param props - what differs from a sound field
 * @returns every value the field gave
 */
async function renderField(host: FakeHost, initial: AssetRef | null, props: Partial<AssetFieldProps> = {}): Promise<(AssetRef | null)[]> {
  const given: (AssetRef | null)[] = [];
  const View = (): ReactElement => {
    const [value, setValue] = useState(initial);
    return (
      <AssetField
        label="Music"
        kind="sound"
        value={value}
        onChange={(next) => {
          given.push(next);
          setValue(next);
        }}
        {...props}
      />
    );
  };
  await renderView(() => <View />, { documentType: documentType<unknown>("acme.songs", "song"), content: {}, host });
  return given;
}

describe("AssetField with a sound", () => {
  test("plays, pauses and seeks the chosen file in place, and reads nothing before", async () => {
    const user = userEvent.setup();
    await renderField(createFakeHost({ assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 92_000 }] }), { asset: "waltz" });
    expect(screen.getByText("0:00 / 1:32")).toBeTruthy();
    const element = audio() as HTMLAudioElement;
    expect(element.preload).toBe("none");
    expect(media.play).not.toHaveBeenCalled();

    await user.click(screen.getByRole("button", { name: "Play waltz.ogg" }));
    expect(media.play).toHaveBeenCalledTimes(1);
    fireEvent.play(element);
    await user.click(screen.getByRole("button", { name: "Pause waltz.ogg" }));
    expect(media.pause).toHaveBeenCalledTimes(1);
    fireEvent.pause(element);
    expect(screen.getByRole("button", { name: "Play waltz.ogg" })).toBeTruthy();

    const slider = screen.getByRole("slider", { name: "Position in waltz.ogg" });
    fireEvent.change(slider, { target: { value: "30" } });
    expect(element.currentTime).toBe(30);
    expect(slider.getAttribute("aria-valuetext")).toBe("0:30 of 1:32");
    fireEvent.keyDown(slider, { key: "ArrowRight" });
    expect(element.currentTime).toBe(31);
    fireEvent.ended(element);
    expect(screen.getByText("0:00 / 1:32")).toBeTruthy();
  });

  test("says when the browser cannot play it and tries again", async () => {
    const user = userEvent.setup();
    media.play.mockRejectedValueOnce(new DOMException("no", "NotSupportedError"));
    await renderField(createFakeHost({ assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 92_000 }] }), { asset: "waltz" });
    await user.click(screen.getByRole("button", { name: "Play waltz.ogg" }));
    expect(screen.getByText("The sound couldn’t be played.")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Try again" }));
    expect(media.load).toHaveBeenCalledTimes(1);
    expect(media.play).toHaveBeenCalledTimes(2);
    expect(screen.queryByText("The sound couldn’t be played.")).toBeNull();
  });

  test("pausing before the first byte came is no failure", async () => {
    const user = userEvent.setup();
    media.play.mockRejectedValueOnce(new DOMException("interrupted", "AbortError"));
    await renderField(createFakeHost({ assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 92_000 }] }), { asset: "waltz" });
    await user.click(screen.getByRole("button", { name: "Play waltz.ogg" }));
    expect(screen.queryByText("The sound couldn’t be played.")).toBeNull();
  });

  test("a replaced file starts over with its new content and length", async () => {
    const host = createFakeHost({ assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 92_000 }] });
    const given = await renderField(host, { asset: "waltz" });
    const before = audio()?.getAttribute("src");
    fireEvent.play(audio() as HTMLAudioElement);
    act(() => void host.assets.replace("waltz", { durationMs: 8_000 }));
    expect(screen.getByText("0:00 / 0:08")).toBeTruthy();
    expect(audio()?.getAttribute("src")).not.toBe(before);
    expect(screen.getByRole("button", { name: "Play waltz.ogg" })).toBeTruthy();
    expect(given).toEqual([]);
  });

  test("a deleted file says so and keeps the reference until the person empties the field", async () => {
    const user = userEvent.setup();
    const host = createFakeHost({ assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 92_000 }] });
    const given = await renderField(host, { asset: "waltz" });
    act(() => void host.assets.remove("waltz"));
    expect(screen.getByText("This file isn’t available. It was deleted, or you can’t see its folder.")).toBeTruthy();
    expect(audio()).toBeNull();
    expect(given).toEqual([]);
    await user.click(screen.getByRole("button", { name: "Remove the file from Music" }));
    expect(given).toEqual([null]);
    expect(screen.getByText("No file chosen")).toBeTruthy();
  });

  test("a list that cannot be read is no missing file, and can be tried again", async () => {
    const user = userEvent.setup();
    const host = createFakeHost({ assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 92_000 }] });
    host.assets.failList(true);
    await renderField(host, { asset: "waltz" });
    expect(screen.queryByText(/isn’t available/)).toBeNull();
    await user.click(screen.getByRole("button", { name: "Try again" }));
    expect(host.assets.refreshes).toBe(1);
    act(() => host.assets.failList(false));
    expect(screen.getByRole("button", { name: "Play waltz.ogg" })).toBeTruthy();
  });

  test("asks for sounds only, and says when the file became something else", async () => {
    const user = userEvent.setup();
    const host = createFakeHost({ assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 92_000 }, { id: "notes", name: "notes.txt" }], pickAsset: { asset: "waltz" } });
    const given = await renderField(host, { asset: "notes" });
    expect(screen.getByText("Parison can’t play this file. Choose a WAV, Ogg or MP3 file.")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Choose a file for Music: notes.txt" }));
    expect(host.assets.picks[0]?.options).toMatchObject({ kind: "sound", title: "Choose a file for Music", current: { asset: "notes" } });
    expect(given).toEqual([{ asset: "waltz" }]);
    expect(screen.getByRole("button", { name: "Play waltz.ogg" })).toBeTruthy();
  });

  test("read-only, it can be heard but not changed", async () => {
    const user = userEvent.setup();
    await renderField(createFakeHost({ assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 92_000 }] }), { asset: "waltz" }, { readOnly: true });
    expect((screen.getByRole("button", { name: /^Choose a file/ }) as HTMLButtonElement).disabled).toBe(true);
    expect(screen.queryByRole("button", { name: /^Remove/ })).toBeNull();
    await user.click(screen.getByRole("button", { name: "Play waltz.ogg" }));
    expect(media.play).toHaveBeenCalledTimes(1);
  });
});

describe("a file field of a form", () => {
  test("stores the chosen file and removes the value when emptied", async () => {
    const user = userEvent.setup();
    const host = createFakeHost({ assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 92_000 }], pickAsset: { asset: "waltz" } });
    const changes: unknown[] = [];
    const View = (): ReactElement => {
      const [values, setValues] = useState<Readonly<Record<string, unknown>>>({});
      return (
        <FieldForm
          schema={addField(emptyFieldSchema(), newField("theme", "Theme", "file"))}
          values={values}
          onChange={(change) => {
            changes.push(change);
            setValues("value" in change ? { theme: change.value } : {});
          }}
        />
      );
    };
    await renderView(() => <View />, { documentType: documentType<unknown>("acme.songs", "song"), content: {}, host });
    await user.click(screen.getByRole("button", { name: /^Choose a file for Theme/ }));
    expect(screen.getByRole("button", { name: "Play waltz.ogg" })).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Remove the file from Theme" }));
    expect(changes).toEqual([{ path: ["theme"], value: { asset: "waltz" } }, { path: ["theme"], remove: true }]);
  });
});

describe("SoundPlayer", () => {
  test("takes the length from the file when the server does not name one", () => {
    const asset = { id: "waltz", name: "waltz.ogg" } as never;
    render(<SoundPlayer name="Waltz" sound={{ state: "ready", value: { url: "/waltz", durationMs: null, asset, revision: 1 } }} />);
    const slider = screen.getByRole("slider", { name: "Position in Waltz" }) as HTMLInputElement;
    expect(slider.disabled).toBe(true);
    const element = audio() as HTMLAudioElement;
    Object.defineProperty(element, "duration", { value: 61.2 });
    fireEvent.loadedMetadata(element);
    expect(slider.disabled).toBe(false);
    expect(screen.getByText("0:00 / 1:01")).toBeTruthy();
  });

  test("writes lengths as people read them", () => {
    expect([0, 300, 59_600, 92_000, 3_600_000].map(soundLength)).toEqual(["0:00", "0:01", "1:00", "1:32", "1:00:00"]);
  });
});

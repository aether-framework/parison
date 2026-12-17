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
 * Tests of how the kit's strings reach a component: from the host, from the kit's own catalogs where there is no
 * host, and anew when the page's language changes.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import { useUiT, type UiKey } from "./messages.ts";

/** The host's `useOptionalT` as the test sets it; the SDK's strings call it, and `null` stands for no host. */
const host = vi.hoisted(() => ({ useOptionalT: (): ((key: string) => string) | null => (key: string) => key }));

vi.mock("@parison/module-sdk", async (importOriginal) => {
  const actual: object = await importOriginal();
  return {
    ...actual,
    defineMessages: () => ({ useOptionalT: () => host.useOptionalT() }),
  };
});

afterEach(() => {
  cleanup();
  document.documentElement.lang = "";
  host.useOptionalT = () => (key: string) => key;
});

/**
 * Shows one of the kit's strings.
 *
 * @param props - the key
 * @returns the string in a paragraph
 */
function Text({ name }: { readonly name: UiKey }): ReactElement {
  const t = useUiT();
  return <p>{t(name)}</p>;
}

describe("useUiT", () => {
  test("uses the host's text when the host has one", () => {
    host.useOptionalT = () => (key) => (key === "close" ? "Zumachen" : key);
    render(<Text name="close" />);
    expect(screen.getByText("Zumachen")).toBeTruthy();
  });

  test("falls back to its own catalog when the host does not know the key", () => {
    document.documentElement.lang = "de";
    render(<Text name="close" />);
    expect(screen.getByText("Schließen")).toBeTruthy();
  });

  test("translates itself when the SDK says there is no host", () => {
    host.useOptionalT = () => null;
    document.documentElement.lang = "ja";
    render(<Text name="close" />);
    expect(screen.getByText("閉じる")).toBeTruthy();
  });

  test("throws every other error of the host on", () => {
    host.useOptionalT = () => {
      throw new Error("The catalog is broken");
    };
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    expect(() => render(<Text name="close" />)).toThrow("The catalog is broken");
  });

  test("renders again in the new language when the page's language changes", async () => {
    render(<Text name="cancel" />);
    expect(screen.getByText("Cancel")).toBeTruthy();
    await act(async () => {
      document.documentElement.lang = "de";
      // The observer reports attribute changes in a microtask.
      await Promise.resolve();
    });
    expect(screen.getByText("Abbrechen")).toBeTruthy();
  });
});

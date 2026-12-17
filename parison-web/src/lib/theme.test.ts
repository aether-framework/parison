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
 * Tests of the theme at the first paint: the inline code of the page decides like {@link applyTheme} for every stored
 * choice and system setting, so the page never shows one theme first and the other after.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { afterEach, describe, it } from "node:test";
import { runInNewContext } from "node:vm";

import { applyTheme } from "./theme.ts";

/** The page the server sends. */
const PAGE = readFileSync(new URL("../../index.html", import.meta.url), "utf8");

/** What the theme code of a page put on its root element. */
interface Root {
  /** Whether the page is dark. */
  dark: boolean | null;
  /** The color scheme of the browser's own controls and canvas. */
  colorScheme: string;
}

/**
 * Makes the parts of a browser the theme code touches.
 *
 * @param stored - the stored choice, `null` for none, or `undefined` for a browser that refuses storage
 * @param systemDark - whether the operating system asks for the dark theme
 * @returns the window, the document and what was put on the root element
 */
function browser(stored: string | null | undefined, systemDark: boolean): { readonly window: object; readonly document: object; readonly root: Root } {
  const root: Root = { dark: null, colorScheme: "" };
  const window = {
    get localStorage() {
      if (stored === undefined) throw new Error("storage is refused");
      return { getItem: (key: string) => (key === "parison.theme" ? stored : null) };
    },
    matchMedia: (query: string) => ({ matches: query === "(prefers-color-scheme: dark)" && systemDark, addEventListener: () => undefined }),
  };
  const classList = {
    toggle: (name: string, on: boolean) => {
      if (name === "dark") root.dark = on;
    },
  };
  return { window, document: { documentElement: { classList, style: root } }, root };
}

/**
 * The inline scripts of the page's head that run before the first paint.
 *
 * @returns the code, in order
 */
function inlineCode(): string {
  const head = PAGE.slice(0, PAGE.indexOf("</head>"));
  return [...head.matchAll(/<script>(.*?)<\/script>/gs)].map((match) => match[1] ?? "").join("\n");
}

describe("the theme at the first paint", () => {
  const globals = globalThis as { window?: unknown; document?: unknown };

  afterEach(() => {
    delete globals.window;
    delete globals.document;
  });

  for (const stored of ["dark", "light", null, "sepia", undefined]) {
    for (const systemDark of [true, false]) {
      it(`stored ${String(stored)}, system ${systemDark ? "dark" : "light"}`, () => {
        const before = browser(stored, systemDark);
        runInNewContext(inlineCode(), { window: before.window, document: before.document });
        assert.equal(before.root.dark, stored === "dark" || (stored !== "light" && systemDark));

        const after = browser(stored, systemDark);
        globals.window = after.window;
        globals.document = after.document;
        applyTheme();
        assert.deepEqual(before.root, after.root);
      });
    }
  }
});

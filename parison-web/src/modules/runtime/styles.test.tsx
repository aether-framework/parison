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

import { afterEach, describe, expect, it, vi } from "vitest";

import "@/i18n/i18n";
import type { ModuleSource } from "@/modules/runtime/loader";
import { moduleRuntime } from "@/modules/runtime/runtime";

vi.stubGlobal("fetch", async () => new Response(null, { status: 503 }));

/** The part of happy-dom's window API that decides how a stylesheet it does not fetch ends. */
interface HappyDomWindow {
  readonly happyDOM: { readonly settings: { handleDisabledFileLoadingAsSuccess: boolean } };
}

/**
 * Makes the stylesheets inserted from now on load or fail, as happy-dom fetches none itself.
 *
 * @param loads - `true` for a load, `false` for an error
 */
function stylesheetsLoad(loads: boolean): void {
  (window as unknown as HappyDomWindow).happyDOM.settings.handleDisabledFileLoadingAsSuccess = loads;
}

/** The test module's source. */
const SOURCE: ModuleSource = {
  id: "acme.css",
  entry: "/modules/acme.css/1.0.0-00000000/entry.js",
  styles: ["/modules/acme.css/1.0.0-00000000/style.css"],
  sdk: "0.1.0",
  documents: {},
  development: false,
};

/**
 * Lists the test module's stylesheet links in the head.
 *
 * @returns the links
 */
function links(): HTMLLinkElement[] {
  return [...document.head.querySelectorAll<HTMLLinkElement>("link[data-parison-module='acme.css']")];
}

/**
 * Counts the links inserted into the head while a load runs.
 *
 * @param entry - the entry to load
 * @returns the load's outcome and the number of links inserted
 */
async function loadCounting(entry: string): Promise<{ outcome: string; inserted: number }> {
  const append = vi.spyOn(document.head, "append");
  try {
    const outcome = await moduleRuntime().loader.load({ ...SOURCE, entry }).then(
      () => "loaded",
      (error: { reason?: string }) => error.reason ?? "unknown",
    );
    return { outcome, inserted: append.mock.calls.length };
  } finally {
    append.mockRestore();
  }
}

afterEach(() => {
  stylesheetsLoad(false);
});

describe("module stylesheets", () => {
  it("removes the links of a failed load, so a retry requests the stylesheet again", async () => {
    stylesheetsLoad(false);
    const failed = await loadCounting(SOURCE.entry);
    expect(failed).toEqual({ outcome: "unreachable", inserted: 1 });
    expect(links()).toEqual([]);

    stylesheetsLoad(true);
    // The entry cannot be imported here; what matters is that the stylesheet is requested anew and kept.
    const retried = await loadCounting(SOURCE.entry);
    expect(retried.inserted).toBe(1);
    expect(links().map((link) => link.dataset.parisonLoaded)).toEqual(["true"]);
  });

  it("reuses a stylesheet that loaded before without requesting it again", async () => {
    stylesheetsLoad(true);
    const again = await loadCounting("/modules/acme.css/1.0.0-00000000/entry-2.js");
    expect(again.inserted).toBe(0);
    expect(links()).toHaveLength(1);
  });
});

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
 * Tests of a document's name in lists: where it is shows only when the name repeats, from a provider or given.
 *
 * @packageDocumentation
 */

import { cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { getModules } from "@/api/parison";
import type { ModuleInfo } from "@/api/types";
import i18n from "@/i18n/i18n";
import { DocumentName, documentLabel, RepeatedNames } from "@/editor/explorer/DocumentName";
import { nameKey, repeatedNames } from "@/editor/explorer/folderTree";
import { clearResources } from "@/data/resource";

vi.mock("@/api/parison", async (original) => ({ ...(await original<typeof import("@/api/parison")>()), getModules: vi.fn() }));

/** A document type a project may hold many of. */
const LINES = { module: "acme.lines", type: "script" };

/** A module whose one document the server creates. */
const WORLD = {
  id: "acme.world",
  documents: [{ name: "world", onePerProject: true, displayName: { text: "World", translations: { de: "Welt", ja: "世界" } } }],
} as unknown as ModuleInfo;

beforeEach(() => {
  clearResources();
  vi.mocked(getModules).mockResolvedValue([WORLD]);
});

afterEach(async () => {
  cleanup();
  await i18n.changeLanguage("en");
});

describe("DocumentName", () => {
  const repeated = repeatedNames([{ name: "Harbor" }, { name: "harbor" }, { name: "Market" }]);

  it("adds where a document is only when its name repeats", () => {
    const { container, rerender } = render(<DocumentName document={{ ...LINES, name: "Harbor", location: "Chapters › 01 Harbor" }} repeated={repeated} />);
    expect(container.textContent).toBe("HarborChapters › 01 Harbor");
    rerender(<DocumentName document={{ ...LINES, name: "Market", location: "Chapters" }} repeated={repeated} />);
    expect(container.textContent).toBe("Market");
  });

  it("reads the repeated names from the closest provider, and words the top of the project", () => {
    const { container } = render(
      <RepeatedNames.Provider value={new Set([nameKey("Harbor")])}>
        <DocumentName document={{ ...LINES, name: "Harbor", location: "" }} />
      </RepeatedNames.Provider>,
    );
    expect(container.textContent).toBe("Harborat the top");
  });

  it("shows the document the server created in the interface language, and a person's name as it is", async () => {
    await i18n.changeLanguage("de");
    const world = { module: "acme.world", type: "world", name: "World", location: "" };
    const { findByText, rerender, container } = render(<DocumentName document={world} repeated={new Set()} />);
    await findByText("Welt");
    rerender(<DocumentName document={{ ...world, name: "Eldoria" }} repeated={new Set()} />);
    expect(container.textContent).toBe("Eldoria");
  });

  it("names a repeated document in one line for an accessible name", () => {
    expect(documentLabel({ ...LINES, name: "Harbor", location: "Shared" }, repeated, (document) => document.name, i18n.t)).toBe("Harbor (Shared)");
    expect(documentLabel({ ...LINES, name: "Market", location: "Shared" }, repeated, (document) => document.name, i18n.t)).toBe("Market");
  });
});

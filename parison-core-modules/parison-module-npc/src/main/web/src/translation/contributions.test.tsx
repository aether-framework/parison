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
 * Tests of what the characters module adds to Translation: its named characters as speakers, following a rename, and
 * the card of the speaking character.
 *
 * @packageDocumentation
 */

import { ContributionOutlet, defineSlot } from "@parison/module-sdk";
import type { ResolvedContribution } from "@parison/module-sdk";
import type { SpeakerField, StringInfo } from "@parison-api/core.translation";
import { fakeService, renderContribution } from "@parison/module-sdk/testing";
import type { FakeDocumentSeed } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import type { ComponentType, ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../index.ts";
import type { CastJson } from "../service/documents.ts";

afterEach(() => cleanup());

/** The cast: one role. */
const CAST: CastJson = { roles: [{ key: "smith", name: "Smith" }], activities: [], expressions: [] };

/** The name texts by string entry; a test renames through it. */
const NAMES = new Map([
  ["n-mira", "Mira"],
  ["n-bram", "Bram"],
  ["n-nobody", ""],
]);

/** Who listens to the strings service. */
const listeners = new Set<() => void>();

/** The strings service, answering from {@link NAMES}. */
const STRINGS = {
  find: () => Promise.resolve([]),
  ofDocument: () => Promise.resolve({}),
  string: (table: string, entry: string) => {
    const source = NAMES.get(entry);
    return Promise.resolve(source === undefined ? null : ({ table, tableName: "Characters", entry, key: entry, sourceLocale: "en", source, status: {} } as StringInfo));
  },
  subscribe: (listener: () => void) => {
    listeners.add(listener);
    return () => listeners.delete(listener);
  },
};

/** Translation as far as the characters need it: the two slots they fill and its strings service. */
const TRANSLATION = {
  ...fakeService("core.translation/strings@1", STRINGS),
  slots: [defineSlot("core.translation/speaker-field@1"), defineSlot("core.translation/context@1")],
};

/**
 * Makes a character document.
 *
 * @param id - its id
 * @param name - the string entry of its name
 * @param role - its role's key
 * @returns the seed
 */
function character(id: string, name: string, role?: string): FakeDocumentSeed {
  return {
    id,
    module: "core.npc",
    type: "character",
    name: "",
    content: { key: id, values: { name: { table: { document: "table" }, entry: name }, ...(role === undefined ? {} : { role }) } },
  };
}

/** The project: the cast and three characters, one without a name. */
const PROJECT = {
  documents: [
    { id: "cast", module: "core.npc", type: "cast", name: "Cast", content: CAST },
    character("c-mira", "n-mira", "smith"),
    character("c-bram", "n-bram"),
    character("c-nobody", "n-nobody"),
  ],
};

/** The list component of each loaded source, so the outlet loads once. */
const lists = new WeakMap<SpeakerField, Promise<ComponentType>>();

/**
 * Renders a speaker source the way Translation reads it: its hook's choices as a list.
 *
 * @param field - the contribution
 * @returns the outlet
 */
function speakerList(field: ResolvedContribution<SpeakerField>): ReactElement {
  let list = lists.get(field.value);
  if (list === undefined) {
    list = field.value.load().then((code) => {
      const List = (): ReactElement => (
        <ul aria-label="speakers">
          {code.useSpeakers().map((choice) => (
            <li key={choice.id}>{choice.detail === undefined ? choice.name : `${choice.name} (${choice.detail})`}</li>
          ))}
        </ul>
      );
      return List;
    });
    lists.set(field.value, list);
  }
  const loaded = list;
  return <ContributionOutlet contribution={field} load={() => loaded} props={{}} fallback="—" />;
}

describe("the characters as speakers", () => {
  test("lists each named character with its role, and follows a rename", async () => {
    const view = await renderContribution(definition, "core.translation/speaker-field@1", "characters", {
      project: PROJECT,
      modules: [TRANSLATION],
      render: speakerList,
    });
    await waitFor(() => expect(view.getByRole("list", { name: "speakers" }).textContent).toBe("BramMira (Smith)"));
    NAMES.set("n-mira", "Mira Vale");
    act(() => listeners.forEach((listener) => listener()));
    await waitFor(() => expect(view.getByRole("list", { name: "speakers" }).textContent).toBe("BramMira Vale (Smith)"));
    NAMES.set("n-mira", "Mira");
  });
});

describe("the speaker card", () => {
  test("shows the speaking character with role and a way to open it", async () => {
    const view = await renderContribution(definition, "core.translation/context@1", "speaker", {
      project: PROJECT,
      modules: [TRANSLATION],
      render: (block) => (
        <ContributionOutlet
          contribution={block}
          load={block.value.load}
          props={{ entry: { id: "e1", key: "dialogue.greet", speaker: "Mira", speakerRef: "c-mira" }, language: "de" }}
          fallback="—"
        />
      ),
    });
    expect(await view.findByRole("button", { name: "Open Mira" })).toBeTruthy();
    expect(view.getByText("Smith")).toBeTruthy();
  });

  test("shows nothing for a line nobody picked a character for", async () => {
    const view = await renderContribution(definition, "core.translation/context@1", "speaker", {
      project: PROJECT,
      modules: [TRANSLATION],
      render: (block) => (
        <ContributionOutlet
          contribution={block}
          load={block.value.load}
          props={{ entry: { id: "e1", key: "dialogue.greet", speaker: "Guard", speakerRef: null }, language: "de" }}
          fallback="—"
        />
      ),
    });
    await waitFor(() => expect(view.container.textContent).toBe(""));
  });
});

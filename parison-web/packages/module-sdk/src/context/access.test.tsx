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
 * Tests of the agent-era hooks against the fake host: the effective access, whether a place may be changed, the
 * document's suggestions and how agents are named.
 *
 * @packageDocumentation
 */

import { act, cleanup, waitFor } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { actorName } from "../collaboration/actors.ts";
import { useSuggestions } from "../collaboration/suggestions.ts";
import type { SuggestionsView } from "../contracts/suggestions.ts";
import { documentType } from "../define/define.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";
import { pathSuggestionFixture, staleFixture } from "../testing/suggestionFixtures.ts";
import { useEditorContext } from "./context.ts";
import { mayChange, useEffectiveAccess, useMayChange } from "./permissions.ts";

afterEach(() => {
  cleanup();
});

/** A text table whose texts are narrowed by the scope `language`. */
interface Table {
  readonly entries: readonly { readonly id: string; readonly texts: Readonly<Record<string, string>> }[];
}

/** The table's type, with its scope resolver. */
const TABLE = documentType<Table>("acme.strings", "table", {
  scopes: (path): Readonly<Record<string, readonly string[]>> => (path[2] === "texts" && typeof path[3] === "string" ? { language: [path[3]] } : {}),
});

/** The table's content. */
const CONTENT: Table = { entries: [{ id: "e1", texts: { de: "Hallo", ja: "" } }] };

/** A translator who may change only Japanese texts. */
const ONLY_JAPANESE = { role: "EDITOR" as const, modules: { "acme.strings": { access: "CHANGE" as const, scopes: { language: ["ja"] } } } };

describe("mayChange", () => {
  test("the role, the module rule and every touched scope value decide; an unnarrowed module or scope allows", () => {
    expect(mayChange(ONLY_JAPANESE, true, "acme.strings", { language: ["ja"] })).toBe(true);
    expect(mayChange(ONLY_JAPANESE, true, "acme.strings", { language: ["de"] })).toBe(false);
    expect(mayChange(ONLY_JAPANESE, true, "acme.strings", { language: ["ja", "de"] })).toBe(false);
    expect(mayChange(ONLY_JAPANESE, true, "acme.strings", { speaker: ["anna"] })).toBe(true);
    expect(mayChange(ONLY_JAPANESE, true, "acme.strings", null)).toBe(true);
    expect(mayChange(ONLY_JAPANESE, false, "acme.strings", { language: ["ja"] })).toBe(false);
    expect(mayChange(ONLY_JAPANESE, true, "acme.maps", { language: ["de"] })).toBe(true);
    expect(mayChange({ role: "EDITOR", modules: { "acme.strings": { access: "READ", scopes: {} } } }, true, "acme.strings", null)).toBe(false);
  });
});

describe("useMayChange and useEffectiveAccess", () => {
  /**
   * Renders the answers for the German and the Japanese text.
   *
   * @param host - the fake host
   * @returns the view
   */
  async function show(host: ReturnType<typeof createFakeHost>): ReturnType<typeof renderView<Table>> {
    /**
     * Shows the answers.
     *
     * @returns the line
     */
    function Answers(): ReactElement {
      const access = useEffectiveAccess();
      const german = useMayChange(["entries", { id: "e1" }, "texts", "de"]);
      const japanese = useMayChange("/entries/{e1}/texts/ja");
      return <output aria-label="answers">{`${String(Object.keys(access.modules).length)} de:${String(german)} ja:${String(japanese)}`}</output>;
    }
    return renderView(Answers, { content: CONTENT, host, documentType: TABLE });
  }

  test("without a known access the role alone counts, and a narrowed scope shows read-only at once when it arrives", async () => {
    const host = createFakeHost();
    const view = await show(host);
    expect(view.getByLabelText("answers").textContent).toBe("0 de:true ja:true");
    act(() => host.setEffectiveAccess(ONLY_JAPANESE));
    expect(view.getByLabelText("answers").textContent).toBe("1 de:false ja:true");
    act(() => host.setEffectiveAccess(null));
    expect(view.getByLabelText("answers").textContent).toBe("0 de:true ja:true");
  });

  test("a module rule that lets the person only read turns the document read-only in place, keeping what was typed", async () => {
    const host = createFakeHost();
    const view = await show(host);
    act(() => {
      view.document.handle.change((table) => ({ entries: table.entries.map((entry) => ({ ...entry, texts: { ...entry.texts, ja: "こんにちは" } })) }));
    });
    act(() => host.setEffectiveAccess({ role: "EDITOR", modules: { "acme.strings": { access: "READ", scopes: {} } } }));
    expect(view.document.handle.canEdit).toBe(false);
    expect(view.content().entries[0]?.texts["ja"]).toBe("こんにちは");
    expect(view.getByLabelText("answers").textContent).toBe("1 de:false ja:false");
    act(() => host.setEffectiveAccess(null));
    expect(view.document.handle.canEdit).toBe(true);
    expect(view.content().entries[0]?.texts["ja"]).toBe("こんにちは");
  });

  test("a place the server refused stays refused in the view until the person decides", async () => {
    const host = createFakeHost();
    const view = await show(host);
    host.server.restrict(view.documentId, (path) => path.includes("/texts/de"));
    act(() => {
      view.document.handle.change((table) => ({ entries: table.entries.map((entry) => ({ ...entry, texts: { ...entry.texts, de: "Servus" } })) }));
    });
    await act(() => host.clock.advance(1_000));
    expect(view.document.handle.conflicts.map((conflict) => [conflict.refused, conflict.mine])).toEqual([[true, "Servus"]]);
    expect(view.getByLabelText("answers").textContent).toBe("0 de:false ja:true");
  });
});

describe("useSuggestions", () => {
  test("shows open and stale suggestions live, and accepts, rejects and clears the stale ones", async () => {
    const host = createFakeHost();
    let latest: SuggestionsView | null = null;
    /**
     * Shows the suggestions.
     *
     * @returns the line
     */
    function Pending(): ReactElement {
      const suggestions = useSuggestions(useEditorContext().document.id);
      latest = suggestions;
      return <output aria-label="pending">{`${suggestions.status} open:${suggestions.open.map((s) => s.id).join(",")} stale:${suggestions.stale.map((s) => s.id).join(",")}`}</output>;
    }
    const view = await renderView(Pending, { content: CONTENT, host, documentType: TABLE });
    expect(view.getByLabelText("pending").textContent).toBe("ready open: stale:");
    act(() => {
      host.suggestions.add(pathSuggestionFixture("/entries/{e1}/texts/ja", "", "こんにちは", { id: "s1", documentId: view.documentId }));
      host.suggestions.add(pathSuggestionFixture("/entries/{e1}/texts/de", "Hallo", "Servus", { id: "s2", documentId: view.documentId }));
      host.suggestions.add(staleFixture(pathSuggestionFixture("/entries/{e1}/texts/de", "Hi", "Moin", { id: "s3", documentId: view.documentId })));
      host.suggestions.add(pathSuggestionFixture("/x", "", "y", { id: "elsewhere", documentId: "another" }));
    });
    expect(view.getByLabelText("pending").textContent).toBe("ready open:s1,s2 stale:s3");
    host.suggestions.answerNextAccept("s2", { status: "stale" });
    let outcome: unknown = null;
    await act(async () => {
      outcome = await (latest as SuggestionsView).accept("s1");
    });
    expect(outcome).toEqual({ status: "accepted", version: 101 });
    await act(async () => {
      outcome = await (latest as SuggestionsView).accept("s2");
    });
    expect(outcome).toEqual({ status: "stale" });
    await waitFor(() => expect(view.getByLabelText("pending").textContent).toBe("ready open: stale:s2,s3"));
    let cleared = 0;
    await act(async () => {
      cleared = await (latest as SuggestionsView).clearStale();
    });
    expect(cleared).toBe(2);
    expect(view.getByLabelText("pending").textContent).toBe("ready open: stale:");
    expect(host.suggestions.decisions()).toEqual([
      { id: "s1", decision: "accept" },
      { id: "s2", decision: "accept" },
      { id: "s2", decision: "reject" },
      { id: "s3", decision: "reject" },
    ]);
  });
});

describe("useSuggestions without a host's clear", () => {
  test("clears the stale suggestions one by one where the host cannot clear them at once", async () => {
    const host = createFakeHost();
    // A host written before clearing in one step existed.
    Object.defineProperty((host as unknown as { suggestionStore: object }).suggestionStore, "clearStale", { value: undefined });
    let latest: SuggestionsView | null = null;
    /**
     * Shows the stale suggestions.
     *
     * @returns the line
     */
    function Stale(): ReactElement {
      const suggestions = useSuggestions(useEditorContext().document.id);
      latest = suggestions;
      return <output aria-label="stale">{suggestions.stale.map((each) => each.id).join(",")}</output>;
    }
    const view = await renderView(Stale, { content: CONTENT, host, documentType: TABLE });
    act(() => {
      host.suggestions.add(staleFixture(pathSuggestionFixture("/a", "x", "y", { id: "s1", documentId: view.documentId })));
      host.suggestions.add(staleFixture(pathSuggestionFixture("/b", "x", "y", { id: "s2", documentId: view.documentId })));
    });
    expect(view.getByLabelText("stale").textContent).toBe("s1,s2");
    let cleared = 0;
    await act(async () => {
      cleared = await (latest as SuggestionsView).clearStale();
    });
    expect(cleared).toBe(2);
    expect(host.suggestions.decisions()).toEqual([
      { id: "s1", decision: "reject" },
      { id: "s2", decision: "reject" },
    ]);
  });
});

describe("actorName", () => {
  const badge = { name: "Claude", ownParticipant: false };
  const own = { name: "Lektor-Bot", ownParticipant: true };

  test("names a person alone, an agent as a badge on its person, and an agent of its own with its person", () => {
    expect(actorName({ displayName: "Aiko" }, "en")).toBe("Aiko");
    expect(actorName({ displayName: "Aiko", agent: badge }, "en")).toBe("Aiko (via Claude)");
    expect(actorName({ displayName: "Jonas", agent: own }, "en")).toBe("Lektor-Bot (for Jonas)");
    expect(actorName({ displayName: "Aiko", agent: badge }, "de")).toBe("Aiko (über Claude)");
    expect(actorName({ displayName: "Jonas", agent: own }, "de-AT")).toBe("Lektor-Bot (für Jonas)");
    expect(actorName({ displayName: "Aiko", agent: badge }, "fr")).toBe("Aiko (via Claude)");
  });

  test("in Japanese a person is addressed in a sentence and inside an agent's name, an agent never", () => {
    expect(actorName({ displayName: "Aiko" }, "ja")).toBe("Aiko");
    expect(actorName({ displayName: "Aiko" }, "ja", { honorific: true })).toBe("Aikoさん");
    expect(actorName({ displayName: "Aiko", agent: badge }, "ja", { honorific: true })).toBe("Aikoさん（Claude経由）");
    expect(actorName({ displayName: "Jonas", agent: own }, "ja")).toBe("Lektor-Bot（Jonasさんの代理）");
  });
});

describe("fake live peers", () => {
  test("an agent joins with its person's account and its own connection as participant", () => {
    const host = createFakeHost();
    const agent = { connectionId: "c-1", name: "Gärtner", ownParticipant: true, personId: "user-mira", personName: "Mira" };
    const peer = host.live.join({ displayName: "Mira", agent }, "d1");
    expect(peer.person).toEqual({ id: "user-mira", username: "mira", displayName: "Mira", participant: "c-1", agent });
    expect(host.live.join({ displayName: "Mira" }, "d1").person.participant).toBeUndefined();
  });
});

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
 * Tests of who else has a document open, as the explorer and the tabs show it: the avatars and the sentence that names
 * the people in each language.
 *
 * @packageDocumentation
 */

import { act, cleanup, render } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import i18n from "@/i18n/i18n";
import { DocumentPresence, namePeople, PresenceAvatars, presenceSentence } from "@/editor/presence";

/** The live channel the header reads, as the tests set it. */
const channel = vi.hoisted(() => ({
  status: "online",
  waits: false,
  people: new Map<string, readonly { readonly id: string; readonly username: string; readonly displayName: string }[]>(),
  listeners: new Set<() => void>(),
}));

vi.mock("@/modules/runtime/runtime", () => {
  const listen = (listener: () => void): (() => void) => {
    channel.listeners.add(listener);
    return () => channel.listeners.delete(listener);
  };
  const live = {
    status: () => channel.status,
    subscribeStatus: listen,
    people: () => channel.people,
    subscribePeople: (_projectId: string, listener: () => void) => listen(listener),
    savingWaits: (documentId: string) => channel.waits && documentId === "d1",
    subscribeSavingWaits: listen,
  };
  return { moduleRuntime: () => ({ bridge: { live: () => live } }) };
});

afterEach(async () => {
  cleanup();
  await act(async () => {
    await i18n.changeLanguage("en");
  });
});

/** Four people. */
const PEOPLE = [
  { id: "u1", username: "ada", displayName: "Ada Lovelace" },
  { id: "u2", username: "ben", displayName: "Ben" },
  { id: "u3", username: "cem", displayName: "Cem" },
  { id: "u4", username: "dana", displayName: "Dana" },
] as const;

describe("presenceSentence", () => {
  it("names everyone in the interface language", async () => {
    expect(presenceSentence(i18n.t, "en", PEOPLE.slice(0, 1))).toBe("Open now by Ada Lovelace");
    expect(presenceSentence(i18n.t, "en", PEOPLE.slice(0, 3))).toBe("Open now by Ada Lovelace, Ben, and Cem");
    await act(async () => {
      await i18n.changeLanguage("de");
    });
    expect(presenceSentence(i18n.t, "de", PEOPLE.slice(0, 2))).toBe("Gerade geöffnet von Ada Lovelace und Ben");
    await act(async () => {
      await i18n.changeLanguage("ja");
    });
    expect(presenceSentence(i18n.t, "ja", PEOPLE.slice(0, 2))).toBe("Ada Lovelaceさん、Benさんが開いています");
  });

  it("is empty without people", () => {
    expect(presenceSentence(i18n.t, "en", [])).toBe("");
  });

  it("joins the names the caller forms", () => {
    expect(namePeople(PEOPLE.slice(0, 2), "en", (person) => person.username)).toBe("ada and ben");
  });
});

describe("PresenceAvatars", () => {
  it("shows up to three people, and counts the rest beside the first two", () => {
    const { container, rerender } = render(<PresenceAvatars people={PEOPLE.slice(0, 3)} title="t" />);
    expect(container.textContent).toBe("ALBECE");
    rerender(<PresenceAvatars people={PEOPLE} title="Open now by four people" />);
    expect(container.textContent).toBe("ALBE+2");
    const stack = container.querySelector("[data-presence]");
    expect(stack?.getAttribute("aria-hidden")).toBe("true");
    expect(stack?.getAttribute("title")).toBe("Open now by four people");
  });

  it("shows nothing without people", () => {
    const { container } = render(<PresenceAvatars people={[]} title="" />);
    expect(container.innerHTML).toBe("");
  });
});

describe("agents in presence", () => {
  const aiko = { id: "u5", username: "aiko", displayName: "Aiko" };
  const viaClaude = {
    ...aiko,
    participant: "c-claude",
    agent: { connectionId: "c-claude", name: "Claude", ownParticipant: false, personId: "u5", personName: "Aiko" },
  };
  const lektor = {
    id: "u6",
    username: "jonas",
    displayName: "Jonas",
    participant: "c-lektor",
    agent: { connectionId: "c-lektor", name: "Lektor-Bot", ownParticipant: true, personId: "u6", personName: "Jonas" },
  };

  it("names an agent with its person in every language, never as the person alone", async () => {
    expect(presenceSentence(i18n.t, "en", [aiko, viaClaude, lektor])).toBe("Open now by Aiko, Aiko (via Claude), and Lektor-Bot (for Jonas)");
    await act(async () => {
      await i18n.changeLanguage("ja");
    });
    expect(presenceSentence(i18n.t, "ja", [aiko, viaClaude])).toBe("Aikoさん、Aikoさん（Claude経由）が開いています");
  });

  it("shows the person and their agent side by side, the agent with its badge", () => {
    const { container } = render(<PresenceAvatars people={[aiko, viaClaude, lektor]} title="t" />);
    const avatars = Array.from(container.querySelectorAll<HTMLElement>("[data-presence] > span"));
    expect(avatars.map((avatar) => avatar.dataset["agent"] ?? "person")).toEqual(["person", "badge", "own"]);
    expect(container.textContent).toBe("AIAILE");
  });
});

describe("DocumentPresence", () => {
  it("says that changes wait for a busy server, in every language, and stops once they are saved", async () => {
    const { container } = render(<DocumentPresence projectId="p1" documentId="d1" />);
    expect(container.textContent).toBe("");
    const change = async (changes: () => unknown): Promise<void> => {
      await act(async () => {
        await changes();
        channel.listeners.forEach((listener) => listener());
      });
    };
    await change(() => {
      channel.waits = true;
    });
    const note = (): HTMLElement | null => container.querySelector("[data-live='waiting']");
    expect(note()?.textContent).toContain("Waiting to save…");
    expect(note()?.title).toContain("Your changes are kept");
    await change(() => i18n.changeLanguage("de"));
    expect(note()?.textContent).toContain("Deine Änderungen bleiben erhalten");
    await change(() => i18n.changeLanguage("ja"));
    expect(note()?.textContent).toContain("保存待ち…");
    await change(() => {
      channel.people = new Map([["d1", PEOPLE.slice(0, 1)]]);
    });
    expect(container.querySelector("[data-presence]")).not.toBeNull();
    expect(note(), "the people stay beside it").not.toBeNull();
    await change(() => {
      channel.status = "offline";
    });
    expect(container.querySelector("[data-live]")?.getAttribute("data-live"), "a lost connection says it alone").toBe("offline");
    await change(() => {
      channel.status = "online";
      channel.waits = false;
    });
    expect(note()).toBeNull();
  });
});

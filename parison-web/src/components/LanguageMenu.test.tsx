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
 * Tests of the interface language pickers: a language no native speaker has reviewed carries its machine-translated
 * mark and the explanation in every picker, only that language does, the explanation is reached from the keyboard, and
 * the reviewed flag takes both away.
 *
 * @packageDocumentation
 */

import { DropdownMenu } from "@parison/ui";
import { cleanup, render, screen, within } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import i18n from "i18next";
import type { ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, test } from "vitest";

import { InterfaceLanguageItems, LanguageMenu } from "@/components/LanguageMenu";
import { isMachineTranslated, LANGUAGES, type Language } from "@/i18n/i18n";

/** The English mark and explanation, as the catalog has them. */
const MARK = "Machine-translated";
const NOTE = "Machine-translated: not yet reviewed by a native speaker. Corrections are welcome.";

/**
 * The account menu's way of showing the items: a group inside another menu, already open.
 *
 * @returns the menu
 */
function AccountMenu(): ReactElement {
  return (
    <DropdownMenu.Root open>
      <DropdownMenu.Trigger>Account</DropdownMenu.Trigger>
      <DropdownMenu.Content>
        <InterfaceLanguageItems />
      </DropdownMenu.Content>
    </DropdownMenu.Root>
  );
}

/**
 * Sets the reviewed flag of a language for one test.
 *
 * @param code - the language
 * @param reviewed - the flag
 */
function setReviewed(code: string, reviewed: boolean): void {
  const language = LANGUAGES.find((entry) => entry.code === code) as { -readonly [K in keyof Language]: Language[K] };
  language.reviewed = reviewed;
}

/**
 * The radio entry of a language in the open menu.
 *
 * @param name - the language's name in itself
 * @returns the entry
 */
function entry(name: string): HTMLElement {
  const found = screen.getAllByRole("menuitemradio").find((item) => item.textContent?.includes(name) === true);
  if (found === undefined) {
    throw new Error(`No entry for ${name}`);
  }
  return found;
}

/**
 * The text an entry's accessible description points to.
 *
 * @param item - the entry
 * @returns the description, or null without one
 */
function description(item: HTMLElement): string | null {
  const ids = item.getAttribute("aria-describedby");
  if (ids === null) {
    return null;
  }
  return ids.split(" ").map((id) => document.getElementById(id)?.textContent ?? "").join(" ");
}

beforeEach(async () => {
  await i18n.changeLanguage("en");
});

afterEach(() => {
  cleanup();
  setReviewed("ja", false);
});

describe("the reviewed flag", () => {
  test("only Japanese is unreviewed today", () => {
    expect(LANGUAGES.filter((language) => !language.reviewed).map((language) => language.code)).toEqual(["ja"]);
    expect(isMachineTranslated("ja")).toBe(true);
    expect(isMachineTranslated("en")).toBe(false);
    expect(isMachineTranslated("de")).toBe(false);
    expect(isMachineTranslated("xx")).toBe(false);
  });
});

describe("the language menu of the account screens", () => {
  test("marks only Japanese and explains the mark", async () => {
    const user = userEvent.setup();
    render(<LanguageMenu />);
    await user.click(screen.getByRole("button", { name: "Language" }));

    expect(within(entry("日本語")).getByText(MARK)).toBeDefined();
    expect(description(entry("日本語"))).toBe(NOTE);
    for (const name of ["English", "Deutsch"]) {
      expect(entry(name).textContent).not.toContain(MARK);
      expect(description(entry(name))).toBeNull();
    }
    expect(screen.getByText(NOTE)).toBeDefined();
  });

  test("reaches the explanation from the keyboard", async () => {
    const user = userEvent.setup();
    render(<LanguageMenu />);
    await user.tab();
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Language" }));
    await user.keyboard("{Enter}");
    await user.keyboard("{ArrowDown}{ArrowDown}");

    const focused = document.activeElement as HTMLElement;
    expect(focused.textContent).toContain("日本語");
    expect(description(focused)).toBe(NOTE);
  });

  test("shows the mark beside the current language while it is Japanese, in Japanese", async () => {
    await i18n.changeLanguage("ja");
    const user = userEvent.setup();
    render(<LanguageMenu />);
    const trigger = screen.getByRole("button", { name: "言語" });
    expect(trigger.textContent).toContain("日本語");
    expect(trigger.textContent).toContain("機械翻訳");

    await user.click(trigger);
    expect(description(entry("日本語"))).toBe(i18n.t("common.machineTranslatedNote"));
    expect(i18n.t("common.machineTranslatedNote")).not.toBe(NOTE);
  });

  test("keeps the trigger plain for a reviewed current language", () => {
    render(<LanguageMenu />);
    expect(screen.getByRole("button", { name: "Language" }).textContent).not.toContain(MARK);
  });

  test("drops the mark and the explanation once Japanese is reviewed", async () => {
    setReviewed("ja", true);
    await i18n.changeLanguage("ja");
    const user = userEvent.setup();
    render(<LanguageMenu />);
    const trigger = screen.getByRole("button", { name: "言語" });
    expect(trigger.textContent).not.toContain("機械翻訳");

    await user.click(trigger);
    expect(entry("日本語").textContent).not.toContain("機械翻訳");
    expect(description(entry("日本語"))).toBeNull();
    expect(screen.queryByText(i18n.t("common.machineTranslatedNote"))).toBeNull();
  });
});

describe("the language group of the account menu", () => {
  test("marks only Japanese and explains the mark", () => {
    render(<AccountMenu />);
    expect(within(entry("日本語")).getByText(MARK)).toBeDefined();
    expect(description(entry("日本語"))).toBe(NOTE);
    expect(description(entry("English"))).toBeNull();
    expect(description(entry("Deutsch"))).toBeNull();
  });

  test("speaks German in a German interface", async () => {
    await i18n.changeLanguage("de");
    render(<AccountMenu />);
    expect(within(entry("日本語")).getByText("Maschinell übersetzt")).toBeDefined();
  });

  test("drops the mark and the explanation once Japanese is reviewed", () => {
    setReviewed("ja", true);
    render(<AccountMenu />);
    expect(entry("日本語").textContent).not.toContain(MARK);
    expect(description(entry("日本語"))).toBeNull();
    expect(screen.queryByText(NOTE)).toBeNull();
  });
});

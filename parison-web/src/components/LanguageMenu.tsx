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
 * The language switch of the shell.
 *
 * @packageDocumentation
 */

import { cn, DropdownMenu, SideChevron, type SideRequest } from "@parison/ui";
import { type ReactElement, useId } from "react";
import { useTranslation } from "react-i18next";

import { changeLanguage, isMachineTranslated, LANGUAGES } from "@/i18n/i18n";

/** The classes of the quiet machine-translated mark: a caption in the muted text color, never a state color. */
const MARK = "text-caption text-muted-foreground";

/**
 * The interface languages as exclusive menu entries, each named in itself, the current one ticked.
 *
 * @remarks
 * For the language menu below and for a submenu of another menu, such as the account menu of the explorer.
 *
 * A language no native speaker has reviewed yet carries a quiet "machine-translated" mark at the end of its entry,
 * and one short explanation under the entries says what the mark means and that corrections are welcome. The
 * explanation is plain text in the menu, so it reaches a pointer, a finger and the keyboard alike, and it is the
 * accessible description of every marked entry, so a screen reader reads it when the entry gets focus. Mark and
 * explanation follow the reviewed flag of each language in {@link LANGUAGES} and are gone once every language is reviewed.
 *
 * @returns the entries, and the explanation when an entry is marked
 */
export function InterfaceLanguageItems(): ReactElement {
  const { t, i18n } = useTranslation();
  const noteId = useId();
  const current = LANGUAGES.find((language) => language.code === i18n.resolvedLanguage) ?? LANGUAGES[0];
  const anyMarked = LANGUAGES.some((language) => !language.reviewed);
  return (
    <>
      <DropdownMenu.RadioGroup value={current?.code} onValueChange={(code) => void changeLanguage(code)}>
        {LANGUAGES.map((language) => (
          <DropdownMenu.RadioItem key={language.code} value={language.code} textValue={language.name}
            aria-describedby={language.reviewed ? undefined : noteId}>
            <span lang={language.code}>{language.name}</span>
            {language.reviewed ? null : <span className={cn("ms-auto ps-4", MARK)}>{t("common.machineTranslated")}</span>}
          </DropdownMenu.RadioItem>
        ))}
      </DropdownMenu.RadioGroup>
      {anyMarked ? (
        // Zero width and at least the full width, but never narrower than a short line: the note wraps to the width
        // the entries give the menu instead of widening it, and a language without spaces between words, such as
        // Japanese, still gets lines long enough to read and breaks them between phrases.
        <p id={noteId} className={cn("w-0 min-w-[max(100%,15rem)] px-2.5 pt-1 pb-1.5 text-pretty [word-break:auto-phrase]", MARK)}>{t("common.machineTranslatedNote")}</p>
      ) : null}
    </>
  );
}

/**
 * Lets someone switch the language of the shell, each language named in itself; for the account screens, where nobody
 * is signed in yet to keep the choice in an account menu.
 *
 * @remarks
 * A menu of exclusive entries in the material of every other menu of the shell. Its chevron points to the side the
 * menu really opens on: the side asked for until it opened once, then the side Radix placed it, which flips away from
 * the window's edge when there is no room. While the current language is machine-translated, its mark stands beside
 * its name on the trigger, so a person who reads that language sees it without opening the menu.
 *
 * @param props - extra classes for the trigger, and the side the menu is asked to open on
 * @returns the language switch
 */
export function LanguageMenu({ className, side = "bottom" }: { className?: string; side?: Exclude<SideRequest, "end"> }): ReactElement {
  const { t, i18n } = useTranslation();
  const current = LANGUAGES.find((language) => language.code === i18n.resolvedLanguage) ?? LANGUAGES[0];
  return (
    <DropdownMenu.Root>
      <DropdownMenu.Trigger
        aria-label={t("common.language")}
        className={cn(
          "inline-flex h-10 items-center gap-1.5 rounded-[13px] px-4 text-sm font-medium outline-none transition-colors "
            + "hover:bg-foreground/5 focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-foreground/5",
          className,
        )}
      >
        <span lang={current?.code}>{current?.name}</span>
        {isMachineTranslated(current?.code) ? <span className={MARK}>· {t("common.machineTranslated")}</span> : null}
        <SideChevron side={side} className="size-4 opacity-70" />
      </DropdownMenu.Trigger>
      <DropdownMenu.Content side={side} align="end" sideOffset={8} className="min-w-[max(var(--radix-dropdown-menu-trigger-width),9rem)]">
        <InterfaceLanguageItems />
      </DropdownMenu.Content>
    </DropdownMenu.Root>
  );
}

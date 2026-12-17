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
 * The menu of an editor tab: closing it and its neighbors, keeping and pinning it, finding its document in the
 * explorer, and copying its name, folder path and link.
 *
 * @packageDocumentation
 */

import { cn, ContextMenu, Kbd } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { useId, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { nothingToClose, tabsToClose, type CloseScope, type NothingToClose } from "@/editor/tabs/tabRow";

/**
 * What a tab's menu needs to know of a tab.
 */
export interface MenuTab {
  /** The tab's key. */
  readonly id: string;
  /** The name; `undefined` while a document's name loads. */
  readonly label: string | undefined;
  /** Where the tab leads, a path inside the shell. */
  readonly to: string;
  /** Whether the tab is the preview tab. */
  readonly preview: boolean;
  /** Whether the tab is pinned. */
  readonly pinned: boolean;
  /** Whether the tab's document has changes the server does not have yet. */
  readonly unsaved: boolean;
  /**
   * For a document whose name is known: its folders from the top down, joined by `/`, or `null` at the top of the
   * project. `undefined` for a place, which has neither a folder nor a place in the explorer.
   */
  readonly location: string | null | undefined;
}

/**
 * What the entries of a tab's menu do.
 */
export interface TabMenuActions {
  /**
   * Closes tabs.
   *
   * @param ids - the tabs, in the row's order
   */
  readonly close: (ids: readonly string[]) => void;
  /**
   * Keeps the preview tab, so the next place gets a tab of its own.
   *
   * @param id - the tab
   */
  readonly keep: (id: string) => void;
  /**
   * Pins or unpins a tab.
   *
   * @param id - the tab
   * @param pin - `true` to pin
   */
  readonly pin: (id: string, pin: boolean) => void;
  /**
   * Shows the tab's document in the explorer.
   *
   * @param id - the tab
   */
  readonly reveal: (id: string) => void;
}

/**
 * Puts a text on the clipboard.
 *
 * @remarks
 * Uses the asynchronous clipboard where the browser offers it. Where it does not, as on a plain-HTTP address, or
 * refuses, the text goes through a hidden text area and the browser's copy command, which still works there.
 *
 * @param text - the text
 * @returns a promise of whether the text was copied
 */
export async function copyText(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard !== undefined) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    // Falls through to the copy command.
  }
  const area = document.createElement("textarea");
  area.value = text;
  area.setAttribute("readonly", "");
  area.style.position = "fixed";
  area.style.opacity = "0";
  document.body.append(area);
  try {
    area.select();
    return document.execCommand("copy");
  } catch {
    return false;
  } finally {
    area.remove();
  }
}

/** The translation key of each reason why closing several tabs closes nothing, by scope. */
const REASONS: Readonly<Record<CloseScope, Readonly<Record<NothingToClose, string>>>> = {
  others: { none: "editor.tabMenu.noOthers", pinned: "editor.tabMenu.othersPinned", unsaved: "editor.tabMenu.othersPinned" },
  left: { none: "editor.tabMenu.firstTab", pinned: "editor.tabMenu.leftPinned", unsaved: "editor.tabMenu.leftPinned" },
  right: { none: "editor.tabMenu.lastTab", pinned: "editor.tabMenu.rightPinned", unsaved: "editor.tabMenu.rightPinned" },
  saved: { none: "editor.tabMenu.allPinned", pinned: "editor.tabMenu.allPinned", unsaved: "editor.tabMenu.allUnsaved" },
  all: { none: "editor.tabMenu.allPinned", pinned: "editor.tabMenu.allPinned", unsaved: "editor.tabMenu.allPinned" },
};

/**
 * The open menu of a tab.
 *
 * @remarks
 * The entries follow the WAI-ARIA menu pattern through the kit's context menu: the arrow keys move between them,
 * typing jumps to one, Enter or Space chooses, Escape closes. An entry that would do nothing stays in its place,
 * marked unavailable (`aria-disabled`), and still takes the focus, so the reason it gives, shown under it while it is
 * highlighted and read as its description, reaches everyone; choosing it does nothing and leaves the menu open.
 *
 * Closing several tabs never closes a pinned tab; "Close all" says "Close all but pinned" while any tab is pinned.
 * "Close saved" closes the tabs without unsaved changes. A place's tab has no explorer entry and nothing to copy.
 *
 * @param props - the tab, every open tab in order, what the entries do, and the key that closes the tab in front
 * @returns the menu's content
 */
export function TabMenu({
  tab,
  tabs,
  actions,
  closeKey,
  onCloseAutoFocus,
}: {
  readonly tab: MenuTab;
  readonly tabs: readonly MenuTab[];
  readonly actions: TabMenuActions;
  readonly closeKey: string;
  readonly onCloseAutoFocus: (event: Event) => void;
}): ReactElement {
  const { t } = useTranslation();
  const ids = tabs.map((candidate) => candidate.id);
  const pinned = new Set(tabs.filter((candidate) => candidate.pinned).map((candidate) => candidate.id));
  const unsaved = new Set(tabs.filter((candidate) => candidate.unsaved).map((candidate) => candidate.id));
  const isUnsaved = (key: string): boolean => unsaved.has(key);

  const closeEntry = (scope: CloseScope, label: string): ReactElement => {
    const reason = nothingToClose(ids, pinned, tab.id, scope, isUnsaved);
    const words = reason === null ? undefined : scope === "saved" && reason === "unsaved" && pinned.size > 0 ? "editor.tabMenu.pinnedOrUnsaved" : REASONS[scope][reason];
    return (
      <Entry key={scope} reason={words === undefined ? undefined : t(words)} onSelect={() => actions.close(tabsToClose(ids, pinned, tab.id, scope, isUnsaved))}>
        {label}
      </Entry>
    );
  };

  const copy = (text: string, done: string): void => {
    void copyText(text).then((copied) => toastStore.show(copied ? { kind: "success", message: done } : { kind: "error", message: t("editor.tabMenu.copyFailed") }));
  };
  const link = (): string => new URL(tab.to, window.location.origin).href;
  const name = tab.label;
  const location = tab.location;

  return (
    <ContextMenu.Content aria-label={t("editor.tabMenu.label", { name: name ?? "…" })} className="min-w-56" onCloseAutoFocus={onCloseAutoFocus}>
      <Entry onSelect={() => actions.close([tab.id])} hint={closeKey}>
        {t("editor.tabMenu.close")}
      </Entry>
      {closeEntry("others", t("editor.tabMenu.closeOthers"))}
      {closeEntry("left", t("editor.tabMenu.closeLeft"))}
      {closeEntry("right", t("editor.tabMenu.closeRight"))}
      {closeEntry("saved", t("editor.tabMenu.closeSaved"))}
      {closeEntry("all", pinned.size > 0 ? t("editor.tabMenu.closeAllButPinned") : t("editor.tabMenu.closeAll"))}
      <ContextMenu.Separator />
      {tab.preview ? <Entry onSelect={() => actions.keep(tab.id)}>{t("editor.tabMenu.keep")}</Entry> : null}
      <Entry onSelect={() => actions.pin(tab.id, !tab.pinned)}>{tab.pinned ? t("editor.tabMenu.unpin") : t("editor.tabMenu.pin")}</Entry>
      {location === undefined || name === undefined ? null : (
        <>
          <ContextMenu.Separator />
          <Entry onSelect={() => actions.reveal(tab.id)}>{t("editor.tabMenu.reveal")}</Entry>
          <Entry onSelect={() => copy(name, t("editor.tabMenu.copiedName"))}>{t("editor.tabMenu.copyName")}</Entry>
          <Entry reason={location === null ? t("editor.tabMenu.atTop") : undefined} onSelect={() => copy(location ?? "", t("editor.tabMenu.copiedLocation"))}>
            {t("editor.tabMenu.copyLocation")}
          </Entry>
          <Entry onSelect={() => copy(link(), t("editor.tabMenu.copiedLink"))}>{t("editor.tabMenu.copyLink")}</Entry>
        </>
      )}
    </ContextMenu.Content>
  );
}

/**
 * One entry of a tab's menu.
 *
 * @remarks
 * With a reason the entry is unavailable: its label turns to the secondary text color, it keeps the focus it takes,
 * shows the reason under its label while highlighted, names it as its description, and choosing it (a tap on a touch
 * screen included) highlights it and leaves the menu open without doing anything. The key hint is hidden where the
 * pointer is coarse, since a touch screen rarely has the keyboard it names.
 *
 * @param props - what choosing it does, its key hint, the reason it is unavailable, if it is, and its label
 * @returns the entry
 */
function Entry({ onSelect, hint, reason, children }: { readonly onSelect: () => void; readonly hint?: string; readonly reason?: string | undefined; readonly children: string }): ReactElement {
  const id = useId();
  const unavailable = reason !== undefined;
  return (
    <ContextMenu.Item
      aria-disabled={unavailable ? true : undefined}
      aria-describedby={unavailable ? id : undefined}
      data-unavailable={unavailable ? "" : undefined}
      textValue={children}
      onSelect={(event) => {
        if (unavailable) {
          event.preventDefault();
          // A tap highlights nothing on a touch screen; the focus does, and shows the reason.
          if (event.currentTarget instanceof HTMLElement) {
            event.currentTarget.focus();
          }
          return;
        }
        onSelect();
      }}
      className={cn("group/entry flex-col items-stretch justify-center gap-0 py-1", unavailable && "text-text-secondary")}
    >
      <span className="flex items-center justify-between gap-6">
        <span>{children}</span>
        {hint === undefined ? null : <Kbd className="pointer-coarse:hidden">{hint}</Kbd>}
      </span>
      {unavailable ? (
        <span id={id} className="hidden text-caption text-text-secondary group-data-[highlighted]/entry:block">
          {reason}
        </span>
      ) : null}
    </ContextMenu.Item>
  );
}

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
 * The tab row of the editor: a tab per open document or place.
 *
 * @packageDocumentation
 */

import type { LivePerson } from "@parison/module-sdk";
import { cn, ContextMenu, DropdownMenu, SideChevron } from "@parison/ui";
import { Pin, X, type LucideIcon } from "lucide-react";
import { useEffect, useLayoutEffect, useRef, useState, type KeyboardEvent, type ReactElement, type UIEvent } from "react";
import { useTranslation } from "react-i18next";
import { Link, useNavigate } from "react-router";

import { TabMenu, type MenuTab, type TabMenuActions } from "@/editor/tabs/EditorTabMenu";
import { altName, applePlatform } from "@/editor/keyNames";
import { ModuleMark } from "@/editor/explorer/ModuleMark";
import { PresenceAvatars, presenceSentence } from "@/editor/presence";
import { nextInFront } from "@/editor/tabs/tabRow";

/** The id of the pane that shows the document or place of the selected tab. */
export const PANEL_ID = "editor-panel";

/** Nobody else on any document. */
const NO_PRESENCE: ReadonlyMap<string, readonly LivePerson[]> = new Map();

/** Nobody else on a document. */
const NO_ONE: readonly LivePerson[] = Object.freeze([]);

/**
 * What a tab says about its document's saving: unsaved changes in this browser, a save that failed, or nothing.
 */
export type TabMark = "unsaved" | "failed" | null;

/**
 * One open tab as the row shows it.
 */
export interface OpenTab {
  /** The tab's key: a document id, or a place's key. */
  readonly id: string;
  /** Where the tab leads. */
  readonly to: string;
  /** The document's or the place's name; `undefined` while a document's name loads. */
  readonly label: string | undefined;
  /** The icon: a document's module icon, or a place's own; absent when it would tell nothing. */
  readonly icon?: LucideIcon;
  /** A document's module identity color, which draws its icon as the module's tile; absent for a place. */
  readonly color?: string;
  /** The full path, for the tooltip: project, content area and name. */
  readonly path: string;
  /** What the tab says about saving. */
  readonly mark: TabMark;
  /**
   * Whether the tab is the preview tab that the next place opened replaces.
   *
   * @defaultValue `false`
   */
  readonly preview?: boolean;
  /**
   * Whether the tab is pinned: it stands at the start of the row and stays open when several tabs close.
   *
   * @defaultValue `false`
   */
  readonly pinned?: boolean;
  /**
   * For a document whose name is known: its folders from the top down, joined by `/`, or `null` at the top of the
   * project; the tab's menu copies it and finds the document in the explorer. Absent for a place.
   *
   * @defaultValue absent
   */
  readonly location?: string | null;
}

/**
 * Tells whether a key event comes from a field that edits text.
 *
 * @param target - the event's target
 * @returns `true` inside an input, a text area, a select or editable content
 */
function inTextField(target: EventTarget | null): boolean {
  return target instanceof HTMLElement
    && (target.isContentEditable || target.closest("input, textarea, select, [contenteditable='true']") !== null);
}

/**
 * Tells whether a key event asks for the menu of the focused element: the context menu key, or Shift+F10.
 *
 * @param event - the key event
 * @returns `true` for either key
 */
function asksForMenu(event: KeyboardEvent<HTMLElement>): boolean {
  return event.key === "ContextMenu" || (event.shiftKey && !event.altKey && !event.ctrlKey && !event.metaKey && event.key === "F10");
}

/**
 * Measures which tabs the row shows in full.
 *
 * @param list - the row
 * @returns how many tabs are cut off or out of view, and whether more lie before or after the visible part
 */
function overflowOf(list: HTMLElement): { hidden: number; start: boolean; end: boolean } {
  const left = list.scrollLeft;
  const right = left + list.clientWidth;
  let hidden = 0;
  for (const child of Array.from(list.children) as HTMLElement[]) {
    if (child.offsetLeft < left - 1 || child.offsetLeft + child.offsetWidth > right + 1) {
      hidden += 1;
    }
  }
  return { hidden, start: left > 1, end: right < list.scrollWidth - 1 };
}

/**
 * The tabs of the open documents and places, like the tab row of an IDE's editor area.
 *
 * @remarks
 * The row follows the WAI-ARIA tabs pattern with manual activation: one tab stop, the arrow keys and Home/End move
 * between the tabs, Enter or Space opens the focused one, Delete or Backspace closes it. A middle click closes a tab
 * too. The tab in front carries the tint of the selection, a cobalt top edge and a heavier
 * name. A document's tab shows its module's tile only when the open documents come from more than one module.
 *
 * Tabs shrink to 112 px before the row scrolls sideways (the mouse wheel scrolls it as well); the row fades at the edge
 * where more tabs are and keeps the tab in front in view. While any tab is cut off, a button at the row's end says how
 * many and opens a list of every open tab, so each is reachable by mouse and keyboard whatever the width.
 *
 * A document with unsaved changes shows a dot in the progress hue where its close button sits, one whose save failed
 * a dot in the problem hue; the dot turns into the button on hover and focus, and the tab's name says what the dot
 * means to assistive technology. Each tab sits in a presentational wrapper with its close button, which is a pointer
 * target only: assistive technology reaches the tab alone, and closes it with Delete as its `aria-keyshortcuts` says.
 * When the last tab is closed from the keyboard, `onClose` is told so, and the editor moves the focus to the content
 * that takes the row's place.
 *
 * The preview tab, which the next place opened replaces, shows its name in italics, and its name and tooltip say so
 * in words. A double click on it, or Enter on it while it is in front, keeps it: `onKeep` is told, and the place keeps
 * its own tab.
 *
 * A right click on a tab, a long press on a touch screen, or the context menu key or Shift+F10 on the focused tab opens
 * the tab's menu ({@link TabMenu}): close it, the others, those to its left or right, the saved ones or all; keep the
 * preview; pin or unpin it; and for a document, show it in the explorer and copy its name, folder path or link. A
 * pinned tab stands at the start of the row with a pin where its close button sits, which unpins it; closing several
 * tabs leaves pinned ones open. Alt+W (⌥W) closes the tab in front from anywhere in the project, except inside a text
 * field on Apple platforms, where ⌥W types a character; the browser keeps Ctrl/⌘+W for itself. `onClose` decides
 * whether to ask about unsaved changes first; when it will not ask, the focus moves to the tab the menu was opened
 * on if it is still open, else to the tab that comes to the front.
 *
 * A document that others have open shows their avatars after its name, ringed in the presence color, and the tab's
 * name says who they are.
 *
 * @param props - the open tabs, the one in front, what closing several tabs does, what keeping the preview tab does,
 *   what pinning does, what showing a document in the explorer does, and who else has which document open
 * @returns the tab row
 */
export function EditorTabs({
  tabs,
  activeId,
  onClose,
  onKeep,
  onPin = () => undefined,
  onReveal = () => undefined,
  presence = NO_PRESENCE,
}: {
  tabs: readonly OpenTab[];
  activeId: string | undefined;
  onClose: (ids: readonly string[], fromKeyboard: boolean) => void;
  onKeep: (id: string) => void;
  onPin?: (id: string, pin: boolean) => void;
  onReveal?: (id: string) => void;
  presence?: ReadonlyMap<string, readonly LivePerson[]>;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const navigate = useNavigate();
  const listRef = useRef<HTMLDivElement>(null);
  const tabRefs = useRef(new Map<string, HTMLAnchorElement>());
  const focusAfterClose = useRef<string | null>(null);
  /** Whether the focus returns to a tab when its menu closes; an entry that moves the focus elsewhere says no. */
  const focusTabAfterMenu = useRef(true);
  /** When a menu was last opened from the keyboard, so the browser's own menu event that follows is ignored. */
  const menuKeyAt = useRef(0);
  const [overflow, setOverflow] = useState({ hidden: 0, start: false, end: false });
  const [focusedId, setFocusedId] = useState<string | undefined>(undefined);

  const measure = (element: HTMLElement): void => {
    const next = overflowOf(element);
    setOverflow((current) => (current.hidden === next.hidden && current.start === next.start && current.end === next.end ? current : next));
  };

  useEffect(() => {
    const list = listRef.current;
    if (list === null) {
      return undefined;
    }
    const observer = new ResizeObserver(() => measure(list));
    observer.observe(list);
    return () => observer.disconnect();
  }, []);

  // Keeps the tab in front in view, and the fade and the count in step with the tabs, also when names arrive later.
  const layout = tabs.map((tab) => `${tab.id}:${tab.label ?? ""}`).join("\n");
  useLayoutEffect(() => {
    const list = listRef.current;
    const tab = activeId === undefined ? undefined : tabRefs.current.get(activeId)?.parentElement;
    if (list !== null && tab !== undefined && tab !== null) {
      const left = tab.offsetLeft;
      const right = left + tab.offsetWidth;
      if (left < list.scrollLeft) {
        list.scrollLeft = left;
      } else if (right > list.scrollLeft + list.clientWidth) {
        list.scrollLeft = right - list.clientWidth;
      }
    }
    if (list !== null) {
      measure(list);
    }
  }, [activeId, layout]);

  // After a tab was closed from the keyboard, the focus moves to the tab that took its place.
  useEffect(() => {
    const next = focusAfterClose.current;
    if (next !== null) {
      focusAfterClose.current = null;
      tabRefs.current.get(next)?.focus();
    }
  });

  const ids = tabs.map((tab) => tab.id);
  const tabStop = ids.includes(focusedId ?? "") ? focusedId : ids.includes(activeId ?? "") ? activeId : ids[0];

  /**
   * Closes tabs on behalf of a menu entry or a key, and chooses where the focus goes once they are gone.
   *
   * @param target - the tab the menu was opened on, or the tab in front for a key
   * @param closing - the tabs to close
   * @param moveFocus - whether the focus moves to a tab afterwards
   */
  const closeTabs = (target: string, closing: readonly string[], moveFocus: boolean): void => {
    if (closing.length === 0) {
      return;
    }
    const gone = new Set(closing);
    // With unsaved changes among them the editor asks first, and its question takes care of the focus.
    const asks = tabs.some((tab) => gone.has(tab.id) && tab.mark !== null);
    if (moveFocus && !asks) {
      const left = ids.filter((id) => !gone.has(id));
      focusAfterClose.current = !gone.has(target)
        ? target
        : activeId !== undefined && !gone.has(activeId) && ids.includes(activeId)
          ? activeId
          : (nextInFront(ids, gone, activeId) ?? left[0] ?? null);
    }
    onClose(closing, true);
  };

  // Alt+W (⌥W) closes the tab in front: the browser keeps Ctrl/⌘+W, which would close the page itself.
  const closeKeyRef = useRef<(event: globalThis.KeyboardEvent) => void>(() => undefined);
  useEffect(() => {
    closeKeyRef.current = (event) => {
      if (event.defaultPrevented || event.isComposing || !event.altKey || event.ctrlKey || event.metaKey || event.shiftKey || event.code !== "KeyW") {
        return;
      }
      if ((applePlatform() && inTextField(event.target)) || activeId === undefined || !ids.includes(activeId)) {
        return;
      }
      event.preventDefault();
      // The focus follows into the row only from where closing the tab would leave it nowhere.
      const from = document.activeElement;
      const lost = from === null || from === document.body || listRef.current?.contains(from) === true || document.getElementById(PANEL_ID)?.contains(from) === true;
      closeTabs(activeId, [activeId], lost);
    };
  });
  useEffect(() => {
    const listener = (event: globalThis.KeyboardEvent): void => closeKeyRef.current(event);
    window.addEventListener("keydown", listener);
    return () => window.removeEventListener("keydown", listener);
  }, []);

  const menuTabs: MenuTab[] = tabs.map((tab) => ({
    id: tab.id,
    label: tab.label,
    to: tab.to,
    preview: tab.preview === true,
    pinned: tab.pinned === true,
    unsaved: tab.mark !== null,
    location: tab.location,
  }));
  const menuActions = (target: string): TabMenuActions => ({
    close: (closing) => {
      focusTabAfterMenu.current = false;
      closeTabs(target, closing, true);
    },
    keep: onKeep,
    pin: onPin,
    reveal: (id) => {
      // The explorer takes the focus to show the document's folder.
      focusTabAfterMenu.current = false;
      onReveal(id);
    },
  });
  const closeKey = `${altName()}+W`;

  /**
   * Opens the menu of a tab from the keyboard, under the tab, as a right click there would.
   *
   * @param id - the tab
   */
  const openMenu = (id: string): void => {
    const link = tabRefs.current.get(id);
    if (link === undefined) {
      return;
    }
    const box = link.getBoundingClientRect();
    menuKeyAt.current = Date.now();
    link.dispatchEvent(new MouseEvent("contextmenu", { bubbles: true, cancelable: true, clientX: box.left, clientY: box.bottom }));
  };

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>): void => {
    const current = ids.indexOf(focusedId ?? "");
    const currentId = ids[current];
    if (currentId === undefined) {
      return;
    }
    if (asksForMenu(event)) {
      event.preventDefault();
      openMenu(currentId);
      return;
    }
    let target: number | undefined;
    switch (event.key) {
      case "ArrowRight":
        target = (current + 1) % ids.length;
        break;
      case "ArrowLeft":
        target = (current - 1 + ids.length) % ids.length;
        break;
      case "Home":
        target = 0;
        break;
      case "End":
        target = ids.length - 1;
        break;
      case " ":
        event.preventDefault();
        tabRefs.current.get(currentId)?.click();
        return;
      case "Enter":
        // Enter on the preview tab in front keeps it; on any other tab it opens it, as a link does.
        if (currentId === activeId && tabs.find((tab) => tab.id === currentId)?.preview === true) {
          event.preventDefault();
          onKeep(currentId);
        }
        return;
      case "Delete":
      case "Backspace": {
        event.preventDefault();
        const rest = ids.filter((id) => id !== currentId);
        // A question about unsaved changes takes the focus itself.
        if (tabs[current]?.mark === null) {
          focusAfterClose.current = rest[Math.min(current, rest.length - 1)] ?? null;
        }
        onClose([currentId], true);
        return;
      }
      default:
        return;
    }
    event.preventDefault();
    tabRefs.current.get(ids[target] ?? "")?.focus();
  };

  const fade = overflow.start || overflow.end
    ? `linear-gradient(to right, ${overflow.start ? "transparent" : "black"}, black 1.5rem, black calc(100% - 1.5rem), ${overflow.end ? "transparent" : "black"})`
    : undefined;
  const markWord = (mark: TabMark): string | null => (mark === "unsaved" ? t("save.unsavedTab") : mark === "failed" ? t("editor.tabFailed") : null);

  return (
    <div className="flex h-8 shrink-0 items-stretch border-b border-border/70">
      <div
        ref={listRef}
        role="tablist"
        aria-label={t("editor.openDocuments")}
        onKeyDown={onKeyDown}
        onScroll={(event: UIEvent<HTMLDivElement>) => measure(event.currentTarget)}
        onWheel={(event) => {
          if (event.deltaX === 0 && event.deltaY !== 0) {
            event.currentTarget.scrollLeft += event.deltaY;
          }
        }}
        style={{ maskImage: fade, WebkitMaskImage: fade }}
        className="flex min-w-0 flex-1 items-stretch overflow-x-auto overflow-y-hidden overscroll-x-contain [scrollbar-width:none]"
      >
        {tabs.map((tab) => {
          const active = tab.id === activeId;
          const Icon = tab.icon;
          const name = tab.label ?? "…";
          const closeLabel = tab.label === undefined ? t("editor.closeThisTab") : t("editor.closeTab", { name: tab.label });
          const word = markWord(tab.mark);
          const here = presence.get(tab.id) ?? NO_ONE;
          const hereSentence = presenceSentence(t, i18n.language, here);
          const pinned = tab.pinned === true;
          const slotLabel = pinned ? t("editor.unpinTab", { name }) : closeLabel;
          const menuTab = menuTabs.find((candidate) => candidate.id === tab.id);
          return (
            <ContextMenu.Root
              key={tab.id}
              onOpenChange={(open) => {
                if (open) {
                  focusTabAfterMenu.current = true;
                }
              }}
            >
              <ContextMenu.Trigger
                asChild
                onContextMenu={(event) => {
                  // The browser's own menu event after the context menu key or Shift+F10 would open the menu twice.
                  if (event.nativeEvent.isTrusted && Date.now() - menuKeyAt.current < 1000) {
                    event.preventDefault();
                  }
                }}
              >
                <div
                  role="presentation"
                  data-mark={tab.mark ?? undefined}
                  data-pinned={pinned ? "" : undefined}
                  className={cn(
                    "group relative flex max-w-56 min-w-28 shrink items-center border-e border-border/70 [-webkit-touch-callout:none]",
                    active ? "bg-glass-selected text-foreground" : "text-text-secondary hover:bg-glass-hover hover:text-foreground",
                    "data-[state=open]:bg-glass-hover",
                  )}
                >
                  {active ? (
                    <span aria-hidden className="absolute inset-x-0 top-0 h-0.5 bg-primary forced-color-adjust-none forced-colors:bg-[Highlight]" />
                  ) : null}
                  <Link
                    ref={(element) => {
                      if (element === null) {
                        tabRefs.current.delete(tab.id);
                      } else {
                        tabRefs.current.set(tab.id, element);
                      }
                    }}
                    id={`editor-tab-${tab.id}`}
                    role="tab"
                    aria-selected={active}
                    aria-controls={active ? PANEL_ID : undefined}
                    aria-keyshortcuts={tab.preview === true ? "Delete Enter Shift+F10" : "Delete Shift+F10"}
                    tabIndex={tab.id === tabStop ? 0 : -1}
                    title={`${tab.path}\n${tab.preview === true ? `${t("editor.previewHint")}\n` : ""}${t("editor.tabHint")}`}
                    to={tab.to}
                    onDoubleClick={() => {
                      if (tab.preview === true) {
                        onKeep(tab.id);
                      }
                    }}
                    onFocus={() => setFocusedId(tab.id)}
                    onBlur={() => setFocusedId((current) => (current === tab.id ? undefined : current))}
                    onMouseDown={(event) => {
                      if (event.button === 1) {
                        event.preventDefault();
                      }
                    }}
                    onAuxClick={(event) => {
                      if (event.button === 1) {
                        event.preventDefault();
                        onClose([tab.id], false);
                      }
                    }}
                    className={cn(
                      "flex h-full min-w-0 flex-1 items-center gap-1.5 ps-2 pe-0.5 text-ui outline-none select-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset",
                      active && "font-semibold forced-colors:underline forced-colors:underline-offset-4",
                    )}
                  >
                    <TabIcon icon={Icon} color={tab.color} />
                    <span className={cn("truncate", tab.preview === true && "italic")}>{name}</span>
                    {tab.preview === true ? (
                      <span className="sr-only">
                        {t("common.listSeparator")}
                        {t("editor.previewTab")}
                      </span>
                    ) : null}
                    {pinned ? (
                      <span className="sr-only">
                        {t("common.listSeparator")}
                        {t("editor.tabPinned")}
                      </span>
                    ) : null}
                    {word === null ? null : (
                      <span className="sr-only">
                        {t("common.listSeparator")}
                        {word}
                      </span>
                    )}
                    {here.length === 0 ? null : (
                      <>
                        <PresenceAvatars people={here} title={hereSentence} className="ms-auto ps-1" />
                        <span className="sr-only">
                          {t("common.listSeparator")}
                          {hereSentence}
                        </span>
                      </>
                    )}
                  </Link>
                  <button
                    type="button"
                    tabIndex={-1}
                    aria-hidden
                    data-slot={pinned ? "unpin" : "close"}
                    onClick={() => (pinned ? onPin(tab.id, false) : onClose([tab.id], false))}
                    onMouseDown={(event) => {
                      if (event.button === 1) {
                        event.preventDefault();
                      }
                    }}
                    onAuxClick={(event) => {
                      if (event.button === 1) {
                        onClose([tab.id], false);
                      }
                    }}
                    title={slotLabel}
                    className={cn(
                      "group/close relative me-1 inline-flex size-6 shrink-0 items-center justify-center rounded-[6px] outline-none hover:bg-glass-hover",
                      active || pinned || tab.mark !== null ? "opacity-100" : "opacity-0 group-focus-within:opacity-100 group-hover:opacity-100",
                    )}
                  >
                    {pinned ? (
                      <Pin aria-hidden className={cn("size-3.5 -rotate-45", tab.mark !== null && "opacity-0 group-hover/close:opacity-100 group-focus-within:opacity-100")} />
                    ) : (
                      <X aria-hidden className={cn("size-3.5", tab.mark !== null && "opacity-0 group-hover/close:opacity-100 group-focus-within:opacity-100")} />
                    )}
                    {tab.mark === null ? null : (
                      <span
                        aria-hidden
                        className={cn(
                          "absolute size-2 rounded-full group-hover/close:opacity-0 group-focus-within:opacity-0 forced-colors:bg-[CanvasText]",
                          tab.mark === "failed" ? "bg-state-problem" : "bg-state-progress",
                        )}
                      />
                    )}
                  </button>
                </div>
              </ContextMenu.Trigger>
              {menuTab === undefined ? null : (
                <TabMenu
                  tab={menuTab}
                  tabs={menuTabs}
                  actions={menuActions(tab.id)}
                  closeKey={closeKey}
                  onCloseAutoFocus={(event) => {
                    event.preventDefault();
                    if (focusTabAfterMenu.current) {
                      tabRefs.current.get(tab.id)?.focus();
                    }
                  }}
                />
              )}
            </ContextMenu.Root>
          );
        })}
      </div>
      {overflow.hidden > 0 ? (
        <DropdownMenu.Root>
          <DropdownMenu.Trigger
            aria-label={`${t("editor.allTabs")}, ${t("editor.moreTabs", { count: overflow.hidden })}`}
            className={
              "inline-flex shrink-0 items-center gap-1 border-s border-border/70 px-2.5 text-ui text-text-secondary outline-none "
              + "hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset data-[state=open]:bg-glass-hover"
            }
          >
            <span className="figures whitespace-nowrap">{t("editor.moreTabs", { count: overflow.hidden })}</span>
            <SideChevron side="bottom" className="size-4" />
          </DropdownMenu.Trigger>
          <DropdownMenu.Content side="bottom" align="end" className="max-h-[min(28rem,var(--radix-dropdown-menu-content-available-height))] w-72 overflow-y-auto">
            <DropdownMenu.Label>{t("editor.allTabs")}</DropdownMenu.Label>
            <DropdownMenu.RadioGroup value={activeId ?? ""} onValueChange={(id) => void navigate(tabs.find((tab) => tab.id === id)?.to ?? "")}>
              {tabs.map((tab) => {
                const Icon = tab.icon;
                const word = markWord(tab.mark);
                return (
                  <DropdownMenu.RadioItem key={tab.id} value={tab.id} textValue={tab.label ?? ""}>
                    <TabIcon icon={Icon} color={tab.color} />
                    <span className={cn("min-w-0 flex-1 truncate", tab.preview === true && "italic")}>{tab.label ?? "…"}</span>
                    {tab.preview === true ? (
                      <span className="sr-only">
                        {t("common.listSeparator")}
                        {t("editor.previewTab")}
                      </span>
                    ) : null}
                    {word === null ? null : (
                      <span className="sr-only">
                        {t("common.listSeparator")}
                        {word}
                      </span>
                    )}
                    {tab.mark === null ? null : (
                      <span aria-hidden className={cn("size-2 shrink-0 rounded-full", tab.mark === "failed" ? "bg-state-problem" : "bg-state-progress")} />
                    )}
                  </DropdownMenu.RadioItem>
                );
              })}
            </DropdownMenu.RadioGroup>
          </DropdownMenu.Content>
        </DropdownMenu.Root>
      ) : null}
    </div>
  );
}

/**
 * The icon of a tab: a document's module tile, a place's own icon, or nothing.
 *
 * @param props - the icon, if any, and the module's identity color for a document
 * @returns the icon, or nothing
 */
function TabIcon({ icon: Icon, color }: { icon: LucideIcon | undefined; color: string | undefined }): ReactElement | null {
  if (Icon === undefined) {
    return null;
  }
  return color === undefined ? <Icon aria-hidden className="size-4 shrink-0 text-text-secondary" /> : <ModuleMark icon={Icon} color={color} />;
}

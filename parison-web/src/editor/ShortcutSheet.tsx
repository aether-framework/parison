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
 * The keyboard shortcut sheet of a project, opened with `?`, and the project-wide key that continues where the
 * person left off.
 *
 * @packageDocumentation
 */

import type { ViewShortcutGroup } from "@parison/module-sdk";
import { Dialog, Kbd } from "@parison/ui";
import { useCallback, useEffect, useRef, useState, useSyncExternalStore, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { useNavigate } from "react-router";

import { keys } from "@/api/parison";
import { profileKeys, type ProjectProfile } from "@/api/profile";
import type { DocumentSummary } from "@/api/types";
import { peekResource } from "@/data/resource";
import { altName, modifierName } from "@/editor/keyNames";
import { openOn } from "@/editor/start/hooks";
import { moduleRuntime } from "@/modules/runtime/runtime";

/**
 * Tells whether a key event comes from a place where people type, where `?` and letters are text.
 *
 * @param target - the event's target
 * @returns whether it is a text field
 */
function typing(target: EventTarget | null): boolean {
  return target instanceof HTMLElement
    && (target.isContentEditable || target.closest("input, textarea, select, [contenteditable='true'], [role=combobox]") !== null);
}


/**
 * Returns where the person continues in a project: the resume point a view reported in this session, else the one
 * stored in their profile.
 *
 * @param projectId - the project
 * @returns the document and the intent to open it with, or `null` when there is none
 */
export function continuePoint(projectId: string): { readonly document: string; readonly intent: Readonly<Record<string, string>> } | null {
  const latest = moduleRuntime().bridge.latestResume(projectId);
  if (latest !== null) {
    return { document: latest.document, intent: latest.intent };
  }
  const stored = peekResource<ProjectProfile>(profileKeys.profile(projectId)).data?.resume ?? null;
  return stored === null ? null : { document: stored.document, intent: stored.intent };
}

/**
 * Follows the shortcuts the view of a document reported.
 *
 * @param documentId - the document in front, if any
 * @returns its groups, or `null`
 */
function useViewShortcuts(documentId: string | undefined): readonly ViewShortcutGroup[] | null {
  const bridge = moduleRuntime().bridge;
  const subscribe = useCallback((listener: () => void) => bridge.subscribeShortcuts(listener), [bridge]);
  const read = useCallback(() => (documentId === undefined ? null : bridge.shortcuts(documentId)), [bridge, documentId]);
  return useSyncExternalStore(subscribe, read, read);
}

/** The event that asks the shortcut sheet to open, sent by a control such as the account menu. */
const OPEN_EVENT = "parison:open-shortcut-sheet";

/**
 * Opens the shortcut sheet of the open project from a control, for people who do not know the `?` key yet.
 *
 * @remarks
 * The sheet opens on the next task, so a menu the control sits in can first hand the focus back to its trigger; the
 * sheet then returns the focus there when it closes. Outside a project there is no sheet, and nothing happens.
 */
export function openShortcutSheet(): void {
  globalThis.setTimeout(() => globalThis.dispatchEvent(new Event(OPEN_EVENT)), 0);
}

/**
 * The keyboard shortcut sheet: `?` anywhere in the project outside a text field opens it, and Alt+Shift+C continues
 * where the person left off, from any place in the project.
 *
 * @remarks
 * The sheet is for reference; views teach their frequent keys where they are used. It lists the shell's own keys
 * first, those that work everywhere in the project, those of every document, those of the tab row and those of the
 * project tree, then the
 * keys the view in front reported with `useShortcuts`, under the view's headings. Continue opens the place the person's views reported last,
 * this session's or the stored one; with none, or when that document is gone, it shows the project's start page,
 * which offers the documents opened last. A view that takes typed characters, such as a grid that starts editing on a
 * key, keeps `?` for itself. The account menu opens the sheet too, through {@link openShortcutSheet}.
 *
 * @param props - the project, and the document in front
 * @returns the sheet while open, else nothing
 */
export function ShortcutSheet({ projectId, documentId }: { readonly projectId: string; readonly documentId: string | undefined }): ReactElement | null {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [open, setOpenState] = useState(false);
  // Where the focus was when the sheet opened, such as a map that answers keys: it gets the focus back on close, so
  // the next key works there, also when the sheet was opened by a key and no button is there to return to.
  const returnTo = useRef<HTMLElement | null>(null);
  const setOpen = useCallback((next: boolean): void => {
    if (next) {
      const active = globalThis.document.activeElement;
      returnTo.current = active instanceof HTMLElement && active !== globalThis.document.body ? active : null;
    }
    setOpenState(next);
  }, []);
  useEffect(() => {
    if (open) {
      return undefined;
    }
    const target = returnTo.current;
    returnTo.current = null;
    if (target === null) {
      return undefined;
    }
    // After the dialog's own focus handling, which leaves the focus on the page when no button opened it.
    const timer = setTimeout(() => {
      const active = globalThis.document.activeElement;
      if (target.isConnected && (active === null || active === globalThis.document.body)) {
        target.focus({ preventScroll: true });
      }
    }, 0);
    return () => clearTimeout(timer);
  }, [open]);
  const view = useViewShortcuts(documentId);
  const mod = modifierName(t("folders.keyControl"));
  const alt = altName();

  useEffect(() => {
    const listener = (event: KeyboardEvent): void => {
      if (event.defaultPrevented || event.isComposing || event.ctrlKey || event.metaKey) {
        return;
      }
      if (event.key === "?" && !event.altKey && !typing(event.target)) {
        event.preventDefault();
        setOpen(true);
        return;
      }
      if (event.altKey && event.shiftKey && event.code === "KeyC") {
        event.preventDefault();
        const point = continuePoint(projectId);
        const documents = peekResource<readonly DocumentSummary[]>(keys.documents(projectId)).data;
        if (point === null || (documents !== undefined && !documents.some((document) => document.id === point.document))) {
          void navigate(`/projects/${projectId}`);
        } else {
          openOn(point.document, point.intent);
        }
      }
    };
    const asked = (): void => setOpen(true);
    globalThis.addEventListener("keydown", listener);
    globalThis.addEventListener(OPEN_EVENT, asked);
    return () => {
      globalThis.removeEventListener("keydown", listener);
      globalThis.removeEventListener(OPEN_EVENT, asked);
    };
  }, [projectId, navigate, setOpen]);

  if (!open) {
    return null;
  }
  const own: readonly ViewShortcutGroup[] = [
    {
      title: t("shortcuts.everywhere"),
      shortcuts: [
        { keys: "?", action: t("shortcuts.open") },
        { keys: t("shortcuts.keys.continue"), action: t("shortcuts.continue") },
        { keys: t("shortcuts.keys.explorer", { mod }), action: t("shortcuts.explorer") },
      ],
    },
    {
      title: t("shortcuts.document"),
      shortcuts: [
        { keys: t("shortcuts.keys.save", { mod }), action: t("shortcuts.save") },
        { keys: t("shortcuts.keys.undo", { mod }), action: t("shortcuts.undo") },
        { keys: t("shortcuts.keys.redo", { mod }), action: t("shortcuts.redo") },
      ],
    },
    {
      title: t("shortcuts.tabs"),
      shortcuts: [
        { keys: t("shortcuts.keys.tabClose", { alt }), action: t("shortcuts.tabClose") },
        { keys: t("editor.keyDelete"), action: t("shortcuts.tabCloseFocused") },
        { keys: t("shortcuts.keys.tabMenu"), action: t("shortcuts.tabMenu") },
      ],
    },
    {
      title: t("shortcuts.tree"),
      shortcuts: [
        { keys: "F2", action: t("shortcuts.treeRename") },
        { keys: t("editor.keyDelete"), action: t("shortcuts.treeDelete") },
        { keys: t("shortcuts.keys.treeCut", { mod }), action: t("shortcuts.treeCut") },
        { keys: t("shortcuts.keys.treePaste", { mod }), action: t("shortcuts.treePaste") },
        { keys: "Escape", action: t("shortcuts.treeKeep") },
      ],
    },
  ];
  const groups = [...own, ...(view ?? [])];
  return (
    <Dialog open onOpenChange={setOpen} title={t("shortcuts.title")} description={t("shortcuts.hint")} size="md">
      <div className="flex max-h-[60vh] flex-col gap-5 overflow-y-auto">
        {groups.map((group) => (
          <section key={group.title} aria-label={group.title} className="flex flex-col gap-1.5">
            <h3 className="text-caption font-medium text-text-secondary">{group.title}</h3>
            <dl className="flex flex-col">
              {group.shortcuts.map((shortcut) => (
                <div key={`${shortcut.keys}\u0000${shortcut.action}`} className="flex min-h-8 items-center justify-between gap-4 border-b border-border/60 py-1 last:border-b-0">
                  <dt className="text-ui text-foreground">{shortcut.action}</dt>
                  <dd className="shrink-0">
                    <Kbd>{shortcut.keys}</Kbd>
                  </dd>
                </div>
              ))}
            </dl>
          </section>
        ))}
      </div>
    </Dialog>
  );
}

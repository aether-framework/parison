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
 * Unsaved changes on a page of sections that each save on their own: each section says when it holds changes, the
 * save button says why it cannot save yet, and leaving the page with changes asks first.
 *
 * @packageDocumentation
 */

import { Button, ConfirmDialog } from "@parison/ui";
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type RefObject,
  type ReactElement,
  type ReactNode,
} from "react";
import { useTranslation } from "react-i18next";
import { UNSAFE_DataRouterContext, useBlocker } from "react-router";

/** What the sections of a page tell the page about their changes. */
interface UnsavedRegistry {
  /**
   * Marks a section as holding changes or not.
   *
   * @param section - the section's title, as the page names it
   * @param dirty - whether it holds changes
   * @param discard - forgets what is kept of them, once the person gives them up
   */
  readonly mark: (section: string, dirty: boolean, discard?: RefObject<(() => void) | undefined>) => void;
  /** Gives up the changes of every section, so the page can be left without a question. */
  readonly release: () => void;
}

/** The registry of the page around a section; outside such a page, changes are not tracked. */
const UnsavedContext = createContext<UnsavedRegistry | null>(null);

/**
 * Tells the page around a section whether the section holds changes, for as long as the section is shown.
 *
 * @param section - the section's title, which the question before leaving names
 * @param dirty - whether the section holds changes
 * @param discard - forgets what the section keeps of its changes beyond the page; called when the person leaves
 *   without saving, and not when the page goes away for another reason, such as an expired session
 */
export function useUnsaved(section: string, dirty: boolean, discard?: () => void): void {
  const registry = useContext(UnsavedContext);
  const latest = useRef(discard);
  useEffect(() => {
    latest.current = discard;
  });
  useEffect(() => {
    registry?.mark(section, dirty, latest);
    return () => registry?.mark(section, false);
  }, [registry, section, dirty]);
}

/**
 * Gives the way to leave a page whose changes have no place any more, such as after what they belong to was deleted.
 *
 * @returns a function that gives up the changes of every section of the page
 */
export function useReleaseUnsaved(): () => void {
  const registry = useContext(UnsavedContext);
  return useCallback(() => registry?.release(), [registry]);
}

/**
 * Keeps track of the sections of a page that hold changes, and asks before the page is left with any: a reload or a
 * closed tab gets the browser's own question, a navigation inside the shell gets a dialog that names the sections.
 *
 * @remarks
 * The question inside the shell needs the shell's data router; under a plain router (as in some tests) only the
 * browser's question remains.
 *
 * @param props - the page
 * @returns the page with its guard
 */
export function UnsavedChanges({ children }: { children: ReactNode }): ReactElement {
  const [dirty, setDirty] = useState<readonly string[]>([]);
  // The same sections, known at once: a section that was just saved navigates on before the page renders again,
  // and the question before leaving must already know that nothing is left unsaved.
  const current = useRef<readonly string[]>([]);
  const discards = useRef(new Map<string, RefObject<(() => void) | undefined>>());
  const mark = useCallback((section: string, changed: boolean, discard?: RefObject<(() => void) | undefined>) => {
    if (changed && discard !== undefined) {
      discards.current.set(section, discard);
    } else {
      discards.current.delete(section);
    }
    const has = current.current.includes(section);
    if (changed === has) {
      return;
    }
    current.current = changed ? [...current.current, section] : current.current.filter((name) => name !== section);
    setDirty(current.current);
  }, []);
  const release = useCallback(() => {
    for (const discard of discards.current.values()) {
      discard.current?.();
    }
    discards.current.clear();
    current.current = [];
    setDirty([]);
  }, []);
  const registry = useMemo<UnsavedRegistry>(() => ({ mark, release }), [mark, release]);
  const dataRouter = useContext(UNSAFE_DataRouterContext) !== null;

  useEffect(() => {
    if (dirty.length === 0) {
      return undefined;
    }
    const ask = (event: BeforeUnloadEvent): void => {
      event.preventDefault();
    };
    window.addEventListener("beforeunload", ask);
    return () => window.removeEventListener("beforeunload", ask);
  }, [dirty.length]);

  return (
    <UnsavedContext.Provider value={registry}>
      {children}
      {dataRouter ? <LeaveQuestion sections={dirty} pending={current} onLeave={release} /> : null}
    </UnsavedContext.Provider>
  );
}

/**
 * The question before a navigation inside the shell leaves sections with changes.
 *
 * @param props - the titles of the sections that hold changes, as last rendered and as known right now, and what
 *   gives the changes up
 * @returns the dialog
 */
function LeaveQuestion({ sections, pending, onLeave }: { sections: readonly string[]; pending: RefObject<readonly string[]>; onLeave: () => void }): ReactElement {
  const { t, i18n } = useTranslation();
  const blocker = useBlocker(({ currentLocation, nextLocation }) => pending.current.length > 0
    && (currentLocation.pathname !== nextLocation.pathname || currentLocation.search !== nextLocation.search));
  return (
    <ConfirmDialog
      request={blocker.state === "blocked" ? {
        title: t("unsaved.title"),
        description: t("unsaved.text", { sections: new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(sections), count: sections.length }),
        confirmLabel: t("unsaved.leave"),
        cancelLabel: t("unsaved.stay"),
        destructive: true,
      } : null}
      onResolve={(confirmed) => {
        if (blocker.state !== "blocked") {
          return;
        }
        if (confirmed) {
          onLeave();
          blocker.proceed();
        } else {
          blocker.reset();
        }
      }}
    />
  );
}

/**
 * The save button of a section, with what stands in its way: "Unsaved changes" while the section holds some, and the
 * reason the button cannot be pressed when it cannot, read with the button.
 *
 * @example
 * ```tsx
 * <SaveRow label={t("button.save")} running={running === "button"} busy={running !== null} dirty={dirty}
 *   blocked={label.trim() === "" ? t("button.needsLabel") : null} />
 * ```
 *
 * @param props - the button's words; whether its own save runs and whether any save runs; whether the section holds
 *   changes; why it cannot save, or `null`; and a failure to show above it
 * @returns the row
 */
export function SaveRow({ label, running, busy, dirty, blocked = null, failure = null }: {
  label: string;
  running: boolean;
  busy: boolean;
  dirty: boolean;
  blocked?: string | null;
  failure?: ReactNode;
}): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  // Saving an unchanged section is harmless, so only a real obstacle disables the button, and it is named. Another
  // save running is a moment's wait; it is named for assistive technology only, so the page does not flicker.
  const reason = blocked;
  const waiting = busy && !running && reason === null;
  return (
    <div className="flex flex-col gap-2">
      {failure}
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
        <Button type="submit" variant="secondary" aria-busy={running} disabled={busy || reason !== null}
          aria-describedby={reason !== null || waiting ? `${id}-why` : undefined}>
          {label}
        </Button>
        {waiting ? <span id={`${id}-why`} className="sr-only">{t("unsaved.waiting")}</span> : null}
        {dirty && blocked === null ? (
          <span role="status" className="inline-flex items-center gap-1.5 text-caption">
            <span aria-hidden className="size-2 shrink-0 rounded-full bg-state-progress" />
            <span className="text-foreground">{t("unsaved.marker")}</span>
          </span>
        ) : null}
        {reason === null ? null : (
          <span id={`${id}-why`} className="min-w-0 flex-1 basis-48 text-caption text-pretty text-muted-foreground">{reason}</span>
        )}
      </div>
    </div>
  );
}

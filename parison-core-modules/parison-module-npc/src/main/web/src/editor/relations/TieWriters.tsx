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
 * Connects the changes of relations other characters store to React: one store per person and project for the whole
 * session, the writers that open those characters' documents, and the notice for changes that could not be made.
 *
 * @packageDocumentation
 */

import { conflictsAt, useDraft, useEditorContext, useModuleDocument, usePerson, useToast } from "@parison/module-sdk";
import type { DocumentConflict, DocumentHandle } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { Info } from "lucide-react";
import { useCallback, useEffect, useId, useMemo, useRef, useState, useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import { CHARACTER_DOCUMENT } from "../../service/documents.ts";
import { perPerson, personalTexts } from "../../service/keptTexts.ts";
import { useUnkeptToast } from "../../service/unkept.ts";
import type { CharacterJson } from "../inherit/model/inheritance.ts";
import { sectionMessages } from "../inherit/ui/messages.ts";

import { seenWhole, TieWrites } from "./model/tieWrites.ts";
import type { HolderPort, TieConflict, TieField, TieWrite } from "./model/tieWrites.ts";

/** Finds the changes of a person's relations in a project. */
const tieWritesOf = perPerson((person, project) => new TieWrites(personalTexts(person, "tieWrites", project)));

/** The components that tell the person in a view, by store: while there is one, the app-wide writers say nothing. */
const TELLERS = new WeakMap<TieWrites, Set<object>>();

/** How long the app-wide writers wait before they read a document again that could not be read, in milliseconds. */
const READ_AGAIN = 30_000;

/** How long changes wait for another tab that has their document open before the person hears of it, in milliseconds. */
const ELSEWHERE_LONG = 15_000;

/**
 * Returns the changes of the person's relations in the open project, made on first use with those an earlier page left.
 *
 * @returns the store
 */
export function useTieWrites(): TieWrites {
  return useTieWritesOf(useEditorContext().project.id);
}

/**
 * Returns the changes of the person's relations in a project, made on first use with those an earlier page left.
 *
 * @param project - the project id
 * @returns the store
 */
function useTieWritesOf(project: string): TieWrites {
  return tieWritesOf(usePerson(), project);
}

/**
 * Follows the changes on their way.
 *
 * @param store - the store
 * @returns the changes, a new list whenever one changes
 */
export function useTieWriteList(store: TieWrites): readonly TieWrite[] {
  const subscribe = useCallback((listener: () => void) => store.subscribe(listener), [store]);
  return useSyncExternalStore(subscribe, () => store.list());
}

/** The properties of {@link TieWriters}. */
interface TieWritersProps {
  /** Where the person learns of a change that could not be made: in a notice in place, or in a passing message. */
  readonly tell: "notice" | "toast";
  /** Extra classes of the notice, such as its margins. */
  readonly className?: string;
}

/**
 * Writes the changes of relations into the characters that store them, and tells the person of each that could not
 * be made. Belongs into every view of the module that stays open while the person works, above what they switch between.
 *
 * @param props - how the person is told
 * @returns the writers, and the notice while a change is stuck
 */
export function TieWriters({ tell, className }: TieWritersProps): ReactElement {
  const store = useTieWrites();
  const project = useEditorContext().project.id;
  const list = useTieWriteList(store);
  const subscribe = useCallback((listener: () => void) => store.subscribe(listener), [store]);
  const openings = useSyncExternalStore(subscribe, () => store.openings());
  const stuck = list.filter((write) => write.status === "stuck");
  // A change on its way is the person's typing the server does not have: the open document does not read as saved.
  // Nor may the page close unasked over one the browser's storage did not take.
  useDraft("relations:others", list.length > stuck.length || store.atRisk() ? { flush: () => false } : null);
  useOtherTabs(store);
  useEffect(() => {
    const teller = {};
    const tellers = TELLERS.get(store) ?? new Set();
    TELLERS.set(store, tellers.add(teller));
    return () => {
      tellers.delete(teller);
    };
  }, [store]);
  return (
    <>
      {openings.map((opening) => (
        <HolderWriter key={`${opening.holder}#${String(opening.attempt)}`} store={store} holder={opening.holder} project={project} />
      ))}
      {tell === "toast" ? <StuckToasts stuck={stuck} /> : <StuckNotice store={store} stuck={stuck} className={className ?? ""} />}
    </>
  );
}

/** The properties of {@link AppTieWriters}. */
interface AppTieWritersProps {
  /** The id of the project whose changes are written. */
  readonly project: string;
}

/**
 * Writes the changes of relations into the characters that store them wherever the person is in the app, beside any
 * {@link TieWriters} of an open view. A document is open only while a change can go on by itself. The person hears
 * once of a change that could not be made while no view of the module tells them; one that was stuck before the page
 * opened waits in the views. They also hear of a change that is in this page alone.
 *
 * @param props - the project
 * @returns the writers, which show nothing
 */
export function AppTieWriters({ project }: AppTieWritersProps): ReactElement {
  const store = useTieWritesOf(project);
  const list = useTieWriteList(store);
  const subscribe = useCallback((listener: () => void) => store.subscribe(listener), [store]);
  const openings = useSyncExternalStore(subscribe, () => store.dueOpenings());
  const t = sectionMessages.useT();
  const toast = useToast();
  // Outside a view nothing else keeps the page from closing over such a change.
  useUnkeptToast(useSyncExternalStore(subscribe, () => store.atRisk()), t("ties.unkept"));
  const [told] = useState(() => new Set(list.filter((write) => write.status === "stuck").map((write) => write.id)));
  useOtherTabs(store);
  useEffect(() => {
    const viewed = (TELLERS.get(store)?.size ?? 0) > 0;
    for (const write of list) {
      if (write.status !== "stuck" || told.has(write.id)) continue;
      // These go in without the person; only a reason that needs them afterwards is told as well.
      const later = write.reason === "unreachable" || write.reason === "otherTab";
      const name = later ? `${write.id} later` : write.id;
      if (told.has(name)) continue;
      told.add(name);
      if (viewed) continue;
      toast(later ? { kind: "info", message: t("ties.later", { what: write.label }) } : { kind: "error", message: t("ties.toast", { what: write.label }) });
    }
  }, [store, list, told, toast, t]);
  // Nobody is there to press "Try again" for a connection that was lost for a moment.
  const unread = list
    .filter((write) => write.status === "stuck" && write.reason === "unreachable")
    .map((write) => write.id)
    .join(" ");
  useEffect(() => {
    if (unread === "") return undefined;
    const again = (): void => {
      for (const id of unread.split(" ")) store.retry(id);
    };
    const timer = setInterval(() => {
      if ((TELLERS.get(store)?.size ?? 0) === 0) again();
    }, READ_AGAIN);
    globalThis.addEventListener("online", again);
    return () => {
      clearInterval(timer);
      globalThis.removeEventListener("online", again);
    };
  }, [store, unread]);
  return (
    <>
      {openings.map((opening) => (
        <HolderWriter key={`${opening.holder}#${String(opening.attempt)}`} store={store} holder={opening.holder} project={project} />
      ))}
    </>
  );
}

/**
 * Keeps a store up to date with what the other tabs do to the changes.
 *
 * @param store - the store
 */
function useOtherTabs(store: TieWrites): void {
  useEffect(() => {
    const sync = (): void => store.sync();
    sync();
    // Another tab stored, changed or discarded one; a page that comes back from the browser's history missed that.
    globalThis.addEventListener("storage", sync);
    globalThis.addEventListener("pageshow", sync);
    return () => {
      globalThis.removeEventListener("storage", sync);
      globalThis.removeEventListener("pageshow", sync);
    };
  }, [store]);
}

/** The properties of {@link HolderWriter}. */
interface HolderWriterProps {
  /** The store. */
  readonly store: TieWrites;
  /** The character that stores the relations. */
  readonly holder: string;
  /** The id of the project the character is in. */
  readonly project: string;
}

/**
 * Keeps another character's document open while changes wait for it.
 *
 * @param props - the store, the character and its project
 * @returns nothing visible
 */
function HolderWriter({ store, holder, project }: HolderWriterProps): null {
  const opened = useModuleDocument(CHARACTER_DOCUMENT, holder, project);
  const [writer] = useState<object>(() => ({}));
  const port = useMemo((): HolderPort => (opened.status === "ready" ? portOf(opened.document) : { status: opened.status }), [opened]);
  useEffect(() => {
    store.report(holder, writer, port);
  }, [store, holder, writer, port]);
  // The tab that has the document open makes the changes; the person hears of those it leaves.
  const elsewhere = port.status === "elsewhere";
  const left = useTieWriteList(store)
    .filter((write) => write.holder === holder && write.status === "waiting")
    .map((write) => write.id)
    .join(" ");
  useEffect(() => {
    if (!elsewhere || left === "") return undefined;
    const timer = setTimeout(() => store.report(holder, writer, { status: "elsewhere", long: true }), ELSEWHERE_LONG);
    return () => clearTimeout(timer);
  }, [store, holder, writer, elsewhere, left]);
  useEffect(() => () => store.leave(holder, writer), [store, holder, writer]);
  return null;
}

/**
 * Describes an open document to the store.
 *
 * @param handle - the document
 * @returns the port
 */
function portOf(handle: DocumentHandle<CharacterJson>): HolderPort {
  const state = handle.saveState;
  if (state.status === "readOnly" && state.reason === "otherTab") return { status: "elsewhere" };
  return {
    status: "ready",
    content: handle.content,
    canEdit: handle.canEdit,
    saving: state.status === "saved" ? "saved" : state.status === "review" || (state.status === "failed" && !state.retryable) ? "refused" : "due",
    conflict: (relation, field) => conflictOf(handle.conflicts, relation, field),
    change: (update, label) => handle.change(update, { label }),
    save: () => void handle.flush(),
  };
}

/**
 * Finds the conflict that holds a change of a relation.
 *
 * @param conflicts - the document's open conflicts
 * @param relation - the relation
 * @param field - the place
 * @returns the conflict at the place or at the relation around it, or `null`
 */
function conflictOf(conflicts: readonly DocumentConflict[], relation: string, field: TieField): TieConflict | null {
  const around = ["values", "relations", { id: relation, key: "id" }] as const;
  const found = conflictsAt(conflicts, field === "remove" ? around : [...around, field]).find((conflict) => conflict.path.length >= around.length);
  if (found === undefined) return null;
  const text = (side: unknown): string => {
    if (field === "remove") {
      const whole = typeof side === "object" && side !== null ? (side as Partial<Readonly<Record<"kind" | "note", unknown>>>) : null;
      return whole === null ? "" : seenWhole(typeof whole.kind === "string" ? whole.kind : "", typeof whole.note === "string" ? whole.note : "");
    }
    const value = found.path.length === around.length && typeof side === "object" && side !== null ? (side as Readonly<Record<string, unknown>>)[field] : side;
    return typeof value === "string" ? value : "";
  };
  return { mine: text(found.mine), theirs: text(found.theirs), drop: () => found.takeTheirs() };
}

/** The properties of {@link StuckToasts}. */
interface StuckToastsProps {
  /** The changes that could not be made. */
  readonly stuck: readonly TieWrite[];
}

/**
 * Says once of each change that it could not be made and where it waits.
 *
 * @param props - the changes
 * @returns nothing visible
 */
function StuckToasts({ stuck }: StuckToastsProps): null {
  const t = sectionMessages.useT();
  const toast = useToast();
  const told = useRef(new Set<string>());
  useEffect(() => {
    // A change that was made again and is stuck once more is told again.
    for (const id of told.current) if (!stuck.some((write) => write.id === id)) told.current.delete(id);
    for (const write of stuck) {
      if (told.current.has(write.id)) continue;
      told.current.add(write.id);
      toast({ kind: "error", message: t("ties.toast", { what: write.label }) });
    }
  }, [stuck, toast, t]);
  return null;
}

/** The properties of {@link StuckNotice}. */
interface StuckNoticeProps extends StuckToastsProps {
  /** The store. */
  readonly store: TieWrites;
  /** Extra classes. */
  readonly className: string;
}

/**
 * Lists the changes that could not be made with the reason and the typed text, each with "Try again" and "Discard"; a note
 * about a relation that was removed can bring the relation back.
 *
 * @param props - the store and the changes
 * @returns the notice; while there is nothing to tell, the empty place assistive technology listens to
 */
function StuckNotice({ store, stuck, className }: StuckNoticeProps): ReactElement {
  const t = sectionMessages.useT();
  const title = useId();
  const reasonOf = (write: TieWrite): string => {
    if (write.reason === "changed") return write.theirs === null || write.theirs === "" || write.field !== "note" ? t("ties.changed") : t("ties.changedTo", { text: write.theirs });
    return t(`ties.${write.reason ?? "unreachable"}`);
  };
  return (
    <div role="status" className="contents">
      {stuck.length === 0 ? null : (
        <section aria-labelledby={title} className={`flex flex-col gap-2 rounded-xl border border-border px-4 py-3 ${className}`}>
          <h2 id={title} className="text-ui flex items-center gap-2 font-medium text-foreground">
            <Info aria-hidden className="size-4" />
            {t("ties.title")}
          </h2>
          <ul className="flex flex-col gap-2">
            {stuck.map((write) => (
              <li key={write.id} className="flex flex-wrap items-center gap-x-3 gap-y-1">
                <div className="flex min-w-0 flex-1 flex-col">
                  <span className="text-ui text-foreground">{write.label}</span>
                  {write.field !== "note" || write.value === "" ? null : (
                    <p className="text-ui break-words whitespace-pre-wrap text-foreground">{write.value}</p>
                  )}
                  <span className="text-caption text-text-secondary">{reasonOf(write)}</span>
                </div>
                {write.reason === "gone" && !(write.field === "note" && write.value !== "" && write.whole !== undefined) ? null : (
                  <Button variant="ghost" size="sm" onClick={() => store.retry(write.id)}>
                    {t(write.reason === "gone" ? "ties.keep" : write.reason === "changed" ? "ties.storeMine" : "ties.retry")}
                  </Button>
                )}
                <Button variant="destructive-inline" size="sm" onClick={() => store.discard(write.id)}>
                  {t("ties.discard")}
                </Button>
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  );
}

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
 * A moment the person just deleted: what goes with it, and the way back.
 *
 * @packageDocumentation
 */

import { openDocument, useLanguage, useReferenceUses } from "@parison/module-sdk";
import { Button, StateIcon } from "@parison/ui";
import { useEffect, useRef } from "react";
import type { ReactElement, ReactNode } from "react";

import { pointsMessages } from "./messages.ts";
import type { Moments, Removal } from "./useMoments.ts";
import type { Names } from "./useNames.ts";

/** The kind under which the server knows what points at a moment. */
const POINT_KIND = "core.story/point";

/** The properties of {@link RemovalRow}. */
export interface RemovalRowProps {
  /** The deletion. */
  readonly removal: Removal;
  /** The names of what the moment refers to. */
  readonly names: Names;
  /** The list. */
  readonly moments: Pick<Moments, "beginRemoval" | "holdRemoval" | "keep">;
  /** Puts the keyboard back on the moment. */
  readonly onKept: (id: string) => void;
}

/**
 * Asks what uses the moment, and deletes it only if nothing does. The message stands where the moment stood.
 *
 * @param props - the properties
 * @returns the message
 */
export function RemovalRow({ removal, names, moments, onKept }: RemovalRowProps): ReactElement {
  const t = pointsMessages.useT();
  const language = useLanguage();
  const { id, content } = removal.moment;
  const { beginRemoval, holdRemoval, keep } = moments;
  const uses = useReferenceUses(POINT_KIND, id);
  const free = uses.status === "unknown-kind" || (uses.status === "ready" && !uses.inUse);
  const counting = removal.phase === "counting";
  const back = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (free && !counting) beginRemoval(id);
  }, [free, counting, beginRemoval, id]);
  const said = uses.status !== "loading";
  useEffect(() => {
    // The menu the person chose "Delete" in is gone with its row; the keyboard goes on at the way back.
    if (!said) return undefined;
    const frame = requestAnimationFrame(() => {
      if (document.activeElement === null || document.activeElement === document.body) back.current?.focus();
    });
    return () => cancelAnimationFrame(frame);
  }, [said]);

  const title = content.title.trim() === "" ? t("list.unnamed") : content.title;
  /**
   * Lists names in the person's language.
   *
   * @param entries - the names
   * @returns the list
   */
  const listed = (entries: readonly string[]): string => new Intl.ListFormat(language, { type: "conjunction" }).format(entries);
  const threads = content.threads.map((thread) => names.thread(thread.id)).filter((thread) => thread !== null).map((thread) => (thread.name.trim() === "" ? t("list.threadUnnamed") : t("remove.quoted", { name: thread.name })));
  let told: ReactNode;
  if (uses.status === "loading") told = t("remove.checking", { title });
  else if (uses.status === "failed") told = t("remove.unchecked", { title });
  else if (!free) {
    const documents = uses.documents;
    told = documents.length === 0 ? t("remove.usedHidden", { title }) : (
      <>
        {t("remove.used", { title, count: documents.length, names: listed(documents.map((document) => document.name)) })}
        <span className="mt-1 flex flex-wrap gap-x-3">
          {documents.map((document) => <Button key={document.id} variant="link" size="sm" onClick={() => openDocument(document.id)}>{document.name}</Button>)}
        </span>
      </>
    );
  } else {
    told = [
      t("remove.done", { title }),
      threads.length === 0 ? "" : t("remove.threads", { count: threads.length, names: listed(threads) }),
      content.people.length === 0 ? "" : t("remove.people", { count: content.people.length }),
      content.notes.length === 0 ? "" : t("remove.notes", { count: content.notes.length }),
      uses.status === "ready" && uses.inTrash ? t("remove.usedTrash", { title }) : "",
    ].filter((sentence) => sentence !== "").join(" ");
  }
  return (
    <div
      className="flex items-start gap-2 rounded-control border border-border bg-muted px-3 py-2"
      onPointerEnter={counting ? () => holdRemoval(id, true) : undefined}
      onPointerLeave={counting ? () => holdRemoval(id, false) : undefined}
    >
      {said && !free ? <StateIcon state="problem" className="mt-0.5 shrink-0" /> : null}
      <div role="status" className="text-ui min-w-0 self-center flex-1 wrap-anywhere text-foreground">{told}</div>
      {said ? (
        <Button ref={back} variant="secondary" size="sm" className="shrink-0" onClick={() => { keep(id); onKept(id); }}>
          {t(free ? "remove.undo" : "remove.close")}
        </Button>
      ) : null}
    </div>
  );
}

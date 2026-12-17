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
 * Connects an embedding view with the fields of its texts, and asks about lines someone else deleted while the person
 * was writing in them.
 *
 * @packageDocumentation
 */

import { useCurrentUser, useDocumentHistory, useDraft, useHostClock, useModuleDocuments, useProjectWork } from "@parison/module-sdk";
import { Button, Textarea } from "@parison/ui";
import { Split } from "lucide-react";
import { useEffect, useId, useLayoutEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import type { OwnedTextsProps } from "../api.ts";
import { TABLE } from "../editor/document.ts";
import { messages } from "../messages.ts";
import type { TranslationTable } from "../table.ts";
import { useComposition, useOwnedSession, useTypedText } from "./hooks.ts";
import { missingPlace, putBack } from "./lines.ts";
import { Actions, CopyButton, Note } from "./OwnedField.tsx";
import type { LostLine, OwnedTextsSession } from "./session.ts";

/** How often the texts of other people are looked for while the page is visible, in milliseconds. */
const LOOK_MS = 10_000;

/** How long the history may take to say who deleted a line before the question is asked without a name, in milliseconds. */
const UNNAMED_MS = 1_500;

/**
 * Renders the questions, nothing while there is none.
 *
 * @param props - the document and the write function
 * @returns the questions
 */
export function OwnedTexts({ texts, onTexts }: OwnedTextsProps): ReactElement {
  const t = messages.useT();
  const session = useOwnedSession();
  const lost = useSyncExternalStore(session.subscribe, session.lostLines);
  const place = useRef<HTMLDivElement>(null);
  const outbox = session.outbox;
  useSyncExternalStore(
    useMemo(() => (listener: () => void) => outbox.subscribe(null, listener), [outbox]),
    () => outbox.version(),
  );

  const tables = useModuleDocuments(TABLE);
  useLayoutEffect(() => {
    session.update(texts);
  }, [session, texts]);

  useEffect(() => {
    outbox.wake();
    outbox.connect((written) => session.write(written));
    const sleep = (): void => {
      // What is being composed counts as typed before the page goes, or closing it loses the characters.
      session.endCompositions();
      outbox.sleep();
    };
    const wake = (): void => outbox.wake();
    const online = (): void => outbox.flush();
    // The tries at growing pauses end after a while; who comes back to the page brings them back once.
    const back = (): void => {
      if (globalThis.document.visibilityState === "visible") {
        outbox.retry();
      }
    };
    globalThis.addEventListener("pagehide", sleep);
    globalThis.addEventListener("pageshow", wake);
    globalThis.addEventListener("online", online);
    globalThis.addEventListener("focus", back);
    globalThis.document.addEventListener("visibilitychange", back);
    return () => {
      globalThis.removeEventListener("pagehide", sleep);
      globalThis.removeEventListener("pageshow", wake);
      globalThis.removeEventListener("online", online);
      globalThis.removeEventListener("focus", back);
      globalThis.document.removeEventListener("visibilitychange", back);
      outbox.flush();
    };
  }, [outbox, session]);

  const { refresh } = useProjectWork();
  const clock = useHostClock();
  useEffect(() => {
    session.follow(refresh);
    let stop = (): void => undefined;
    const again = (): void => {
      stop = clock.schedule(() => {
        if (globalThis.document.visibilityState === "visible") {
          session.look();
        }
        again();
      }, LOOK_MS);
    };
    again();
    return () => stop();
  }, [session, refresh, clock]);

  // A table that could not be read is no table without texts, so nothing is taken over until all of them are there.
  const { documents, retry } = tables;
  const failed = tables.failed.length > 0;
  const usable = tables.status === "ready" && !failed;
  useLayoutEffect(() => {
    if (usable) {
      const ids = new Map(documents.map((table) => [table.content as TranslationTable, table.id]));
      session.setTables([...ids.keys()].filter((table) => Array.isArray(table.entries)), ids);
    }
  }, [session, usable, documents]);

  useEffect(() => {
    onTexts?.(session.texts);
    return () => onTexts?.(null);
  }, [session, onTexts]);

  const waits = outbox.waiting().length > 0 || outbox.composed().length > 0;
  useDraft(
    "core.translation:owned-texts",
    waits
      ? {
          flush: () => {
            // A text on its way saves the page first; the characters being composed elsewhere stay the person's.
            if (!outbox.handing()) {
              session.endCompositions();
            }
            outbox.flush();
            return outbox.waiting().length === 0;
          },
        }
      : null,
  );

  return (
    <div ref={place} tabIndex={-1} aria-live="polite" className="sticky top-0 z-10 flex flex-col gap-2 outline-none">
      {failed && !outbox.ready() ? (
        <Notice action={t("field.retry")} onAction={retry}>
          {t("field.loadFailed")}
        </Notice>
      ) : null}
      {outbox.reloadable() > 0 ? (
        <Notice action={t("field.reload")} onAction={() => globalThis.location.reload()}>
          {t("field.unread")}
        </Notice>
      ) : null}
      {outbox.unread() > outbox.reloadable() ? <Notice>{t("field.damaged")}</Notice> : null}
      {lost.map((line) => (
        <DeletedLine key={line.slot} line={line} session={session} onGone={() => place.current?.focus()} />
      ))}
    </div>
  );
}

/**
 * Says what is wrong with the texts as a whole, with the one thing the person can do about it.
 *
 * @param props - the sentence, and the button's word and what it does when there is one thing to do
 * @returns the notice
 */
function Notice({ children, action, onAction }: { readonly children: string; readonly action?: string; readonly onAction?: () => void }): ReactElement {
  return (
    <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-border bg-background px-3 py-2 text-ui">
      <p role="alert" className="min-w-0 text-pretty">
        {children}
      </p>
      {action === undefined ? null : (
        <Button variant="secondary" size="sm" onClick={onAction}>
          {action}
        </Button>
      )}
    </div>
  );
}

/**
 * Tells whether something has been true without a break for a while.
 *
 * @param holds - whether it is true now
 * @param ms - how long it has to last, in milliseconds
 * @returns `true` once it lasted that long, until it ends
 */
function useLasting(holds: boolean, ms: number): boolean {
  const clock = useHostClock();
  const [lasted, setLasted] = useState(false);
  useEffect(() => {
    if (!holds) {
      return undefined;
    }
    const stop = clock.schedule(() => setLasted(true), ms);
    return () => {
      stop();
      setLasted(false);
    };
  }, [clock, holds, ms]);
  return holds && lasted;
}

/**
 * Asks what becomes of a line someone deleted while the person was writing in it. The person goes on writing here.
 *
 * @param props - the line, the shared state, and what is called when the question is answered without the line
 * @returns the question, nothing when the person deleted the line themselves and no other text waits for their choice
 */
function DeletedLine({ line, session, onGone }: { readonly line: LostLine; readonly session: OwnedTextsSession; readonly onGone: () => void }): ReactElement | null {
  const t = messages.useT();
  const id = useId();
  const field = useRef<HTMLTextAreaElement>(null);
  const typed = useTypedText(session, line.slot);
  const { username } = useCurrentUser();
  const document = session.source?.document;
  const missing = missingPlace(document?.content, line.place) ?? line.place;
  const composition = useComposition(session, line.slot, (text) =>
    session.outbox.type(line.slot, text, () => ({ place: line.place, label: line.label, memory: line.memory })),
  );
  const history = useDocumentHistory(missing, { pageSize: 1 });
  const removal = history.revisions.find((revision) => revision.after.state === "absent");
  // The history leaves out a line that one person added and deleted within minutes, so it may never name anybody.
  const unexplained = line.unsure && removal === undefined && history.status !== "loading" && document?.dirty !== true;
  const unnamed = useLasting(unexplained, UNNAMED_MS);
  const own = removal === undefined ? unnamed && line.began : removal.user?.username === username && removal.user.agent === undefined;
  // With unsaved changes of their own the person may have deleted the line themselves; the history knows once it is saved.
  // Who deleted the line themselves while both texts wait for their choice still has to choose, or the text waits forever.
  const asked = typed.other !== null;
  const open = !line.unsure || (own ? asked : removal !== undefined || unnamed);
  const memory = line.memory;
  const canBring = memory !== null && document !== undefined && putBack(document.content, line.place, memory) !== null;

  const { slot, unsure } = line;
  useEffect(() => {
    if (unsure && own && !asked) {
      // Who deletes a line asks nobody about it, and keeps its text all the same: undo brings the line back with what
      // could not be saved in it, and a text on its way still goes to the table.
      session.answer(slot, false);
    }
  }, [session, slot, unsure, own, asked]);

  useLayoutEffect(() => {
    // The cursor is nowhere when its field went away with the line; anywhere else it stays.
    if (open && line.typing && field.current !== null && globalThis.document.activeElement === globalThis.document.body) {
      const end = field.current.value.length;
      field.current.focus();
      field.current.setSelectionRange(line.caret ?? end, line.caret ?? end);
    }
    // Only when the question appears: later the keyboard is the person's.
  }, [open, line]);

  if (!open) {
    return null;
  }
  const bringBack = (): void => {
    if (memory === null || document === undefined) {
      return;
    }
    session.focusNext(slot, field.current?.selectionStart ?? null);
    document.change((current) => putBack(current, line.place, memory) ?? current, { label: t("field.bringBackStep") });
    session.outbox.flush(slot);
  };
  const person = own ? undefined : removal?.user?.displayName;
  return (
    <section aria-labelledby={`${id}-title`} className="rounded-[10px] bg-background">
      <div className="flex flex-col gap-2 rounded-[10px] border border-state-outdated-text/40 bg-state-outdated-text/5 px-3 py-2 text-ui">
        <div className="flex flex-col gap-1">
          <p id={`${id}-title`} className="flex items-start gap-2 text-pretty">
            <Split aria-hidden className="mt-0.5 size-3.5 shrink-0 text-state-outdated-text" />
            <span className="min-w-0">{own ? t("field.deletedYourself") : person === undefined ? t("field.deletedBySomeone") : t("field.deletedBy", { person })}</span>
          </p>
          <p id={`${id}-hint`} className="text-caption text-pretty text-text-secondary">
            {t(document?.canEdit !== true ? "field.deletedLocked" : canBring ? "field.deletedHint" : "field.deletedNoPlace")}
          </p>
        </div>
        <Textarea
          ref={field}
          rows={1}
          className="min-h-9 w-full bg-background"
          aria-label={line.label}
          aria-describedby={`${id}-hint`}
          value={composition.draft ?? typed.text}
          readOnly={document?.canEdit !== true}
          onBlur={composition.end}
          onCompositionStart={(event) => composition.start(event.currentTarget.value)}
          onCompositionEnd={(event) => {
            composition.change(event.currentTarget.value);
            composition.end();
          }}
          onChange={(event) => {
            if (!composition.change(event.target.value)) {
              session.outbox.type(slot, event.target.value, () => ({ place: line.place, label: line.label, memory }));
            }
          }}
        />
        <Note typed={typed} kept={session.outbox.kept(slot)} />
        <Actions>
          <CopyButton field={field} text={typed.text} className="me-auto" />
          <Button
            variant="tertiary"
            size="sm"
            onClick={() => {
              session.answer(slot, true);
              onGone();
            }}
          >
            {t("field.letGo")}
          </Button>
          <Button variant="secondary" size="sm" disabled={document?.canEdit !== true || !canBring} onClick={bringBack}>
            {t("field.bringBack")}
          </Button>
        </Actions>
      </div>
    </section>
  );
}

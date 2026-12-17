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
 * The field a person types the text of a line in, inside the view of the module the line belongs to.
 *
 * @packageDocumentation
 */

import { useDraft, useHostClock, useLanguage } from "@parison/module-sdk";
import { Button, cn, Label, StateIcon, Textarea } from "@parison/ui";
import { Check, CloudOff, CloudUpload, Split } from "lucide-react";
import { useEffect, useId, useLayoutEffect, useRef, useState, useSyncExternalStore } from "react";
import type { KeyboardEvent, ReactElement, ReactNode, RefObject } from "react";

import type { OwnedFieldProps } from "../api.ts";
import { displayLanguage } from "../editor/document.ts";
import { messages } from "../messages.ts";
import { useComposition, useOwnedSession, useTypedText } from "./hooks.ts";
import { PAUSE_MS } from "./outbox.ts";
import type { TypedText } from "./outbox.ts";
import { languageGaps } from "./rows.ts";
import type { OwnedRow } from "./rows.ts";

/** The most languages named one by one; more are counted. */
const NAMED_LANGUAGES = 3;

/**
 * Renders the field.
 *
 * @param props - the slot, the line's place and the field's name
 * @returns the field
 */
export function OwnedField({ slot, place, label, placeholder, hideLabel = false }: OwnedFieldProps): ReactElement {
  const t = messages.useT();
  const id = useId();
  const session = useOwnedSession();
  const typed = useTypedText(session, slot);
  const canEdit = useSyncExternalStore(session.subscribe, session.canEdit);
  const ready = useSyncExternalStore(session.subscribe, () => session.outbox.ready());
  const field = useRef<HTMLTextAreaElement>(null);
  // The text before the typing that is not recorded for undo yet, or null.
  const burst = useRef<string | null>(null);
  const [focused, setFocused] = useState(false);
  const [wrote, setWrote] = useState(false);
  const clock = useHostClock();
  // What was typed before the texts were loaded waits in the session; the page asks before it closes meanwhile.
  const early = useSyncExternalStore(session.subscribe, () => session.earlyText(slot));
  const waitsEarly = useSyncExternalStore(session.subscribe, session.waitsEarly);
  useDraft(`core.translation:early:${id}`, waitsEarly ? { flush: () => !session.waitsEarly() } : null);

  const write = (text: string): void => {
    if (text !== (early ?? typed.text)) {
      burst.current ??= typed.text;
      setWrote(true);
      session.type(slot, text, { place, label }, field.current?.selectionStart ?? null);
    }
  };
  // Before the effect that ends the typing, so that a field that goes away still takes what is being composed in it.
  const composition = useComposition(session, slot, write);

  const finish = (): void => {
    const before = burst.current;
    burst.current = null;
    if (before !== null) {
      session.record(slot, place, before, t("field.undo", { label }));
    }
    session.outbox.flush(slot);
  };
  const latestFinish = useRef(finish);
  useLayoutEffect(() => {
    latestFinish.current = finish;
  });
  // A pause ends a piece of typing: it becomes one step of the undo order.
  useEffect(() => (burst.current === null ? undefined : clock.schedule(() => latestFinish.current(), PAUSE_MS)), [clock, typed.text]);

  useLayoutEffect(() => {
    const asked = field.current === null ? null : session.takeFocus(slot);
    if (asked !== null && field.current !== null) {
      const caret = asked.caret ?? field.current.value.length;
      field.current.focus();
      field.current.setSelectionRange(caret, caret);
    }
    // React sends no blur for a field that goes away with the cursor in it.
    return () => {
      latestFinish.current();
      session.leave(slot, true);
    };
  }, [session, slot]);

  const onKeyDown = (event: KeyboardEvent<HTMLTextAreaElement>): void => {
    const key = event.key.toLowerCase();
    if (event.nativeEvent.isComposing || event.altKey || !(event.ctrlKey || event.metaKey) || (key !== "z" && key !== "y")) {
      return;
    }
    // One order for the typing and the document's changes; the browser's own undo knows only this field.
    event.preventDefault();
    event.stopPropagation();
    finish();
    if (key === "y" || event.shiftKey) {
      session.source?.document.history.redo();
    } else {
      session.source?.document.history.undo();
    }
  };

  return (
    <div className="flex min-w-0 flex-col gap-1">
      <div className="flex min-h-5 min-w-0 items-baseline justify-between gap-3">
        <Label htmlFor={id} className={cn("max-w-1/2 shrink-0 truncate text-caption text-text-secondary", hideLabel && "sr-only")}>
          {label}
        </Label>
        <span id={`${id}-state`} aria-live="polite" className="ms-auto flex min-w-0 items-center gap-2.5 text-caption text-text-secondary">
          {ready ? <StateWord typed={typed} wrote={wrote} row={focused ? session.rows.get(slot) : undefined} /> : t("field.loading")}
        </span>
      </div>
      <Textarea
        ref={field}
        id={id}
        rows={1}
        className="min-h-9 w-full"
        value={composition.draft ?? early ?? typed.text}
        placeholder={placeholder}
        readOnly={!canEdit}
        aria-busy={ready ? undefined : true}
        aria-invalid={typed.refusal !== null ? true : undefined}
        aria-describedby={`${id}-state ${id}-note`}
        onFocus={(event) => {
          setFocused(true);
          session.enter(slot, place, label, event.target.selectionStart);
        }}
        onBlur={() => {
          setFocused(false);
          composition.end();
          finish();
          session.leave(slot, false);
        }}
        onSelect={(event) => session.enter(slot, place, label, event.currentTarget.selectionStart)}
        onKeyDown={onKeyDown}
        onCompositionStart={(event) => composition.start(event.currentTarget.value)}
        onCompositionEnd={(event) => {
          composition.change(event.currentTarget.value);
          composition.end();
        }}
        onChange={(event) => {
          if (!composition.change(event.target.value)) {
            write(event.target.value);
          }
        }}
      />
      <div id={`${id}-note`} aria-live="polite">
        <Note typed={typed} kept={session.outbox.kept(slot)} />
      </div>
      {typed.stage === "asked" ? (
        <Actions>
          <Button variant="tertiary" size="sm" onClick={() => { session.outbox.decide(slot, "theirs"); field.current?.focus(); }}>
            {t("field.takeTheirs")}
          </Button>
          <Button variant="secondary" size="sm" disabled={!canEdit} onClick={() => { session.outbox.decide(slot, "mine"); field.current?.focus(); }}>
            {t("field.keepMine")}
          </Button>
        </Actions>
      ) : typed.stage === "failed" || (typed.stage === "waiting" && !session.outbox.kept(slot)) ? (
        <Actions>
          {session.outbox.kept(slot) ? null : <CopyButton field={field} text={typed.text} className="me-auto" />}
          {typed.stage === "failed" ? (
            <Button variant="secondary" size="sm" onClick={() => session.outbox.flush(slot)}>
              {t("field.retry")}
            </Button>
          ) : null}
        </Actions>
      ) : null}
    </div>
  );
}

/**
 * Lays out the answers under the field.
 *
 * @param props - the buttons
 * @returns the row
 */
export function Actions({ children }: { readonly children: ReactNode }): ReactElement {
  return <div className="flex flex-wrap justify-end gap-1.5">{children}</div>;
}

/**
 * Copies the text of a field to the clipboard, for a person whose text the browser cannot keep.
 *
 * @param props - the field, its text (a change of it takes the "Copied" back), and the classes of the button
 * @returns the button
 */
export function CopyButton({ field, text, className }: { readonly field: RefObject<HTMLTextAreaElement | null>; readonly text: string; readonly className?: string }): ReactElement {
  const t = messages.useT();
  // The text that was copied: once the field changes, the button offers to copy again.
  const [copiedText, setCopiedText] = useState<string | null>(null);
  const copied = copiedText === text;
  const copy = (): void => {
    const area = field.current;
    if (area === null) {
      return;
    }
    const done = (): void => setCopiedText(area.value);
    const byHand = (): void => {
      // A server without https has no clipboard for pages; the browser's own copy of the marked text still works.
      area.select();
      if (globalThis.document.execCommand("copy")) done();
    };
    const clipboard = globalThis.navigator.clipboard as Clipboard | undefined;
    if (clipboard === undefined) byHand();
    else clipboard.writeText(area.value).then(done, byHand);
  };
  return (
    <Button variant="tertiary" size="sm" className={className} onClick={copy}>
      {t(copied ? "field.copied" : "field.copy")}
    </Button>
  );
}

/**
 * Says in a word where the text stands, and while the person is in the field which languages miss it.
 *
 * @param props - the text, whether the person wrote in this field, and the row while the cursor is in it
 * @returns the words, nothing when there is nothing to say
 */
function StateWord({ typed, wrote, row }: { readonly typed: TypedText; readonly wrote: boolean; readonly row: OwnedRow | undefined }): ReactElement | null {
  const t = messages.useT();
  const language = useLanguage();
  if (typed.stage === "asked") {
    return <Word icon={<Split aria-hidden className="size-3.5 shrink-0 text-state-outdated-text" />}>{t("field.two")}</Word>;
  }
  if (typed.stage === "failed") {
    return typed.refusal === null ? (
      <Word icon={<CloudOff aria-hidden className="size-3.5 shrink-0 text-state-offline-text" />}>{t("field.offline")}</Word>
    ) : (
      <Word icon={<StateIcon state="problem" />}>{t("field.notSaved")}</Word>
    );
  }
  if (typed.stage === "waiting") {
    return <Word icon={<CloudUpload aria-hidden className="size-3.5 shrink-0 text-state-unsaved-text" />}>{t("field.saving")}</Word>;
  }
  const gaps = row === undefined ? { missing: [], outdated: [] } : languageGaps(row);
  const named = (tags: readonly string[], key: "missing" | "outdated"): string =>
    tags.length > NAMED_LANGUAGES
      ? t(`field.${key}Many`, { count: tags.length })
      : t(`field.${key}`, { languages: tags.map((tag) => displayLanguage(tag, language)).join(", ") });
  return (
    <>
      {wrote ? <Word icon={<Check aria-hidden className="size-3.5 shrink-0 text-state-done-text" />}>{t("field.saved")}</Word> : null}
      {gaps.missing.length === 0 ? null : <Word icon={<StateIcon state="missing" />}>{named(gaps.missing, "missing")}</Word>}
      {gaps.outdated.length === 0 ? null : <Word icon={<StateIcon state="outdated" />}>{named(gaps.outdated, "outdated")}</Word>}
    </>
  );
}

/**
 * One word with its icon.
 *
 * @param props - the icon and the word
 * @returns the word
 */
function Word({ icon, children }: { readonly icon: ReactElement; readonly children: string }): ReactElement {
  return (
    <span className="inline-flex min-w-0 items-center gap-1.5">
      {icon}
      <span className="truncate" title={children}>
        {children}
      </span>
    </span>
  );
}

/**
 * Says what keeps a text from being saved, and shows the other person's text in full.
 *
 * @param props - the text, and whether the browser keeps it
 * @returns the sentences, nothing while all is well
 */
export function Note({ typed, kept }: { readonly typed: TypedText; readonly kept: boolean }): ReactElement | null {
  const t = messages.useT();
  if (typed.other !== null) {
    return (
      <div className="flex flex-col gap-1.5 py-1 text-ui">
        <p className="text-pretty">{t("field.asked")}</p>
        <p className="text-caption text-text-secondary">{t("field.theirs")}</p>
        <p className={cn("wrap-anywhere whitespace-pre-wrap", typed.other === "" && "text-text-secondary italic")}>{typed.other === "" ? t("field.theirsEmpty") : typed.other}</p>
      </div>
    );
  }
  if (typed.stage !== "failed") {
    return kept || typed.stage !== "waiting" ? null : <p className="text-caption text-pretty text-text-secondary">{t("field.offlineUnkept")}</p>;
  }
  return (
    <p className="text-caption text-pretty text-text-secondary">
      {typed.refusal === null ? t(kept ? "field.offlineHint" : "field.offlineUnkept") : `${typed.refusal === "" ? t("field.unconfirmed") : typed.refusal} ${t("field.refusedHint")}`}
    </p>
  );
}

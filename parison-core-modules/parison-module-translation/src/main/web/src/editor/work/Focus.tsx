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
 * The focus pane of the Work view: one string, answering "what does this line mean, and what do I write?" in reading
 * order, with the source and its context first, then the text being written and its one action.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement, ReactNode, RefObject } from "react";

import { useDocument, useToast, useViewState } from "@parison/module-sdk";
import type { ChangeOutcome, DocumentConflict, DocumentHandle } from "@parison/module-sdk";
import { Button, StateIcon, StateLabel, cn } from "@parison/ui";
import { Ban, ChevronLeft, ChevronRight, CornerDownLeft, Lock, MessageSquareText, Undo2, UserRound } from "lucide-react";

import { checkSource, checkTarget, codePointLength, fixText, placeholders } from "../../checks.ts";
import type { CheckFinding, CheckId } from "../../checks.ts";
import { messages } from "../../messages.ts";
import { textState } from "../../states.ts";
import type { TextState } from "../../states.ts";
import { scopeReason, useLanguageAccess } from "../access/languageAccess.ts";
import { nameInSentence } from "../people/names.ts";
import { useStructuralQuestions } from "../structural.ts";
import { InlineSuggestion } from "../suggestions/InlineSuggestion.tsx";
import type { TextSuggestion } from "../suggestions/textSuggestions.ts";
import { TableRuleError, approveText, confirmText, dismissCheck, isApproved, returnText, setText, textOf } from "../../table.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";
import { TABLE, displayLanguage } from "../document.ts";
import { conflictsOfText, holdCellText, textConflict } from "../holdText.ts";
import { HistoryButton, LastChange, TextHistoryDrawer, useStringHistory } from "../history/StringHistory.tsx";
import { SourceChange, useKeepOffer } from "../source/SourceChange.tsx";
import { isSourceScope } from "./queues.ts";
import type { ListId } from "./queues.ts";
import { READING, queueName, stateLook } from "./words.ts";

/**
 * Applies an operation of the model, keeping the content when its rule refuses it, as when someone else removed the
 * string a moment ago.
 *
 * @param table - the current content
 * @param operation - the operation
 * @returns the changed content, or `table` if the operation was refused
 */
export function attempt(table: TranslationTable, operation: (table: TranslationTable) => TranslationTable): TranslationTable {
  try {
    return operation(table);
  } catch (error) {
    if (error instanceof TableRuleError) {
      return table;
    }
    throw error;
  }
}

/**
 * Tells whether a key event belongs to an input method's composition, such as typing Japanese: its Enter picks a
 * candidate and must never confirm.
 *
 * @param event - the key event
 * @returns `true` while composing
 */
export function composing(event: KeyboardEvent<HTMLElement>): boolean {
  return event.nativeEvent.isComposing || event.keyCode === 229;
}

/**
 * The properties of {@link Focus}.
 */
export interface FocusProps {
  /** The table. */
  readonly table: TranslationTable;
  /** The string in focus. */
  readonly entry: TranslationEntry;
  /** The language being written: a target language, or the source language. */
  readonly locale: string;
  /** The list the string was reached through. */
  readonly list: ListId;
  /** The string's position in the list, from 1. */
  readonly position: number;
  /** The number of strings in the list. */
  readonly total: number;
  /**
   * Whether the person may change the table; a rule that lets them change only some languages is asked here as well,
   * and shows the text read-only with the reason.
   */
  readonly canEdit: boolean;
  /**
   * The agents' suggestions for the text, oldest first, shown under the field with Accept and Reject; needs the
   * table's suggestion actions in context.
   *
   * @defaultValue none
   */
  readonly suggestions?: readonly TextSuggestion[];
  /** The interface language. */
  readonly uiLanguage: string;
  /** The modifier key as people read it: `Ctrl`, or `⌘` on platforms that use the Command key. */
  readonly mod: string;
  /** Whether there is a string before this one in the list. */
  readonly hasPrevious: boolean;
  /** Whether there is a string after this one in the list. */
  readonly hasNext: boolean;
  /**
   * Moves to the previous or the next string of the list.
   *
   * @param step - `-1` for the previous, `1` for the next
   */
  readonly onMove: (step: -1 | 1) => void;
  /**
   * Changes the table, as one entry of the undo history.
   *
   * @param update - computes the next table
   * @param options - the label of the change, and the key that joins it to the previous one
   * @returns what became of the change, where the caller knows; a text the table refused as locked is then kept as
   *   the person's version of its cell instead of being dropped
   */
  readonly change: (update: (table: TranslationTable) => TranslationTable, options?: { readonly label?: string; readonly coalesce?: string }) => ChangeOutcome;
  /** The text field, so the view can put the caret into it. */
  readonly editorRef: RefObject<HTMLTextAreaElement | null>;
  /** Called when Escape leaves the text field, to go back to the list. */
  readonly onEscape: () => void;
  /**
   * Says something to screen reader users.
   *
   * @param text - what to say
   */
  readonly announce: (text: string) => void;
  /**
   * A text to take into the field as a starting point, such as another language's; a new `serial` takes it in once.
   * The one present when the pane appears is not taken.
   */
  readonly incoming?: { readonly text: string; readonly serial: number } | null;
  /** The context block, shown beside or below the text. */
  readonly context: ReactNode;
  /**
   * Returns the document as it is now, for the moment after this pane went away, when its own last look at the
   * document is out of date.
   *
   * @defaultValue the pane's last look at the document
   * @returns the document's handle
   */
  readonly latestDocument?: () => DocumentHandle<TranslationTable>;
}

/**
 * Returns the placeholders of a text once each, in the order they first appear.
 *
 * @param text - the text
 * @returns the placeholders
 */
function uniquePlaceholders(text: string): readonly string[] {
  return [...new Set(placeholders(text))];
}

/**
 * Puts the person's text into their held value of a conflict, at the text itself, its language or its string.
 *
 * @param conflict - the conflict
 * @param locale - the language of the text
 * @param text - the person's text
 * @returns the held value with the text
 */
function withHeldText(conflict: DocumentConflict, locale: string, text: string): unknown {
  const mine = conflict.mine as unknown;
  const record = (value: unknown): Readonly<Record<string, unknown>> =>
    typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Readonly<Record<string, unknown>>) : {};
  if (conflict.path.length >= 5) {
    return text;
  }
  if (conflict.path.length === 4) {
    return { ...record(mine), text };
  }
  const texts = record(record(mine).texts);
  return { ...record(mine), texts: { ...texts, [locale]: { ...record(texts[locale]), text } } };
}

/**
 * Reads the person's held text from a conflict of a text, at the text itself, its language or its string.
 *
 * @param conflict - the conflict
 * @param locale - the language of the text
 * @returns the person's text, `""` when they removed it, or `undefined` when the conflict holds no text for it
 */
function heldTextOf(conflict: DocumentConflict, locale: string): string | undefined {
  const mine = conflict.mine as unknown;
  const record = (value: unknown): Readonly<Record<string, unknown>> | undefined =>
    typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Readonly<Record<string, unknown>>) : undefined;
  let text: unknown;
  if (conflict.path.length >= 5) {
    text = mine;
  } else if (conflict.path.length === 4) {
    text = record(mine)?.text;
  } else {
    text = record(record(record(mine)?.texts)?.[locale])?.text;
  }
  return mine === undefined ? "" : typeof text === "string" ? text : undefined;
}

/**
 * The focus pane: position, source with speaker and note, a changed source, the text being written with its length,
 * placeholders, problems and actions, then the context.
 *
 * @remarks
 * The text is saved as a draft while it is typed, joined into one undo step per string, so nothing is lost when the
 * person moves on. Exactly one action is primary: *Confirm and next* while work is open, *Approve and next* for a
 * text waiting for a review that has not been edited here, and none for a finished text until it is edited. An
 * error keeps the text from being confirmed: pressing the action then moves the focus to the error, and the text
 * stays a draft.
 *
 * When someone else saves a different text while the person's is unsaved, the document keeps theirs and holds the
 * person's as a conflict, which locks the string until they decide: the field shows the person's text, typing goes on
 * changing the held text (so it survives moving to another string and back), and a notice shows the other text with
 * "Keep mine" and "Take theirs". Confirming or approving keeps what the field holds.
 *
 * While an input method composes, the text is in the field alone. When another person saves the text during the
 * composition, the composed text is never written over theirs: once the composition ends it is held as the person's
 * side of a conflict, like any text that met another person's save. A pane that goes away in the middle of a
 * composition, because its string was removed, hands the composed text on the same way and says so.
 *
 * @param props - the string and what the pane may do
 * @returns the pane
 */
export function Focus(props: FocusProps): ReactElement {
  const { table, entry, locale, mod, editorRef } = props;
  const t = messages.useT();
  // A rule can let the person change only some languages: this one then stays in the field, read-only, with why.
  const access = useLanguageAccess(props.canEdit);
  const allowed = access.mayChange(locale);
  const canEdit = props.canEdit && allowed;
  const scopeId = useId();
  const isSource = isSourceScope(table, locale);
  const sourceText = textOf(entry, table.sourceLocale) ?? "";
  const stored = entry.texts[locale];
  const storedText = stored?.text ?? "";
  const state: TextState = textState(table, entry, locale);
  const languageName = (tag: string): string => displayLanguage(tag, props.uiLanguage);

  // Where this person's unsaved text met another person's save of the same text, the document holds theirs and keeps
  // this person's in a conflict until they decide; the field shows this person's.
  const document = useDocument(TABLE);
  const { conflicts } = document;
  const toast = useToast();
  const cellConflict = textConflict(conflicts, entry.id, locale);
  // Deciding the text decides every conflict of it: its draft mark and basis go with the text they belong to.
  const decideText = (keep: boolean): void => {
    for (const each of conflictsOfText(document.conflicts, entry.id, locale)) {
      if (keep) {
        each.keepMine();
      } else {
        each.takeTheirs();
      }
    }
  };
  const heldText = cellConflict === undefined ? undefined : heldTextOf(cellConflict, locale);
  const [value, setValue] = useState(heldText ?? storedText);
  /** Whether the person asked to confirm or approve while the field was empty; cleared by typing. */
  const [askedEmpty, setAskedEmpty] = useState(false);
  const emptyId = useId();
  const [edited, setEdited] = useState(false);
  const [returning, setReturning] = useState(false);
  const [reason, setReason] = useState("");
  const composingRef = useRef(false);
  const [inComposition, setInComposition] = useState(false);
  // What the field and the document held when the composition began, to tell at its end whether the person changed
  // the text and whether another person's save moved it meanwhile.
  const composedOn = useRef<{ readonly value: string; readonly stored: string } | null>(null);
  const errorRef = useRef<HTMLDivElement>(null);
  const errorId = useId();
  const lengthId = useId();
  const reasonId = useId();
  const coalesce = `text ${entry.id} ${locale}`;
  const takenSerial = useRef(props.incoming?.serial ?? 0);
  // The source text as it was when the string came into focus, to offer keeping the translations after editing it.
  const startText = useRef(storedText);
  const offerKeep = useKeepOffer(props.change);
  const questions = useStructuralQuestions();

  // The history drawer stays open while the person moves from string to string, and follows the string in focus.
  const history = useStringHistory(table, entry.id);
  const [historyOpen, setHistoryOpen] = useViewState("historyOpen", false);
  const [historyScope, setHistoryScope] = useViewState<"language" | "all" | "source">("historyScope", "language");
  const historyButtonRef = useRef<HTMLButtonElement>(null);
  const historyHeadingRef = useRef<HTMLHeadingElement>(null);
  const historyFocus = useRef<"heading" | "button" | null>(null);
  const toggleHistory = (): void => {
    historyFocus.current = historyOpen ? "button" : "heading";
    setHistoryOpen(!historyOpen);
  };
  useEffect(() => {
    if (historyFocus.current === "heading") {
      historyHeadingRef.current?.focus();
    } else if (historyFocus.current === "button") {
      historyButtonRef.current?.focus();
    }
    historyFocus.current = null;
  }, [historyOpen]);

  // Confirming, approving or sending back decides an open conflict of the text for what the field holds.
  const changeCell: FocusProps["change"] = (update, options) => {
    decideText(false);
    return props.change(update, options);
  };

  // A text someone else saved replaces the field, unless the field holds this person's side of a conflict; while an
  // input method composes, the field waits for the composition to end.
  const [seen, setSeen] = useState(storedText);
  if (seen !== storedText && !inComposition) {
    setSeen(storedText);
    if (storedText !== value && heldText === undefined) {
      setValue(storedText);
    }
  }
  if (heldText !== undefined && heldText !== value && !inComposition) {
    setValue(heldText);
  }

  // While a conflict is open, the string is locked: what is written here changes the person's held text of the
  // conflict, never the saved one.
  const write = (next: string): void => {
    if (cellConflict !== undefined) {
      cellConflict.setMine(withHeldText(cellConflict, locale, next));
      return;
    }
    const outcome = props.change((current) => attempt(current, (table) => setText(table, entry.id, locale, next, { draft: true })), {
      label: t("change.text"),
      coalesce,
    });
    if (outcome === "locked") {
      // Another conflict locks the string: the text waits as the person's version of this cell.
      holdCellText(document, entry, locale, next);
    }
  };

  /**
   * Takes the text an input method has finished composing.
   *
   * @remarks
   * A text another person saved during the composition is not written over: the composed text is then held as the
   * person's side of a conflict. A composition that changed nothing writes nothing.
   *
   * @param next - the text of the field
   */
  const endComposition = (next: string): void => {
    const began = composedOn.current;
    composedOn.current = null;
    if (cellConflict === undefined && began !== null && began.stored !== storedText) {
      if (next !== began.value && next !== storedText && holdCellText(document, entry, locale, next) === "lost") {
        toast({ kind: "error", message: t("edit.notKept", { text: next, place: t("edit.text", { key: entry.key, language: languageName(locale) }) }) });
      }
      return;
    }
    write(next);
  };

  // What the unmount needs of the last render.
  const latest = useRef({ document, entry, value, latestDocument: props.latestDocument });
  useEffect(() => {
    latest.current = { document, entry, value, latestDocument: props.latestDocument };
  });
  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      // The pane goes away in the middle of a composition, as when another person removes the string. Looked at a
      // moment later, so that an effect React runs twice in development is not taken for the pane going away.
      queueMicrotask(() => {
        const began = composedOn.current;
        const last = latest.current;
        if (mounted.current || !composingRef.current || began === null || last.value === began.value) {
          return;
        }
        composingRef.current = false;
        composedOn.current = null;
        const handle = last.latestDocument?.() ?? last.document;
        const now = handle.content.entries.find((each) => each.id === last.entry.id);
        if (now !== undefined && (textOf(now, locale) ?? "") === began.stored && handle.conflicts.length === 0) {
          const outcome = handle.change((current) => attempt(current, (table) => setText(table, last.entry.id, locale, last.value, { draft: true })), {
            label: t("change.text"),
          });
          if (outcome === "applied" || outcome === "unchanged") {
            return;
          }
        }
        const kept = holdCellText(handle, last.entry, locale, last.value);
        if (kept === "keptRemoved") {
          toast({ kind: "info", message: t("edit.heldRemoved", { key: last.entry.key, text: last.value }) });
        } else if (kept === "lost") {
          toast({ kind: "error", message: t("edit.notKept", { text: last.value, place: t("edit.text", { key: last.entry.key, language: languageName(locale) }) }) });
        }
      });
    };
    // Runs once: the cleanup reads the last render through the refs.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const onInput = (next: string): void => {
    setValue(next);
    setEdited(true);
    if (!composingRef.current) {
      write(next);
    }
  };

  const findings: readonly CheckFinding[] = value === "" ? [] : isSource ? checkSource(value, entry.maxLength) : checkTarget(sourceText, value, entry.maxLength);
  const dismissed = stored?.dismissed ?? [];
  const errors = findings.filter((finding) => finding.severity === "error");
  const warnings = findings.filter((finding) => finding.severity === "warning" && !dismissed.includes(finding.id));
  const sourceMissing = !isSource && sourceText.trim() === "";
  const blocked = canEdit && (errors.length > 0 || sourceMissing);

  const reviewing = !isSource && table.review === true && (props.list === "needs-review" || state === "review") && !edited;
  const finished = state === "done" && !edited;
  const approved = stored !== undefined && isApproved(stored);

  const moveOn = (): void => {
    if (props.hasNext) {
      props.onMove(1);
    } else {
      props.announce(t("work.focus.lastInList"));
    }
  };

  const showErrors = (): void => {
    errorRef.current?.focus();
    props.announce(t("work.focus.blocked"));
  };

  const tellEmpty = (): void => {
    setAskedEmpty(true);
    editorRef.current?.focus();
    props.announce(t("work.focus.writeFirst", { language: languageName(locale) }));
  };

  const confirm = (): void => {
    if (!canEdit) {
      return;
    }
    if (value.trim() === "") {
      tellEmpty();
      return;
    }
    if (blocked) {
      showErrors();
      return;
    }
    const text = value;
    changeCell(
      (current) => attempt(current, (table) => confirmText(setText(table, entry.id, locale, text, { draft: true }), entry.id, locale)),
      { label: t("change.confirm") },
    );
    if (isSource) {
      offerKeep(table, entry, startText.current, text);
    }
    props.announce(t("work.focus.confirmed"));
    moveOn();
  };

  const approve = (): void => {
    if (!canEdit) {
      return;
    }
    if (value.trim() === "") {
      tellEmpty();
      return;
    }
    if (blocked) {
      showErrors();
      return;
    }
    // Approving is the reviewers' step: anybody else is asked first, with what it means for the review.
    void questions.approve(1, languageName(locale)).then((go) => {
      if (!go) {
        editorRef.current?.focus();
        return;
      }
      changeCell((current) => attempt(current, (table) => approveText(table, entry.id, locale)), { label: t("change.approve") });
      props.announce(t("work.focus.approved"));
      moveOn();
    });
  };

  const sendBack = (): void => {
    const why = reason.trim();
    changeCell((current) => attempt(current, (table) => returnText(table, entry.id, locale, why)), { label: t("change.sendBack") });
    setReturning(false);
    setReason("");
    props.announce(t("work.focus.sentBack"));
    moveOn();
  };

  const keepDraft = (): void => {
    if (canEdit && value !== storedText) {
      write(value);
    }
    props.onMove(1);
  };

  const insert = (text: string): void => {
    const field = editorRef.current;
    const start = field?.selectionStart ?? value.length;
    const end = field?.selectionEnd ?? value.length;
    const next = value.slice(0, start) + text + value.slice(end);
    onInput(next);
    requestAnimationFrame(() => {
      field?.focus();
      field?.setSelectionRange(start + text.length, start + text.length);
    });
  };

  const copySource = (): void => {
    onInput(sourceText);
    editorRef.current?.focus();
  };

  const onKeyDown = (event: KeyboardEvent<HTMLTextAreaElement>): void => {
    if (composing(event)) {
      return;
    }
    const modified = event.ctrlKey || event.metaKey;
    if (event.key === "Enter" && modified) {
      event.preventDefault();
      if (event.shiftKey && table.review === true && !isSource) {
        approve();
      } else if (reviewing) {
        approve();
      } else {
        confirm();
      }
      return;
    }
    if (event.altKey && !modified && (event.key === "ArrowDown" || event.key === "ArrowUp")) {
      event.preventDefault();
      if (value !== storedText) {
        write(value);
      }
      props.onMove(event.key === "ArrowDown" ? 1 : -1);
      return;
    }
    if (modified && event.altKey && /^Digit[1-9]$/.test(event.code)) {
      const placeholder = sourcePlaceholders[Number(event.code.slice(5)) - 1];
      if (placeholder !== undefined) {
        event.preventDefault();
        insert(placeholder);
      }
      return;
    }
    if (modified && event.shiftKey && event.code === "KeyK" && !isSource) {
      event.preventDefault();
      copySource();
      return;
    }
    if (event.key === "Escape") {
      event.preventDefault();
      props.onEscape();
    }
  };

  // A text offered from the context replaces the field's, as an edit of this person.
  useEffect(() => {
    const offered = props.incoming;
    if (offered === null || offered === undefined || offered.serial === takenSerial.current) {
      return;
    }
    takenSerial.current = offered.serial;
    onInput(offered.text);
    editorRef.current?.focus();
    // Only a new offer is taken.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [props.incoming]);

  const sourcePlaceholders = isSource ? [] : uniquePlaceholders(sourceText);
  const present = new Set(placeholders(value));
  const earlier = !isSource && state === "outdated" && stored?.basis !== undefined ? entry.earlierSources?.[stored.basis] : undefined;
  const length = codePointLength(value);
  const max = entry.maxLength;
  const over = max !== undefined && length > max;
  const queue = queueName(t, props.list);

  let primary: ReactNode = null;
  if (canEdit) {
    if (reviewing) {
      primary = (
        <Button type="button" onClick={approve} aria-keyshortcuts="Control+Enter Meta+Enter">
          {t("work.focus.approveNext")}
          <ShortcutHint keys={`${mod}+Enter`} />
        </Button>
      );
    } else if (!finished || value !== storedText) {
      primary = (
        <Button type="button" onClick={confirm} aria-keyshortcuts="Control+Enter Meta+Enter" aria-describedby={blocked ? errorId : undefined}>
          {t("work.focus.confirmNext")}
          <ShortcutHint keys={`${mod}+Enter`} />
        </Button>
      );
    }
  }

  const pane = (
    <div className={cn("@container/focus flex min-w-0 flex-col gap-5 px-5 py-4", historyOpen && "min-h-0 flex-1 overflow-y-auto")}>
      <div className="flex min-w-0 flex-wrap items-center justify-between gap-x-4 gap-y-2">
        <p className="text-ui text-text-secondary">
          {t("work.focus.position", { queue, position: props.position, total: props.total })}
        </p>
        <div className="flex items-center gap-1">
          <Button type="button" variant="tertiary" size="sm" disabled={!props.hasPrevious} onClick={() => props.onMove(-1)} aria-keyshortcuts="Alt+ArrowUp">
            <ChevronLeft aria-hidden className="rtl:rotate-180" />
            {t("work.focus.previous")}
          </Button>
          <Button type="button" variant="tertiary" size="sm" disabled={!props.hasNext} onClick={() => props.onMove(1)} aria-keyshortcuts="Alt+ArrowDown">
            {t("work.focus.next")}
            <ChevronRight aria-hidden className="rtl:rotate-180" />
          </Button>
        </div>
      </div>

      <div className="grid min-w-0 gap-6 @min-[50rem]/focus:grid-cols-[minmax(0,1fr)_20rem]">
        <div className="flex min-w-0 flex-col gap-5">
          {isSource ? null : (
            <section aria-labelledby={`${errorId}-source`} className="flex min-w-0 flex-col gap-2">
              <div className="flex min-w-0 flex-wrap items-center justify-between gap-2">
                <h2 id={`${errorId}-source`} className="text-caption text-text-secondary">
                  {t("work.focus.source", { language: languageName(table.sourceLocale) })}
                </h2>
                {entry.speaker === undefined ? null : (
                  <span className="inline-flex items-center gap-1.5 text-caption text-text-secondary">
                    <UserRound aria-hidden className="size-3.5" />
                    <span className="sr-only">{t("work.focus.speaker")}: </span>
                    {entry.speaker}
                  </span>
                )}
              </div>
              {sourceMissing ? (
                <p className="text-ui text-state-problem-text">{t("work.focus.noSource")}</p>
              ) : (
                <p lang={table.sourceLocale} dir="auto" className={cn(READING, "rounded-lg bg-muted/50 px-3 py-2.5 font-medium whitespace-pre-wrap text-foreground")}>
                  {sourceText}
                </p>
              )}
              <Note entry={entry} />
            </section>
          )}

          {earlier === undefined ? null : (
            <div className="flex min-w-0 flex-col gap-1.5 rounded-lg border border-state-outdated/50 bg-state-outdated-wash px-3 py-2.5">
              <p className="flex items-center gap-1.5 text-ui font-medium text-foreground">
                <StateIcon state="outdated" />
                {t("work.focus.sourceChanged")}
              </p>
              <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-1 text-ui">
                <dt className="text-text-secondary">{t("work.focus.before")}</dt>
                <dd lang={table.sourceLocale} dir="auto" className="min-w-0 whitespace-pre-wrap">
                  <del className="text-state-problem-text">{earlier}</del>
                </dd>
                <dt className="text-text-secondary">{t("work.focus.now")}</dt>
                <dd lang={table.sourceLocale} dir="auto" className="min-w-0 whitespace-pre-wrap">
                  <ins className="text-state-done-text underline-offset-2">{sourceText}</ins>
                </dd>
              </dl>
            </div>
          )}

          <section aria-labelledby={`${errorId}-target`} className="flex min-w-0 flex-col gap-2">
            <div className="flex min-w-0 flex-wrap items-center justify-between gap-x-3 gap-y-1">
              <h2 id={`${errorId}-target`} className="flex items-center gap-2 text-caption text-text-secondary">
                {isSource ? t("work.focus.source", { language: languageName(locale) }) : languageName(locale)}
                <TextStateWord state={state} approved={approved} />
              </h2>
              <div className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1">
                <LengthMeter id={lengthId} length={length} max={max} source={isSource ? undefined : codePointLength(sourceText)} names={[languageName(table.sourceLocale), languageName(locale)]} />
                <LastChange history={history} locale={locale} uiLanguage={props.uiLanguage} />
                <HistoryButton history={history} locale={locale} open={historyOpen} onToggle={toggleHistory} ref={historyButtonRef} />
              </div>
            </div>

            {stored?.returned === undefined || isSource ? null : (
              <p className="flex items-start gap-2 rounded-lg border border-state-outdated/50 bg-state-outdated-wash px-3 py-2 text-ui text-foreground">
                <Undo2 aria-hidden className="mt-0.5 size-4 shrink-0 text-state-outdated-text" />
                <span className="min-w-0">{t("work.focus.returned", { reason: stored.returned })}</span>
              </p>
            )}

            {props.canEdit && !allowed ? (
              <p id={scopeId} role="note" className="flex items-start gap-2 rounded-lg bg-state-readonly-wash px-3 py-2 text-ui text-foreground" data-read-only="">
                <Lock aria-hidden className="mt-0.5 size-4 shrink-0 text-state-readonly-text" />
                <span className="min-w-0">
                  {t("agents.scope.cell", { language: languageName(locale), reason: scopeReason(t, access.allowed ?? [], props.uiLanguage) })}
                </span>
              </p>
            ) : null}

            {props.canEdit ? (
              <textarea
                ref={editorRef}
                readOnly={!canEdit}
                lang={locale}
                dir="auto"
                rows={3}
                value={value}
                aria-label={t("work.focus.editorLabel", { language: languageName(locale) })}
                placeholder={t("work.focus.editorPlaceholder", { language: languageName(locale) })}
                aria-describedby={!canEdit ? scopeId : blocked ? errorId : askedEmpty && value.trim() === "" ? emptyId : undefined}
                aria-invalid={errors.length > 0 || over}
                spellCheck
                onChange={(event) => onInput(event.target.value)}
                onCompositionStart={() => {
                  composingRef.current = true;
                  composedOn.current = { value, stored: storedText };
                  setInComposition(true);
                }}
                onCompositionEnd={(event) => {
                  composingRef.current = false;
                  setInComposition(false);
                  const next = event.currentTarget.value;
                  setValue(next);
                  endComposition(next);
                }}
                onKeyDown={onKeyDown}
                className={cn(
                  READING,
                  "min-h-[5.5rem] w-full resize-y rounded-lg border border-field-edge bg-glass-solid px-3 py-2 text-foreground placeholder:text-muted-foreground",
                  "outline-none focus-visible:ring-2 focus-visible:ring-ring aria-invalid:border-state-problem",
                  "read-only:resize-none read-only:bg-transparent",
                )}
              />
            ) : (
              <p lang={locale} dir="auto" className={cn(READING, "whitespace-pre-wrap", value === "" ? "text-muted-foreground" : "text-foreground")}>
                {value === "" ? t("work.focus.nothingYet") : value}
              </p>
            )}

            {canEdit && askedEmpty && value.trim() === "" ? (
              <p id={emptyId} className="text-caption text-text-secondary">
                {t("work.focus.writeFirst", { language: languageName(locale) })}
              </p>
            ) : null}

            {cellConflict === undefined ? null : cellConflict.refused === true ? (
              <RefusedNote
                onDecide={decideText}
                text={heldText ?? value}
                saved={storedText}
                language={languageName(locale)}
                locale={locale}
                canEdit={props.canEdit}
                onUseSaved={() => setValue(storedText)}
              />
            ) : (
              <div role="status" className="flex flex-col gap-2 rounded-lg border border-state-outdated/50 bg-state-outdated-wash px-3 py-2.5 text-ui">
                <p className="flex items-start gap-2 text-foreground">
                  <StateIcon state="outdated" className="mt-0.5" />
                  {t("work.focus.conflict", { person: cellConflict.by === null ? t("work.focus.someone") : nameInSentence(cellConflict.by, props.uiLanguage) })}
                </p>
                <p className="min-w-0 text-text-secondary">
                  {t("work.focus.theirs")}{" "}
                  <span lang={locale} dir="auto" className="text-foreground">
                    {storedText}
                  </span>
                </p>
                <div className="flex flex-wrap gap-2">
                  <Button type="button" variant="secondary" size="sm" disabled={!canEdit} onClick={() => decideText(true)}>
                    {t("work.focus.useMine")}
                  </Button>
                  <Button
                    type="button"
                    variant="tertiary"
                    size="sm"
                    onClick={() => {
                      decideText(false);
                      setValue(storedText);
                    }}
                  >
                    {t("work.focus.takeTheirs")}
                  </Button>
                </div>
              </div>
            )}

            {(props.suggestions ?? []).map((item) => (
              <InlineSuggestion key={item.suggestion.id} item={item} inCell={false} onDecided={() => editorRef.current?.focus()} />
            ))}

            {canEdit && sourcePlaceholders.length > 0 ? (
              <div className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1.5 text-caption">
                <span className="text-text-secondary">{t("work.focus.placeholders")}</span>
                {sourcePlaceholders.map((placeholder, index) =>
                  present.has(placeholder) ? (
                    <span key={placeholder} className="inline-flex items-center gap-1 font-mono text-foreground">
                      {placeholder}
                      <StateIcon state="done" label={t("work.focus.placeholderPresent")} />
                    </span>
                  ) : (
                    <Button
                      key={placeholder}
                      type="button"
                      variant="secondary"
                      size="sm"
                      className="h-7 px-2 font-mono"
                      aria-keyshortcuts={index < 9 ? `Control+Alt+${index + 1}` : undefined}
                      onClick={() => insert(placeholder)}
                    >
                      {t("work.focus.insert", { placeholder })}
                    </Button>
                  ),
                )}
              </div>
            ) : null}

            <div ref={errorRef} id={errorId} tabIndex={-1} className="flex flex-col gap-1.5 outline-none focus-visible:ring-2 focus-visible:ring-ring rounded-md">
              {sourceMissing ? <Finding severity="error">{t("work.focus.noSourceBlocks")}</Finding> : null}
              {errors.map((finding) => (
                <Finding key={finding.id} severity="error">
                  {findingText(t, finding.id, { value, source: sourceText, max })}
                </Finding>
              ))}
            </div>
            {warnings.length === 0 || !canEdit ? null : (
              <ul className="flex flex-col gap-1.5">
                {warnings.map((finding) => (
                  <li key={finding.id}>
                    <Finding severity="warning">
                      {findingText(t, finding.id, { value, source: sourceText, max })}
                      <span className="ms-2 inline-flex gap-1">
                        {fixText(finding.id, sourceText, value) === null ? null : (
                          <Button
                            type="button"
                            variant="link"
                            size="sm"
                            className="h-auto px-1"
                            onClick={() => {
                              const fixed = fixText(finding.id, sourceText, value);
                              if (fixed !== null) {
                                onInput(fixed);
                              }
                            }}
                          >
                            {t("work.focus.fix")}
                          </Button>
                        )}
                        <Button
                          type="button"
                          variant="link"
                          size="sm"
                          className="h-auto px-1"
                          onClick={() => changeCell((current) => attempt(current, (table) => dismissCheck(table, entry.id, locale, finding.id)), { label: t("change.dismiss") })}
                        >
                          {t("work.focus.dismiss")}
                        </Button>
                      </span>
                    </Finding>
                  </li>
                ))}
              </ul>
            )}

            {canEdit ? (
              <div className="flex min-w-0 flex-wrap items-center gap-2 pt-1">
                {primary}
                {reviewing && !returning ? (
                  <Button type="button" variant="secondary" onClick={() => setReturning(true)}>
                    {t("work.focus.sendBack")}
                  </Button>
                ) : null}
                {reviewing || (finished && value === storedText) ? null : (
                  <Button type="button" variant="secondary" onClick={keepDraft} aria-keyshortcuts="Alt+ArrowDown">
                    {t("work.focus.keepDraft")}
                  </Button>
                )}
                {isSource || sourceMissing ? null : (
                  <Button type="button" variant="tertiary" onClick={copySource} aria-keyshortcuts="Control+Shift+K Meta+Shift+K">
                    {t("work.focus.copySource")}
                  </Button>
                )}
              </div>
            ) : null}

            {returning ? (
              <form
                className="flex min-w-0 flex-col gap-2 rounded-lg border border-border px-3 py-3"
                onSubmit={(event) => {
                  event.preventDefault();
                  sendBack();
                }}
              >
                <label htmlFor={reasonId} className="text-ui font-medium text-foreground">
                  {t("work.focus.sendBackReason")}
                </label>
                <input
                  id={reasonId}
                  autoFocus
                  value={reason}
                  maxLength={500}
                  placeholder={t("work.focus.sendBackPlaceholder")}
                  onChange={(event) => setReason(event.target.value)}
                  onKeyDown={(event) => {
                    if (event.key === "Escape") {
                      event.preventDefault();
                      setReturning(false);
                    }
                  }}
                  className="h-9 w-full rounded-lg border border-field-edge bg-glass-solid px-3 text-ui text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
                />
                <div className="flex flex-wrap gap-2">
                  <Button type="submit" variant="secondary" size="sm">
                    <CornerDownLeft aria-hidden />
                    {t("work.focus.sendBackConfirm")}
                  </Button>
                  <Button type="button" variant="tertiary" size="sm" onClick={() => setReturning(false)}>
                    {t("work.focus.cancel")}
                  </Button>
                </div>
              </form>
            ) : null}
          </section>

          {isSource ? (
            <SourceChange
              table={table}
              entry={entry}
              canEdit={canEdit}
              uiLanguage={props.uiLanguage}
              primary={primary === null}
              change={props.change}
              announce={props.announce}
              onNext={moveOn}
            />
          ) : null}
        </div>

        <div className="min-w-0">{props.context}</div>
      </div>
    </div>
  );

  return (
    <div
      className={cn("relative flex min-w-0", historyOpen ? "h-full min-h-0" : "flex-col")}
      onKeyDown={(event) => {
        if (event.altKey && event.shiftKey && !event.ctrlKey && !event.metaKey && event.code === "KeyH" && !composing(event)) {
          event.preventDefault();
          toggleHistory();
        }
      }}
    >
      {pane}
      {historyOpen ? (
        <TextHistoryDrawer
          table={table}
          entry={entry}
          locale={locale}
          history={history}
          scope={historyScope}
          onScope={setHistoryScope}
          canEdit={canEdit}
          uiLanguage={props.uiLanguage}
          headingRef={historyHeadingRef}
          onClose={toggleHistory}
          className={cn(
            "w-full shrink-0 @min-[48rem]/editor:w-[22.5rem]",
            "@max-[48rem]/editor:absolute @max-[48rem]/editor:inset-0 @max-[48rem]/editor:z-40",
          )}
        />
      ) : null}
    </div>
  );
}

/**
 * The note of a string, as a card under the source; nothing without a note.
 *
 * @param props - the entry
 * @returns the note, or `null`
 */
function Note({ entry }: { readonly entry: TranslationEntry }): ReactElement | null {
  const t = messages.useT();
  if (entry.note === undefined || entry.note.trim() === "") {
    return null;
  }
  return (
    <div className="flex items-start gap-2 rounded-lg border border-border bg-muted/60 px-3 py-2 text-ui text-foreground">
      <MessageSquareText aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />
      <p className="min-w-0 whitespace-pre-wrap">
        <span className="sr-only">{t("work.focus.note")}: </span>
        {entry.note}
      </p>
    </div>
  );
}

/**
 * The state of the text being written, as an icon and a word; nothing for a missing text, which the empty field says.
 *
 * @param props - the state, and whether the text is approved
 * @returns the word, or `null`
 */
function TextStateWord({ state, approved }: { readonly state: TextState; readonly approved: boolean }): ReactElement | null {
  const t = messages.useT();
  if (state === "missing") {
    return null;
  }
  const look = state === "done" && approved ? "approved" : state;
  return <StateLabel state={look} label={stateLook(t, look)} />;
}

/**
 * The length of the text: against the string's maximum as a meter; without a maximum, beside the source's length
 * only when the translation runs much longer.
 *
 * @param props - the field's description id, the lengths, the maximum and the two languages' names
 * @returns the meter, or `null` when there is nothing to say
 */
function LengthMeter(props: {
  readonly id: string;
  readonly length: number;
  readonly max: number | undefined;
  readonly source: number | undefined;
  readonly names: readonly [string, string];
}): ReactElement | null {
  const t = messages.useT();
  const { length, max } = props;
  if (max === undefined) {
    // Without a limit, the lengths matter only when the translation runs much longer than its source.
    if (props.source === undefined || length <= Math.max(8, props.source * 1.5)) {
      return null;
    }
    return (
      <p id={props.id} className="text-caption text-muted-foreground figures">
        {t("work.focus.lengthFree", { sourceLanguage: props.names[0], source: props.source, language: props.names[1], yours: length })}
      </p>
    );
  }
  const over = length > max;
  const filled = Math.min(4, Math.ceil((length / max) * 4));
  return (
    <p id={props.id} className={cn("flex items-center gap-2 text-caption figures", over ? "text-state-problem-text" : "text-text-secondary")}>
      {t("work.focus.lengthMax", { count: length, max })}
      <span aria-hidden className="flex gap-0.5 forced-color-adjust-none">
        {[0, 1, 2, 3].map((segment) => (
          <span
            key={segment}
            className={cn("h-1.5 w-3 rounded-full", segment < filled ? (over ? "bg-state-problem" : "bg-text-secondary") : "bg-border")}
          />
        ))}
      </span>
    </p>
  );
}

/**
 * One failed check, as an icon and a sentence in the color of its severity.
 *
 * @param props - the severity and the sentence
 * @returns the finding
 */
function Finding({ severity, children }: { readonly severity: "error" | "warning"; readonly children: ReactNode }): ReactElement {
  return (
    <p className={cn("flex items-start gap-1.5 text-ui", severity === "error" ? "text-state-problem-text" : "text-state-outdated-text")}>
      <StateIcon state={severity === "error" ? "problem" : "outdated"} className="mt-0.5" />
      <span className="min-w-0">{children}</span>
    </p>
  );
}

/**
 * Words a failed check in a sentence that names the problem and, where there is one, the way out.
 *
 * @param t - the module's translate function
 * @param id - the check
 * @param texts - the text, the source and the maximum length
 * @returns the sentence
 */
function findingText(
  t: ReturnType<typeof messages.useT>,
  id: CheckId,
  texts: { readonly value: string; readonly source: string; readonly max: number | undefined },
): string {
  switch (id) {
    case "maxLength":
      return t("work.check.maxLength", { count: codePointLength(texts.value) - (texts.max ?? 0) });
    case "placeholderMissing": {
      const present = new Set(placeholders(texts.value));
      const missing = uniquePlaceholders(texts.source).filter((each) => !present.has(each));
      return t("work.check.placeholderMissing", { placeholders: missing.join(" ") });
    }
    case "placeholderExtra": {
      const known = new Set(placeholders(texts.source));
      const extra = uniquePlaceholders(texts.value).filter((each) => !known.has(each));
      return t("work.check.placeholderExtra", { placeholders: extra.join(" ") });
    }
    case "tags":
      return t("work.check.tags");
    case "whitespace":
      return t("work.check.whitespace");
    case "punctuation":
      return t("work.check.punctuation");
    case "doubleSpace":
      return t("work.check.doubleSpace");
    case "lineBreaks":
      return t("work.check.lineBreaks");
  }
}

/**
 * A shortcut shown inside a button, at caption size.
 *
 * @param props - the keys, as people press them
 * @returns the hint
 */
function ShortcutHint({ keys }: { readonly keys: string }): ReactElement {
  return <span className="hidden text-caption font-normal @min-[30rem]/focus:inline">{keys}</span>;
}

/**
 * The properties of {@link RefusedNote}.
 */
interface RefusedNoteProps {
  /**
   * Decides every conflict of the text: keeps the person's (tries it again) or takes the stored one.
   *
   * @param keep - `true` to try the person's again, `false` to take the stored text
   */
  readonly onDecide: (keep: boolean) => void;
  /** The person's text that was not stored. */
  readonly text: string;
  /** The stored text. */
  readonly saved: string;
  /** The text's language, named in the interface language. */
  readonly language: string;
  /** The text's language tag, for the `lang` of the stored text. */
  readonly locale: string;
  /** Whether the document can be changed at all, so that trying again can go anywhere. */
  readonly canEdit: boolean;
  /** Called after the person chose the stored text, so the field shows it. */
  readonly onUseSaved: () => void;
}

/**
 * Says that the server did not store the person's text because they may not change its language, and offers what
 * they can do: copy their text, take the stored one, or try theirs again once the rules allow it.
 *
 * @remarks
 * Worded as a matter of the person's rights, never as someone else's change; the shell lists the same decision at the
 * top of the document. The text stays in the field and in the document's backups until the person chooses, so a rule
 * that changes while they type never takes their words.
 *
 * @param props - the conflict and the texts
 * @returns the note
 */
function RefusedNote(props: RefusedNoteProps): ReactElement {
  const t = messages.useT();
  const toast = useToast();
  const copy = (): void => {
    const clipboard = typeof navigator === "undefined" ? undefined : navigator.clipboard;
    if (clipboard === undefined) {
      toast({ kind: "error", message: t("agents.refused.copyFailed") });
      return;
    }
    clipboard.writeText(props.text).then(
      () => toast({ kind: "info", message: t("agents.refused.copied") }),
      () => toast({ kind: "error", message: t("agents.refused.copyFailed") }),
    );
  };
  return (
    <div role="status" className="flex flex-col gap-2 rounded-lg border border-state-outdated/50 bg-state-outdated-wash px-3 py-2.5 text-ui" data-refused="">
      <p className="flex items-start gap-2 text-foreground">
        <Ban aria-hidden className="mt-0.5 size-4 shrink-0 text-state-outdated-text" />
        {t("agents.refused.note", { language: props.language })}
      </p>
      <p className="min-w-0 text-text-secondary">
        {t("agents.refused.saved")}{" "}
        {props.saved === "" ? (
          <span>{t("agents.refused.nothingSaved")}</span>
        ) : (
          <span lang={props.locale} dir="auto" className="text-foreground">
            {props.saved}
          </span>
        )}
      </p>
      <div className="flex flex-wrap gap-2">
        <Button type="button" variant="secondary" size="sm" onClick={copy}>
          {t("agents.refused.copy")}
        </Button>
        <Button
          type="button"
          variant="tertiary"
          size="sm"
          onClick={() => {
            props.onDecide(false);
            props.onUseSaved();
          }}
        >
          {t("agents.refused.useSaved")}
        </Button>
        <Button type="button" variant="tertiary" size="sm" disabled={!props.canEdit} onClick={() => props.onDecide(true)}>
          {t("agents.refused.tryAgain")}
        </Button>
      </div>
    </div>
  );
}
